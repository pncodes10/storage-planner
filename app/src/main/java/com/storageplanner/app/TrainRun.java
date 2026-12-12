package com.storageplanner.app;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import com.storageplanner.core.Estimates;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.ResultStore;
import com.storageplanner.core.Sample;
import com.storageplanner.core.Scanner;
import com.storageplanner.core.Tags;
import com.storageplanner.core.TrainSet;
import com.storageplanner.core.Unit;
import com.storageplanner.core.UnitBuilder;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Train the model": picks the pictures (TrainSet), analyses them on a background thread with the normal analysis
 * (limited to those pictures; it never touches your plan or your saved results), and keeps the labels. Each picture's
 * tags are ready as soon as its batch is analysed. What is analysed is saved now and then, so after a restart the
 * analysis carries on instead of starting again.
 *
 * Files (app storage): train_files.tsv (the pictures), train_labels.tsv (your labels), train_results.bin (the analysis).
 */
final class TrainRun {
    private TrainRun() {}

    static final String TAG = "StoragePlanner";
    private static final String FILES = "train_files.tsv", LABELS = "train_labels.tsv", RESULTS = "train_results.bin", ROWS = "train_rows.tsv";
    /** Worker thread: every analysed picture's row, as saved in ROWS (for the phone's trainer). */
    private static Map<String, TrainSet.Row> savedRows;

    /** Main thread reads; the worker writes. */
    static volatile boolean running, cancelled, loaded;
    static volatile String stage = "";
    static volatile String message;
    /** Main thread only after load. */
    static TrainSet set;

    interface Listener { void changed(); }
    static Listener listener;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();

    private static void post(final Runnable r) { AnalysisState.UI.post(r); }
    private static void changed() { post(new Runnable() { public void run() { if (listener != null) listener.changed(); } }); }

    /** Main thread: loads the set (or picks a new one) and starts the analysis of what is not analysed yet. */
    static void open(final Context c) {
        final Context app = c.getApplicationContext();
        if (loaded) { if (!running && set != null && set.analysed() < set.files.size()) start(app); return; }
        if (running) return;
        running = true; cancelled = false; stage = "Getting ready"; message = null;
        changed();
        WORKER.execute(new Runnable() { public void run() {
            TrainSet s = null;
            try {
                s = TrainSet.fromText(read(app, FILES), read(app, LABELS));
                if (s == null) {
                    stage = "Listing your pictures";
                    changed();
                    AndroidPlatform pf = new AndroidPlatform(app);
                    Map<String, List<FileItem>> by;
                    try { by = Sample.list(pf, new LinkedHashSet<String>(java.util.Arrays.asList(Sample.SOURCES)), progress()); }
                    finally { pf.close(); }
                    s = TrainSet.pick(by, TrainSet.SIZE);
                    write(app, FILES, s.filesText());
                    LabLog.line(app, "\n--- " + LabLog.now() + "  Train the model: picked " + s.files.size() + " pictures (" + s.limit().describe() + ")");
                }
                // pictures analysed before (by an earlier start)
                ResultStore.Saved prev = loadResults(app);
                if (prev != null) { Map<String, TrainSet.Row> pr = rows(app, prev.result); s.rows.putAll(pr); saveRows(app, pr); }
            } catch (Throwable t) {
                Log.e(TAG, "Train: could not get ready", t);
                LabLog.error(app, "Train the model", t);
                message = "Could not get the pictures ready: " + t;
            }
            final TrainSet fs = s;
            post(new Runnable() { public void run() {
                set = fs; loaded = fs != null; running = false;
                if (listener != null) listener.changed();
                if (fs != null && fs.analysed() < fs.files.size()) start(app);
            } });
        } });
    }

    /** Main thread: analyse the pictures not analysed yet. */
    static void start(final Context app) {
        if (running || set == null) return;
        if (AnalysisState.running) { message = "Waiting: your storage analysis is running. Labelling works meanwhile; come back here when it is done."; changed(); return; }
        if (!AndroidPlatform.hasFilesAccess(app)) { message = "Allow access to files first (on the start screen)."; changed(); return; }
        running = true; cancelled = false; stage = "Starting"; message = null;
        final Sample.Limit limit = set.limit();
        changed();
        WORKER.execute(new Runnable() { public void run() {
            AndroidPlatform pf = new AndroidPlatform(app);
            final int sdk = pf.sdkInt();
            try {
                Scanner.Options opt = new Scanner.Options();
                Perf.apply(app, opt);
                opt.limit = limit; opt.sortPictures = true;
                // a thousand pictures: enough time for every stage (the normal analysis spreads them over several runs)
                opt.textBudgetMs = opt.sceneBudgetMs = opt.mirageBudgetMs = opt.videoBudgetMs = 3 * 60 * 60 * 1000L;
                // pictures already measured, by this or by your storage analysis, are not measured again
                opt.previous = new HashMap<String, FileItem>();
                ResultStore.Saved main = ResultFiles.load(app);
                if (main != null) for (FileItem f : main.result.files) opt.previous.put(f.rel, f);
                ResultStore.Saved mine = loadResults(app);
                if (mine != null) for (FileItem f : mine.result.files) if (!f.pending) opt.previous.put(f.rel, f);
                main = null; mine = null;
                opt.live = new Scanner.Live() {
                    long lastSave = System.currentTimeMillis();
                    public void looking(FileItem f) {}
                    public void checkpoint(Scanner.Result r, int fd, int ft, long bd, long bt) {
                        publish(app, r, sdk);
                        if (System.currentTimeMillis() - lastSave > 30000) { lastSave = System.currentTimeMillis(); saveResults(app, r, sdk); }
                    }
                };
                long t0 = System.currentTimeMillis();
                Scanner.Result r = Scanner.scan(pf, progress(), opt);
                if (r.prepared) { publish(app, r, sdk); saveResults(app, r, sdk); }
                int pend = 0; for (FileItem f : r.files) if (f.pending) pend++;
                message = cancelled ? "Paused. What is analysed is kept." : pend > 0 ? pend + " pictures could not be analysed this time." : null;
                LabLog.line(app, "--- " + LabLog.now() + "  Train the model: analysis " + (cancelled ? "paused" : "finished") + ", "
                        + (r.files.size() - pend) + " of " + r.files.size() + " pictures, " + (System.currentTimeMillis() - t0) / 1000 + " s");
            } catch (Throwable t) {
                Log.e(TAG, "Train: analysis failed", t);
                LabLog.error(app, "Train the model", t);
                message = "Analysis failed: " + t;
            } finally {
                pf.close();
                post(new Runnable() { public void run() { running = false; if (listener != null) listener.changed(); } });
            }
        } });
    }

    static void pause() { if (running) { cancelled = true; stage = "Pausing"; changed(); } }

    /** Worker thread: the tags of the pictures analysed so far, to the screen. */
    private static void publish(Context app, Scanner.Result r, int sdk) {
        final Map<String, TrainSet.Row> rows = rows(app, r, sdk);
        saveRows(app, rows);
        post(new Runnable() { public void run() { if (set != null) set.rows.putAll(rows); if (listener != null) listener.changed(); } });
    }

    private static Map<String, TrainSet.Row> rows(Context app, Scanner.Result r) { return rows(app, r, new AndroidPlatform(app).sdkInt()); }

    private static Map<String, TrainSet.Row> rows(Context app, Scanner.Result r, int sdk) {
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), sdk, RulesStore.get(app));
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        return TrainSet.rows(r, units, Tags.context(r, ub.det));
    }

    /** Worker thread: adds these to the saved rows (ROWS), so the phone's trainer has their tags without this screen. */
    private static void saveRows(final Context app, Map<String, TrainSet.Row> rows) {
        if (savedRows == null) savedRows = TrainSet.rowsFromText(read(app, ROWS));
        savedRows.putAll(rows);
        final String text = TrainSet.rowsText(savedRows);
        WRITER.execute(new Runnable() { public void run() { write(app, ROWS, text); } });
    }

    /**
     * Any thread but the main one: your labels with their pictures' tags, read from the files (the Train screen need
     * not be open), as training rows for the phone's trainer. Before 3.13 the tags were not saved: then they are worked
     * out once from the saved analysis.
     */
    static List<com.storageplanner.core.TasteTrainer.Row> trainingRows(Context app) {
        String labels = read(app, LABELS);
        if (labels == null || labels.isEmpty()) return new java.util.ArrayList<com.storageplanner.core.TasteTrainer.Row>();
        String text = read(app, ROWS);
        Map<String, TrainSet.Row> rows = TrainSet.rowsFromText(text);
        if (text == null) {
            ResultStore.Saved prev = loadResults(app);
            if (prev != null) {
                rows = rows(app, prev.result);
                final String t = TrainSet.rowsText(rows);
                final Context c = app;
                WRITER.execute(new Runnable() { public void run() { if (read(c, ROWS) == null) write(c, ROWS, t); } });
            }
        }
        return TrainSet.trainingRows(labels, rows);
    }

    private static Scanner.Progress progress() {
        return new Scanner.Progress() {
            long last;
            public void update(String s, int done, int total) {
                stage = total > 0 ? s + "  " + done + " of " + total : s;
                long now = System.currentTimeMillis();
                if (now - last > 500) { last = now; changed(); }
            }
            public boolean cancelled() { return cancelled; }
        };
    }

    // ------------------------------------------------------------------ labels and the CSV (main thread)

    static void label(Context c, String rel, String action) {
        if (set == null) return;
        set.labels.remove(rel);                     // a changed label moves to the end, as it was given last
        set.labels.put(rel, action);
        final Context app = c.getApplicationContext();
        final String text = set.labelsText();
        WRITER.execute(new Runnable() { public void run() { write(app, LABELS, text); } });
    }

    /** Writes Download/StoragePlanner/training-<time>.csv; returns the message to show. */
    static String exportCsv() {
        if (set == null) return "Nothing to save yet.";
        int labelled = set.labelled(), ready = set.ready();
        if (labelled == 0) return "Label some pictures first.";
        if (ready == 0) return "Still waiting for the analysis: none of the " + labelled + " pictures you labelled is analysed yet.";
        try {
            File dir = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "StoragePlanner");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("cannot create " + dir);
            String name = "training-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(new java.util.Date()) + ".csv";
            FileOutputStream out = new FileOutputStream(new File(dir, name));
            try { out.write(set.csv().getBytes(StandardCharsets.UTF_8)); } finally { out.close(); }
            return "Saved " + ready + " labelled pictures to Download/StoragePlanner/" + name
                    + (ready < labelled ? ". " + (labelled - ready) + " more you labelled are still being analysed and are not in it yet." : ".");
        } catch (Throwable t) {
            return "Could not save: " + t.getMessage();
        }
    }

    // ------------------------------------------------------------------ files

    private static AtomicFile file(Context c, String name) { return new AtomicFile(new File(c.getFilesDir(), name)); }

    static String read(Context c, String name) {
        try { return new String(file(c, name).readFully(), StandardCharsets.UTF_8); } catch (Throwable t) { return null; }
    }

    static void write(Context c, String name, String text) {
        AtomicFile af = file(c, name);
        FileOutputStream fos = null;
        try { fos = af.startWrite(); fos.write(text.getBytes(StandardCharsets.UTF_8)); af.finishWrite(fos); }
        catch (Throwable t) { if (fos != null) af.failWrite(fos); Log.w(TAG, "Train: could not save " + name, t); }
    }

    private static ResultStore.Saved loadResults(Context c) {
        FileInputStream in = null;
        try { in = file(c, RESULTS).openRead(); return ResultStore.tryRead(in); }
        catch (Throwable t) { return null; }
        finally { if (in != null) try { in.close(); } catch (Throwable ignored) {} }
    }

    private static void saveResults(Context c, Scanner.Result r, int sdk) {
        ResultStore.Saved s = new ResultStore.Saved();
        s.result = r; s.est = new Estimates(); s.sdk = sdk; s.mode = Session.mode;
        AtomicFile af = file(c, RESULTS);
        FileOutputStream fos = null;
        try {
            fos = af.startWrite();
            BufferedOutputStream out = new BufferedOutputStream(fos, 1 << 16);
            ResultStore.write(out, s);
            out.flush();
            af.finishWrite(fos);
        } catch (Throwable t) { if (fos != null) af.failWrite(fos); Log.w(TAG, "Train: could not save the analysis", t); }
    }
}
