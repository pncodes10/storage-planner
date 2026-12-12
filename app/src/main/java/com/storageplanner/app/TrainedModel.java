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
 * training pictures plus every picture you reviewed (your plan decisions and Train the model labels) train a new model in
 * the background. It is kept in files/taste-model-phone.tsv and used instead of the published one only when it does at
 * least as well on your pictures (TasteTrainer's gate). A newer published model replaces it (and the phone trains again
 * on top of it); "Use the published model" goes back.
 */
final class TrainedModel {
    private TrainedModel() {}

    static final String TAG = "StoragePlanner";
    private static TasteModel model;
    private static boolean loaded;
    static String status = "";

    static final String PHONE_FILE = "taste-model-phone.tsv";
    private static TasteModel published;
    private static AtomicFile file(Context c) { return new AtomicFile(new File(c.getFilesDir(), Updater.MODEL_FILE)); }
    private static AtomicFile phoneFile(Context c) { return new AtomicFile(new File(c.getFilesDir(), PHONE_FILE)); }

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
    static void setUse(Context c, boolean on) { prefs(c).edit().putBoolean("use", on).apply(); PlanStore.modelChanged(c); }

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("trained_model", Context.MODE_PRIVATE); }

    interface Done { void done(String message); }

    /** Looks for a newer model on GitHub and installs it; manual = the Settings button (says the result in any case). */
    static void check(Context ctx, final boolean manual, final Done done) {
        final Context c = ctx.getApplicationContext();
        if (Updater.modelBusy()) { if (done != null) done.done("Already checking."); return; }
        status = "Checking for a new model…";
        Updater.checkModel(version(c), new Updater.ModelListener() {
            public void done(String text, int v, String error) {
                String msg;
                if (error != null) msg = manual ? error : "";
                else if (text == null) msg = version(c) == 0 ? "No trained model is published yet." : "You have the latest model (version " + version(c) + ").";
                else {
                    try {
                        TasteModel m = TasteModel.parse(text);
                        if (m.version != v) throw new Exception("it says version " + m.version + ", the release is " + v);
                        save(c, text);
                        phoneFile(c).delete();                       // trained on the old model's data: train again on the new one
                        model = m; published = m; loaded = true;
                        msg = "New model installed: version " + m.version + ", from " + m.examples + " labelled pictures.";
                        Log.i(TAG, "Trained model: installed version " + m.version + " (" + m.size() + " tags, threshold " + m.threshold + ")");
                        LabLog.line(c, "--- " + LabLog.now() + "  Trained model version " + m.version + " installed (" + m.examples + " pictures, "
                                + m.size() + " tags, cross-validated " + Math.round(m.accuracy * 100) + "% against the rules' " + Math.round(m.rulesAccuracy * 100) + "%)");
                        PlanStore.modelChanged(c);
                        if (!m.data.isEmpty()) train(c, false, null);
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
        final java.util.List<TasteTrainer.Row> rows = TasteTrainer.base(pub);        // on the main thread: a snapshot
        int mine = 0;
        for (TasteTrainer.Row r : PlanStore.decisions(c).rows()) { rows.add(r); mine++; }
        TrainSet ts = TrainRun.set;
        if (ts != null) for (java.util.Map.Entry<String, String> e : ts.labels.entrySet()) {
            TrainSet.Row r = ts.rows.get(e.getKey());
            if (r != null && r.tags != null) { rows.add(new TasteTrainer.Row(e.getValue(), 1.0, r.tags, true)); mine++; }
        }
        if (mine < TasteTrainer.MIN_MINE) {
            String msg = "Review at least " + TasteTrainer.MIN_MINE + " pictures in your plan first (" + mine + " so far): the phone trains on the pictures you reviewed.";
            if (manual) trainStatus = msg;
            if (done != null) done.done(manual ? msg : "");
            return;
        }
        training = true;
        trainStatus = "Training on " + mine + " pictures you reviewed…";
        MainActivity.planChanged();
        final String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
        final int n = mine;
        new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                long t0 = System.currentTimeMillis();
                TasteTrainer.Result r = null; Throwable err = null;
                TasteModel m = null;
                try {
                    r = TasteTrainer.train(rows, pub, pub.version, today, null);
                    if (r.text != null) m = TasteModel.parse(r.text);
                } catch (Throwable t) { err = t; }
                final long ms = System.currentTimeMillis() - t0;
                final TasteTrainer.Result fr = r; final Throwable fe = err; final TasteModel fm = m;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        training = false;
                        String msg;
                        if (fe != null || fr == null) {
                            msg = "Training failed: " + (fe == null ? "no result" : fe.getMessage());
                            LabLog.error(c, "Trained model: training on this phone", fe);
                        } else if (fm != null) {
                            try { saveTo(phoneFile(c), fr.text); } catch (Exception e) { Log.w(TAG, "Trained model: could not save", e); }
                            model = fm;
                            msg = String.format(java.util.Locale.US, "Trained on %d pictures you reviewed: on them it is right %.0f%% of the time, "
                                    + "the published model %.0f%%. Now in use.", n, 100 * fr.mineNew, 100 * fr.mineOld);
                            PlanStore.modelChanged(c);
                        } else msg = "Trained on " + n + " pictures you reviewed, but kept the " + (onPhone(c) ? "current" : "published") + " model: " + fr.why + ".";
                        trainStatus = msg;
                        if (fr != null) LabLog.line(c, "--- " + LabLog.now() + String.format(java.util.Locale.US,
                                "  Trained model on this phone (%d ms): %d pictures, %d reviewed by you; L2 %s, temperature %.1f, delete threshold %.2f, "
                                + "cross-validated %.1f%%; on your pictures new %.1f%% vs published %.1f%%, deletes %d right %d -> %s",
                                ms, fr.rows, fr.mine, fr.l2, fr.temperature, fr.threshold, 100 * fr.cvAccuracy, 100 * fr.mineNew, 100 * fr.mineOld,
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
