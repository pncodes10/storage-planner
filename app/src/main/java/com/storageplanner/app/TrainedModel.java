package com.storageplanner.app;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import com.storageplanner.core.Dataset;
import com.storageplanner.core.TasteModel;
import com.storageplanner.core.TasteTrainer;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * The trained model on this phone (core/TasteModel). The published one, the base, is downloaded from this project's GitHub
 * releases (model-N, see Updater.checkModel) when the app starts and from Settings, checked (checksum, then its own check
 * answers) and kept in files/model-base.tsv. With enough choices of yours (DatasetStore) the phone goes on from it
 * (core/TasteTrainer) and keeps what it learned in files/model-phone.tsv, which is used instead of the base when it did better on
 * choices it had not seen. A new base starts that again. Settings can switch its suggestions off, and the learning. Main thread.
 */
final class TrainedModel {
    private TrainedModel() {}

    static final String TAG = "StoragePlanner";
    private static final String BASE_FILE = "model-base.tsv", PHONE_FILE = "model-phone.tsv";
    /** Debug builds: a model file loaded from the phone (Settings > Developer), and what the phone trained on top of it. */
    private static final String LOADED_FILE = "model-loaded.tsv", LOADED_PHONE_FILE = "model-loaded-phone.tsv";
    /** What 4.6.1 and earlier kept: copies of a download and of what your choices gave. Deleted once a new base is safely saved. */
    private static final String[] OLD_FILES = {"taste-model.tsv", "taste-model-phone.tsv", "taste-model-loaded.tsv", "taste-model-loaded-phone.tsv"};
    /** Published models up to this one are in formats this app no longer reads. */
    private static final int LAST_OLD = 4;
    /** Debug builds: "Train now" needs only this many new choices. */
    static final int TRY_NOW = 10;

    private static TasteModel model, base;
    private static boolean loaded, training;
    static String status = "";
    /** Changes whenever the base, the choice of model or your data changes: a training started before is not used. */
    private static int generation;

    /** Debug builds: a loaded model file is used instead of the published one, which stays as it is next to it. */
    static boolean fromFile(Context c) { return Dev.TOOLS && new File(c.getFilesDir(), LOADED_FILE).isFile(); }

    private static AtomicFile file(Context c, String name) { return new AtomicFile(new File(c.getFilesDir(), name)); }
    private static AtomicFile baseFile(Context c) { return file(c, fromFile(c) ? LOADED_FILE : BASE_FILE); }
    private static AtomicFile phoneFile(Context c) { return file(c, fromFile(c) ? LOADED_PHONE_FILE : PHONE_FILE); }

    /** The model in use: the one trained on this phone when there is one, else the base; null when none is downloaded yet. */
    static TasteModel get(Context c) {
        if (!loaded) {
            loaded = true;
            base = read(baseFile(c));
            model = base == null ? null : read(phoneFile(c));
            if (model == null) model = base;
        }
        return model;
    }

    private static TasteModel read(AtomicFile f) {
        try { return TasteModel.parse(new String(f.readFully(), StandardCharsets.UTF_8)); }
        catch (java.io.FileNotFoundException e) { return null; }
        catch (Throwable t) { Log.w(TAG, "Trained model: a saved file is not usable", t); return null; }
    }

    /** The base (as downloaded), or null. */
    static TasteModel published(Context c) { get(c); return base; }

    /** True when the model in use was trained on this phone. */
    static boolean onPhone(Context c) { TasteModel m = get(c); return m != null && m != base; }

    static boolean use(Context c) { return prefs(c).getBoolean("use", true); }
    static void setUse(Context c, boolean on) { prefs(c).edit().putBoolean("use", on).apply(); PlanStore.modelChanged(c); if (on) train(c, false, null); }

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("trained_model", Context.MODE_PRIVATE); }

    interface Done { void done(String message); }

    // ------------------------------------------------------------------ how often "over 90% sure" is right (debug builds show it)

    static com.storageplanner.core.SureCount sureCount(Context c) { return com.storageplanner.core.SureCount.fromText(prefs(c).getString("sure_count", "")); }

    /** A clean-up's pictures, with what the model in use said for them (core/SureCount). */
    static void count(Context c, java.util.Collection<com.storageplanner.core.FinalPlan.Entry> done) {
        TasteModel m = use(c) ? get(c) : null;
        if (m == null) return;
        com.storageplanner.core.SureCount n = sureCount(c);
        for (com.storageplanner.core.FinalPlan.Entry e : done) if (e.model != null && e.model.from == m) n.add(e.model, e.action);
        if (n.size() == 0) return;
        prefs(c).edit().putString("sure_count", n.toText()).apply();
        LabLog.line(c, "--- " + LabLog.now() + "  Trained model version " + m.version + (m == base ? "" : ", trained on this phone") + ": " + n.words());
    }

    /** Another model from now on: its own count. */
    private static void countAgain(Context c) { prefs(c).edit().remove("sure_count").apply(); }

    /** Another base from now on: everything is read again and matched with your choices (train). */
    private static void changed(Context c) {
        generation++; loaded = false; model = base = null; status = "";
        countAgain(c);
        DatasetStore.get(c).matched(0);
        DatasetStore.save(c);
        PlanStore.modelChanged(c);
        train(c, false, null);
    }

    // ------------------------------------------------------------------ a model from a file (debug builds)

    /** Tries a model file before it is published (its own check answers must be right); says what happened. */
    static String load(Context c, String text) {
        if (!Dev.TOOLS) return "";
        if (training) return "The model is being trained. Try again in a moment.";
        TasteModel m;
        try { m = TasteModel.parse(text); } catch (Exception e) { return "Not a usable model file (" + e.getMessage() + ")."; }
        try { save(file(c, LOADED_FILE), text); } catch (Exception e) { return "Could not save the model file (" + e.getMessage() + ")."; }
        file(c, LOADED_PHONE_FILE).delete();
        changed(c);
        return "Loaded: version " + m.version + ", from " + m.examples + " labelled pictures.";
    }

    /** Back to the published model (and what the phone trained on it), which were never touched. */
    static String unload(Context c) {
        if (!Dev.TOOLS) return "";
        if (training) return "The model is being trained. Try again in a moment.";
        file(c, LOADED_FILE).delete();
        file(c, LOADED_PHONE_FILE).delete();
        changed(c);
        return "The loaded model was removed.";
    }

    // ------------------------------------------------------------------ a new base

    /** Looks for a newer model on GitHub and installs it; manual = the Settings button (says the result in any case). */
    static void check(Context ctx, final boolean manual, final Done done) {
        final Context c = ctx.getApplicationContext();
        if (Updater.modelBusy()) { if (done != null) done.done("Already checking."); return; }
        if (fromFile(c)) { if (done != null) done.done(manual ? "A model loaded from a file is in use. Remove it first (Developer)." : ""); return; }
        status = "Checking for a new model…";
        final TasteModel now = published(c);
        Updater.checkModel(now == null ? LAST_OLD : Math.max(LAST_OLD, now.version), new Updater.ModelListener() {
            public void done(String text, int v, String error) {
                String msg;
                if (fromFile(c)) msg = "";                             // a model file was loaded meanwhile: it stays
                else if (error != null) msg = manual ? error : "";
                else if (text == null) msg = published(c) == null ? "There is no trained model for this version of the app yet." : "You have the newest model.";
                else {
                    try {
                        TasteModel m = TasteModel.parse(text);
                        if (m.version != v) throw new Exception("it says version " + m.version + ", the release is " + v);
                        save(file(c, BASE_FILE), text);
                        if (read(file(c, BASE_FILE)) == null) throw new Exception("it could not be saved");
                        for (String old : OLD_FILES) file(c, old).delete();
                        msg = "New model installed.";
                        LabLog.line(c, "--- " + LabLog.now() + "  Trained model version " + m.version + " installed (" + m.examples + " pictures, " + m.size() + " tags; " + accuracyText(m) + ")");
                        changed(c);
                    } catch (Throwable t) {
                        msg = "The new model could not be used (" + t.getMessage() + ")." + (published(c) == null ? "" : " The one you have stays.");
                        Log.w(TAG, "Trained model: refused", t);
                    }
                }
                status = msg;
                if (done != null) done.done(msg);
            }
        });
    }

    /** "On 333 pictures it had never seen, it was right about delete or not 71 times out of 100, the rules alone 45 times." */
    static String accuracyText(TasteModel m) {
        return String.format(Locale.US, "On %d pictures it had never seen, it was right about delete or not %d times out of 100, the rules alone %d times.",
                m.accuracyOf, Math.round(m.accuracy * 100), Math.round(m.rulesAccuracy * 100));
    }

    /** What is in use, in a sentence for Settings. */
    static String inUse(Context c) {
        TasteModel m = get(c);
        if (m == null) return "Not downloaded yet. Your plan follows the rules.";
        if (!onPhone(c)) return use(c) ? "In use. It hasn't learned from your choices yet." : "Not in use. Your plan follows the rules.";
        return (use(c) ? "In use, trained" : "Not in use. Trained") + " on this phone on " + day(m.phoneTrained) + " with " + String.format(Locale.US, "%,d", m.phoneRows) + " of your choices.";
    }

    /** The same with version, date and test, for the info icon; null when there is no model. */
    static String details(Context c) {
        TasteModel m = get(c), b = published(c);
        if (m == null || b == null) return null;
        return "Version " + b.version + ", made on " + day(b.trained) + " from " + String.format(Locale.US, "%,d", b.examples) + " labelled pictures." + (b.accuracyOf > 0 ? "\n\n" + accuracyText(b) : "")
                + (m == b ? "" : "\n\nYour phone went on from there with your own choices, so it can be better on your pictures than this says.");
    }

    /** "24 Dec 2026" for "2026-12-24". */
    private static String day(String iso) {
        try { return Ui.date(new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso).getTime()); } catch (Exception e) { return iso; }
    }

    // ------------------------------------------------------------------ training on this phone

    static boolean training() { return training; }

    /** What the last training came to, in a sentence ("" = none yet), and its numbers for the info icon ("" for one before 4.6 was finished). */
    static String lastTraining(Context c) { return prefs(c).getString("last_training", ""); }
    static String lastNumbers(Context c) { return prefs(c).getString("last_training_numbers", ""); }

    /**
     * Trains in the background when there is something to do: a base your choices were not matched with yet, or enough new
     * choices for a round (Dataset.due). manual (debug builds): a round on TRY_NOW or more new choices, now.
     */
    static void train(Context ctx, boolean manual, Done done) { train(ctx, manual, false, done); }

    /** "Train it now" in Settings: a round like the automatic one, but on fewer new choices (Dataset.byHand). */
    static void byHand(Context c, Done done) { if (use(c) && PlanStore.learning(c) && DatasetStore.get(c).byHand()) train(c, false, true, done); }

    private static void train(Context ctx, final boolean manual, final boolean hand, final Done done) {
        final Context c = ctx.getApplicationContext();
        if (training) { if (done != null) done.done("Already training."); return; }
        if (!manual && (!use(c) || !PlanStore.learning(c))) return;
        final TasteModel b = published(c), before = get(c);
        if (b == null) { if (done != null) done.done("No trained model is downloaded yet."); return; }
        final Dataset d = DatasetStore.get(c);
        final boolean match = d.base() != b.version, phone = onPhone(c);
        final List<Dataset.Row> fresh = d.rows(Dataset.State.NEW), learned = d.rows(Dataset.State.LEARNED), held = d.rows(Dataset.State.HELD);
        if (!match && !d.due() && !hand && !(manual && Dev.TOOLS && fresh.size() >= TRY_NOW)) {
            if (done != null) done.done("Needs at least " + TRY_NOW + " new choices (has " + fresh.size() + ").");
            return;
        }
        if (!match || !phone) { learned.addAll(held); if (match) held.clear(); }     // held back for a model that is gone, or learned from in this round
        final boolean last = d.tried() && fresh.size() >= Dataset.LAST;
        training = true;
        MainActivity.planChanged();
        final String today = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
        final int gen = generation;
        new Thread(new Runnable() {
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                long t0 = System.currentTimeMillis();
                TasteTrainer.Result r = null; Throwable err = null;
                try {
                    java.util.Random rnd = new java.util.Random();
                    r = match ? TasteTrainer.newBase(b, phone ? before : null, learned, held, today, rnd) : TasteTrainer.round(b, before, learned, fresh, last, today, rnd);
                } catch (Throwable t) { err = t; }
                final long ms = System.currentTimeMillis() - t0;
                final TasteTrainer.Result fr = r; final Throwable fe = err;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() { public void run() { trained(c, b, match, hand, gen, fr, fe, ms, done); } });
            }
        }, "model-train").start();
    }

    /** Main thread: takes over what a training came to. */
    private static void trained(Context c, TasteModel b, boolean match, boolean hand, int gen, TasteTrainer.Result r, Throwable err, long ms, Done done) {
        training = false;
        if (gen != generation) {                                           // another base or a "forget" meanwhile: again, on what is there now
            if (done != null) done.done("Something changed while training: it was not used.");
            train(c, false, null);
            return;
        }
        Dataset d = DatasetStore.get(c);
        String msg;
        if (err != null) {
            msg = "Training failed: " + err.getMessage();
            LabLog.error(c, "Trained model: training on this phone", err);
        } else {
            boolean used = r != null && r.model != null;
            if (used) {
                try { save(phoneFile(c), r.text); }
                catch (Exception e) { if (done != null) done.done("The trained model could not be saved."); Log.w(TAG, "Trained model: could not save", e); return; }   // the rows wait: tried again later
                model = r.model;
                countAgain(c);
                d.learned(r.learned, r.held);                              // after the model is saved: rows never count as learned without one
            } else if (hand) d.notBetterByHand();
            else if (!match) d.notBetter();
            if (match) d.matched(b.version);
            DatasetStore.saveNow(c);                                       // right behind the model, so a cut can hardly come between them
            String words = r == null ? "" : TasteTrainer.words(r.last, match, used, d.needed());      // the same number as the line on new choices
            msg = r == null ? "" : words + " " + numbers(r);
            if (r != null) {
                prefs(c).edit().putString("last_training", words).putString("last_training_numbers", numbers(r)).apply();
                LabLog.line(c, "--- " + LabLog.now() + "  Trained model on this phone (" + ms + " ms, " + (match ? "new base version " + b.version : hand ? "started by hand" : r.last ? "second round" : "round") + "): "
                        + r.numbers() + " -> " + (used ? "in use" : "not used") + "; " + d.counts());
            }
            if (used) PlanStore.modelChanged(c);
        }
        MainActivity.planChanged();
        if (done != null) done.done(msg);
        if (err == null && (d.due() || d.base() != b.version)) train(c, false, null);        // more came in meanwhile, or 400 were there at once
    }

    static String numbers(TasteTrainer.Result r) {
        return "It learned from " + PlanScreen.count(r.learned.size(), "choice") + " of yours. Of " + r.of + " it hadn't seen, it was right about " + r.right + ", the one before about " + r.before + ".";
    }

    /** Forgets everything learned on this phone: your choices, what was trained from them, the Train the model labels. */
    static void forget(Context c) {
        generation++;
        file(c, PHONE_FILE).delete();
        file(c, LOADED_PHONE_FILE).delete();
        file(c, "taste-model-phone.tsv").delete();                         // 4.6.1's, when no new base came yet
        prefs(c).edit().remove("last_training").remove("last_training_numbers").apply();
        countAgain(c);
        DatasetStore.forget(c);
        loaded = false; model = base = null;
        PlanStore.modelChanged(c);
    }

    private static void save(AtomicFile af, String text) throws Exception {
        FileOutputStream o = null;
        try { o = af.startWrite(); o.write(text.getBytes(StandardCharsets.UTF_8)); af.finishWrite(o); }
        catch (Exception e) { if (o != null) af.failWrite(o); throw e; }
    }
}
