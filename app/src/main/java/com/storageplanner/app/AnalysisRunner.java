package com.storageplanner.app;

import android.content.Context;

import com.storageplanner.core.Estimates;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;
import com.storageplanner.core.Unit;
import com.storageplanner.core.ResultStore;
import com.storageplanner.core.Scanner;
import com.storageplanner.core.UnitBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The analysis pipeline (scan, which measures savings before its first file -> units -> save -> Session), run on a worker
 * thread by AnalysisService (or, if the service cannot be started, by a plain thread).
 * Progress and the outcome go to AnalysisState; the cancel flag is AnalysisState.cancelled.
 */
final class AnalysisRunner {
    private AnalysisRunner() {}

    static final class Outcome {
        boolean ok, cancelled, paused;
        String message;
        long saved;          // bytes the plan frees (for the notification)
    }

    /** sample: analyse only the pictures picked on Try on my pictures (SampleScreen.limit), not the whole phone. */
    static Outcome run(final Context app, boolean measure, boolean sample, Scanner.Progress pr0) {
        Scanner.Progress pr = pr0;
        Outcome o = new Outcome();
        ResultFiles.setRunning(app, true);
        AnalysisState.UI.post(new Runnable() { public void run() { NoticeStore.analysisChanged(app); } });
        try {
            DailyCheck.waitOver(15000);
            AndroidPlatform pf = new AndroidPlatform(app);
            Scanner.Options opt = new Scanner.Options();
            opt.sortPictures = true;              // always (a "no" saved by 4.6.1 or earlier is ignored)
            Perf.apply(app, opt);
            final Perf.Timer timer = new Perf.Timer();
            final Scanner.Progress inner = pr;
            pr = new Scanner.Progress() {
                public void update(String stage, int done, int total) { timer.tick(stage, done, total); inner.update(stage, done, total); }
                public boolean cancelled() { return inner.cancelled(); }
            };
            if (sample) { opt.limit = SampleScreen.limit(app); }
            else {                                                                       // the Settings limits on pictures
                opt.maxPictures = PlanStore.maxPictures(app);
                opt.minPictureBytes = PlanStore.minPictureKb(app) * 1000L;
                opt.minPdfBytes = PlanStore.minPdfKb(app) * 1000L;
            }
            // a limited run on Try on my pictures starts from scratch: timing it against saved results would measure nothing
            ResultStore.Saved prev = sample ? null : ResultFiles.load(app);               // unchanged pictures are not measured or read again
            if (prev == null && !sample && ResultFiles.exists(app)) {                    // there, but not readable now (too little memory?)
                prev = shown();
                if (prev == null && !ResultFiles.refused(app)) {                         // a save would replace them: only when you start once more
                    pf.close();
                    o.message = "Your last results could not be read just now. Nothing was changed. If you start again, the analysis begins from the beginning and replaces them.";
                    return o;
                }
            }
            if (prev != null) {
                opt.previous = new java.util.HashMap<String, com.storageplanner.core.FileItem>();
                for (com.storageplanner.core.FileItem f : prev.result.files) opt.previous.put(f.rel, f);
            }
            // one set of savings for the whole run, measured before the first number is shown. A paused analysis keeps its own.
            final Estimates est = new Estimates();
            if (prev != null && paused(app) != null) est.take(prev.est);
            final Estimates before = prev == null ? null : prev.est;
            final Map<String, FileItem> old = opt.previous;
            prev = null;
            final Scanner.Progress steps = pr;
            final boolean toMeasure = measure && !sample;
            final int sdk = pf.sdkInt();
            final boolean partSaves = !sample;
            opt.live = new Scanner.Live() {
                long lastSave = System.currentTimeMillis();
                boolean first = true;
                public boolean wanted() { return AnalysisState.wantPlan; }
                public void looking(FileItem f) { AnalysisState.looking = describe(f); }
                public void checkpoint(Scanner.Result r, int fd, int ft, long bd, long bt) {
                    AnalysisState.filesDone = fd; AnalysisState.filesTotal = ft; AnalysisState.bytesDone = bd; AnalysisState.bytesTotal = bt;
                    // the first checkpoint comes before any file is looked at: fd is then the files decided from the list alone
                    if (r.resumed > 0 && AnalysisState.resumeNote == null)
                        AnalysisState.resumeNote = String.format(java.util.Locale.US, "Carrying on where you paused: %,d of %,d files were already done",
                                fd + r.resumed, ft) + (r.gone > 0 ? ", and " + Piles.count(r.gone, "file") + " no longer on the phone "
                                + (r.gone == 1 ? "is" : "are") + " gone from the list." : ".");
                    if (first && toMeasure) {
                        AnalysisState.live();
                        AnalysisState.measuring = true;
                        try { Calibrator.run(app, r.files, est, before, steps); }
                        catch (Throwable t) { android.util.Log.w("StoragePlanner", "Savings: could not be measured", t); }
                        finally { AnalysisState.measuring = false; }
                    }
                    first = false;
                    try { snapshot(app, r, est, sdk); } catch (Throwable ignored) {}
                    if (AnalysisState.wantPlan) {
                        AnalysisState.wantPlan = false;
                        try { showSoFar(app, r, est, pf.appStatsAvailable, sdk); }
                        catch (Throwable t) { AnalysisState.UI.post(new Runnable() { public void run() { MainActivity.soFarReady(false); } }); }
                    }
                    AnalysisState.live();
                    // what is done is saved now and then, so a crash or a killed app loses little: it opens as a paused plan
                    if (partSaves && System.currentTimeMillis() - lastSave > SAVE_EVERY_MS) {
                        lastSave = System.currentTimeMillis();
                        Scanner.Result keep = Scanner.withPrevious(r, old);
                        saveAs(app, keep, est, pf, sdk);
                        setPaused(app, pending(keep), ft);
                    }
                }
            };
            Scanner.Result r;
            try { r = Scanner.scan(pf, pr, opt); } finally { pf.close(); }
            if (AnalysisState.cancelled && AnalysisState.discard) {          // thrown away: the next analysis starts from the beginning
                ResultFiles.delete(app);
                setPaused(app, 0, 0);
                final CountDownLatch cleared = new CountDownLatch(1);
                AnalysisState.UI.post(new Runnable() { public void run() {
                    try { Session.clear(); PlanStore.invalidate(); } finally { cleared.countDown(); }
                } });
                cleared.await(10, TimeUnit.SECONDS);
                o.cancelled = true; o.message = "Stopped. This analysis was thrown away: the next one starts from the beginning.";
                return o;
            }
            if (!r.prepared) {                                                // paused while listing: nothing new to show
                o.cancelled = true; o.message = "Paused before any file was looked at. Your last plan stays as it was.";
                return o;
            }
            final boolean paused = AnalysisState.cancelled;
            if (paused && !sample) { r = Scanner.withPrevious(r, old); est.fill(before); }     // what the last analysis knew isn't lost
            final int pending = pending(r);
            pr.update("Planning", 0, 0);
            final int rulesVersion = RulesStore.version();
            final UnitBuilder ub = new UnitBuilder(r, est, pf.sdkInt(), RulesStore.get(app));

            final ResultStore.Saved s = new ResultStore.Saved();
            s.result = r; s.est = est;
            s.appStats = pf.appStatsAvailable; s.sdk = pf.sdkInt();
            pr.update("Saving results", 0, 0);
            ResultFiles.save(app, s);                 // a failed save only costs a rescan after process death
            setLastSample(app, r.sample);             // the overview says when the plan covers only some pictures
            setPaused(app, sample ? 0 : pending, r.files.size());

            final CountDownLatch set = new CountDownLatch(1);
            final long[] saved = {0};
            AnalysisState.UI.post(new Runnable() {
                public void run() {
                    try {
                        Session.loadKept(app);
                        Session.set(s.result, ub, s.est, s.appStats, s.sdk);
                        if (RulesStore.version() != rulesVersion) Session.rebuild(app, null);       // the rules were saved while the scan ran
                        saved[0] = PlanStore.frees(app);
                    } finally { set.countDown(); }
                }
            });
            set.await(60, TimeUnit.SECONDS);
            o.ok = true;
            o.paused = paused && (pending > 0 || sample);
            o.saved = saved[0];
            o.message = paused && pending == 0 && !sample ? "Stopped. Your last plan had every file already, so there is nothing left to carry on with."
                    : paused ? "Paused: " + Piles.count(r.files.size() - pending, "file") + " of " + String.format(java.util.Locale.US, "%,d", r.files.size())
                    + " analysed. The plan covers those; carry on any time to analyse the rest."
                    : r.sample != null ? "Done: " + r.files.size() + " pictures analysed (" + r.sample + ")."
                    : "Done: " + r.files.size() + " files and " + r.apps.size() + " apps analysed.";
            if (!paused && r.mirageNote != null && !"cancelled".equals(r.mirageNote))      // the plan is less precise without Mirage: say so
                o.message += "\nMirage could not look at your pictures this time (" + r.mirageNote + "), so a few suggestions that need it "
                        + "(accidental shots, photos taken to remember something) were held back. The next analysis tries again.";
            String timing = timer.finish(opt.highPriority) + (toMeasure ? Calibrator.report : "");
            o.message += "\n" + timing;
            app.getSharedPreferences("perf", Context.MODE_PRIVATE).edit().putString("last_timing", timing).apply();
            LabLog.line(app, "\n--- " + LabLog.now() + "  Analysis timing (" + r.files.size() + " pictures)\n" + timing);
            return o;
        } catch (Throwable t) {
            o.message = "Analysis failed: " + t;
            return o;
        } finally {
            ResultFiles.setRunning(app, false);
            AnalysisState.finished(o.message, o.ok);
            AnalysisState.UI.post(new Runnable() { public void run() { NoticeStore.analysisChanged(app); CleanupRun.goOn(app); } });
        }
    }

    /**
     * Carries on with the paused analysis without the app being open (Resume in the notification): the same steps as
     * MainActivity.startAnalysis, with your marks kept. Null when it can go on now (the service then runs it), else why not.
     * Main thread.
     */
    static String resume(Context c) {
        if (paused(c) == null) return "Nothing is left to analyse.";
        if (!AndroidPlatform.hasFilesAccess(c)) return "The app may not read your files at the moment. Tap to open it and allow that.";
        if (TrainRun.running) return "Train the model is analysing its pictures. Pause it there first, then resume.";
        CleanupRun.read(c);                                     // the app may not have been opened: what a cut clean-up moved gets its place in the history
        if (CleanupRun.running()) return "A clean-up is running. Resume when it is done.";
        if (!AnalysisState.begin()) return null;
        DailyCheck.stop();
        Session.loadKept(c);
        MirageGroupsAssets.ensure(c);
        PlanStore.share(c);
        MainActivity.planChanged();
        return null;
    }

    /** A checkpoint is saved this often (the plan so far survives a crash or the app being killed). */
    static final long SAVE_EVERY_MS = 60000;

    /** "Video · 412 MB" */
    static String describe(FileItem f) {
        int k = FileKind.of(f);
        String what = k == FileKind.IMAGE ? "Photo" : k == FileKind.VIDEO ? "Video" : "Music";
        long sec = f.durationMs / 1000;
        String len = k == FileKind.VIDEO && sec > 0 ? (sec >= 60 ? " · " + (sec / 60) + " min" : " · " + sec + " s") : "";
        return what + " · " + Report.size(f.size) + len;
    }

    /**
     * A fixed copy of what is done so far becomes the plan on screen, while the analysis goes on with its own files. Your
     * marks and choices hold paths and actions, so they carry over to the next copy and to the finished plan. Analysis thread.
     */
    private static void showSoFar(final Context app, Scanner.Result r, final Estimates est, final boolean stats, final int sdk) {
        final Scanner.Result copy = r.copy();
        final int rules = RulesStore.version();
        final UnitBuilder ub = new UnitBuilder(copy, est, sdk, RulesStore.get(app));
        AnalysisState.UI.post(new Runnable() {
            public void run() {
                if (!AnalysisState.running) return;                       // it ended meanwhile: its own results are newer
                Session.set(copy, ub, est, stats, sdk);
                PlanStore.invalidate();
                AnalysisState.planAt = System.currentTimeMillis();
                if (RulesStore.version() != rules) Session.rebuild(app, null);
                MainActivity.soFarReady(true);
            }
        });
    }

    /** What the files done so far would free, and the piles they make (for the progress screen). Analysis thread. */
    static void snapshot(Context app, Scanner.Result r, Estimates est, int sdk) {
        UnitBuilder ub = new UnitBuilder(r, est, sdk, RulesStore.get(app));
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        Set<String> kept; Map<String, String> accepted;
        try { kept = new HashSet<String>(Session.kept); accepted = new HashMap<String, String>(Session.accepted); }
        catch (RuntimeException e) { kept = new HashSet<String>(); accepted = new HashMap<String, String>(); }   // changed meanwhile
        List<FinalPlan.Entry> entries = FinalPlan.build(r.files, units, PlanStore.choicesCopy(), kept, accepted, null, null, PlanStore.settledCopy());
        List<Object[]> ready = new ArrayList<Object[]>();
        for (Piles.Pile p : Piles.build(entries)) if (p.freed() > 0) ready.add(new Object[]{p.title(), p.freed()});
        AnalysisState.ready = ready;
        AnalysisState.freed = FinalPlan.totals(entries, null).freed();
    }

    /** The results the app is showing, as they are now; null when it shows none. Not on the main thread. */
    private static ResultStore.Saved shown() throws InterruptedException {
        final CountDownLatch got = new CountDownLatch(1);
        final ResultStore.Saved[] s = {null};
        AnalysisState.UI.post(new Runnable() { public void run() {
            try { if (Session.hasResults()) { ResultStore.Saved x = ResultFiles.snapshot(); x.result = x.result.copy(); s[0] = x; } }
            catch (Throwable t) { android.util.Log.w("StoragePlanner", "The results on screen could not be taken over", t); }
            finally { got.countDown(); }
        } });
        return got.await(60, TimeUnit.SECONDS) ? s[0] : null;
    }

    private static int pending(Scanner.Result r) {
        int n = 0;
        for (FileItem f : r.files) if (f.pending) n++;
        return n;
    }

    /** Saves the files done so far (the rest pending) as the last results. */
    static void saveAs(Context app, Scanner.Result r, Estimates est, AndroidPlatform pf, int sdk) {
        ResultStore.Saved s = new ResultStore.Saved();
        s.result = r; s.est = est;
        s.appStats = pf.appStatsAvailable; s.sdk = sdk;
        ResultFiles.save(app, s);
    }

    /** After a paused analysis: {files not analysed yet, files in all}; null when the last analysis finished. */
    static int[] paused(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("analysis", Context.MODE_PRIVATE);
        int n = p.getInt("paused_pending", 0), t = p.getInt("paused_total", 0);
        return n > 0 && t > 0 ? new int[]{n, t} : null;
    }

    /** "Paused · 1,240 of 8,912 files done" for the home screen; null after a finished analysis. */
    static String pausedLine(Context c) {
        int[] p = paused(c);
        return p == null ? null : String.format(java.util.Locale.US, "Paused · %,d of %,d files done", p[1] - p[0], p[1]);
    }

    /** When it was paused, or last saved before it was stopped; 0 when not known. */
    static long pausedAt(Context c) { return c.getSharedPreferences("analysis", Context.MODE_PRIVATE).getLong("paused_at", 0); }

    static void setPaused(Context c, int pending, int total) {
        c.getSharedPreferences("analysis", Context.MODE_PRIVATE).edit().putInt("paused_pending", pending).putInt("paused_total", total).putLong("paused_at", System.currentTimeMillis()).apply();
    }

    /** What the last finished analysis covered when it was limited to some pictures; null after a full one. */
    static String lastSample(Context c) { return c.getSharedPreferences("analysis", Context.MODE_PRIVATE).getString("last_sample", null); }
    static void setLastSample(Context c, String s) {
        android.content.SharedPreferences.Editor e = c.getSharedPreferences("analysis", Context.MODE_PRIVATE).edit();
        if (s == null) e.remove("last_sample"); else e.putString("last_sample", s);
        e.apply();
    }


    /** Progress callback that feeds AnalysisState (the activity) plus an optional extra sink (the notification). */
    static Scanner.Progress progress(final Scanner.Progress extra) {
        return new Scanner.Progress() {
            public void update(String stage, int done, int total) {
                AnalysisState.progress(stage, done, total);
                if (extra != null) extra.update(stage, done, total);
            }
            public boolean cancelled() { return AnalysisState.cancelled; }
        };
    }
}
