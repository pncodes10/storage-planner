package com.storageplanner.app;

import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;

import com.storageplanner.core.BinCheck;
import com.storageplanner.core.Cleanup;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Lasting;
import com.storageplanner.core.Notices;
import com.storageplanner.core.ReviewMarks;
import com.storageplanner.core.ReviewPlan;
import com.storageplanner.core.Tags;
import com.storageplanner.core.Techniques;
import com.storageplanner.tools.CopyPaths;
import com.storageplanner.tools.ImageCompressor;
import com.storageplanner.tools.Leftovers;
import com.storageplanner.tools.VideoCompressor;
import com.storageplanner.tools.VideoLevel;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Carries out the reviewed part of the plan (Clean up now):
 * 1. Making smaller: each file to make smaller gets a checked copy next to it, named NAME_sp.ext (sp: Storage Planner),
 *    with the original's date (in the background service, one file at a time, stoppable between files).
 * 2. The Recycle bin: the app asks once, for all files together, before anything moves (whether Android asks depends on
 *    the phone). On a yes the files to remove and the originals of the copies made go to Android's Recycle bin, where
 *    everything can be restored for 30 days. On a no everything stays, also in the plan.
 * 3. History: each file's outcome is kept (HistoryStore) for the summary, "See what changed" and the search.
 * Right before each move every file is checked again (core/BinCheck): it is unchanged, the plan still says so, and a copy
 * leaves another copy behind. What fails stays where it is, and the summary says why. Nothing is deleted outright, ever.
 * Then the files it is done with leave the plan (PlanStore.settle): moved, made smaller, kept by you, or never to be made
 * smaller. The rest of the plan, also what you said no to, stays as it was, with your marks.
 *
 * What has happened to each file is data (core/Cleanup) and kept on the phone at every step (CleanupStore), so Home and the
 * clean-up screen know it after the app was closed too ({@link #open}). Then nothing goes on by itself, and your yes is not
 * kept: copies wait for "Carry on", files for the question again. A clean-up that waits holds nothing else back; only one
 * that makes copies or moves files does ({@link #running}).
 *
 * There can be two: the plan's, and that of a notification's Delete ({@link #startNotice}), which has its files alone and
 * begins at the question. What the notification showed counts as the review of those files, but only in that clean-up: no
 * mark, no choice and no day is touched before a file is in the bin, so one that stays (a no, also to Android's own
 * question, or a check that fails) is in the plan exactly as before. It is kept on the phone from its yes on.
 *
 * Main thread, except where it says otherwise. The state of the files is changed on the main thread only.
 */
final class CleanupRun {
    /** The suffix of a smaller copy's name: IMG_1.jpg -> IMG_1_sp.heic. */
    static final String SUFFIX = CopyPaths.SUFFIX;

    /** The plan's clean-up: running, waiting, or the last one; null when there was none. */
    static CleanupRun plan;
    /** A notification's, since the app was opened. */
    static CleanupRun note;

    final Cleanup d;
    private final CleanupStore store;
    /** Its smaller copies are being made now (in the service). */
    private boolean making;
    /** The step after a move runs: history, the plan, the saved results. */
    private boolean settling;
    /** What the notification showed: these files with the action and reason they had there. */
    private Notices.Notice notice;
    private ReviewMarks shown;
    /** Files to delete later that the plan itself keeps (paths): this clean-up carries them out as if "delete" were your choice. */
    private final Set<String> wish = new HashSet<String>();

    private CleanupRun(Cleanup d, CleanupStore store) { this.d = d; this.store = store; }

    boolean fromNotice() { return store == CleanupStore.NOTICE; }
    /** "delete later" was what the notification was about. */
    boolean fromLater() { return Notices.LATER.equals(d.kind); }
    boolean making() { return making; }
    boolean moving() { return d.step == Cleanup.Step.MOVING; }
    /** The question before the Recycle bin is not answered yet. */
    boolean waiting() { return d.step == Cleanup.Step.ASK && !d.allMoved(); }
    /** Its copies were cut off (the app was closed): it goes on when you say so. */
    boolean cut() { return d.step == Cleanup.Step.COPIES && !making; }

    // ------------------------------------------------------------------ what the rest of the app asks
    /** Copies are being made or files are moving: only this holds back the analysis, changes to the plan and the daily check. */
    static boolean running() { return plan != null && (plan.making || plan.moving()) || note != null && note.moving(); }

    /** The plan's clean-up is not finished: it runs or waits for you. */
    static boolean open() { return plan != null && plan.d.open(); }

    /** The last one is over (or its move was cut off), but not all that follows from it is done: a moment, once the plan is loaded. */
    static boolean settles() { return plan != null && plan.d.owed && !plan.moving() || note != null && note.d.owed && !note.moving(); }

    /** For a tap that has to wait for that; true when it has. */
    static boolean later(MainActivity a) {
        if (!settles()) return false;
        a.toast("The last clean-up is just being finished. Try again in a moment.");
        goOn(a);
        return true;
    }

    /** A notification's question is open. */
    static boolean noteWaits() { return note != null && note.waiting(); }

    /** Whether the open question is about this notification's files. */
    static boolean waitsFor(String kind, long at) { return noteWaits() && note.d.kind.equals(kind) && note.d.noticeAt == at; }

    /** Opens the clean-up that runs, or else the notification's question. */
    static void show(MainActivity a) { show(a, note != null && (note.moving() || note.waiting() && !(plan != null && plan.making))); }

    static void show(MainActivity a, boolean ofNote) {
        if (!(a.showing(CleaningScreen.class) && a.cleaning().ofNote == ofNote)) a.push(new CleaningScreen(a, ofNote));
    }

    // ------------------------------------------------------------------ after the app was closed
    /** What is kept on the phone is read; before that nothing may start, end or write a clean-up. */
    private static boolean known, reading;
    private static final List<Runnable> waiters = new ArrayList<Runnable>();

    static boolean known() { return known; }

    /** Runs this when the kept clean-up is read: at once, or a moment later. */
    static void whenKnown(Context c, Runnable r) {
        if (known) { r.run(); return; }
        waiters.add(r);
        read(c);
    }

    /**
     * Reads the kept clean-ups, once for as long as the process lives, whatever started it: the app, Resume in the
     * notification or the daily check. Then compares them with the phone, and puts the history right.
     */
    static void read(final Context ctx) {
        if (known || reading) return;
        reading = true;
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() { public void run() {
            final Cleanup[] d = {null, null};
            final boolean[] cut = {false, false};
            try {
                d[0] = CleanupStore.PLAN.read(c);
                d[1] = CleanupStore.NOTICE.read(c);
                Cleanup.Phone phone = phone();
                List<Cleanup.Item> copies = new ArrayList<Cleanup.Item>(), finished = new ArrayList<Cleanup.Item>();
                for (int i = 0; i < 2; i++) if (d[i] != null && d[i].open()) {
                    cut[i] = d[i].step == Cleanup.Step.MOVING;
                    copies.addAll(d[i].reconcile(phone, finished));
                }
                for (Cleanup.Item it : copies) if (TestMode.allows(it.abs)) Leftovers.ofCopy(it.abs);
                if (!copies.isEmpty()) Leftovers.work(c.getNoBackupFilesDir());
                for (Cleanup.Item it : finished)                                // as the app closed: it may not have the original's date yet
                    if (it.hasCopy() && TestMode.allows(it.copy)) new File(it.copy).setLastModified(it.mtime);
            } catch (Throwable t) { android.util.Log.e("StoragePlanner", "Clean up: the kept progress could not be read", t); }
            AnalysisState.UI.post(new Runnable() { public void run() { readBack(c, d, cut); } });
        } }, "clean-up-read").start();
    }

    private static void readBack(Context c, Cleanup[] d, boolean[] cut) {
        known = true; reading = false;
        if (d[0] != null) plan = new CleanupRun(d[0], CleanupStore.PLAN);
        if (d[1] != null && (d[1].open() || d[1].owed)) {
            note = new CleanupRun(d[1], CleanupStore.NOTICE);                  // its question doesn't come back: what is not in the bin is in the plan as before
            if (note.d.open()) note.d.close(Cleanup.CLOSED, Cleanup.CLOSED);
            if (cut[1]) note.d.owed = true;
        }
        if (plan != null && plan.d.open()) {
            if (cut[0]) plan.d.owed = true;                                    // goOn does what follows from what moved; the end too, if nothing is left to ask
            plan.history(c);
            plan.store.save(c, plan.d);
        }
        if (note != null) { note.history(c); note.store.save(c, note.d); note.takeFromPlan(c); }
        List<Runnable> l = new ArrayList<Runnable>(waiters);
        waiters.clear();
        for (Runnable r : l) r.run();
        goOn(c);
        MainActivity.planChanged();
    }

    private static int tries;
    private static boolean queued;

    /** Finishes what a cut left open once the plan is there: called when the clean-up is read, the plan loaded, an analysis over. */
    static void goOn(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (queued || !known || !(owes(plan) || owes(note)) || ResultFiles.loading || AnalysisState.running) return;
        if (!Session.hasResults() && ResultFiles.exists(c) && !ResultFiles.tried) return;           // nobody has opened the plan yet
        if ((Session.rebuilding() || Session.hasResults() && !PlanStore.ready(c)) && tries++ < 100) {
            queued = true;
            AnalysisState.UI.postDelayed(new Runnable() { public void run() { queued = false; goOn(c); } }, 150);
            return;
        }
        tries = 0;
        CleanupRun r = owes(note) ? note : plan;
        if (r.d.allMoved()) r.end(c); else r.settleUp(c, false);
        if (owes(plan) || owes(note)) goOn(c);
    }

    private static boolean owes(CleanupRun r) { return r != null && r.d.owed && !r.settling && !r.moving(); }

    static Cleanup.Phone phone() {
        return new Cleanup.Phone() {
            public long[] stat(String abs) { File f = new File(abs); return f.isFile() ? new long[]{f.length(), f.lastModified()} : null; }
            public String[] list(String dir) { return new File(dir).list(); }
        };
    }

    // ------------------------------------------------------------------ start
    /** The plan's entry of a file, as this clean-up would carry it out; null when the plan has none. */
    private FinalPlan.Entry entry(Context c, Cleanup.Item it) {
        FinalPlan.Entry e = PlanStore.entry(c, it.rel);
        return e != null && (wish.contains(it.rel) || fromNotice() && notice == null) && !FinalPlan.DELETE.equals(e.action) ? FinalPlan.as(e, FinalPlan.DELETE) : e;
    }

    private boolean reviewed(Context c, FinalPlan.Entry e) { return fromNotice() ? shown != null && shown.counts(e) : Reviews.is(c, e); }

    /** Why this file may not go on: only what you reviewed is carried out, as it was then and for the reason you saw. Null when it may. */
    private String other(Context c, Cleanup.Item it) {
        FinalPlan.Entry e = entry(c, it);
        if (e != null && e.settled) return Cleanup.OTHER_PLAN;                     // done meanwhile, for example kept from a notification
        if (e != null && e.chosen && FinalPlan.KEEP.equals(e.action) && !it.keep()) return Cleanup.YOU_KEEP;
        return e == null || !it.action.equals(e.action) ? Cleanup.OTHER_PLAN : !it.same(e.file) ? BinCheck.CHANGED : !reviewed(c, e) ? Cleanup.NOT_REVIEWED : null;
    }

    private static Cleanup fresh(Cleanup.Step s, String kind, long at) { return new Cleanup(String.valueOf(System.currentTimeMillis()), s, kind, at); }

    /** Starts the clean-up of the reviewed part of the plan and shows its screen; nothing else is touched. */
    static void start(final MainActivity a, final ReviewPlan.Finalization fz) {
        if (!known) { whenKnown(a, new Runnable() { public void run() { start(a, fz); } }); return; }
        if (running()) { show(a); return; }
        if (open()) { show(a, false); return; }
        if (AnalysisState.running) { a.toast("Pause the analysis first."); return; }
        if (later(a)) return;
        Cleanup d = fresh(Cleanup.Step.ASK, "", 0);
        List<Cleanup.Item> remove = new ArrayList<Cleanup.Item>();
        if (TrashAction.supported()) for (FinalPlan.Entry e : fz.acting) {
            if (FinalPlan.KEEP.equals(e.action) || !Reviews.is(a, e)) continue;       // only what you reviewed, as it is now
            Cleanup.Item it = Cleanup.Item.of(e);
            (it.smaller() ? d.items : remove).add(it);                                // smaller copies come first, also in the list
        }
        d.items.addAll(remove);
        for (FinalPlan.Entry e : fz.kept) if (FinalPlan.KEEP.equals(e.action) && Reviews.is(a, e)) d.items.add(Cleanup.Item.of(e));
        reuseCopies(a, d);
        plan = new CleanupRun(d, CleanupStore.PLAN);
        if (d.left() > 0) plan.make(a);
        else {
            plan.store.save(a, d);
            if (d.toMove() == 0) plan.end(a);                                         // only files you keep: nothing to ask
        }
        show(a, false);
    }

    /**
     * Asks about the files of a notification, and only those, though more of the plan is reviewed. l: their entries, each to
     * be deleted; one the plan keeps comes as a copy with that action (FinalPlan.as). The plan itself is not changed.
     */
    static void startNotice(final MainActivity a, final Notices.Notice n, final List<FinalPlan.Entry> l) {
        if (!known) { whenKnown(a, new Runnable() { public void run() { startNotice(a, n, l); } }); return; }
        if (running() || AnalysisState.running || l.isEmpty() || later(a)) return;
        CleanupRun r = new CleanupRun(fresh(Cleanup.Step.ASK, n.kind, n.at), CleanupStore.NOTICE);
        r.notice = n;
        r.shown = new ReviewMarks();
        for (FinalPlan.Entry e : l) {
            r.d.items.add(Cleanup.Item.of(e));
            r.shown.mark(e);
            FinalPlan.Entry p = PlanStore.entry(a, e.file.rel);
            if (p != null && !FinalPlan.DELETE.equals(p.action)) r.wish.add(e.file.rel);
        }
        note = r;
        show(a, true);
    }

    /**
     * A smaller copy made earlier whose original never went to the bin (you said no, or the app was closed): it is still
     * there, so it is used instead of making it again.
     */
    private static void reuseCopies(Context c, Cleanup d) {
        Map<String, HistoryStore.Record> made = new HashMap<String, HistoryStore.Record>();
        for (HistoryStore.Record r : HistoryStore.all(c))
            if (HistoryStore.COPY.equals(r.status) && r.hasCopy() && !made.containsKey(r.path)) made.put(r.path, r);
        for (Cleanup.Item it : d.items) {
            HistoryStore.Record r = it.smaller() ? made.get(it.abs) : null;
            if (r == null || r.size != it.size || r.time < it.mtime || !TestMode.allows(r.copy)) continue;
            File f = new File(r.copy);
            if (r.copySize > 0 && f.isFile() && f.length() == r.copySize) it.ready(r.copy, r.copySize, true);
        }
    }

    // ------------------------------------------------------------------ 1. smaller copies
    interface Progress { void update(); }

    /** You tapped Stop: it stops after the file it is at. */
    private static volatile boolean stop;
    /** Android ends the service: the same, but you did not ask for it. */
    private static volatile boolean ending;
    /** For the notification, from any thread. */
    static volatile int tried, total;
    static volatile String current;

    static boolean stopping() { return stop || ending; }

    /** Starts the service on the copies still to be made. */
    private void make(Context c) {
        d.step = Cleanup.Step.COPIES;
        d.stopped = false;
        stop = false; ending = false; current = null; ask = null;
        making = true;
        counts();
        store.save(c, d);
        try { c.startForegroundService(new Intent(c, AnalysisService.class).setAction(AnalysisService.ACTION_CLEANUP)); }
        catch (RuntimeException e) { LabLog.line(c, "Clean up: Android did not start the service: " + e); making = false; }
    }

    private void counts() { tried = d.tried(); total = d.copies(); }

    /** "Stop after this file": what is made waits for your answer. */
    static void stop(Context c) {
        if (plan == null || !plan.making) return;
        stop = true;
        plan.d.stopped = true;
        plan.store.save(c, plan.d);
    }

    /** From the service, as Android ends it: the copy it is at is finished if there is time, and the rest waits for "Carry on". */
    static void serviceEnds() { ending = true; }

    /**
     * Makes the copies that are still missing, in this clean-up: after it was cut off, or after a stop. Each file is looked
     * up in the plan of today first: one that has another action now, or is not reviewed any more, stays out.
     */
    void carryOn(final MainActivity a) {
        if (running() || d.left() == 0 || !(cut() || waiting())) return;
        if (AnalysisState.running) { a.pauseFirst(new Runnable() { public void run() { carryOn(MainActivity.current); } }); return; }
        if (d.owed || Session.rebuilding() || Session.hasResults() && !PlanStore.ready(a)) { a.toast("The plan is still being made. Try again in a moment."); return; }
        if (!Session.hasResults()) { a.toast("There is no plan to check the files against. Analyse again."); return; }
        for (Cleanup.Item it : d.items) if (it.toMake()) { String why = other(a, it); if (why != null) it.notSmaller(why, null); }
        if (d.left() > 0) make(a); else afterCopies(a);
        MainActivity.planChanged();
    }

    /** After a cut: no more copies, on to the question with what is ready. */
    void withoutRest(Context c) {
        if (!cut()) return;
        d.stopped = true;
        afterCopies(c);
        MainActivity.planChanged();
    }

    /** Runs this on the main thread and waits for it; from the worker, which must not change a file's state itself. */
    private static void onMain(final Runnable r) {
        final CountDownLatch done = new CountDownLatch(1);
        AnalysisState.UI.post(new Runnable() { public void run() { try { r.run(); } finally { done.countDown(); } } });
        try { done.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    /** What came of one copy. */
    private static final class Made { String copy, skipped; long size; Lasting lasting; }

    /** Worker thread of the service. */
    static void copies(final Context c, Progress p) {
        final CleanupRun run = plan;
        final List<Cleanup.Item> todo = new ArrayList<Cleanup.Item>();
        onMain(new Runnable() { public void run() { for (Cleanup.Item it : run.d.items) if (it.toMake()) todo.add(it); } });
        Map<String, Integer> hints = new HashMap<String, Integer>();
        File work = Leftovers.workFolder(c.getNoBackupFilesDir());
        work.mkdirs();
        for (final Cleanup.Item it : todo) {
            if (stopping()) break;
            final List<String> may = new ArrayList<String>();
            for (String out : outputs(it)) if (!new File(out).exists()) may.add(out);
            onMain(new Runnable() { public void run() {
                it.state = Cleanup.State.MAKING;
                it.may.clear(); it.may.addAll(may);
                current = it.name();
                run.store.lines(c, run.d, Collections.singletonList(it));
            } });
            Saver.drain(10000);                                  // written before the tool can put anything beside the original
            p.update();
            Made m = new Made();
            if (Dev.TOOLS) { TestMode.copying(); }
            try { copy(c, it, m, hints, work); }
            catch (Throwable t) { m = new Made(); m.skipped = "could not be made smaller (" + t.getClass().getSimpleName() + ")"; }
            if (m.skipped != null) LabLog.line(c, "Clean up: " + it.name() + " not made smaller: " + m.skipped);
            else MediaScannerConnection.scanFile(c.getApplicationContext(), new String[]{m.copy}, null, null);
            final Made fm = m;
            onMain(new Runnable() { public void run() {
                if (fm.skipped != null) it.notSmaller(fm.lasting != null ? fm.lasting.words : plain(fm.skipped), fm.lasting);
                else { it.ready(fm.copy, fm.size, false); HistoryStore.add(c, run.record(it, HistoryStore.COPY)); }
                run.counts();
                run.store.lines(c, run.d, Collections.singletonList(it));
            } });
            p.update();
        }
        current = null;
    }

    private static ImageCompressor.Kind kind(Cleanup.Item it, String type) {
        return Techniques.SCREENSHOTS.equals(it.technique) || "png".equals(type) ? ImageCompressor.Kind.LOSSLESS : ImageCompressor.Kind.PHOTO;
    }

    /** The paths the smaller copy of this file may get. */
    private static List<String> outputs(Cleanup.Item it) {
        List<String> l = new ArrayList<String>();
        FileItem f = it.file();
        String base = CopyPaths.base(it.abs) + SUFFIX, k = Tags.kind(f);
        if (Tags.VIDEO.equals(k)) l.add(base + ".mp4");
        else if (Tags.IMAGE.equals(k)) for (String ext : kind(it, f.type).extensions) l.add(base + "." + ext);
        else if (Tags.DOCUMENT.equals(k)) l.add(base + ".pdf");
        return l;
    }

    private static void copy(Context c, Cleanup.Item it, Made m, Map<String, Integer> hints, File work) {
        File src = new File(it.abs);
        if (!TestMode.allows(it.abs)) { m.skipped = "it is outside the test folder (test mode)"; return; }
        if (!src.isFile()) { m.skipped = "no longer on the phone"; return; }
        if (src.length() != it.size || Math.abs(src.lastModified() - it.mtime) > 2000) { m.skipped = "it changed since the analysis"; return; }
        FileItem f = it.file();
        String base = CopyPaths.base(src.getPath()) + SUFFIX;
        String kind = Tags.kind(f);
        String out = null;
        long after = 0;
        if (Tags.VIDEO.equals(kind)) {
            if (src.getParentFile() == null || src.getParentFile().getUsableSpace() < 2 * it.size + (200L << 20)) {
                m.skipped = "not enough free space to make the copy"; return;
            }
            File o = new File(base + ".mp4");
            VideoCompressor.Outcome r = VideoCompressor.compress(src, VideoLevel.HIGH, o, new File(work, "video"));
            if (!r.ok) { m.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; m.lasting = r.lasting; return; }
            out = r.output; after = r.after;
        } else if (Tags.IMAGE.equals(kind)) {
            ImageCompressor.Kind k = kind(it, f.type);
            if (!ImageCompressor.available(k)) { m.skipped = ImageCompressor.unavailableReason(k); return; }
            ImageCompressor.Outcome r = ImageCompressor.compress(src, k, base, hints, new File(work, "image"));
            if (!r.ok) { m.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; m.lasting = r.lasting; return; }
            out = r.output; after = r.after;
        } else if (Tags.DOCUMENT.equals(kind) && "pdf".equals(f.type)) {
            if (src.getParentFile() == null || src.getParentFile().getUsableSpace() < it.size + (100L << 20)) {
                m.skipped = "not enough free space to make the copy"; return;
            }
            com.storageplanner.tools.PdfShrinker.Outcome r = com.storageplanner.tools.PdfShrinker.shrink(src, new File(base + ".pdf"));
            for (String line : r.trace) LabLog.line(c, "Clean up: " + it.name() + ": " + line);
            if (!r.ok) { m.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; m.lasting = r.lasting; return; }
            out = r.output; after = r.after;
        } else {
            m.skipped = "making music smaller is not available yet"; m.lasting = Lasting.MUSIC; return;
        }
        File copy = out == null ? null : new File(out);
        if (copy == null || !copy.isFile() || copy.length() <= 0) { m.skipped = "the copy is missing"; return; }
        m.copy = out;
        m.size = after > 0 ? after : copy.length();
    }

    /** From the service, when its worker is done: the question comes next, or "Carry on" when it was cut off. */
    static void copiesFinished(Context c) {
        CleanupRun r = plan;
        if (r == null || !r.making) return;
        r.making = false;
        for (Cleanup.Item it : r.d.items) if (it.state == Cleanup.State.MAKING) it.again();       // the worker stopped with an error
        if (r.d.stopped || r.d.left() == 0) r.afterCopies(c); else r.store.save(c, r.d);
        MainActivity.planChanged();
    }

    private void afterCopies(Context c) {
        d.step = Cleanup.Step.ASK;
        store.save(c, d);
        if (d.toMove() == 0 && d.left() == 0) end(c);                       // no copy came of it: nothing to ask
    }

    /** A reason that may be different next time, in plain words (its details are in the log). */
    static String plain(String why) {
        if (why == null) return null;
        String w = why.toLowerCase(java.util.Locale.ROOT);
        if (w.contains("already exists")) return "a file with the smaller copy's name is already there";
        if (w.contains("space")) return "not enough free space for the copy";
        if (w.contains("memory")) return "not enough free memory";
        if (w.contains("changed")) return "it changed since the analysis";
        if (w.contains("no longer")) return "no longer on the phone";
        return "the smaller copy could not be made this time";
    }

    // ------------------------------------------------------------------ 2. the Recycle bin
    /** The one question before anything moves: which files would go now, and which stay and why. Only these files go on a yes. */
    static final class Ask {
        int remove, originals;                          // files to remove; originals whose smaller copy is made
        long bytes;
        final Set<String> go = new HashSet<String>();                                // full paths
        final Map<String, String> held = new LinkedHashMap<String, String>();        // full path -> why it stays
    }
    private Ask ask;                                    // null while the files are checked for it
    private Object askedFor;                            // the results it was made from
    private int askedAt;                                // PlanStore.changes then
    private boolean asking;

    /** What would go now, as the plan and your marks are; what must stay is put in held. */
    private List<BinCheck.Item> collect(Context c, List<FileItem> files, Map<String, String> held) {
        List<BinCheck.Item> check = new ArrayList<BinCheck.Item>();
        BinCheck.Copies copies = Session.ub == null ? null : new BinCheck.Copies(Session.ub.det, Session.fileByRel);
        for (Cleanup.Item it : d.items) {
            if (!it.open() || it.keep() || it.smaller() && !it.hasCopy()) continue;
            if (copies == null) { held.put(it.abs, Cleanup.NO_PLAN); continue; }
            // a rule, your choice or the analysis may be another one meanwhile: only what you reviewed goes, for the reason you saw
            String why = other(c, it);
            if (why != null) { held.put(it.abs, why); continue; }
            FinalPlan.Entry e = entry(c, it);
            files.add(it.file());
            check.add(it.smaller() ? new BinCheck.Item(it.file(), it.copy, it.copySize) : BinCheck.Item.of(e, copies));
        }
        return check;
    }

    private boolean fresh() { return ask != null && askedFor == Session.ub && askedAt == PlanStore.changes; }

    /** Checks the files and makes the question ready; the clean-up screen calls it while it waits, also after the plan changed. */
    void prepareAsk(final Context c) {
        if (!waiting() || asking || d.owed || AnalysisState.running || ResultFiles.loading || Session.rebuilding() || fresh()) return;     // a plan being made again calls this once more when it is done
        asking = true; ask = null;
        final Object made = Session.ub;
        final Ask q = new Ask();
        final List<FileItem> files = new ArrayList<FileItem>();
        final List<BinCheck.Item> check = collect(c, files, q.held);
        final int at = PlanStore.changes;
        final Set<String> small = new HashSet<String>();
        final List<Cleanup.Item> before = new ArrayList<Cleanup.Item>();           // given to Android before the app was closed
        for (Cleanup.Item it : d.items) { if (it.smaller()) small.add(it.abs); if (it.handed && it.open()) before.add(it); }
        new Thread(new Runnable() {
            public void run() {
                BinCheck b = new BinCheck(check, TrashAction.phone(c));
                for (FileItem f : files) {
                    String why = b.refuse(f.abs);
                    if (why != null) { q.held.put(f.abs, why); continue; }
                    q.go.add(f.abs); q.bytes += f.size;
                    if (small.contains(f.abs)) q.originals++; else q.remove++;
                }
                final Map<Cleanup.Item, String> gone = new HashMap<Cleanup.Item, String>();
                Cleanup.Phone phone = phone();
                Cleanup.Bin bin = new Cleanup.Bin(phone);
                for (Cleanup.Item it : before) if (phone.stat(it.abs) == null) { String p = bin.find(it.abs, it.size, it.mtime); gone.put(it, p == null ? "" : p); }
                AnalysisState.UI.post(new Runnable() { public void run() {
                    asking = false; ask = q; askedFor = made; askedAt = at;
                    if (!gone.isEmpty() && waiting()) {                          // Android moved them after all
                        ask = null;
                        for (Map.Entry<Cleanup.Item, String> g : gone.entrySet()) if (g.getValue().isEmpty()) g.getKey().state = Cleanup.State.GONE; else g.getKey().inBin(g.getValue());
                        d.owed = true;
                        history(c);
                        store.save(c, d);
                        goOn(c);
                    }
                    MainActivity.planChanged();
                } });
            }
        }, "clean-up-check").start();
    }

    /** Its files to list: those the question would remove, the originals it would, or (go false) those that stay out of it. */
    List<Cleanup.Item> asked(boolean go, boolean originals) {
        List<Cleanup.Item> l = new ArrayList<Cleanup.Item>();
        Ask q = question();
        if (q != null) for (Cleanup.Item it : d.items) if (go ? q.go.contains(it.abs) && it.smaller() == originals : q.held.containsKey(it.abs)) l.add(it);
        return l;
    }

    /** Why a file stays out of the question. */
    String heldBack(Cleanup.Item it) { Ask q = question(); return q == null ? null : q.held.get(it.abs); }

    /** The question to show; null while it is being made, or the plan under it is another one now. */
    Ask question() { return waiting() && (settling || Session.rebuilding() || !fresh()) ? null : ask; }

    /** Your yes: the files in the question move, each checked again right before; one that stayed out of the question stays. */
    void yes(final MainActivity a) {
        if (!waiting() || question() == null || running() || AnalysisState.running) return;
        final Context c = a.getApplicationContext();
        final List<FileItem> files = new ArrayList<FileItem>();
        Map<String, String> held = new HashMap<String, String>(ask.held);
        final List<BinCheck.Item> check = collect(a, files, held);
        for (java.util.Iterator<FileItem> i = files.iterator(); i.hasNext(); ) if (!ask.go.contains(i.next().abs)) i.remove();
        for (java.util.Iterator<BinCheck.Item> i = check.iterator(); i.hasNext(); ) if (!ask.go.contains(i.next().path())) i.remove();
        Set<String> go = new HashSet<String>();
        for (FileItem f : files) go.add(f.abs);
        for (Cleanup.Item it : d.items) {
            if (!it.open() || it.keep() || it.toMake()) continue;
            if (go.contains(it.abs)) { it.state = Cleanup.State.HANDED; it.handed = true; }
            else it.stay(held.containsKey(it.abs) ? held.get(it.abs) : Cleanup.OTHER_PLAN);
        }
        if (files.isEmpty()) { end(c); return; }
        d.step = Cleanup.Step.MOVING;
        d.owed = true;
        d.error = "";
        store.save(c, d);
        MainActivity.planChanged();
        new Thread(new Runnable() { public void run() {
            // on the phone before the first file moves, so none can be in the bin without the app knowing why
            if (!Saver.drain(30000)) LabLog.line(c, "Clean up: saving its progress takes long; the files move all the same");
            AnalysisState.UI.post(new Runnable() { public void run() {
                TrashAction.start(a, files, check, new TrashAction.Done() {
                    public void batch(Collection<String> moved) { CleanupRun.this.batch(c, moved); }
                    public void finished(TrashAction.Result r) { CleanupRun.this.moved(c, r); }
                });
            } });
        } }, "clean-up-saved").start();
    }

    /** Some files are in the bin; more may come. */
    private void batch(Context c, Collection<String> moved) {
        Set<String> s = new HashSet<String>(moved);
        List<Cleanup.Item> l = new ArrayList<Cleanup.Item>();
        for (Cleanup.Item it : d.items) if (it.state == Cleanup.State.HANDED && s.contains(it.abs)) { it.inBin(""); l.add(it); }
        store.lines(c, d, l);
        MainActivity.cleanupProgress();
    }

    /** Everything had its turn: what became of each file, where it lies in the bin, then the end. */
    private void moved(final Context c, final TrashAction.Result r) {
        final List<Cleanup.Item> in = new ArrayList<Cleanup.Item>(), rest = new ArrayList<Cleanup.Item>();
        for (Cleanup.Item it : d.items) if (it.state == Cleanup.State.BIN && it.note.isEmpty() || it.state == Cleanup.State.HANDED && r.moved.contains(it.abs)) in.add(it);
            else if (it.state == Cleanup.State.HANDED) rest.add(it);
        new Thread(new Runnable() { public void run() {
            Cleanup.Bin bin = new Cleanup.Bin(phone());
            final Map<Cleanup.Item, String> where = new HashMap<Cleanup.Item, String>();
            for (Cleanup.Item it : in) { String p = bin.find(it.abs, it.size, it.mtime); where.put(it, p == null ? "" : p); }
            AnalysisState.UI.post(new Runnable() { public void run() {
                for (Map.Entry<Cleanup.Item, String> w : where.entrySet()) w.getKey().inBin(w.getValue());
                for (Cleanup.Item it : rest)
                    it.stay(r.refused.containsKey(it.abs) ? r.refused.get(it.abs) : r.notListed.contains(it.abs) ? Cleanup.NOT_LISTED : r.no.contains(it.abs) ? Cleanup.ANDROID_NO : Cleanup.REFUSED);
                d.declined = !r.no.isEmpty();
                if (r.error != null) d.error = r.error;
                end(c);
            } });
        } }, "clean-up-moved").start();
    }

    /** The third answer to a notification's question: these files stay and are never suggested again. */
    void keepInstead(Context c) {
        if (!waiting() || notice == null) return;
        Set<String> asked = new HashSet<String>();
        for (Cleanup.Item it : d.items) { asked.add(it.rel); it.state = Cleanup.State.KEPT; }
        List<Notices.Item> l = new ArrayList<Notices.Item>();
        for (Notices.Item i : notice.items) if (asked.contains(i.rel)) l.add(i);           // not one the question left out
        NoticeStore.keep(c, l);
        NoticeStore.drop(c, d.kind);
        d.step = Cleanup.Step.DONE;
        MainActivity.planChanged();
    }

    static void keepNote(Context c) { if (note != null) note.keepInstead(c); }

    /** Your no: every file stays where it is and in the plan; smaller copies already made are used the next time. */
    void no(Context c) {
        if (!waiting() || running()) return;
        d.declined = true;
        d.close(Cleanup.NO, Cleanup.STOPPED);
        end(c);
    }

    /** Something else ends the plan's clean-up that waits (Start over): as with a no. */
    static void endOpen(Context c) {
        if (!open() || running()) return;
        plan.d.declined = true;
        plan.d.close(Cleanup.ENDED, Cleanup.ENDED);
        plan.end(c);
    }

    // ------------------------------------------------------------------ 3. what follows from it
    private void end(Context c) {
        d.close(Cleanup.REFUSED, Cleanup.STOPPED);                       // what is still open by now: only copies you stopped
        boolean carried = !d.declined || d.moved() > 0;                  // a no leaves the whole plan as it was
        for (Cleanup.Item it : d.items) if (it.keep() && it.state == Cleanup.State.WAITING)
            if (carried && other(c, it) == null) it.state = Cleanup.State.KEPT; else it.stay(carried ? Cleanup.OTHER_PLAN : Cleanup.NO);
        d.owed = true;
        history(c);
        store.save(c, d);
        settleUp(c, true);
    }

    /**
     * The history as the files are: a line for each file that is done, once. It can run again without harm, so after the app
     * was closed in the middle of a move the same code puts it right.
     */
    private void history(Context c) {
        Map<String, HistoryStore.Record> copies = new HashMap<String, HistoryStore.Record>(), mine = new HashMap<String, HistoryStore.Record>();
        for (HistoryStore.Record r : HistoryStore.all(c)) {
            if (r.hasCopy() && !copies.containsKey(r.path + "\n" + r.copy)) copies.put(r.path + "\n" + r.copy, r);
            if (d.id.equals(r.run) && !mine.containsKey(r.path + "\n" + r.status)) mine.put(r.path + "\n" + r.status, r);
        }
        List<HistoryStore.Record> lines = new ArrayList<HistoryStore.Record>();
        boolean changed = false;
        for (Cleanup.Item it : d.items) {
            HistoryStore.Record r;
            switch (it.state) {
                case READY:
                    if (!copies.containsKey(it.abs + "\n" + it.copy)) lines.add(0, record(it, HistoryStore.COPY));      // the app was closed before its line was written
                    break;
                case NOT_SMALLER:
                    if (d.step == Cleanup.Step.DONE && it.lastingReason() != null && !mine.containsKey(it.abs + "\n" + HistoryStore.KEPT)) lines.add(0, kept(it, "Not made smaller: " + it.lastingReason().words + "."));
                    break;
                case KEPT:
                    if (!mine.containsKey(it.abs + "\n" + HistoryStore.KEPT)) lines.add(kept(it, it.why));
                    break;
                case BIN:
                    if (!it.smaller()) {
                        if (mine.containsKey(it.abs + "\n" + HistoryStore.REMOVED) || mine.containsKey(it.abs + "\n" + HistoryStore.BACK)) break;
                        lines.add(0, r = record(it, HistoryStore.REMOVED));
                        r.binPath = it.note;
                        break;
                    }
                    r = copies.get(it.abs + "\n" + it.copy);                 // made in this clean-up or an earlier one
                    if (r == null) { lines.add(0, r = record(it, HistoryStore.SMALLER)); r.binPath = it.note; }
                    else if (HistoryStore.COPY.equals(r.status)) { r.status = HistoryStore.SMALLER; r.run = d.id; r.time = System.currentTimeMillis(); r.binPath = it.note; changed = true; }
                    break;
                default:
            }
        }
        if (lines.isEmpty() && !changed) return;
        HistoryStore.all(c).addAll(0, lines);
        HistoryStore.save(c);
    }

    /**
     * Everything that follows from what is done, in one go: the choices to learn from are collected, the files leave the plan
     * and the results. Only two things wait until those choices are rows in the dataset, for a moment: the note "learned" and
     * the results' file, which still has the moved files with their tags until then.
     *
     * now: the clean-up ended just now. Else it is caught up on after the app was closed (goOn): with one that was cut off in
     * the move and waits for its question again, or one closed in that moment. What it kept has left the plan then, or you
     * said something else since (undone, Start over), so only what is in the bin leaves it; and what each choice was stands in
     * the clean-up itself. Pictures you only looked at give no row then, unless their mark is still there: they come with the
     * next one. One you kept yourself though nothing was planned has its row either way (PlanStore.learnFrom). A file has one row, however often this runs.
     */
    private void settleUp(final Context c, boolean now) {
        final boolean over = d.step == Cleanup.Step.DONE;
        boolean carried = !d.declined || d.moved() > 0;                       // after a no nothing was decided, whatever leaves the plan
        List<FinalPlan.Entry> learn = new ArrayList<FinalPlan.Entry>();
        final List<Cleanup.Item> learned = new ArrayList<Cleanup.Item>();
        List<FileItem> done = new ArrayList<FileItem>();
        Set<String> gone = new HashSet<String>();
        for (Cleanup.Item it : d.items) {
            boolean bin = it.state == Cleanup.State.BIN;
            boolean asIs = over && it.state == Cleanup.State.NOT_SMALLER && it.lastingReason() != null;     // no smaller copy to be had: "make smaller" was your decision all the same
            if (!bin && it.state != Cleanup.State.KEPT && !asIs) continue;
            if (now || bin) done.add(it.file());
            if (bin) { gone.add(it.abs); if (it.smaller()) done.add(copyItem(it)); }
            if (it.learned) continue;
            learned.add(it);
            FinalPlan.Entry e = asIs && !carried || !Session.hasResults() ? null : entry(c, it);     // null: an analysis since then does not have it any more
            if (e == null || !it.same(e.file)) continue;
            if (it.action.equals(e.action) && !e.settled) learn.add(e);
            else if (!now) {                                                  // the plan has moved on
                e = FinalPlan.as(e, it.action);
                e.chosen = !it.action.equals(e.suggestedAction);              // where it agrees nobody can tell any more whether it was on purpose
                learn.add(e);
            }
        }
        settling = true;
        final int[] open = {2};                                              // the rows, and the plan without the moved files
        final List<String> rels = new ArrayList<String>();
        final Runnable part = new Runnable() { public void run() {
            if (--open[0] > 0) return;
            if (!rels.isEmpty()) ResultFiles.saveSessionAsync(c);            // behind the rows and the note, on the same thread
            settling = false;
            d.owed = false;
            if (CleanupRun.this == plan || CleanupRun.this == note) store.save(c, d);
            goOn(c);                                                         // the other clean-up may have waited for this one
        } };
        Runnable rows = new Runnable() { public void run() {
            for (Cleanup.Item it : learned) it.learned = true;
            store.save(c, d);
            part.run();
        } };
        if (!learn.isEmpty() || now && over && !d.declined && Session.hasResults()) PlanStore.learnFrom(c, learn, fromNotice(), fromNotice() || !now, rows);
        else rows.run();
        PlanStore.settle(c, done);
        if (fromNotice() && over) {
            if (d.declined && notice != null) { NoticeStore.get(c).sayNo(notice.items, DailyCheck.today()); NoticeStore.save(c); }      // not again for a week
            if (notice != null || d.moved() == d.items.size()) NoticeStore.drop(c, d.kind);          // after a cut: only if nothing of it is left
            takeFromPlan(c);
        }
        if (Session.result != null && !gone.isEmpty()) for (java.util.Iterator<FileItem> i = Session.result.files.iterator(); i.hasNext(); ) {
            FileItem f = i.next();
            if (gone.contains(f.abs)) { rels.add(f.rel); i.remove(); }
        }
        if (rels.isEmpty()) part.run();
        else {
            PlanStore.forget(c, rels);
            Session.rebuild(c, new Runnable() { public void run() { part.run(); MainActivity.planChanged(); } });
        }
        MainActivity.planChanged();
    }

    /** A file this notification's clean-up moved is no longer up to the plan's one that waits. */
    private void takeFromPlan(Context c) {
        if (plan == null || !plan.d.open()) return;
        Set<String> moved = new HashSet<String>();
        for (Cleanup.Item it : d.items) if (it.state == Cleanup.State.BIN) moved.add(it.abs);
        boolean any = false;
        for (Cleanup.Item it : plan.d.items) if (it.open() && moved.contains(it.abs)) { it.state = Cleanup.State.OTHER; it.may.clear(); any = true; }
        if (any) plan.store.save(c, plan.d);
    }

    /** From History: this file is back from the bin. */
    static void putBack(Context c, String path) {
        if (plan == null) return;
        for (Cleanup.Item it : plan.d.items) if (it.state == Cleanup.State.BIN && it.abs.equals(path)) { it.stay(Cleanup.BACK); plan.store.save(c, plan.d); return; }
    }

    /** x on Home: the last clean-up is read. */
    void close(Context c) { d.closed = true; store.save(c, d); }

    private HistoryStore.Record record(Cleanup.Item it, String status) {
        HistoryStore.Record r = new HistoryStore.Record();
        r.time = System.currentTimeMillis(); r.run = d.id; r.status = status; r.name = it.name(); r.path = it.abs; r.size = it.size;
        r.copy = it.copy; r.copySize = it.copySize; r.why = it.why; r.pile = it.pile;
        return r;
    }

    private HistoryStore.Record kept(Cleanup.Item it, String why) {
        HistoryStore.Record r = record(it, HistoryStore.KEPT);
        r.copy = null; r.copySize = 0; r.why = why;
        return r;
    }

    /** The smaller copy as the next analysis will find it: next to the original. */
    private static FileItem copyItem(Cleanup.Item it) {
        File f = new File(it.copy);
        int s = it.rel.lastIndexOf('/');
        return new FileItem((s < 0 ? "" : it.rel.substring(0, s + 1)) + f.getName(), it.copy, f.length(), f.lastModified());
    }

    /** Where Android put a file in the bin: ".trashed-<time>-NAME" in the same folder (the newest such), or null. For History, which has no more than the name. */
    static String binPath(String abs) {
        try {
            File f = new File(abs), dir = f.getParentFile();
            if (dir == null) return null;
            final String end = "-" + f.getName();
            File best = null;
            File[] l = dir.listFiles();
            if (l != null) for (File k : l)
                if (k.getName().startsWith(".trashed-") && k.getName().endsWith(end) && (best == null || k.lastModified() > best.lastModified())) best = k;
            return best == null ? null : best.getAbsolutePath();
        } catch (Throwable t) { return null; }
    }
}
