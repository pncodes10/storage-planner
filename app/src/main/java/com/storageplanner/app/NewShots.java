package com.storageplanner.app;

import android.content.Context;
import android.util.AtomicFile;

import com.storageplanner.core.BinCheck;
import com.storageplanner.core.Estimates;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Learner;
import com.storageplanner.core.Notices;
import com.storageplanner.core.ResultStore;
import com.storageplanner.core.RuleSet;
import com.storageplanner.core.Sample;
import com.storageplanner.core.Scanner;
import com.storageplanner.core.Tags;
import com.storageplanner.core.TasteModel;
import com.storageplanner.core.Unit;
import com.storageplanner.core.UnitBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The camera photos taken since the last look: the ones the last analysis does not know are looked at with the same checks
 * (Scanner.look), then planned together with the saved results, because "blurry" compares a shot with your other photos.
 * Screenshots are left alone: no rule calls one blurry or blank. What was found out is kept in files/newshots.bin and joins
 * the plan when you tap the notification.
 */
final class NewShots {
    private NewShots() {}

    private static AtomicFile file(Context c) { return new AtomicFile(new File(c.getFilesDir(), "newshots.bin")); }

    /** What a look found: the plan's entries for the bad shots, the checks for the bin, and whether every new shot was looked at. */
    static final class Found {
        List<FinalPlan.Entry> bad = new ArrayList<FinalPlan.Entry>();
        List<BinCheck.Item> check = new ArrayList<BinCheck.Item>();
        boolean finished;
        int shots, looked;
    }

    /** Worker thread. since: the end of the last look. */
    static Found look(final Context c, long since, final Scanner.Progress pr) throws Exception {
        final Found out = new Found();
        final long now = System.currentTimeMillis();
        final Scanner.Result[] saved = {null};
        final Estimates[] est = {null};
        final int[] sdk = {0};
        DailyCheck.onMain(new Runnable() { public void run() {
            if (!Session.hasResults()) return;
            saved[0] = Scanner.with(Session.result, new ArrayList<FileItem>());          // its own list: this thread reads it
            est[0] = Session.est; sdk[0] = Session.sdk;
        } });
        if (saved[0] == null) return out;
        Map<String, FileItem> before = new HashMap<String, FileItem>();
        for (FileItem f : saved[0].files) before.put(f.rel, f);
        AndroidPlatform pf = new AndroidPlatform(c);
        Scanner.Result r;
        List<FileItem> shots = new ArrayList<FileItem>(), todo = new ArrayList<FileItem>();
        try {
            for (List<FileItem> l : Sample.list(pf, Collections.singleton("camera"), pr).values())
                for (FileItem f : l) if (Notices.newShot(f, Math.max(since, now - Notices.SHOTS_BACK_MS), now)) shots.add(f);
            shots = Sample.newest(shots, Notices.SHOTS_MAX);
            out.shots = shots.size();
            for (FileItem f : shots) {
                FileItem p = before.get(f.rel);
                if (p != null && !p.pending && p.size == f.size && p.mtime == f.mtime) continue;       // the analysis has it
                todo.add(f);
            }
            out.looked = todo.size();
            if (shots.isEmpty()) { out.finished = true; return out; }
            Scanner.Options opt = new Scanner.Options();
            Perf.apply(c, opt);
            opt.highPriority = false;
            opt.textBudgetMs = opt.mirageBudgetMs = 3 * 60000L;
            opt.sceneBudgetMs = 60000L;
            r = Scanner.look(pf, pr, todo, saved[0].files, opt);
            if (pr.cancelled()) return out;
            keep(c, r, sdk[0]);
        } finally { pf.close(); }

        final Scanner.Result all = Scanner.with(saved[0], r.files);
        final UnitBuilder ub = new UnitBuilder(all, est[0], sdk[0], RulesStore.get(c));
        final Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        final Map<String, FileItem> byRel = new HashMap<String, FileItem>();
        for (FileItem f : all.files) byRel.put(f.rel, f);
        final Tags.Context tags = Tags.context(all, ub.det);
        final List<FileItem> plan = new ArrayList<FileItem>();
        out.finished = true;
        for (FileItem f : shots) { FileItem g = byRel.get(f.rel); if (g.pending) out.finished = false; else plan.add(g); }
        for (FileItem f : todo) if (byRel.get(f.rel).mirageVersion <= 0) out.finished = false;       // its time was up before this one: again the next day
        final TasteModel[] model = {null};
        DailyCheck.onMain(new Runnable() { public void run() { model[0] = TrainedModel.use(c) ? TrainedModel.get(c) : null; } });
        final Map<String, TasteModel.Says> said = model[0] == null ? null : TasteModel.sayAll(model[0], plan, tags, all.now);
        DailyCheck.onMain(new Runnable() { public void run() {
            Learner l = PlanStore.learning(c) ? PlanStore.learner(c) : null;
            Learner.Features ft = l == null ? null : new Learner.Features() {
                public String[] of(FinalPlan.Entry e) { return Learner.features(Tags.of(e.file, tags, all.now)); }
            };
            BinCheck.Copies copies = new BinCheck.Copies(ub.det, byRel);
            long today = DailyCheck.today();
            for (FinalPlan.Entry e : FinalPlan.build(plan, units, PlanStore.choices(c), Session.kept, Session.accepted, l, ft, said, PlanStore.settled(c))) {
                e.later = PlanStore.later(c).day(e.file);
                if (!Notices.badShot(e) || NoticeStore.get(c).saidNo(e.file, today)) continue;
                out.bad.add(e);
                out.check.add(new BinCheck.Item(e.file, copies.stayers(e)).rank(BinCheck.rank(e)));
            }
        } });
        return out;
    }

    /** Keeps the shots that were looked at for when you tap. */
    private static void keep(Context c, Scanner.Result r, int sdk) {
        ResultStore.Saved s = new ResultStore.Saved();
        s.result = new Scanner.Result();
        s.result.now = r.now;
        for (FileItem f : r.files) if (!f.pending) s.result.files.add(f);
        s.est = new Estimates(); s.sdk = sdk;
        ResultFiles.write(file(c), s);
    }

    /**
     * Puts the shots of the last look into the plan (in place of the same file still waiting to be analysed) and saves it;
     * done runs when the plan is made again. Main thread.
     */
    static void join(final Context ctx, final Runnable done) {
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() { public void run() {
            final ResultStore.Saved s = ResultFiles.read(file(c));
            AnalysisState.UI.post(new Runnable() { public void run() {
                if (Session.rebuilding()) Session.rebuild(c, new Runnable() { public void run() { put(c, s, done); } });       // its thread reads the same list
                else put(c, s, done);
            } });
        } }, "new-shots").start();
    }

    private static void put(Context c, ResultStore.Saved s, Runnable done) {
        if (s == null || !Session.hasResults() || AnalysisState.running) { done.run(); return; }
        List<FileItem> files = Session.result.files;
        Map<String, FileItem> add = new java.util.LinkedHashMap<String, FileItem>();
        for (FileItem f : s.result.files) {
            FileItem p = Session.fileByRel.get(f.rel);
            boolean same = p != null && !p.pending && p.size == f.size && p.mtime == f.mtime;
            if (!same || p.quality == null && f.quality != null) add.put(f.rel, f);
        }
        if (add.isEmpty()) { done.run(); return; }
        int waited = 0;
        for (int i = 0; i < files.size(); i++) {
            FileItem f = add.remove(files.get(i).rel);
            if (f == null) continue;
            if (files.get(i).pending) waited++;
            files.set(i, f);
        }
        for (FileItem f : add.values()) { files.add(f); Session.result.scannedBytes += f.size; }
        int[] p = AnalysisRunner.paused(c);
        if (p != null) AnalysisRunner.setPaused(c, Math.max(0, p[0] - waited), p[1] + add.size());
        ResultFiles.saveSessionAsync(c);
        Session.rebuild(c, done);
    }
}
