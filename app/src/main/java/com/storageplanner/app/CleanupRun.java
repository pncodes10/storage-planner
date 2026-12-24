package com.storageplanner.app;

import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;

import com.storageplanner.core.BinCheck;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Lasting;
import com.storageplanner.core.Notices;
import com.storageplanner.core.Piles;
import com.storageplanner.core.ReviewMarks;
import com.storageplanner.core.ReviewPlan;
import com.storageplanner.core.Tags;
import com.storageplanner.core.Techniques;
import com.storageplanner.tools.CopyPaths;
import com.storageplanner.tools.ImageCompressor;
import com.storageplanner.tools.VideoCompressor;
import com.storageplanner.tools.VideoLevel;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
 * A notification's Delete starts a clean-up of its files alone ({@link #startNotice}), at the same question. What it showed
 * counts as the review of those files, but only in this run: no mark, no choice and no day is touched before a file is in the
 * bin, so one that stays (a no, also to Android's own question, or a check that fails) is in the plan exactly as before.
 */
final class CleanupRun {
    private CleanupRun() {}

    /** The suffix of a smaller copy's name: IMG_1.jpg -> IMG_1_sp.heic. */
    static final String SUFFIX = "_sp";

    static final class Item {
        final FileItem f;
        final boolean smaller;         // make smaller (else remove)
        final String action;           // as you finalized it
        final String technique, why, pile;
        String copy;                   // the smaller copy, once made
        long copySize;
        String skipped;                // why it was not made smaller
        Lasting lasting;               // set when it never will be
        HistoryStore.Record record;    // the copy's history line (status COPY until the original is in the bin)
        Item(FinalPlan.Entry e) {
            f = e.file;
            action = e.action;
            smaller = FinalPlan.COMPRESS.equals(e.action);
            technique = e.option != null ? e.option.technique : e.reason();
            why = Piles.why(e);
            String p = Piles.of(e);
            pile = p == null ? "" : Piles.title(p);
        }
    }

    /** idle, copies (making smaller copies), bin (waiting for the Recycle bin step), done. */
    static final String IDLE = "idle", COPIES = "copies", BIN = "bin", DONE = "done";

    static volatile String phase = IDLE;
    static volatile boolean stop;
    static volatile int copiesDone, copiesTotal;
    static volatile long copySaved;
    static volatile String current;
    static String run;                                       // this clean-up's id (its start time)
    static final List<Item> items = new ArrayList<Item>();
    private static final List<Item> keeps = new ArrayList<Item>();   // planned files you keep: they leave the plan too
    /** The summary, once done. */
    static int removed, madeSmaller, copiesKept, notSmaller, notListed, kept;
    /** Files the last check held back: reason -> how many. */
    static final Map<String, Integer> left = new java.util.TreeMap<String, Integer>();
    static String binError;                                          // what Android said when it refused, if it did
    static long freed;
    static boolean declined;
    static final List<String> reasons = new ArrayList<String>();     // why files were not made smaller (a few)

    private static boolean binAsked;                                 // the bin step runs once per clean-up

    /** The notification this clean-up came from; null for the plan's own. */
    static Notices.Notice notice;
    /** What the notification showed: these files with the action and reason they had there. */
    private static ReviewMarks shown;
    /** Files to delete later that the plan itself keeps (paths): this clean-up carries them out as if "delete" were your choice. */
    private static final Set<String> wish = new java.util.HashSet<String>();

    /** The plan's entry of a file, as this clean-up would carry it out; null when the plan has none. */
    private static FinalPlan.Entry entry(Context c, Item it) {
        FinalPlan.Entry e = PlanStore.entry(c, it.f.rel);
        return e != null && wish.contains(it.f.rel) && !FinalPlan.DELETE.equals(e.action) ? FinalPlan.as(e, FinalPlan.DELETE) : e;
    }

    private static boolean reviewed(Context c, FinalPlan.Entry e) { return notice != null ? shown.counts(e) : Reviews.is(c, e); }

    /** Whether the open question is about this notification's files. */
    static boolean waitsFor(String kind, long at) { return waiting() && notice != null && notice.kind.equals(kind) && notice.at == at; }

    /** The copies are made (or none were needed) and the question before the Recycle bin is not answered yet. */
    static boolean waiting() { return BIN.equals(phase) && !binAsked; }

    /** The clean-up in one line, for Home, while there is one. */
    static String line() {
        return waiting() ? "Your clean-up waits for your answer" : COPIES.equals(phase) ? String.format(java.util.Locale.US, "Making smaller copies: %,d of %,d", copiesDone, copiesTotal)
                : "Moving files to the Recycle bin";
    }

    static boolean busy() { return COPIES.equals(phase) || BIN.equals(phase); }

    /** Starts the clean-up of the reviewed part of the plan and shows its screen; nothing else is touched. */
    static void start(MainActivity a, ReviewPlan.Finalization fz) {
        if (busy()) { a.push(new CleaningScreen(a)); return; }
        if (AnalysisState.running) { a.toast("Pause the analysis first."); return; }
        clear();
        int n = 0;
        if (TrashAction.supported()) for (FinalPlan.Entry e : fz.acting) {
            if (FinalPlan.KEEP.equals(e.action) || !Reviews.is(a, e)) continue;       // only what you reviewed, as it is now
            Item it = new Item(e);
            items.add(it);
            if (it.smaller) n++;
        }
        for (FinalPlan.Entry e : fz.kept) if (FinalPlan.KEEP.equals(e.action) && Reviews.is(a, e)) keeps.add(new Item(e));
        copiesTotal = n;
        reuseCopies(a);
        phase = n > 0 ? COPIES : BIN;
        if (n == 0 && items.isEmpty()) { binAsked = true; finished(a, new java.util.HashSet<String>(), 0, false); }     // only files you keep: nothing to ask
        a.push(new CleaningScreen(a));
        if (n > 0) a.startForegroundService(new Intent(a, AnalysisService.class).setAction(AnalysisService.ACTION_CLEANUP));
    }

    private static void clear() {
        items.clear(); keeps.clear(); reasons.clear(); left.clear(); wish.clear();
        notice = null; shown = null;
        removed = madeSmaller = copiesKept = notSmaller = notListed = kept = 0; freed = 0; declined = false; binError = null;
        copiesDone = copiesTotal = 0; copySaved = 0; current = null; stop = false; binAsked = false; ask = null;
        TrashAction.refused.clear(); TrashAction.lastError = null;
        run = String.valueOf(System.currentTimeMillis());
    }

    /**
     * Asks about the files of a notification, and only those, though more of the plan is reviewed. l: their entries, each to
     * be deleted; one the plan keeps comes as a copy with that action (FinalPlan.as). The plan itself is not changed.
     */
    static void startNotice(MainActivity a, Notices.Notice n, List<FinalPlan.Entry> l) {
        if (busy() || AnalysisState.running || l.isEmpty()) return;
        clear();
        notice = n;
        shown = new ReviewMarks();
        for (FinalPlan.Entry e : l) {
            items.add(new Item(e));
            shown.mark(e);
            FinalPlan.Entry p = PlanStore.entry(a, e.file.rel);
            if (p != null && !FinalPlan.DELETE.equals(p.action)) wish.add(e.file.rel);
        }
        phase = BIN;
        a.push(new CleaningScreen(a));
    }

    /**
     * A smaller copy made earlier whose original never went to the bin (you said no, or the app was closed): it is still
     * there, so it is used instead of making it again.
     */
    private static void reuseCopies(Context c) {
        Map<String, HistoryStore.Record> made = new HashMap<String, HistoryStore.Record>();
        for (HistoryStore.Record r : HistoryStore.all(c))
            if (HistoryStore.COPY.equals(r.status) && r.hasCopy() && !made.containsKey(r.path)) made.put(r.path, r);
        for (Item it : items) {
            HistoryStore.Record r = it.smaller ? made.get(it.f.abs) : null;
            if (r == null || r.size != it.f.size || r.time < it.f.mtime || !TestMode.allows(r.copy)) continue;
            File f = new File(r.copy);
            if (r.copySize > 0 && f.isFile() && f.length() == r.copySize) { it.copy = r.copy; it.copySize = r.copySize; it.record = r; }
        }
    }

    // ------------------------------------------------------------------ 1. smaller copies (service worker thread)
    interface Progress { void update(); }

    static void copies(Context c, Progress p) {
        Map<String, Integer> hints = new HashMap<String, Integer>();
        File work = new File(c.getNoBackupFilesDir(), "cleanup-work");
        work.mkdirs();
        List<Item> l = new ArrayList<Item>(items);
        for (Item it : l) {
            if (!it.smaller) continue;
            if (it.copy != null) { copiesDone++; copySaved += Math.max(0, it.f.size - it.copySize); p.update(); continue; }   // made earlier
            if (stop) { it.skipped = "stopped before it was its turn"; continue; }
            current = it.f.name();
            p.update();
            try { copy(c, it, hints, work); }
            catch (Throwable t) { it.lasting = null; it.skipped = "could not be made smaller (" + t.getClass().getSimpleName() + ")"; }
            if (it.skipped != null) LabLog.line(c, "Clean up: " + it.f.name() + " not made smaller: " + it.skipped);
            copiesDone++;
            if (it.copy != null) copySaved += Math.max(0, it.f.size - it.copySize);
            p.update();
        }
        current = null;
    }

    private static void copy(Context c, Item it, Map<String, Integer> hints, File work) {
        File src = new File(it.f.abs);
        if (!TestMode.allows(it.f.abs)) { it.skipped = "it is outside the test folder (test mode)"; return; }
        if (!src.isFile()) { it.skipped = "no longer on the phone"; return; }
        if (src.length() != it.f.size || Math.abs(src.lastModified() - it.f.mtime) > 2000) { it.skipped = "it changed since the analysis"; return; }
        String base = CopyPaths.base(src.getPath()) + SUFFIX;
        String kind = Tags.kind(it.f);
        String out = null;
        long after = 0;
        if (Tags.VIDEO.equals(kind)) {
            if (src.getParentFile() == null || src.getParentFile().getUsableSpace() < 2 * it.f.size + (200L << 20)) {
                it.skipped = "not enough free space to make the copy"; return;
            }
            File o = new File(base + ".mp4");
            VideoCompressor.Outcome r = VideoCompressor.compress(src, VideoLevel.HIGH, o, new File(work, "video"));
            if (!r.ok) { it.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; it.lasting = r.lasting; return; }
            out = r.output; after = r.after;
        } else if (Tags.IMAGE.equals(kind)) {
            ImageCompressor.Kind k = Techniques.SCREENSHOTS.equals(it.technique) || "png".equals(it.f.type) ? ImageCompressor.Kind.LOSSLESS : ImageCompressor.Kind.PHOTO;
            if (!ImageCompressor.available(k)) { it.skipped = ImageCompressor.unavailableReason(k); return; }
            ImageCompressor.Outcome r = ImageCompressor.compress(src, k, base, hints, new File(work, "image"));
            if (!r.ok) { it.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; it.lasting = r.lasting; return; }
            out = r.output; after = r.after;
        } else if (Tags.DOCUMENT.equals(kind) && "pdf".equals(it.f.type)) {
            if (src.getParentFile() == null || src.getParentFile().getUsableSpace() < it.f.size + (100L << 20)) {
                it.skipped = "not enough free space to make the copy"; return;
            }
            com.storageplanner.tools.PdfShrinker.Outcome r = com.storageplanner.tools.PdfShrinker.shrink(src, new File(base + ".pdf"));
            for (String line : r.trace) LabLog.line(c, "Clean up: " + it.f.name() + ": " + line);
            if (!r.ok) { it.skipped = r.skipped != null ? r.skipped : "the copy did not pass its checks"; it.lasting = r.lasting; return; }
            out = r.output; after = r.after;
        } else {
            it.skipped = "making music smaller is not available yet"; it.lasting = Lasting.MUSIC; return;
        }
        File copy = out == null ? null : new File(out);
        if (copy == null || !copy.isFile() || copy.length() <= 0) { it.skipped = "the copy is missing"; return; }
        it.copy = out;
        it.copySize = after > 0 ? after : copy.length();
        MediaScannerConnection.scanFile(c.getApplicationContext(), new String[]{out}, null, null);
        // in the history at once: if the app is closed before the bin step, the copy is still found
        HistoryStore.Record r = record(it, HistoryStore.COPY);
        it.record = r;
        final Context app = c.getApplicationContext();
        final HistoryStore.Record fr = r;
        AnalysisState.UI.post(new Runnable() { public void run() { HistoryStore.add(app, fr); } });
    }

    private static HistoryStore.Record record(Item it, String status) {
        HistoryStore.Record r = new HistoryStore.Record();
        r.time = System.currentTimeMillis(); r.run = run; r.status = status; r.name = it.f.name(); r.path = it.f.abs; r.size = it.f.size;
        r.copy = it.copy; r.copySize = it.copySize; r.why = it.why; r.pile = it.pile;
        return r;
    }

    /** Main thread, from the service: the copies are made; on to the bin step when the clean-up screen is open. */
    static void copiesFinished(Context c) {
        phase = BIN;
        for (Item it : items) if (it.smaller && it.copy == null) {
            notSmaller++;
            String why = it.lasting != null ? it.lasting.words : plain(it.skipped);
            if (why != null && reasons.size() < 6 && !reasons.contains(why)) reasons.add(why);
        }
        boolean any = false;
        for (Item it : items) any |= !it.smaller || it.copy != null;
        if (!any) { binAsked = true; finished(c, new java.util.HashSet<String>(), 0, false); return; }     // no copy came of it: nothing to ask
        MainActivity.planChanged();          // the clean-up screen, if open, asks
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
        if (w.contains("stopped")) return "you stopped before its turn";
        return "the smaller copy could not be made this time";
    }

    // ------------------------------------------------------------------ 2. the Recycle bin (main thread)
    /** The one question before anything moves: which files would go now, and which stay and why. Only these files go on a yes. */
    static final class Ask {
        int remove, originals;                          // files to remove; originals whose smaller copy is made
        long bytes;
        final Set<String> go = new java.util.HashSet<String>();                                // full paths
        final Map<String, String> held = new java.util.LinkedHashMap<String, String>();        // full path -> why it stays
    }
    static Ask ask;                                     // null while the files are checked for it
    private static Object askedFor;                     // the results it was made from
    private static boolean asking;

    /** What would go now, as the plan and your marks are; what must stay is put in held. */
    private static List<BinCheck.Item> collect(Context c, List<FileItem> files, Map<String, String> held) {
        List<BinCheck.Item> check = new ArrayList<BinCheck.Item>();
        BinCheck.Copies copies = Session.ub == null ? null : new BinCheck.Copies(Session.ub.det, Session.fileByRel);
        for (Item it : items) {
            if (it.smaller && it.copy == null) continue;
            FinalPlan.Entry e = entry(c, it);
            // a rule may have been edited meanwhile: only what you reviewed goes, for the reason you saw
            if (e == null || copies == null || !it.action.equals(e.action) || !reviewed(c, e)) { held.put(it.f.abs, "the plan has another action or reason for them now: review them again"); continue; }
            files.add(it.f);
            check.add(it.smaller ? new BinCheck.Item(it.f, it.copy, it.copySize) : BinCheck.Item.of(e, copies));
        }
        return check;
    }

    /** Checks the files and makes the question ready; the clean-up screen calls it while it waits, also after the plan was made again. */
    static void prepareAsk(final Context c) {
        if (!waiting() || asking || Session.rebuilding() || ask != null && askedFor == Session.ub) return;     // a plan being made again calls this once more when it is done
        asking = true; ask = null;
        final Object made = Session.ub;
        final Ask q = new Ask();
        final List<FileItem> files = new ArrayList<FileItem>();
        final List<BinCheck.Item> check = collect(c, files, q.held);
        final java.util.Set<String> small = new java.util.HashSet<String>();
        for (Item it : items) if (it.smaller) small.add(it.f.abs);
        new Thread(new Runnable() {
            public void run() {
                BinCheck b = new BinCheck(check, TrashAction.phone(c));
                for (FileItem f : files) {
                    String why = b.refuse(f.abs);
                    if (why != null) { q.held.put(f.abs, why); continue; }
                    q.go.add(f.abs); q.bytes += f.size;
                    if (small.contains(f.abs)) q.originals++; else q.remove++;
                }
                AnalysisState.UI.post(new Runnable() { public void run() {
                    asking = false; ask = q; askedFor = made;
                    MainActivity.planChanged();
                } });
            }
        }, "clean-up-check").start();
    }

    /** The question to show; null while it is being made, or the plan under it is being made again (a rule was edited). */
    static Ask question() {
        return waiting() && (Session.rebuilding() || askedFor != Session.ub) ? null : ask;
    }

    /** Your yes: the files in the question move, each checked again right before; one that stayed out of the question stays. */
    static void yes(final MainActivity a) {
        if (!waiting() || question() == null) return;
        binAsked = true;
        List<FileItem> files = new ArrayList<FileItem>();
        Map<String, String> held = new HashMap<String, String>(ask.held);
        List<BinCheck.Item> check = collect(a, files, held);
        for (java.util.Iterator<FileItem> i = files.iterator(); i.hasNext(); ) if (!ask.go.contains(i.next().abs)) i.remove();
        for (java.util.Iterator<BinCheck.Item> i = check.iterator(); i.hasNext(); ) if (!ask.go.contains(i.next().path())) i.remove();
        for (String why : held.values()) left(why);
        if (files.isEmpty()) finished(a, new java.util.HashSet<String>(), 0, false);
        else TrashAction.start(a, files, check, new TrashAction.Done() {
            public void finished(Set<String> moved, int notIndexed, boolean no) { CleanupRun.finished(a, moved, notIndexed, no); }
        });
        MainActivity.planChanged();
    }

    /** The third answer to a notification's question: these files stay and are never suggested again. */
    static void keepInstead(Context c) {
        if (!waiting() || notice == null) return;
        binAsked = true;
        kept = items.size();
        Set<String> asked = new java.util.HashSet<String>();
        for (Item it : items) asked.add(it.f.rel);
        List<Notices.Item> l = new ArrayList<Notices.Item>();
        for (Notices.Item i : notice.items) if (asked.contains(i.rel)) l.add(i);           // not one the question left out
        NoticeStore.keep(c, l);
        NoticeStore.drop(c, notice.kind);
        phase = DONE;
        MainActivity.planChanged();
    }

    /** Your no: every file stays where it is and in the plan; smaller copies already made are used the next time. */
    static void no(Context a) {
        if (!waiting()) return;
        binAsked = true;
        finished(a, new java.util.HashSet<String>(), 0, true);
    }

    private static void left(String why) { Integer n = left.get(why); left.put(why, n == null ? 1 : n + 1); }

    private static void finished(Context a, Set<String> moved, int notIndexed, boolean no) {
        declined = no;
        notListed = notIndexed;
        binError = TrashAction.lastError;
        for (String why : TrashAction.refused.values()) left(why);
        List<HistoryStore.Record> lines = new ArrayList<HistoryStore.Record>();
        List<FinalPlan.Entry> carriedOut = new ArrayList<FinalPlan.Entry>();
        List<FileItem> done = new ArrayList<FileItem>();
        for (Item it : items) {
            boolean inBin = moved.contains(it.f.abs);
            if (it.smaller) {
                if (it.copy == null) {
                    if (it.lasting != null) { done.add(it.f); lines.add(0, kept(it, "Not made smaller: " + it.lasting.words + ".")); }
                    continue;
                }
                if (inBin) {
                    madeSmaller++; freed += Math.max(0, it.f.size - it.copySize);
                    if (it.record != null) { it.record.status = HistoryStore.SMALLER; it.record.run = run; it.record.time = System.currentTimeMillis(); it.record.binPath = binPath(it.f.abs); }
                    done.add(it.f); done.add(copyItem(it));
                    add(a, it, carriedOut);
                } else copiesKept++;
            } else if (inBin) {
                removed++; freed += it.f.size;
                HistoryStore.Record r = record(it, HistoryStore.REMOVED);
                r.binPath = binPath(it.f.abs);
                lines.add(0, r);
                done.add(it.f);
                add(a, it, carriedOut);
            }
        }
        if (!no || !moved.isEmpty()) for (Item it : keeps) {                   // a no leaves the whole plan as it was
            FinalPlan.Entry e = PlanStore.entry(a, it.f.rel);
            if (e == null || !it.action.equals(e.action) || !Reviews.is(a, e)) continue;       // changed while the copies were made
            kept++;
            lines.add(kept(it, it.why));
            done.add(it.f);
            carriedOut.add(e);
        }
        HistoryStore.all(a).addAll(0, lines);
        HistoryStore.save(a);
        if (!no || !moved.isEmpty()) PlanStore.learnFrom(a, carriedOut, notice != null);
        PlanStore.settle(a, done);
        if (notice != null) {
            if (no) { NoticeStore.get(a).sayNo(notice.items, DailyCheck.today()); NoticeStore.save(a); }      // not again for a week
            NoticeStore.drop(a, notice.kind);
        }
        phase = DONE;
        MainActivity.planChanged();
    }

    private static void add(Context c, Item it, List<FinalPlan.Entry> to) { FinalPlan.Entry e = entry(c, it); if (e != null) to.add(e); }

    private static HistoryStore.Record kept(Item it, String why) {
        HistoryStore.Record r = record(it, HistoryStore.KEPT);
        r.copy = null; r.copySize = 0; r.why = why;
        return r;
    }

    /** The smaller copy as the next analysis will find it: next to the original. */
    private static FileItem copyItem(Item it) {
        File f = new File(it.copy);
        int s = it.f.rel.lastIndexOf('/');
        return new FileItem((s < 0 ? "" : it.f.rel.substring(0, s + 1)) + f.getName(), it.copy, f.length(), f.lastModified());
    }

    /** Where Android put a file in the bin: ".trashed-<time>-NAME" in the same folder (the newest such), or null. */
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
