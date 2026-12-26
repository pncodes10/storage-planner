package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.storageplanner.core.AppPlan;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Dataset;
import com.storageplanner.core.Later;
import com.storageplanner.core.Settled;
import com.storageplanner.core.Tags;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Your plan on this phone: the action you chose for each file (files/finalplan.tsv, one "action<TAB>path" a line) and the
 * files a clean-up is done with (files/settled.tsv, core/Settled), and the days of the files you want to delete later
 * (files/later.tsv, core/Later). The entries are built from the last analysis in Session
 * and rebuilt when it changes. Main thread only; files are written on a background thread.
 */
final class PlanStore {
    private PlanStore() {}

    private static final String FILE = "finalplan.tsv", PREFS = "finalplan";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static Map<String, String> choices;
    /** The choices as last saved, for the analysis thread: never changed once it is here. */
    private static volatile Map<String, String> choicesNow;
    private static List<FinalPlan.Entry> entries;
    private static Object builtFor;                       // the UnitBuilder the entries were built from

    static Map<String, String> choices(Context c) {
        if (choices == null) choices = FinalPlan.fromText(readAtomic(new File(c.getFilesDir(), FILE)));
        return choices;
    }

    /** The choices for another thread (a copy that nobody changes). */
    static Map<String, String> choicesCopy() { Map<String, String> m = choicesNow; return m == null ? new LinkedHashMap<String, String>() : m; }

    /** Makes the copies other threads read; call before an analysis starts. */
    static void share(Context c) { choicesNow = new LinkedHashMap<String, String>(choices(c)); settledNow = settled(c).copy(); }

    private static Map<String, FinalPlan.Entry> byRel;

    /** The plan of the last analysis (empty without one). */
    static List<FinalPlan.Entry> entries(Context c) {
        if (!Session.hasResults()) return new ArrayList<FinalPlan.Entry>();
        if (entries == null || builtFor != Session.ub) {
            java.util.Map<String, com.storageplanner.core.TasteModel.Says> said = modelSays(c);
            entries = FinalPlan.build(Session.result.files, Session.unitById, choices(c), Session.kept, Session.accepted, said, Dev.limits(c), settled(c));
            if (said != null) {
                int m = 0; for (FinalPlan.Entry e : entries) if (e.byModel) m++;
                android.util.Log.i("StoragePlanner", "Trained model: answers for " + said.size() + " pictures; changed " + m + " suggestions");
            }
            Later days = later(c);
            if (days.size() > 0) for (FinalPlan.Entry e : entries) e.later = days.day(e.file);
            builtFor = Session.ub;
            byRel = null;
        }
        return entries;
    }

    /** Whether the plan holds everything it will: also the trained model's answers, which come a moment after a new analysis is loaded. */
    static boolean ready(Context c) {
        if (!Session.hasResults()) return false;
        entries(c);
        return !TrainedModel.use(c) || TrainedModel.get(c) == null || modelSays(c) != null;
    }

    /** What the suggested plan frees, as the home screen says it. */
    static long frees(Context c) { return com.storageplanner.core.ReviewPlan.plannedTotals(entries(c), null).freed(); }

    /** The plan entry of a file (null if it has none). */
    static FinalPlan.Entry entry(Context c, String rel) {
        List<FinalPlan.Entry> l = entries(c);
        if (byRel == null) { byRel = new java.util.HashMap<String, FinalPlan.Entry>(); for (FinalPlan.Entry e : l) byRel.put(e.file.rel, e); }
        return byRel.get(rel);
    }

    /**
     * The key of the copies a file belongs to (exact duplicates, shots of the same moment, WhatsApp copies): the path of
     * the copy the suggestion keeps; null when the file has no copies.
     */
    static String groupKey(FileItem f) {
        if (Session.ub == null) return null;
        String k = Session.ub.det.duplicateOf.get(f.rel);
        if (k == null) k = Session.ub.det.burstExtraOf.get(f.rel);
        if (k == null) k = Session.ub.det.sentCopyOf.get(f.rel);
        if (k == null && Session.copiesOf.containsKey(f.rel)) k = f.rel;
        return k;
    }

    /** Sets the action of these entries: your choice. It is saved and counts as reviewed; the trained model learns from it after a clean-up (learnFrom). */
    static void set(Context c, Collection<FinalPlan.Entry> l, String action) {
        Map<String, String> m = choices(c);
        List<FinalPlan.Entry> done = new ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : l) {
            if (!FinalPlan.possible(e, action)) continue;
            FinalPlan.set(e, action);
            e.chosen = true;
            e.settled = false;
            e.byModel = false;
            m.put(e.file.rel, action);
            done.add(e);
        }
        dropLater(c, done);
        save(c);
        Reviews.decide(c, done);
    }

    /**
     * Undo of {@link #set}: puts files back to the choice they had (rel -> action; null = no choice, so the plan's own
     * suggestion applies again). Nothing was learned from it yet: that is after a clean-up.
     */
    static void restoreChoices(Context c, Map<String, String> before) {
        Map<String, String> m = choices(c);
        for (Map.Entry<String, String> e : before.entrySet()) {
            if (e.getValue() == null) m.remove(e.getKey()); else m.put(e.getKey(), e.getValue());
        }
        entries = null; byRel = null;
        save(c);
    }

    /** The plan cannot be changed while a clean-up makes copies or moves files; one that waits looks at the plan again before its question. */
    static boolean locked() { return CleanupRun.running(); }
    static String lockedText() { return "A clean-up is running. You can change the plan when it is done."; }

    /** Counts everything that can change what a clean-up may do: choices, reviewed marks, settled files, the model's answers. */
    static int changes;

    /** A file goes back to the plan's own suggestion: forgets your choice, and a keep or approval from an earlier version. */
    static void clearChoice(Context c, String rel) {
        Session.kept.remove(rel); Session.accepted.remove(rel);
        Session.saveDecisions(c);
        Map<String, String> none = new java.util.HashMap<String, String>();
        none.put(rel, null);
        restoreChoices(c, none);
    }

    // ---- installed apps (core/AppPlan): your choices are kept by unit id in Session.kept and Session.accepted
    /** What the plan does with an app or its cache; null when you keep it or nothing is suggested. */
    static com.storageplanner.core.Option appOption(com.storageplanner.core.Unit u) { return AppPlan.option(u, Session.kept, Session.accepted); }

    static boolean appApproved(com.storageplanner.core.Unit u) { return AppPlan.approved(u, Session.kept, Session.accepted); }

    /** Keep = suggest nothing for these (also forgets an approval). */
    static void setAppKept(Context c, Collection<com.storageplanner.core.Unit> units, boolean keep) {
        for (com.storageplanner.core.Unit u : units) { if (keep) { Session.kept.add(u.id); Session.accepted.remove(u.id); } else Session.kept.remove(u.id); }
        Session.saveDecisions(c);
    }

    /** Approve = you want what the plan suggests for these now, also when a later analysis would suggest something else. */
    static void setAppApproved(Context c, Collection<com.storageplanner.core.Unit> units, boolean on) {
        for (com.storageplanner.core.Unit u : units) {
            if (!on) { Session.accepted.remove(u.id); continue; }
            com.storageplanner.core.Option o = appOption(u);
            if (o != null) { Session.accepted.put(u.id, o.technique); Session.kept.remove(u.id); }
        }
        Session.saveDecisions(c);
    }

    /**
     * Forgets files that are gone (moved to the Recycle bin). What the trained model learned from them stays: your decision
     * on them still says what you want (dropping them would leave only the files you kept, and bias it toward keeping).
     */
    static void forget(Context c, Collection<String> rels) {
        Map<String, String> m = choices(c);
        for (String r : rels) { m.remove(r); later(c).remove(r); }
        entries = null; byRel = null;
        save(c); saveLater(c);
    }

    /** Starts over: every file back to what the rules suggest, nothing reviewed, no days to delete on, and files of earlier clean-ups are suggested again. */
    static void reset(Context c) {
        choices(c).clear();
        settled(c).clear();
        later(c).clear();
        Reviews.clear(c);
        Places.clear(c);
        entries = null; byRel = null;
        save(c); saveSettled(c); saveLater(c);
    }

    // ---- files an earlier clean-up is done with (core/Settled): files/settled.tsv
    private static final String SETTLED_FILE = "settled.tsv";
    private static Settled settled;
    private static volatile Settled settledNow;

    static Settled settled(Context c) {
        if (settled == null) settled = Settled.fromText(readAtomic(new File(c.getFilesDir(), SETTLED_FILE)));
        return settled;
    }

    /** The settled files for another thread (a copy that nobody changes). */
    static Settled settledCopy() { Settled s = settledNow; return s == null ? new Settled() : s; }

    private static void saveSettled(Context c) {
        changes++;
        final Settled copy = settled(c).copy();
        settledNow = copy;
        final File f = new File(c.getFilesDir(), SETTLED_FILE);
        Saver.run(new Runnable() { public void run() { writeAtomic(f, copy.toText()); } });
    }

    /**
     * A clean-up is done with these files: they leave the plan and are not suggested again. Your choices and the older
     * decisions for them go with it (one left behind would bring the file back), and so do their reviewed marks.
     */
    static void settle(Context c, Collection<FileItem> files) {
        if (files.isEmpty()) return;
        List<String> rels = new ArrayList<String>();
        boolean old = false;
        for (FileItem f : files) {
            settled(c).add(f.rel, f.size, f.mtime);
            choices(c).remove(f.rel);
            later(c).remove(f.rel);
            old |= Session.kept.remove(f.rel) | Session.accepted.remove(f.rel) != null;
            rels.add(f.rel);
        }
        Reviews.forget(c, rels);
        if (old) Session.saveDecisions(c);
        entries = null; byRel = null;
        save(c); saveSettled(c); saveLater(c);
    }

    /** The plan may suggest something for this file again. */
    static void unsettle(Context c, String rel) {
        settled(c).remove(rel);
        entries = null; byRel = null;
        saveSettled(c);
    }

    // ---- files to delete later (core/Later): files/later.tsv
    private static final String LATER_FILE = "later.tsv";
    private static Later later;

    static Later later(Context c) {
        if (later == null) later = Later.fromText(readAtomic(new File(c.getFilesDir(), LATER_FILE)));
        return later;
    }

    static void saveLater(Context c) {
        final String text = later(c).toText();
        final File f = new File(c.getFilesDir(), LATER_FILE);
        Saver.run(new Runnable() { public void run() { writeAtomic(f, text); } });
    }

    /** Sets the day to delete this file on. That is no choice and no mark: "in a month" is not "delete" yet, and nothing is learned from it. */
    static boolean setLater(Context c, FinalPlan.Entry e, long day) {
        if (!later(c).set(e.file, day)) return false;
        e.later = day;
        saveLater(c);
        DailyJob.sync(c);
        return true;
    }

    /** Forgets the day; the file is back in the plan as it was. */
    static void forgetLater(Context c, String rel) {
        if (!later(c).remove(rel)) return;
        FinalPlan.Entry e = entry(c, rel);
        if (e != null) e.later = 0;
        saveLater(c);
        DailyJob.sync(c);
    }

    /** A decision now takes the place of the day. */
    private static void dropLater(Context c, Collection<FinalPlan.Entry> l) {
        boolean any = false;
        for (FinalPlan.Entry e : l) { any |= later(c).remove(e.file.rel); e.later = 0; }
        if (any) saveLater(c);
    }

    /** The way back to the plan's own suggestion for a file, in words; null when it has nothing to go back from. */
    static String backLabel(FinalPlan.Entry e) {
        return e.settled && !FinalPlan.KEEP.equals(e.suggestedAction) ? "Suggest it again" : e.chosen ? "Undo my choice, use the suggestion" : null;
    }

    /** Does what {@link #backLabel} says. */
    static void back(Context c, FinalPlan.Entry e) { if (e.settled) unsettle(c, e.file.rel); else clearChoice(c, e.file.rel); }

    static void invalidate() { entries = null; byRel = null; changes++; }

    // ---- learning from your choices (core/Dataset, kept by DatasetStore; the trained model learns from them, TrainedModel)

    static boolean learning(Context c) { return prefs(c).getBoolean("learning", true); }

    static void setLearning(Context c, boolean on) { prefs(c).edit().putBoolean("learning", on).apply(); if (on) TrainedModel.train(c, false, null); }

    /** Hands everything that waits for its delay to the writer now (the app goes to the background, or restarts). */
    static void flush() {
        DatasetStore.flush();
        Reviews.flush();                                                  // choices and settled files are handed over at once
    }

    /** What a file's decision looks like for the dataset: its tags now, what the rules suggested, what you did with it. */
    /** A choice on its way into the dataset: its tags are worked out off the main thread. */
    private static final class Choice {
        final FinalPlan.Entry e; final String action, source; final Dataset.State state;
        final boolean swapped;                       // another copy stays than the best one: says nothing about the rule
        Choice(Context c, FinalPlan.Entry e, String source, Dataset.State state) { this.e = e; this.action = e.action; this.source = source; this.state = state; this.swapped = swapped(c, e); }

        Dataset.Row row(com.storageplanner.core.RuleSet rules, Tags.Context ctx, long now, long when) {
            FileItem f = e.file;
            Tags.T t = Tags.of(f, ctx, now);
            String id = swapped || e.byModel && !e.chosen || e.suggested == null || e.suggested.rule == null ? "" : e.suggested.rule;
            com.storageplanner.core.Rule rule = rules.find(id);
            return new Dataset.Row(f.rel, f.area, f.type, f.size / 1000, action, source, e.suggestedAction, e.reason(), id, rule == null ? "" : rule.saw(t),
                    com.storageplanner.core.Features.of(t), when);
        }
    }

    /** CopyChoice.swapped for a file of the plan as it is now (main thread, before the clean-up's files leave it). */
    private static boolean swapped(Context c, FinalPlan.Entry e) {
        String best = groupKey(e.file);
        if (best == null) return false;
        FinalPlan.Entry b = entry(c, best);
        List<String> copies = new ArrayList<String>();
        List<String> l = Session.copiesOf.get(best);
        if (l != null) for (String rel : l) { FinalPlan.Entry x = entry(c, rel); copies.add(x == null ? null : x.action); }
        return com.storageplanner.core.CopyChoice.swapped(e.suggested == null ? null : e.suggested.rule, e.action, best.equals(e.file.rel), b == null ? null : b.action, copies);
    }

    private static Dataset.State stateFor(FinalPlan.Entry e, boolean purpose) {
        return Dataset.stateFor(e.model, e.action, e.suggestedAction, DatasetStore.picture(e), purpose, e.chosen);
    }

    /**
     * After a clean-up: every file it carried out (deleted, made smaller or kept, reviewed by you) is your decision, changed
     * or not, and so are the pictures under "Everything else" you looked at and left. Every picture goes into the dataset, noted
     * whether you decided on it on purpose or scrolled past; which ones the model learns from is up to Dataset.learns. It trains
     * when there are enough. The only place where choices in the
     * plan become rows, so one you undo before the clean-up leaves nothing behind.
     */
    static void learnFrom(Context c, Collection<FinalPlan.Entry> done) { learnFrom(c, done, false, false, null); }

    /**
     * notice: these come from a notification: you decided on each of them yourself. only: what you looked at in the plan stays
     * for the next clean-up. only without notice: a clean-up of the plan is caught up on after the app was closed. Then a "keep" of yours whose
     * mark is gone but that never became a row comes along, as no later clean-up would bring it. then (main thread, usually a moment later): the rows are in the dataset and on their way to the
     * phone's storage, so what is written after it can rely on them; it runs in any case, also when there is nothing to learn.
     */
    static void learnFrom(Context c, Collection<FinalPlan.Entry> done, boolean notice, boolean only, final Runnable then) {
        List<String> rest = new ArrayList<String>();
        List<FinalPlan.Entry> left = new ArrayList<FinalPlan.Entry>(), kept = new ArrayList<FinalPlan.Entry>();
        if (!only) for (FinalPlan.Entry e : entries(c)) {
            if (!com.storageplanner.core.ReviewPlan.planned(e) && !e.settled && Reviews.is(c, e)) {
                rest.add(e.file.rel);
                if (DatasetStore.picture(e)) (Reviews.decided(c, e) ? kept : left).add(e);       // you said "keep" yourself, or only looked at it
            }
        } else if (!notice) for (FinalPlan.Entry e : entries(c)) {
            if (e.chosen && FinalPlan.KEEP.equals(e.action) && !e.settled && DatasetStore.picture(e) && !Reviews.is(c, e) && DatasetStore.get(c).get(e.file.rel) == null) kept.add(e);
        }
        if (learning(c) && Session.tags() != null && Session.result != null) {
            List<Choice> own = new ArrayList<Choice>(), seen = new ArrayList<Choice>();
            int pictures = 0;
            for (FinalPlan.Entry e : done) {
                if (DatasetStore.picture(e)) pictures++;
                boolean purpose = notice || Reviews.decided(c, e);
                Dataset.State s = stateFor(e, purpose);
                if (s != null) own.add(new Choice(c, e, purpose ? Dataset.YOU : Dataset.SEEN, s));
            }
            for (FinalPlan.Entry e : kept) own.add(new Choice(c, e, Dataset.YOU, stateFor(e, true)));
            for (FinalPlan.Entry e : left) seen.add(new Choice(c, e, Dataset.SEEN, stateFor(e, false)));
            TrainedModel.count(c, done);
            keep(c.getApplicationContext(), own, seen, pictures, rest.size(), then);
        } else if (then != null) then.run();
        Reviews.forget(c, rest);                                     // they have said what they had to say
    }

    /** Works out the tags of a clean-up's choices in the background (thousands of files), adds them to the dataset, and trains if it is time. */
    private static void keep(final Context c, final List<Choice> own, final List<Choice> seen, final int pictures, final int looked, final Runnable then) {
        final Tags.Context ctx = Session.tags();
        final com.storageplanner.core.RuleSet rules = RulesStore.get(c);
        final long now = Session.result.now, when = System.currentTimeMillis();
        final int gen = DatasetStore.generation;
        new Thread(new Runnable() {
            public void run() {
                final Map<Dataset.Row, Dataset.State> o = new LinkedHashMap<Dataset.Row, Dataset.State>(), s = new LinkedHashMap<Dataset.Row, Dataset.State>();
                try {
                    for (Choice x : own) o.put(x.row(rules, ctx, now, when), x.state);
                    for (Choice x : seen) s.put(x.row(rules, ctx, now, when), x.state);
                } catch (Throwable t) { android.util.Log.e("StoragePlanner", "Clean-up: some choices could not be kept to learn from", t); }
                final long ms = System.currentTimeMillis() - when;
                MAIN.post(new Runnable() { public void run() {
                    if (gen != DatasetStore.generation || !learning(c)) { if (then != null) then.run(); return; }       // forgotten or switched off meanwhile
                    long t0 = System.currentTimeMillis();
                    Dataset d = DatasetStore.get(c);
                    int n = d.addCleanup(o, s, pictures, new java.util.Random());
                    DatasetStore.saveNow(c);
                    android.util.Log.i("StoragePlanner", "Clean-up: " + n + " new choices to learn from (" + o.size() + " of its files kept as rows, " + s.size() + " of " + looked
                            + " you looked at and left); " + d.counts() + "; tags " + ms + " ms, added in " + (System.currentTimeMillis() - t0) + " ms");
                    if (then != null) then.run();
                    TrainedModel.train(c, false, null);
                } });
            }
        }, "clean-up choices").start();
    }

    // ---- the trained model (TrainedModel): what it says for each picture, worked out off the main thread
    private static java.util.Map<String, com.storageplanner.core.TasteModel.Says> said;
    private static Object saidFor;                        // the UnitBuilder those answers belong to
    private static com.storageplanner.core.TasteModel saidModel, saying;   // the model they came from; the one being worked out

    /** What the model says, by path; null while it is being worked out (the plan is rebuilt when it is ready) or off. */
    static java.util.Map<String, com.storageplanner.core.TasteModel.Says> modelSays(Context ctx) {
        final Context c = ctx.getApplicationContext();
        final com.storageplanner.core.TasteModel m = TrainedModel.use(c) ? TrainedModel.get(c) : null;
        if (m == null || !Session.hasResults()) return null;
        if (said != null && saidFor == Session.ub && saidModel == m) return said;
        if (saying == m) return null;
        final Tags.Context ctx2 = Session.tags();
        if (ctx2 == null) return null;
        saying = m;
        final Object ub = Session.ub;
        final java.util.List<FileItem> files = new ArrayList<FileItem>(Session.result.files);
        final long now = Session.result.now;
        new Thread(new Runnable() {
            public void run() {
                long t0 = System.currentTimeMillis();
                java.util.Map<String, com.storageplanner.core.TasteModel.Says> r = null;
                try { r = com.storageplanner.core.TasteModel.sayAll(m, files, ctx2, now); }
                catch (Throwable t) { android.util.Log.w("StoragePlanner", "Trained model: could not work out its answers", t); }
                final java.util.Map<String, com.storageplanner.core.TasteModel.Says> fr = r;
                final long ms = System.currentTimeMillis() - t0;
                MAIN.post(new Runnable() {
                    public void run() {
                        if (saying == m) saying = null;
                        com.storageplanner.core.TasteModel now2 = TrainedModel.use(c) ? TrainedModel.get(c) : null;
                        if (fr == null || ub != Session.ub || now2 != m) return;   // the plan or the model changed meanwhile
                        said = fr; saidFor = ub; saidModel = m;
                        android.util.Log.i("StoragePlanner", "Trained model: " + fr.size() + " pictures in " + ms + " ms");
                        invalidate();
                        MainActivity.planChanged();
                    }
                });
            }
        }, "model-says").start();
        return null;
    }

    /** A new model, or its switch changed: work its answers out again. */
    static void modelChanged(Context c) { said = null; saidFor = null; saidModel = null; saying = null; invalidate(); MainActivity.planChanged(); }

    // ---- saving: on the app's one writer thread (Saver), one save a moment after the changes stop, written to a temp file and renamed
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    /** AtomicFile, as the other stores: a crash mid-write leaves the previous file intact. False when it could not be written. */
    static boolean writeAtomic(File f, String text) {
        android.util.AtomicFile af = new android.util.AtomicFile(f);
        FileOutputStream o = null;
        try {
            o = af.startWrite();
            o.write(text.getBytes(UTF8));
            af.finishWrite(o);
            return true;
        } catch (Throwable t) {
            if (o != null) af.failWrite(o);
            return false;
        }
    }

    static String readAtomic(File f) {
        try { return new String(new android.util.AtomicFile(f).readFully(), UTF8); } catch (Throwable t) { return ""; }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, 0); }

    // ---- analysis settings (shown on the Settings page)
    /** Analyse at most this many pictures, the newest (0 = all). */
    static int maxPictures(Context c) { return prefs(c).getInt("max_pictures", 0); }

    static void setMaxPictures(Context c, int n) { prefs(c).edit().putInt("max_pictures", Math.max(0, n)).apply(); }

    /** Leave out pictures smaller than this, in KB (0 = none). */
    static int minPictureKb(Context c) { return prefs(c).getInt("min_picture_kb", 0); }

    static void setMinPictureKb(Context c, int kb) { prefs(c).edit().putInt("min_picture_kb", Math.max(0, kb)).apply(); }

    /** PDFs smaller than this, in KB, are not drawn or read: their name alone decides (0 = read them all). */
    static int minPdfKb(Context c) { return prefs(c).getInt("min_pdf_kb", 100); }

    static void setMinPdfKb(Context c, int kb) { prefs(c).edit().putInt("min_pdf_kb", Math.max(0, kb)).apply(); }

    static boolean measure(Context c) { return prefs(c).getBoolean("measure", true); }

    static void setMeasure(Context c, boolean on) { prefs(c).edit().putBoolean("measure", on).apply(); }

    // ---- files
    private static void save(Context c) {
        final File f = new File(c.getFilesDir(), FILE);
        changes++;
        final Map<String, String> copy = new LinkedHashMap<String, String>(choices(c));
        choicesNow = copy;
        Saver.run(new Runnable() { public void run() { writeAtomic(f, FinalPlan.toText(copy)); } });
    }

    /** Files with this final action, for the Recycle bin. */
    static List<FileItem> files(Context c, String action) {
        List<FileItem> l = new ArrayList<FileItem>();
        for (FinalPlan.Entry e : entries(c)) if (action.equals(e.action)) l.add(e.file);
        return l;
    }
}
