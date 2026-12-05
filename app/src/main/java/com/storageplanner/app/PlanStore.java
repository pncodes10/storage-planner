package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.FileItem;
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
        if (appContext == null) appContext = c.getApplicationContext();
        if (choices == null) choices = FinalPlan.fromText(read(new File(c.getFilesDir(), FILE)));
        return choices;
    }

    private static Map<String, FinalPlan.Entry> byRel;

    /** The plan of the last analysis (empty without one). */
    static List<FinalPlan.Entry> entries(Context c) {
        if (!Session.hasResults()) return new ArrayList<FinalPlan.Entry>();
        if (entries == null || builtFor != Session.ub) {
            Learner l = learning(c) ? learner(c) : null;
            entries = FinalPlan.build(Session.result.files, Session.unitById, choices(c), Session.kept, Session.accepted, l, l == null ? null : FEATURES);
            builtFor = Session.ub;
            builtLearned = l == null ? -1 : l.version();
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

    /** Sets the final action of these entries (your choice) and saves. */
    static void set(Context c, Collection<FinalPlan.Entry> l, String action) {
        Map<String, String> m = choices(c);
        boolean learn = learning(c);
        for (FinalPlan.Entry e : l) {
            if (!FinalPlan.possible(e, action)) continue;
            FinalPlan.set(e, action);
            e.chosen = true;
            e.learned = null;
            m.put(e.file.rel, action);
            if (learn) teach(e, action, Learner.EXPLICIT);
        }
        save(c);
        if (learn) saveLearner(c);
    }

    /** Forgets files that are gone (moved to the Recycle bin). */
    static void forget(Context c, Collection<String> rels) {
        Map<String, String> m = choices(c);
        for (String r : rels) { m.remove(r); learner(c).forget(r); }
        saveLearner(c);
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
    /** File types whose plan screen you opened since the last finalize: only their untouched files teach at finalize. */
    private static final java.util.Set<String> seen = new java.util.HashSet<String>();

    static final Learner.Features FEATURES = new Learner.Features() {
        public String[] of(FinalPlan.Entry e) {
            Tags.Context ctx = Session.tags();
            if (ctx == null) return new String[0];
            return Learner.features(e, Tags.of(e.file, ctx, Session.result.now));
        }
    };

    static Learner learner(Context c) {
        if (learner == null) learner = Learner.fromText(read(new File(c.getFilesDir(), LEARN_FILE)));
        return learner;
    }

    static boolean learning(Context c) { return prefs(c).getBoolean("learning", true); }

    static void setLearning(Context c, boolean on) { prefs(c).edit().putBoolean("learning", on).apply(); invalidate(); }

    /** Forgets everything learned; the plan goes back to the rules' suggestions (your choices stay). */
    static void forgetLearned(Context c) { learner(c).clear(); saveLearner(c); invalidate(); }

    static void markSeen(String type) { seen.add(type); }

    private static Context appContext;

    private static void teach(FinalPlan.Entry e, String action, double weight) {
        if (appContext == null || FinalPlan.KEEP.equals(e.suggestedAction) || Session.tags() == null) return;
        learner(appContext).record(e.file.rel, action, weight, e.suggestedAction, e.reason(), FEATURES.of(e));
    }

    /** At finalize: files you left as the rules suggested, in the types you looked at, teach that the rules were right. */
    private static void learnFromFinalize(Context c) {
        if (!learning(c) || !Session.hasResults() || entries == null) { seen.clear(); return; }
        int n = 0;
        for (FinalPlan.Entry e : entries) {
            if (e.chosen || e.learned != null || FinalPlan.KEEP.equals(e.suggestedAction) || !seen.contains(e.type)) continue;
            teach(e, e.suggestedAction, Learner.IMPLICIT);
            if (++n >= 2000) break;
        }
        seen.clear();
        saveLearner(c);
        android.util.Log.i("StoragePlanner", "Learner: finalize added " + n + " agreements");
    }

    /**
     * Applies what was learned since the plan was built (the overview calls it when it shows): only a draft plan
     * changes, and only files you did not choose yourself.
     */
    static void relearn(Context c) {
        if (entries == null || finalized(c) != 0) return;
        int v = learning(c) ? learner(c).version() : -1;
        if (v != builtLearned) invalidate();
    }

    private static void saveLearner(Context c) {
        final File f = new File(c.getFilesDir(), LEARN_FILE);
        final String text = learner(c).toText();
        new Thread(new Runnable() {
            public void run() {
                synchronized (PlanStore.class) {
                    try {
                        FileOutputStream o = new FileOutputStream(f, false);
                        try { o.write(text.getBytes(UTF8)); } finally { o.close(); }
                    } catch (Throwable ignored) {}
                }
            }
        }, "save-learner").start();
    }

    // ---- finalized
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, 0); }

    /** When the plan was finalized (ms), or 0 while it is a draft. */
    static long finalized(Context c) { return prefs(c).getLong("finalized", 0); }

    static void setFinalized(Context c, boolean on) {
        if (on && finalized(c) == 0) learnFromFinalize(c);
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
