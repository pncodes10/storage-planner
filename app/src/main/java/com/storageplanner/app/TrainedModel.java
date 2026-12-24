package com.storageplanner.app;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import com.storageplanner.core.TasteModel;
import com.storageplanner.core.TasteTrainer;
import com.storageplanner.core.TrainSet;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The trained model on this phone (core/TasteModel): downloaded from this project's GitHub releases (model-N, see
 * Updater.checkModel) when the app starts and from Settings, checked (checksum, then its own check answers) and kept in
 * files/taste-model.tsv. Settings can switch its suggestions off. Main thread.
 *
 * Trained on this phone (core/TasteTrainer): after you finalize a plan, and from Settings, the published model's own
 * training pictures plus every picture you reviewed (your plan decisions, the pictures you looked at and left, and your
 * Train the model labels, read from their files) train a new model in the background. It is kept in
 * files/taste-model-phone.tsv and used instead of the published one only when it does at least as well on your own
 * decisions (TasteTrainer's gate). A newer published model replaces it (and the phone trains again on top of it, when
 * the model is switched on); "Use the published model" goes back. A training that finishes after either of those is
 * thrown away (generation).
 */
final class TrainedModel {
    private TrainedModel() {}

    static final String TAG = "StoragePlanner";
    private static TasteModel model;
    private static boolean loaded;
    static String status = "";

    static final String PHONE_FILE = "taste-model-phone.tsv";
    private static TasteModel published;
    /** Changes whenever the published model or the choice of model changes: a training started before is not used. */
    private static int generation;
    /** Debug builds: a model file loaded from the phone (Settings > Developer), and what the phone trained on top of it. */
    private static final String LOADED_FILE = "taste-model-loaded.tsv", LOADED_PHONE_FILE = "taste-model-loaded-phone.tsv";

    /** Debug builds: a loaded model file is used instead of the published one, which stays as it is next to it. */
    static boolean fromFile(Context c) { return Dev.TOOLS && new File(c.getFilesDir(), LOADED_FILE).isFile(); }

    private static AtomicFile file(Context c) { return new AtomicFile(new File(c.getFilesDir(), fromFile(c) ? LOADED_FILE : Updater.MODEL_FILE)); }
    private static AtomicFile phoneFile(Context c) { return new AtomicFile(new File(c.getFilesDir(), fromFile(c) ? LOADED_PHONE_FILE : PHONE_FILE)); }

    /** Debug builds: tries a model file before it is published (its own check answers must be right); says what happened. */
    static String load(Context c, String text) {
        if (!Dev.TOOLS) return "";
        if (training) return "The model is being trained. Try again in a moment.";
        TasteModel m;
        try { m = TasteModel.parse(text); } catch (Exception e) { return "Not a usable model file (" + e.getMessage() + ")."; }
        try { saveTo(new AtomicFile(new File(c.getFilesDir(), LOADED_FILE)), text); } catch (Exception e) { return "Could not save the model file (" + e.getMessage() + ")."; }
        new AtomicFile(new File(c.getFilesDir(), LOADED_PHONE_FILE)).delete();
        changed(c);
        return "Loaded: version " + m.version + ", from " + m.examples + " labelled pictures.";
    }

    /** Debug builds: back to the published model (and what the phone trained on it), which were never touched. */
    static String unload(Context c) {
        if (!Dev.TOOLS) return "";
        if (training) return "The model is being trained. Try again in a moment.";
        new AtomicFile(new File(c.getFilesDir(), LOADED_FILE)).delete();
        new AtomicFile(new File(c.getFilesDir(), LOADED_PHONE_FILE)).delete();
        changed(c);
        return "The loaded model was removed.";
    }

    private static void changed(Context c) { generation++; loaded = false; model = null; published = null; trainStatus = ""; status = ""; PlanStore.modelChanged(c); }

    /** The model in use: the one trained on this phone when there is one for the published version, else the published one; null when none. */
    static TasteModel get(Context c) {
        if (!loaded) {
            loaded = true;
            try { published = TasteModel.parse(new String(file(c).readFully(), StandardCharsets.UTF_8)); }
            catch (java.io.FileNotFoundException e) { published = null; }
            catch (Throwable t) { published = null; Log.w(TAG, "Trained model: the saved file is not usable", t); }
            model = published;
            if (published != null) {
                try {
                    TasteModel p = TasteModel.parse(new String(phoneFile(c).readFully(), StandardCharsets.UTF_8));
                    if (p.version == published.version && p.phoneRows > 0) model = p; else phoneFile(c).delete();
                } catch (java.io.FileNotFoundException ignored) {
                } catch (Throwable t) { phoneFile(c).delete(); Log.w(TAG, "Trained model: the phone-trained file is not usable", t); }
            }
        }
        return model;
    }

    /** The published model (as downloaded), or null. */
    static TasteModel published(Context c) { get(c); return published; }

    /** True when the model in use was trained on this phone. */
    static boolean onPhone(Context c) { TasteModel m = get(c); return m != null && m != published; }

    static int version(Context c) { TasteModel m = get(c); return m == null ? 0 : m.version; }

    static boolean use(Context c) { return prefs(c).getBoolean("use", true); }
    static void setUse(Context c, boolean on) { prefs(c).edit().putBoolean("use", on).apply(); generation++; PlanStore.modelChanged(c); }

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("trained_model", Context.MODE_PRIVATE); }

    interface Done { void done(String message); }

    /** Looks for a newer model on GitHub and installs it; manual = the Settings button (says the result in any case). */
    static void check(Context ctx, final boolean manual, final Done done) {
        final Context c = ctx.getApplicationContext();
        if (Updater.modelBusy()) { if (done != null) done.done("Already checking."); return; }
        if (fromFile(c)) { if (done != null) done.done(manual ? "A model loaded from a file is in use. Remove it first (Developer)." : ""); return; }
        status = "Checking for a new model…";
        Updater.checkModel(version(c), new Updater.ModelListener() {
            public void done(String text, int v, String error) {
                String msg;
                if (fromFile(c)) msg = "";                             // a model file was loaded meanwhile: it stays
                else if (error != null) msg = manual ? error : "";
                else if (text == null) msg = version(c) == 0 ? "No trained model is published yet." : "You have the latest model (version " + version(c) + ").";
                else {
                    try {
                        TasteModel m = TasteModel.parse(text);
                        if (m.version != v) throw new Exception("it says version " + m.version + ", the release is " + v);
                        save(c, text);
                        phoneFile(c).delete();                       // trained on the old model's data: train again on the new one
                        model = m; published = m; loaded = true; generation++;
                        msg = "New model installed: version " + m.version + ", from " + m.examples + " labelled pictures.";
                        Log.i(TAG, "Trained model: installed version " + m.version + " (" + m.size() + " tags, threshold " + m.threshold + ")");
                        LabLog.line(c, "--- " + LabLog.now() + "  Trained model version " + m.version + " installed (" + m.examples + " pictures, "
                                + m.size() + " tags; " + accuracyText(m) + ")");
                        PlanStore.modelChanged(c);
                        if (!m.data.isEmpty() && use(c)) train(c, false, null);
                    } catch (Throwable t) {
                        msg = "The downloaded model was not used (" + t.getMessage() + ").";
                        Log.w(TAG, "Trained model: refused", t);
                    }
                }
                status = msg;
                if (done != null) done.done(msg);
            }
        });
    }

    /** "on 333 of your labelled pictures it said delete or keep right 71% of the time, the rules 45%" (or the older models' wording). */
    static String accuracyText(TasteModel m) {
        if (m.accuracyOf > 0) return String.format(java.util.Locale.US, "on %d of your own labelled pictures it said delete or keep right %d%% of the time, the rules %d%%",
                m.accuracyOf, Math.round(m.accuracy * 100), Math.round(m.rulesAccuracy * 100));
        return String.format(java.util.Locale.US, "cross-validated: %d%% right, %d%% right on delete or not", Math.round(m.accuracy * 100), Math.round(m.rulesAccuracy * 100));
    }

    // ------------------------------------------------------------------ training on this phone

    private static boolean training;
    static String trainStatus = "";

    static boolean training() { return training; }

    /**
     * Trains a new model on the published model's training pictures and every picture you reviewed, in the background;
     * keeps it only when TasteTrainer says it is at least as good on your pictures. manual: the Settings button (says
     * the result in any case).
     */
    static void train(Context ctx, final boolean manual, final Done done) {
        final Context c = ctx.getApplicationContext();
        final TasteModel pub = published(c);
        if (training) { if (done != null) done.done("Already training."); return; }
        if (pub == null || pub.data.isEmpty()) {
            String msg = pub == null ? "No trained model is downloaded yet." : "This model has no training pictures to learn again from: check for a new model.";
            if (manual) trainStatus = msg;
            if (done != null) done.done(manual ? msg : "");
            return;
        }
        // on the main thread, a snapshot: the starting data, your plan decisions, the Train labels the Train screen has
        final java.util.List<TasteTrainer.Row> rows = TasteTrainer.base(pub);
        rows.addAll(PlanStore.decisions(c).rows());
        final java.util.List<TasteTrainer.Row> shown = new java.util.ArrayList<TasteTrainer.Row>();
        TrainSet ts = TrainRun.set;
        if (ts != null) for (java.util.Map.Entry<String, String> e : ts.labels.entrySet()) {
            TrainSet.Row r = ts.rows.get(e.getKey());
            if (r != null && r.tags != null) shown.add(new TasteTrainer.Row(e.getValue(), 1.0, r.tags, true, true, TrainSet.id(e.getKey()), r.rules));
        }
        training = true;
        trainStatus = "Training on the pictures you reviewed…";
        MainActivity.planChanged();
        final String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
        final int gen = generation;
        new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                long t0 = System.currentTimeMillis();
                TasteTrainer.Result r = null; Throwable err = null;
                TasteModel m = null;
                try {
                    rows.addAll(TrainRun.trainingRows(c));          // your Train labels from their files (also when the screen was never opened)
                    rows.addAll(shown);                             // and what the screen has that is not saved yet (one row per picture: TasteTrainer)
                    r = TasteTrainer.train(rows, pub, pub.version, today, null);
                    if (r.text != null) m = TasteModel.parse(r.text);
                } catch (Throwable t) { err = t; }
                final long ms = System.currentTimeMillis() - t0;
                final TasteTrainer.Result fr = r; final Throwable fe = err; final TasteModel fm = m;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        training = false;
                        String msg;
                        if (gen != generation) {
                            msg = "A new model came while training: the training was not used.";
                            Log.i(TAG, "Trained model: " + msg);
                            trainStatus = msg;
                            MainActivity.planChanged();
                            if (done != null) done.done(manual ? msg : "");
                            if (use(c) && published != null && !published.data.isEmpty()) train(c, false, null);   // again, on the new one
                            return;
                        }
                        if (fe != null || fr == null) {
                            msg = "Training failed: " + (fe == null ? "no result" : fe.getMessage());
                            LabLog.error(c, "Trained model: training on this phone", fe);
                        } else if (fm != null) {
                            try { saveTo(phoneFile(c), fr.text); } catch (Exception e) { Log.w(TAG, "Trained model: could not save", e); }
                            model = fm;
                            msg = String.format(java.util.Locale.US, "Trained on %d pictures you reviewed. On %d you decided yourself (and the published model "
                                    + "had not learned from) it said delete or keep right %.0f%% of the time, the published model %.0f%%, the rules %.0f%%. Now in use.",
                                    fr.mine, fr.tested, 100 * fr.mineNew, 100 * fr.mineOld, 100 * fr.mineRules);
                            PlanStore.modelChanged(c);
                        } else msg = "Trained on " + fr.mine + " pictures you reviewed, but kept the " + (onPhone(c) ? "current" : "published") + " model: " + fr.why + ".";
                        trainStatus = msg;
                        if (fr != null) LabLog.line(c, "--- " + LabLog.now() + String.format(java.util.Locale.US,
                                "  Trained model on this phone (%d ms): %d pictures, %d reviewed by you (%d your own decisions, seen ones weighted x%.2f); "
                                + "L2 %s, temperature %.1f, delete threshold %.2f, protect %.2f, cross-validated %.1f%%; on %d of your decisions new %.1f%% "
                                + "vs published %.1f%% vs rules %.1f%%, deletes %d right %d -> %s",
                                ms, fr.rows, fr.mine, fr.explicit, fr.seenScale, fr.l2, fr.temperature, fr.threshold, fr.protect, 100 * fr.cvAccuracy,
                                fr.tested, 100 * fr.mineNew, 100 * fr.mineOld, 100 * fr.mineRules,
                                fr.mineDeletes, fr.mineDeletesRight, fm != null ? "in use" : "not used (" + fr.why + ")"));
                        Log.i(TAG, "Trained model: phone training " + msg);
                        MainActivity.planChanged();
                        if (done != null) done.done(manual || fm != null ? msg : "");
                    }
                });
            }
        }, "model-train").start();
    }

    /** Back to the published model: forgets the one trained on this phone. */
    static void usePublished(Context c) {
        generation++;
        phoneFile(c).delete();
        model = published(c);
        trainStatus = "Using the published model again.";
        PlanStore.modelChanged(c);
    }

    private static void saveTo(AtomicFile af, String text) throws Exception {
        FileOutputStream o = null;
        try { o = af.startWrite(); o.write(text.getBytes(StandardCharsets.UTF_8)); af.finishWrite(o); }
        catch (Exception e) { if (o != null) af.failWrite(o); throw e; }
    }

    private static void save(Context c, String text) throws Exception {
        AtomicFile af = file(c);
        FileOutputStream o = null;
        try { o = af.startWrite(); o.write(text.getBytes(StandardCharsets.UTF_8)); af.finishWrite(o); }
        catch (Exception e) { if (o != null) af.failWrite(o); throw e; }
    }
}
