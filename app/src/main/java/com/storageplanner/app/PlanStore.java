package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Decisions;
import com.storageplanner.core.Learner;
import com.storageplanner.core.Tags;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Your final plan on this phone: the action you chose for each file (files/finalplan.tsv, one "action<TAB>path" a line)
 * and whether the plan is finalized (preferences). The entries are built from the last analysis in Session and rebuilt
 * when it changes. Main thread only; files are written on a background thread.
 */
final class PlanStore {
    private PlanStore() {}

    private static final String FILE = "finalplan.tsv", PREFS = "finalplan";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static Map<String, String> choices;
    private static List<FinalPlan.Entry> entries;
    private static Object builtFor;                       // the UnitBuilder the entries were built from

    static Map<String, String> choices(Context c) {
        if (choices == null) choices = FinalPlan.fromText(read(new File(c.getFilesDir(), FILE)));
        return choices;
    }

    private static Map<String, FinalPlan.Entry> byRel;

    /** The plan of the last analysis (empty without one). */
    static List<FinalPlan.Entry> entries(Context c) {
        if (!Session.hasResults()) return new ArrayList<FinalPlan.Entry>();
        if (entries == null || builtFor != Session.ub) {
            // a finalized plan never changes by what was learned since
            Learner l = learning(c) && finalized(c) == 0 ? learner(c) : null;
            java.util.Map<String, com.storageplanner.core.TasteModel.Says> said = finalized(c) == 0 ? modelSays(c) : null;
            entries = FinalPlan.build(Session.result.files, Session.unitById, choices(c), Session.kept, Session.accepted, l, l == null ? null : FEATURES, said);
            if (said != null) {
                int m = 0; for (FinalPlan.Entry e : entries) if (e.byModel) m++;
                android.util.Log.i("StoragePlanner", "Trained model: answers for " + said.size() + " pictures; changed " + m + " suggestions");
            }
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

    /** Sets the final action of these entries (your choice) and saves; the learner learns from it. */
    static void set(Context c, Collection<FinalPlan.Entry> l, String action) { set(c, l, action, true); }

    /**
     * As above; teach false for actions the app takes itself (a file the clean-up could not make smaller is kept): those
     * are not your choices and must not teach the learner.
     */
    static void set(Context c, Collection<FinalPlan.Entry> l, String action, boolean teach) {
        Map<String, String> m = choices(c);
        boolean learn = teach && learning(c);
        for (FinalPlan.Entry e : l) {
            if (!FinalPlan.possible(e, action)) continue;
            FinalPlan.set(e, action);
            e.chosen = true;
            e.learned = null;
            m.put(e.file.rel, action);
            if (learn) teach(c, e, action, Learner.EXPLICIT);
            if (teach) decide(c, e, action, Decisions.YOU, true);
        }
        save(c);
        if (learn) saveLearner(c);
        if (teach) saveDecisions(c);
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

    /**
     * Forgets files that are gone (moved to the Recycle bin). The learner keeps their examples: your decision on them
     * still says what you want (dropping them would leave only the files you kept, and bias it toward keeping).
     */
    static void forget(Context c, Collection<String> rels) {
        Map<String, String> m = choices(c);
        for (String r : rels) m.remove(r);
        entries = null; byRel = null;
        save(c);
    }

    /** Starts over: every file back to what the rules suggest. */
    static void reset(Context c) {
        choices(c).clear();
        entries = null;
        prefs(c).edit().remove("finalized").apply();
        save(c);
    }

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

    // ---- the files you looked at in the plan since the last finalize (gallery: on screen about a second; card: shown):
    // only those teach at finalize. files/seen.txt, so that Android closing the app in between does not lose them.
    private static final String SEEN_FILE = "seen.txt";
    private static java.util.Set<String> seenFiles;
    private static Runnable pendingSeenSave;

    private static java.util.Set<String> seenFiles(Context c) {
        if (seenFiles == null) {
            seenFiles = new java.util.HashSet<String>();
            String t = readAtomic(new File(c.getFilesDir(), SEEN_FILE));
            if (t != null) for (String ln : t.split("\n")) if (!ln.isEmpty()) seenFiles.add(ln);
        }
        return seenFiles;
    }

    /** You looked at these files (main thread). */
    static void saw(final Context c, Collection<FinalPlan.Entry> l) {
        java.util.Set<String> s = seenFiles(c);
        boolean added = false;
        for (FinalPlan.Entry e : l) if (s.add(e.file.rel)) added = true;
        if (!added || pendingSeenSave != null) return;
        pendingSeenSave = new Runnable() {
            public void run() {
                pendingSeenSave = null;
                final java.util.List<String> copy = new ArrayList<String>(seenFiles(c));
                final File f = new File(c.getFilesDir(), SEEN_FILE);
                IO.execute(new Runnable() {
                    public void run() {
                        StringBuilder b = new StringBuilder();
                        for (String r : copy) if (r.indexOf('\n') < 0) b.append(r).append('\n');
                        writeAtomic(f, b.toString());
                    }
                });
            }
        };
        MAIN.postDelayed(pendingSeenSave, 2000);
    }

    /** The app goes to the background: writes now what was waiting for its delay (what you looked at, your decisions). */
    static void flush() {
        if (pendingSeenSave != null) { MAIN.removeCallbacks(pendingSeenSave); pendingSeenSave.run(); }
        if (pendingDecisionsSave != null) { MAIN.removeCallbacks(pendingDecisionsSave); pendingDecisionsSave.run(); }
    }

    /** Whether you looked at this file since the last finalize or new analysis. */
    static boolean seen(Context c, String rel) { return seenFiles(c).contains(rel); }

    /** How many files you looked at since the last finalize. */
    static int seenCount(Context c) { return seenFiles(c).size(); }

    /** Forgets what you looked at (after finalize). */
    static void clearSeen(Context c) {
        seenFiles(c).clear();
        if (pendingSeenSave != null) { MAIN.removeCallbacks(pendingSeenSave); pendingSeenSave = null; }
        final File f = new File(c.getFilesDir(), SEEN_FILE);
        IO.execute(new Runnable() { public void run() { writeAtomic(f, ""); } });
    }

    private static void teach(Context c, FinalPlan.Entry e, String action, double weight) {
        if (FinalPlan.KEEP.equals(e.suggestedAction) || Session.tags() == null) return;
        learner(c).record(e.file.rel, action, weight, e.suggestedAction, e.reason(), FEATURES.of(e));
    }

    /**
     * At finalize: the files you looked at and left. For the trained model (Decisions), a picture you saw and left is
     * your decision: weight SEEN where the model was unsure or said otherwise, SEEN_SURE where it already said the same
     * and was sure. Not the pictures the model or the learner changed: keeping those would teach the model its own
     * answers. For the learner, files left as the rules suggested teach that the rules were right.
     */
    private static void learnFromFinalize(Context c) {
        java.util.Set<String> seen = new java.util.HashSet<String>(seenFiles(c));
        clearSeen(c);
        prefs(c).edit().remove("seen_types").apply();                // before 3.13: by type
        if (Session.hasResults() && entries != null) {
            com.storageplanner.core.TasteModel m = TrainedModel.use(c) ? TrainedModel.get(c) : null;
            int k = 0, sure = 0;
            for (FinalPlan.Entry e : entries) {
                if (e.chosen || e.byModel || e.learned != null || !seen.contains(e.file.rel)) continue;
                boolean agreedSure = m != null && e.model != null && e.model.action.equals(e.action) && e.model.p >= m.threshold;
                if (decide(c, e, e.action, agreedSure ? Decisions.SEEN_SURE : Decisions.SEEN, false)) { k++; if (agreedSure) sure++; }
                if (k >= 5000) break;
            }
            saveDecisions(c);
            android.util.Log.i("StoragePlanner", "Decisions: finalize added " + k + " pictures you saw (" + sure + " the model was already sure of), of " + seen.size() + " files seen");
        }
        if (!learning(c) || !Session.hasResults() || entries == null) return;
        int n = 0;
        for (FinalPlan.Entry e : entries) {
            if (e.chosen || e.learned != null || e.byModel || FinalPlan.KEEP.equals(e.suggestedAction) || !seen.contains(e.file.rel)) continue;
            teach(c, e, e.suggestedAction, Learner.IMPLICIT);
            if (++n >= 2000) break;
        }
        saveLearner(c);
        android.util.Log.i("StoragePlanner", "Learner: finalize added " + n + " agreements");
    }

    /**
     * The overview calls this when it shows: applies weights trained since the plan was built (only a draft plan
     * changes, and only files you did not choose yourself), and starts training if the examples changed.
     */
    static void relearn(Context c) {
        if (!learning(c) || finalized(c) != 0) return;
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
                IO.execute(new Runnable() { public void run() { writeAtomic(f, copy.toText()); } });
            }
        };
        MAIN.postDelayed(pendingDecisionsSave, 1500);
    }

    /** Saves your decisions on pictures as a CSV in Download/StoragePlanner, for training the model; says what it did. */
    static String exportDecisions(Context c) {
        Decisions d = decisions(c);
        if (d.size() == 0) return "No decisions on pictures yet: change some in your plan, or finalize it after looking through the pictures.";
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
        IO.execute(new Runnable() {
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
                        if (m != null && (m.showing(PlanScreen.class) || m.showing(CleanupScreen.class))) MainActivity.planChanged();
                    }
                });
            }
        });
    }

    // ---- saving: one writer thread, one save a moment after the changes stop, written to a temp file and renamed
    private static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static Runnable pendingLearnerSave;

    private static void saveLearner(final Context c) {
        if (pendingLearnerSave != null) MAIN.removeCallbacks(pendingLearnerSave);
        pendingLearnerSave = new Runnable() {
            public void run() {
                pendingLearnerSave = null;
                final String text = learner(c).toText();
                final File f = new File(c.getFilesDir(), LEARN_FILE);
                IO.execute(new Runnable() { public void run() { writeAtomic(f, text); } });
            }
        };
        MAIN.postDelayed(pendingLearnerSave, 1500);
    }

    /** AtomicFile, as the other stores: a crash mid-write leaves the previous file intact. */
    private static void writeAtomic(File f, String text) {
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

    private static String readAtomic(File f) {
        try { return new String(new android.util.AtomicFile(f).readFully(), UTF8); } catch (Throwable t) { return ""; }
    }

    // ---- finalized
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, 0); }

    /** When the plan was finalized (ms), or 0 while it is a draft. */
    static long finalized(Context c) { return prefs(c).getLong("finalized", 0); }

    static void setFinalized(Context c, boolean on) {
        if (on && finalized(c) == 0) {
            learnFromFinalize(c);
            if (TrainedModel.use(c)) TrainedModel.train(c, false, null);   // the trained model learns from what you reviewed
        }
        if (!on) invalidate();                             // a draft again: what was learned meanwhile applies
        if (on) prefs(c).edit().putLong("finalized", System.currentTimeMillis()).apply();
        else prefs(c).edit().remove("finalized").apply();
    }

    // ---- developer mode and analysis settings (shown on the Settings page)
    static boolean developer(Context c) { return prefs(c).getBoolean("developer", false); }

    static void setDeveloper(Context c, boolean on) { prefs(c).edit().putBoolean("developer", on).apply(); }

    /** Used space to reach, in GB; default the 70-of-128 GB ratio of the phone. */
    static double targetGb(Context c) {
        float v = prefs(c).getFloat("target_gb", -1);
        if (v > 0) return v;
        long total = new AndroidPlatform(c).totalBytes();
        return Math.max(1, Math.round(total / 1e9 * 70.0 / 128.0));
    }

    static void setTargetGb(Context c, double gb) { prefs(c).edit().putFloat("target_gb", (float) gb).apply(); }

    /** Analyse at most this many pictures, the newest (0 = all). */
    static int maxPictures(Context c) { return prefs(c).getInt("max_pictures", 0); }

    static void setMaxPictures(Context c, int n) { prefs(c).edit().putInt("max_pictures", Math.max(0, n)).apply(); }

    /** Leave out pictures smaller than this, in KB (0 = none). */
    static int minPictureKb(Context c) { return prefs(c).getInt("min_picture_kb", 0); }

    static void setMinPictureKb(Context c, int kb) { prefs(c).edit().putInt("min_picture_kb", Math.max(0, kb)).apply(); }

    /** PDFs smaller than this, in KB, are not drawn or read: their name alone decides (0 = read them all). */
    static int minPdfKb(Context c) { return prefs(c).getInt("min_pdf_kb", 100); }

    static void setMinPdfKb(Context c, int kb) { prefs(c).edit().putInt("min_pdf_kb", Math.max(0, kb)).apply(); }

    /** A PDF this many MB or bigger is large: shrunk when it is a scan, suggested by what is in it (0 = none is large). */
    static int largePdfMb(Context c) { return prefs(c).getInt("large_pdf_mb", 10); }

    static void setLargePdfMb(Context c, int mb) {
        prefs(c).edit().putInt("large_pdf_mb", Math.max(0, mb)).apply();
        applyPdfLimits(c);
    }

    /** Hands the large-PDF size to the rules (Tags reads PdfCheck.largeBytes). */
    static void applyPdfLimits(Context c) {
        int mb = largePdfMb(c);
        com.storageplanner.core.PdfCheck.largeBytes = mb <= 0 ? Long.MAX_VALUE : mb * 1000L * 1000L;
    }

    static boolean measure(Context c) { return prefs(c).getBoolean("measure", true); }

    static void setMeasure(Context c, boolean on) { prefs(c).edit().putBoolean("measure", on).apply(); }

    // ---- files
    private static void save(Context c) {
        final File f = new File(c.getFilesDir(), FILE);
        final String text = FinalPlan.toText(new LinkedHashMap<String, String>(choices(c)));
        new Thread(new Runnable() {
            public void run() {
                synchronized (PlanStore.class) {
                    try {
                        FileOutputStream o = new FileOutputStream(f, false);
                        try { o.write(text.getBytes(UTF8)); } finally { o.close(); }
                    } catch (Throwable ignored) {}
                }
            }
        }, "save-plan").start();
    }

    private static String read(File f) {
        if (!f.exists()) return "";
        try {
            InputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[1 << 16]; int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                return new String(bo.toByteArray(), UTF8);
            } finally { in.close(); }
        } catch (Throwable t) { return ""; }
    }

    /** Files with this final action, for the Recycle bin. */
    static List<FileItem> files(Context c, String action) {
        List<FileItem> l = new ArrayList<FileItem>();
        for (FinalPlan.Entry e : entries(c)) if (action.equals(e.action)) l.add(e.file);
        return l;
    }
}
