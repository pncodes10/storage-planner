package com.storageplanner.app;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import com.storageplanner.core.TasteModel;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The trained model on this phone (core/TasteModel): downloaded from this project's GitHub releases (model-N, see
 * Updater.checkModel) when the app starts and from Settings, checked (checksum, then its own check answers) and kept in
 * files/taste-model.tsv. Settings can switch its suggestions off. Main thread.
 */
final class TrainedModel {
    private TrainedModel() {}

    static final String TAG = "StoragePlanner";
    private static TasteModel model;
    private static boolean loaded;
    static String status = "";

    private static AtomicFile file(Context c) { return new AtomicFile(new File(c.getFilesDir(), Updater.MODEL_FILE)); }

    /** The model, or null when none is downloaded (or it is unreadable). */
    static TasteModel get(Context c) {
        if (!loaded) {
            loaded = true;
            try { model = TasteModel.parse(new String(file(c).readFully(), StandardCharsets.UTF_8)); }
            catch (java.io.FileNotFoundException e) { model = null; }
            catch (Throwable t) { model = null; Log.w(TAG, "Trained model: the saved file is not usable", t); }
        }
        return model;
    }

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
                        model = m; loaded = true;
                        msg = "New model installed: version " + m.version + ", from " + m.examples + " labelled pictures.";
                        Log.i(TAG, "Trained model: installed version " + m.version + " (" + m.size() + " tags, threshold " + m.threshold + ")");
                        LabLog.line(c, "--- " + LabLog.now() + "  Trained model version " + m.version + " installed (" + m.examples + " pictures, "
                                + m.size() + " tags, cross-validated " + Math.round(m.accuracy * 100) + "% against the rules' " + Math.round(m.rulesAccuracy * 100) + "%)");
                        PlanStore.modelChanged(c);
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

    private static void save(Context c, String text) throws Exception {
        AtomicFile af = file(c);
        FileOutputStream o = null;
        try { o = af.startWrite(); o.write(text.getBytes(StandardCharsets.UTF_8)); af.finishWrite(o); }
        catch (Exception e) { if (o != null) af.failWrite(o); throw e; }
    }
}
