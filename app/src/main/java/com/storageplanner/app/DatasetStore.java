package com.storageplanner.app;

import android.content.Context;

import com.storageplanner.core.Dataset;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.OldChoices;
import com.storageplanner.core.TrainSet;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * Your choices for the trained model on this phone (core/Dataset): files/dataset.tsv. Used on the main thread; read in the
 * background when the app starts, and there, once, made from what 4.6.1 kept (core/OldChoices). The first two of those files (decisions.tsv,
 * learner.tsv) are never changed again, only deleted by "Forget what it learned"; the third is the Train screen's own.
 */
final class DatasetStore {
    private DatasetStore() {}

    private static final String TAG = "StoragePlanner", FILE = "dataset.tsv", OLD_DECISIONS = "decisions.tsv", OLD_LEARNER = "learner.tsv";
    private static Dataset data;
    private static FutureTask<Dataset> loading;
    private static Runnable pendingSave;
    /** Goes up with every "Forget what it learned": choices still on their way then are not kept. */
    static int generation;
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Starts reading it, so that the first use does not wait; then trains if a round is due. */
    static void prepare(Context ctx) {
        if (data != null || loading != null) return;
        final Context c = ctx.getApplicationContext();
        loading = new FutureTask<Dataset>(new Callable<Dataset>() { public Dataset call() { return load(c); } });
        final FutureTask<Dataset> l = loading;
        new Thread(new Runnable() {
            public void run() {
                l.run();
                MAIN.post(new Runnable() { public void run() { TrainedModel.train(c, false, null); } });
            }
        }, "dataset").start();
    }

    /** The dataset (main thread); waits for it the first time. */
    static Dataset get(Context c) {
        if (data != null) return data;
        prepare(c);
        try { data = loading.get(); } catch (Exception e) { android.util.Log.e(TAG, "Dataset: could not be read", e); data = new Dataset(); }
        loading = null;
        return data;
    }

    private static Dataset load(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        String text = PlanStore.readAtomic(f);
        Dataset d = Dataset.fromText(text);
        if (d != null) return d;
        if (!text.isEmpty()) PlanStore.writeAtomic(new File(c.getFilesDir(), FILE + ".bad"), text);       // not a dataset: put aside, not lost
        OldChoices.Moved m = OldChoices.move(PlanStore.readAtomic(new File(c.getFilesDir(), OLD_DECISIONS)), PlanStore.readAtomic(new File(c.getFilesDir(), OLD_LEARNER)),
                TrainRun.savedLabels(c), TrainRun.savedLabelRows(c), new java.util.Random());
        String made = m.data.toText();
        PlanStore.writeAtomic(f, made);
        boolean same = made.equals(PlanStore.readAtomic(f));
        if (!same) new android.util.AtomicFile(f).delete();                  // made again from the old files at the next start
        LabLog.line(c, "--- " + LabLog.now() + "  Your choices for the trained model, made into one dataset: " + m.log + (same ? "" : " ! COULD NOT BE SAVED"));
        return m.data;
    }

    static void save(final Context c) {
        if (pendingSave != null) MAIN.removeCallbacks(pendingSave);
        pendingSave = new Runnable() {
            public void run() {
                pendingSave = null;
                final Dataset copy = get(c).copy();                       // the text is made off the main thread (thousands of pictures)
                final File f = new File(c.getFilesDir(), FILE);
                Saver.run(new Runnable() { public void run() { PlanStore.writeAtomic(f, copy.toText()); } });
            }
        };
        MAIN.postDelayed(pendingSave, 1500);
    }

    /** Without the delay: what is written after this (Saver, one thread) can rely on it. */
    static void saveNow(Context c) { save(c); flush(); }

    /** Hands what waits for its delay to the writer now. */
    static void flush() { if (pendingSave != null) { MAIN.removeCallbacks(pendingSave); pendingSave.run(); } }

    /** Train the model: labels whose pictures' tags are known become rows. */
    static void labels(Context c, Map<String, String> labels, Map<String, TrainSet.Row> rows) {
        if (!PlanStore.learning(c)) return;
        Dataset d = get(c);
        int n = 0;
        long now = System.currentTimeMillis();
        for (Map.Entry<String, String> e : labels.entrySet()) {
            TrainSet.Row r = rows.get(e.getKey());
            if (r != null && r.tags != null && d.label(TrainSet.datasetRow(e.getKey(), e.getValue(), r, now))) n++;
        }
        if (n == 0) return;
        save(c);
        TrainedModel.train(c, false, null);
    }

    /** Forgets every choice kept for the model, here and in what earlier versions kept, and the Train the model labels. */
    static void forget(final Context c) {
        generation++;
        Advice.forget(c);
        get(c).clear();
        saveNow(c);
        TrainRun.forgetLabels(c);
        final File dir = c.getFilesDir();
        Saver.run(new Runnable() { public void run() {
            new android.util.AtomicFile(new File(dir, OLD_DECISIONS)).delete();
            new android.util.AtomicFile(new File(dir, OLD_LEARNER)).delete();
        } });
    }

    /** Debug builds: saves the pictures' rows as a CSV in Download/StoragePlanner, for training on a computer; says what it did. */
    static String export(Context c) {
        if (!Dev.TOOLS) return "";
        Dataset d = get(c);
        if (d.size() == 0) return "No choices kept yet: clean up after looking through your plan, or label pictures in Train the model.";
        try { return "Saved " + d.counts() + " to Download/StoragePlanner/" + writeCsv("dataset", d.csv()); }
        catch (Throwable t) { return "Could not save: " + t.getMessage(); }
    }

    /** Writes Download/StoragePlanner/name-time.csv; returns the file's name. */
    static String writeCsv(String name, String csv) throws Exception {
        File dir = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "StoragePlanner");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("cannot create " + dir);
        String n = name + "-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(new java.util.Date()) + ".csv";
        FileOutputStream out = new FileOutputStream(new File(dir, n));
        try { out.write(csv.getBytes(StandardCharsets.UTF_8)); } finally { out.close(); }
        return n;
    }

    /** Pictures only: the model knows no other files. */
    static boolean picture(FinalPlan.Entry e) { return com.storageplanner.core.Tags.IMAGE.equals(e.type); }
}
