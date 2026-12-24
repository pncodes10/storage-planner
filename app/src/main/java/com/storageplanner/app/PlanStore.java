package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.storageplanner.core.AppPlan;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Decisions;
import com.storageplanner.core.Later;
import com.storageplanner.core.Learner;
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
            Learner l = learning(c) ? learner(c) : null;
            java.util.Map<String, com.storageplanner.core.TasteModel.Says> said = modelSays(c);
            entries = FinalPlan.build(Session.result.files, Session.unitById, choices(c), Session.kept, Session.accepted, l, l == null ? null : FEATURES, said, settled(c));
            if (said != null) {
                int m = 0; for (FinalPlan.Entry e : entries) if (e.byModel) m++;
                android.util.Log.i("StoragePlanner", "Trained model: answers for " + said.size() + " pictures; changed " + m + " suggestions");
            }
            Later days = later(c);
            if (days.size() > 0) for (FinalPlan.Entry e : entries) e.later = days.day(e.file);
            builtFor = Session.ub;
            builtLearned = l == null ? -1 : l.trainedVersion();
            if (l != null && l.trainedVersion() != l.version()) trainLater(c);
            int n = 0;
            for (FinalPlan.Entry e : entries) if (e.learned != null) n++;
            if (l != null) android.util.Log.i("StoragePlanner", "Learner: " + l.size() + " examples, " + l.corrections() + " changes; changed " + n + " suggestions");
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

    /** Sets the action of these entries: your choice. It is saved, counts as reviewed, and the learner learns from it. */
    static void set(Context c, Collection<FinalPlan.Entry> l, String action) {
        Map<String, String> m = choices(c);
        boolean learn = learning(c);
        List<FinalPlan.Entry> done = new ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : l) {
            if (!FinalPlan.possible(e, action)) continue;
            FinalPlan.set(e, action);
            e.chosen = true;
            e.settled = false;
            e.learned = null;
            m.put(e.file.rel, action);
            done.add(e);
            if (learn) teach(c, e, action, Learner.EXPLICIT);
            decide(c, e, action, Decisions.YOU, true);
        }
        dropLater(c, done);
        save(c);
        if (learn) saveLearner(c);
        saveDecisions(c);
        Reviews.mark(c, done);
    }

    /**
     * Undo of {@link #set}: puts files back to the choice they had (rel -> action; null = no choice, so the plan's own
     * suggestion applies again). What the learner learned from the choice stays (it is one example among many).
     */
    static void restoreChoices(Context c, Map<String, String> before) {
        Map<String, String> m = choices(c);
        for (Map.Entry<String, String> e : before.entrySet()) {
            if (e.getValue() == null) m.remove(e.getKey()); else m.put(e.getKey(), e.getValue());
        }
        entries = null; byRel = null;
        save(c);
    }

    /** The plan cannot be changed while a clean-up carries it out; shown when a change is asked for then. */
    static boolean locked() { return CleanupRun.busy(); }
    static String lockedText() {
        return CleanupRun.waiting() ? "Finish your clean-up on Home first, then change the plan."
                : "A clean-up is running. You can change the plan when it is done.";
    }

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
     * Forgets files that are gone (moved to the Recycle bin). The learner keeps their examples: your decision on them
     * still says what you want (dropping them would leave only the files you kept, and bias it toward keeping).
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

    static void invalidate() { entries = null; byRel = null; }

    // ---- learning from your changes (core/Learner): files/learner.tsv
    private static final String LEARN_FILE = "learner.tsv";
    private static Learner learner;
    private static int builtLearned = -1;

    static final Learner.Features FEATURES = new Learner.Features() {
        public String[] of(FinalPlan.Entry e) {
            Tags.Context ctx = Session.tags();
            if (ctx == null) return new String[0];
            return Learner.features(Tags.of(e.file, ctx, Session.result.now));
        }
    };

    /** The learner (main thread only); its weights are trained off the main thread (trainLater). */
    static Learner learner(Context c) {
        if (learner == null) {
            File f = new File(c.getFilesDir(), LEARN_FILE);
            learner = Learner.fromText(readAtomic(f));
        }
        return learner;
    }

    static boolean learning(Context c) { return prefs(c).getBoolean("learning", true); }

    static void setLearning(Context c, boolean on) { prefs(c).edit().putBoolean("learning", on).apply(); invalidate(); }

    /** Forgets everything learned; the plan goes back to the rules' suggestions (your choices stay). */
    static void forgetLearned(Context c) { learner(c).clear(); saveLearner(c); invalidate(); }

    /** Hands everything that waits for its delay to the writer now (the app goes to the background, or restarts). */
    static void flush() {
        if (pendingDecisionsSave != null) { MAIN.removeCallbacks(pendingDecisionsSave); pendingDecisionsSave.run(); }
        if (pendingLearnerSave != null) { MAIN.removeCallbacks(pendingLearnerSave); pendingLearnerSave.run(); }
        Reviews.flush();                                                  // choices and settled files are handed over at once
    }

    private static void teach(Context c, FinalPlan.Entry e, String action, double weight) {
        if (FinalPlan.KEEP.equals(e.suggestedAction) || Session.tags() == null) return;
        learner(c).record(e.file.rel, action, weight, e.suggestedAction, e.reason(), FEATURES.of(e));
    }

    /**
     * After a clean-up: what it carried out (files deleted, made smaller or kept, reviewed by you) and the files under
     * "Everything else" you looked at and left. For the trained model (Decisions), a picture you saw and left is your
     * decision: weight SEEN where the model was unsure or said otherwise, SEEN_SURE where it already said the same and was
     * sure. Not the pictures the model or the learner changed: keeping those would teach the model its own answers. For the
     * learner, files left as the rules suggested teach that the rules were right.
     */
    static void learnFrom(Context c, Collection<FinalPlan.Entry> done) { learnFrom(c, done, false); }

    /** notice: these come from a notification: you decided on each of them yourself, and what you looked at in the plan stays for the next clean-up. */
    static void learnFrom(Context c, Collection<FinalPlan.Entry> done, boolean notice) {
        com.storageplanner.core.TasteModel m = TrainedModel.use(c) ? TrainedModel.get(c) : null;
        List<FinalPlan.Entry> all = new ArrayList<FinalPlan.Entry>(done);
        List<String> rest = new ArrayList<String>();
        if (!notice) for (FinalPlan.Entry e : entries(c))
            if (!com.storageplanner.core.ReviewPlan.planned(e) && !e.settled && Reviews.is(c, e)) { all.add(e); rest.add(e.file.rel); }
        int k = 0, sure = 0, n = 0;
        boolean learn = learning(c);
        for (FinalPlan.Entry e : all) {
            if (notice) {
                if (decide(c, e, e.action, Decisions.YOU, true)) k++;
                if (learn) teach(c, e, e.action, Learner.EXPLICIT);
                continue;
            }
            if (e.chosen || e.byModel || e.learned != null) continue;
            boolean agreedSure = m != null && e.model != null && e.model.action.equals(e.action) && e.model.p >= m.threshold;
            if (k < 5000 && decide(c, e, e.action, agreedSure ? Decisions.SEEN_SURE : Decisions.SEEN, false)) { k++; if (agreedSure) sure++; }
            if (learn && n < 2000 && !FinalPlan.KEEP.equals(e.suggestedAction)) { teach(c, e, e.suggestedAction, Learner.IMPLICIT); n++; }
        }
        saveDecisions(c);
        if (learn) saveLearner(c);
        Reviews.forget(c, rest);                                     // they have said what they had to say
        android.util.Log.i("StoragePlanner", "Clean-up: learned from " + k + " pictures you saw (" + sure + " the model was already sure of) and " + n + " agreements");
        if (TrainedModel.use(c)) TrainedModel.train(c, false, null);
    }

    /**
     * Review plan calls this when it shows: applies weights trained since the plan was built (only to files you did not
     * choose yourself), and starts training if the examples changed.
     */
    static void relearn(Context c) {
        if (!learning(c)) return;
        Learner l = learner(c);
        if (l.trainedVersion() != l.version()) trainLater(c);
        if (entries != null && l.trainedVersion() != builtLearned) invalidate();
    }

    // ---- your decisions on pictures, as training data for the trained model (core/Decisions): files/decisions.tsv
    private static final String DECISIONS_FILE = "decisions.tsv";
    private static Decisions decisions;
    private static Runnable pendingDecisionsSave;

    static Decisions decisions(Context c) {
        if (decisions == null) decisions = Decisions.fromText(readAtomic(new File(c.getFilesDir(), DECISIONS_FILE)));
        return decisions;
    }

    private static boolean decide(Context c, FinalPlan.Entry e, String action, double weight, boolean you) {
        if (Session.tags() == null || Session.result == null || !com.storageplanner.core.Tags.IMAGE.equals(com.storageplanner.core.Tags.kind(e.file))) return false;
        return decisions(c).record(e.file, action, weight, you, e.suggestedAction, e.reason(), FEATURES.of(e), System.currentTimeMillis());
    }

    private static void saveDecisions(final Context c) {
        if (pendingDecisionsSave != null) MAIN.removeCallbacks(pendingDecisionsSave);
        pendingDecisionsSave = new Runnable() {
            public void run() {
                pendingDecisionsSave = null;
                final Decisions copy = decisions(c).copy();           // the text is made off the main thread (thousands of pictures)
                final File f = new File(c.getFilesDir(), DECISIONS_FILE);
                Saver.run(new Runnable() { public void run() { writeAtomic(f, copy.toText()); } });
            }
        };
        MAIN.postDelayed(pendingDecisionsSave, 1500);
    }

    /** Saves your decisions on pictures as a CSV in Download/StoragePlanner, for training the model; says what it did. */
    static String exportDecisions(Context c) {
        Decisions d = decisions(c);
        if (d.size() == 0) return "No decisions on pictures yet: change some in your plan, or clean up after looking through the pictures.";
        try {
            File dir = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "StoragePlanner");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("cannot create " + dir);
            String name = "plan-decisions-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(new java.util.Date()) + ".csv";
            FileOutputStream out = new FileOutputStream(new File(dir, name));
            try { out.write(d.csv().getBytes(UTF8)); } finally { out.close(); }
            return "Saved " + d.size() + " pictures (" + d.yours() + " you decided, " + (d.size() - d.yours()) + " you looked at and left) to Download/StoragePlanner/" + name;
        } catch (Throwable t) {
            return "Could not save: " + t.getMessage();
        }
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

    private static boolean training;

    /**
     * Trains a copy of the examples on a background thread; when done, the overview (if showing) picks up the new
     * weights. Training 5,000 examples takes about half a second on a desktop, longer on a phone: never on the main thread.
     */
    static void trainLater(Context ctx) {
        if (training) return;
        final Context c = ctx.getApplicationContext();
        training = true;
        final Learner.Snapshot snap = learner(c).snapshot();
        Saver.run(new Runnable() {
            public void run() {
                long t0 = System.currentTimeMillis();
                snap.train();
                final long ms = System.currentTimeMillis() - t0;
                MAIN.post(new Runnable() {
                    public void run() {
                        training = false;
                        boolean current = learner(c).adopt(snap);
                        android.util.Log.i("StoragePlanner", "Learner: trained " + learner(c).size() + " examples in " + ms + " ms");
                        if (!current) { trainLater(c); return; }
                        MainActivity m = MainActivity.current;
                        if (m != null && (m.showing(PlanScreen.class))) MainActivity.planChanged();
                    }
                });
            }
        });
    }

    // ---- saving: on the app's one writer thread (Saver), one save a moment after the changes stop, written to a temp file and renamed
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static Runnable pendingLearnerSave;

    private static void saveLearner(final Context c) {
        if (pendingLearnerSave != null) MAIN.removeCallbacks(pendingLearnerSave);
        pendingLearnerSave = new Runnable() {
            public void run() {
                pendingLearnerSave = null;
                final String text = learner(c).toText();
                final File f = new File(c.getFilesDir(), LEARN_FILE);
                Saver.run(new Runnable() { public void run() { writeAtomic(f, text); } });
            }
        };
        MAIN.postDelayed(pendingLearnerSave, 1500);
    }

    /** AtomicFile, as the other stores: a crash mid-write leaves the previous file intact. */
    static void writeAtomic(File f, String text) {
        android.util.AtomicFile af = new android.util.AtomicFile(f);
        FileOutputStream o = null;
        try {
            o = af.startWrite();
            o.write(text.getBytes(UTF8));
            af.finishWrite(o);
        } catch (Throwable t) {
            if (o != null) af.failWrite(o);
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
