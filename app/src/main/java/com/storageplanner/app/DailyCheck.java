package com.storageplanner.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.BatteryManager;
import android.os.Looper;
import android.os.PowerManager;

import com.storageplanner.core.BinCheck;
import com.storageplanner.core.DailyTime;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Later;
import com.storageplanner.core.Notices;
import com.storageplanner.core.Scanner;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * What the daily job does (DailyJob; in test mode also a button): files whose day to be deleted has come, the biggest file
 * the plan deletes, and new blurry or blank photos, each as a notification of its own (NoticeStore). It only reads: from the
 * saved plan, and pictures taken since the last look. Each file passes three checks here, and again when you tap Delete:
 * nothing in it to protect and every check for that has run (Notices.refuse, favourites asked again now), it is on the phone
 * as it was analysed, and a copy leaves a copy (BinCheck).
 */
final class DailyCheck {
    interface Done { void done(boolean finished, String said); }

    private static final class Stopped extends Exception {}

    /** The check that runs, or null. */
    private static volatile DailyCheck running;

    private final Context c;
    private final long day;
    private final Set<String> kinds;
    private final StringBuilder said = new StringBuilder();
    private volatile boolean stop;
    private Set<String> favourites;

    private DailyCheck(Context c, long day, Set<String> kinds) { this.c = c; this.day = day; this.kinds = kinds; }

    static long today() { return DailyTime.today(System.currentTimeMillis(), ZoneId.systemDefault()); }

    /** Ends a check that runs: an analysis starts, or Android wants the time back. It then shows nothing more. */
    static void stop() { DailyCheck d = running; if (d != null) d.stop = true; }

    /** Waits for a stopped check to be over (both would use the text reader and Mirage). Worker thread. */
    static void waitOver(long ms) {
        stop();
        for (long end = System.currentTimeMillis() + ms; running != null && System.currentTimeMillis() < end; ) try { Thread.sleep(50); } catch (InterruptedException e) { return; }
    }

    /** Something else works on the plan or with the same tools: the check has to wait. */
    static boolean busy() {
        return running != null || AnalysisState.running || CleanupRun.busy() || TrainRun.running || TrainedModel.training() || Session.rebuilding();
    }

    /** Runs the check on a thread; d on the main thread afterwards. day: noted as shown; DailyTime.NONE: a test, nothing is noted. Main thread. */
    static void start(Context ctx, long day, Set<String> kinds, final Done d) {
        final DailyCheck k = new DailyCheck(ctx.getApplicationContext(), day, kinds);
        running = k;
        new Thread(new Runnable() { public void run() {
            boolean ok = false;
            try { k.run(); ok = true; }
            catch (Stopped e) { k.say("Stopped before it was done."); }
            catch (Throwable t) { k.say("Could not check: " + t); android.util.Log.w("StoragePlanner", "Daily check failed", t); }
            final boolean fok = ok;
            AnalysisState.UI.post(new Runnable() { public void run() {
                running = null;
                android.util.Log.i("StoragePlanner", "Daily check: " + k.said);
                d.done(fok, k.said.toString());
            } });
        } }, "daily-check").start();
    }

    private void say(String s) { if (said.length() > 0) said.append(' '); said.append(s); }

    private void run() throws Exception {
        if (!plan()) { say("There is no plan to look at yet."); return; }
        favourites = new AndroidPlatform(c).favourites();
        if (kinds.contains(Notices.LATER)) later();
        if (kinds.contains(Notices.BIG)) biggest();
        go();
        if (day != DailyTime.NONE) main(new Runnable() { public void run() { NoticeStore.setLastDay(c, day); } });
        if (kinds.contains(Notices.SHOTS)) shots();
    }

    // ------------------------------------------------------------------ the plan
    /** Loads the saved plan if need be and waits until the model's answers are in it (the model may spare a file). */
    private boolean plan() throws Exception {
        final boolean[] state = new boolean[2];                          // there is one; it is ready
        for (long end = System.currentTimeMillis() + 90000; System.currentTimeMillis() < end; ) {
            main(new Runnable() { public void run() {
                boolean has = Session.hasResults();
                state[0] = has || ResultFiles.loading || ResultFiles.exists(c);
                if (!has && !ResultFiles.loading && state[0]) {
                    if (tried) { state[0] = false; return; }                // it could not be read
                    tried = true;
                    Session.loadKept(c);
                    MirageGroupsAssets.ensure(c);
                    ResultFiles.open(c);
                }
                state[1] = has && !Session.rebuilding() && PlanStore.ready(c);
                if (state[1]) NoticeStore.learnOwed(c);
            } });
            if (!state[0]) return false;
            if (state[1]) return true;
            Thread.sleep(150);
        }
        return false;
    }
    private boolean tried;

    // ------------------------------------------------------------------ the checks for one file
    /** What the gallery says now; null when it does not say. */
    private Boolean favourite(FileItem f) { return favourites == null ? null : (Boolean) favourites.contains(f.abs); }

    /** Why this file does not come, or null. Worker thread. */
    private String refuse(FinalPlan.Entry e, BinCheck.Item i) {
        String why = Notices.refuse(e.file, favourite(e.file));
        if (why == null && !TestMode.allows(e.file.abs)) why = "it is outside the test folder";
        return why != null ? why : new BinCheck(Collections.singletonList(i), TrashAction.PHONE).refuse(e.file.abs);
    }

    static BinCheck.Item item(BinCheck.Copies copies, FinalPlan.Entry e) { return new BinCheck.Item(e.file, copies.stayers(e)).rank(BinCheck.rank(e)); }

    private Bitmap picture(FileItem f) {
        int k = FileKind.of(f);
        try { return k == FileKind.IMAGE || k == FileKind.VIDEO ? Thumbs.make(f, 720) : null; } catch (Throwable t) { return null; }
    }

    /** Puts up one notification for these entries. */
    private boolean show(String kind, List<FinalPlan.Entry> l) throws Exception {
        go();
        final Notices.Notice n = new Notices.Notice(kind, System.currentTimeMillis());
        for (FinalPlan.Entry e : l) n.items.add(Notices.Item.of(e));
        final Bitmap pic = picture(l.get(0).file);
        final boolean[] shown = {false};
        main(new Runnable() { public void run() { if (!stop) shown[0] = NoticeStore.show(c, n, pic); } });
        say(!shown[0] ? "Android blocks the notification for " + n.items.get(0).name() + "." : "Shown: " + n.items.get(0).name() + (l.size() > 1 ? " and " + (l.size() - 1) + " more" : "") + ".");
        return shown[0];
    }

    // ------------------------------------------------------------------ the three kinds
    /** Files you set to delete later whose day has come: one notification for all, once. The app's own opinion and the 10 MB don't count here. */
    private void later() throws Exception {
        final List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
        final List<BinCheck.Item> check = new ArrayList<BinCheck.Item>();
        final long today = day == DailyTime.NONE ? today() : day;
        main(new Runnable() { public void run() {
            BinCheck.Copies copies = new BinCheck.Copies(Session.ub.det, Session.fileByRel);
            for (Later.Item i : PlanStore.later(c).due(today, true)) {
                FinalPlan.Entry e = PlanStore.entry(c, i.rel);
                if (e == null || !i.same(e.file)) continue;
                FinalPlan.Entry d = FinalPlan.as(e, FinalPlan.DELETE);
                l.add(d); check.add(item(copies, d));
            }
        } });
        final List<FinalPlan.Entry> ok = new ArrayList<FinalPlan.Entry>();
        for (int k = 0; k < l.size(); k++) {
            go();
            String why = refuse(l.get(k), check.get(k));
            if (why == null) ok.add(l.get(k)); else android.util.Log.i("StoragePlanner", "Delete later: left out a file: " + why);
        }
        if (ok.isEmpty()) { say("Nothing you set for later is due."); return; }
        if (!show(Notices.LATER, ok)) return;
        main(new Runnable() { public void run() {
            for (Later.Item i : PlanStore.later(c).due(today, true)) for (FinalPlan.Entry e : ok) if (i.rel.equals(e.file.rel)) i.told = true;
            PlanStore.saveLater(c);
        } });
    }

    /** The biggest file the app itself suggests to delete: down the list until one passes every check. */
    private void biggest() throws Exception {
        final List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
        final List<BinCheck.Item> check = new ArrayList<BinCheck.Item>();
        main(new Runnable() { public void run() {
            BinCheck.Copies copies = new BinCheck.Copies(Session.ub.det, Session.fileByRel);
            for (FinalPlan.Entry e : NoticeStore.get(c).biggest(PlanStore.entries(c), today())) { l.add(e); check.add(item(copies, e)); }
        } });
        int out = 0;
        for (int k = 0; k < l.size(); k++) {
            go();
            String why = refuse(l.get(k), check.get(k));
            if (why == null) {
                if (out > 0) say(out + " bigger " + (out == 1 ? "file was" : "files were") + " left out.");
                show(Notices.BIG, Collections.singletonList(l.get(k)));
                return;
            }
            out++;
            android.util.Log.i("StoragePlanner", "Biggest file: left one out: " + why);
        }
        main(new Runnable() { public void run() { NoticeStore.drop(c, Notices.BIG); } });      // yesterday's is no longer the biggest, or no longer suggested
        say(l.isEmpty() ? "No file of 10 MB or more to suggest." : "None of " + l.size() + " files of 10 MB or more passed the checks.");
    }

    private void shots() throws Exception {
        if (!MirageModel.installed(c)) { say("New photos are not looked at: the Mirage model is not on the phone, so people in them could be missed."); return; }
        if (day != DailyTime.NONE && !power()) { say("New photos are not looked at: the battery is low."); return; }
        final long began = System.currentTimeMillis();
        final NewShots.Found f = NewShots.look(c, day == DailyTime.NONE ? 0 : NoticeStore.lastShots(c), new Scanner.Progress() {
            public void update(String s, int d, int t) {}
            public boolean cancelled() { return stop; }
        });
        go();
        List<FinalPlan.Entry> ok = new ArrayList<FinalPlan.Entry>();
        for (int k = 0; k < f.bad.size(); k++) {
            String why = refuse(f.bad.get(k), f.check.get(k));
            if (why == null) ok.add(f.bad.get(k)); else android.util.Log.i("StoragePlanner", "New shots: left one out: " + why);
        }
        say(f.shots + " new photos, " + f.looked + " looked at now, " + ok.size() + " blurry or blank.");
        if (!ok.isEmpty()) show(Notices.SHOTS, ok);
        if (day != DailyTime.NONE && f.finished) main(new Runnable() { public void run() { NoticeStore.setLastShots(c, began); } });
    }

    /** Looking at pictures takes power: not in battery saver, and not below 15% unless the phone is charging. */
    private boolean power() {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isPowerSaveMode()) return false;
        BatteryManager b = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
        if (b == null) return true;
        int left = b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        return b.isCharging() || left <= 0 || left >= 15;                   // 0 or less: the phone does not say
    }

    // ------------------------------------------------------------------ threads
    private void go() throws Stopped { if (stop) throw new Stopped(); }

    private void main(Runnable r) throws Exception { go(); onMain(r); }

    /** Runs this on the main thread, where the plan lives, and waits for it. Worker thread. */
    static void onMain(final Runnable r) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) { r.run(); return; }
        final CountDownLatch done = new CountDownLatch(1);
        final Throwable[] bad = {null};
        AnalysisState.UI.post(new Runnable() { public void run() { try { r.run(); } catch (Throwable t) { bad[0] = t; } finally { done.countDown(); } } });
        if (!done.await(60, TimeUnit.SECONDS)) throw new Exception("the app is busy");
        if (bad[0] != null) throw new Exception(bad[0]);
    }
}
