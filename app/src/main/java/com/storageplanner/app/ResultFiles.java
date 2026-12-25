package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;

import com.storageplanner.core.ResultStore;
import com.storageplanner.core.UnitBuilder;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * App-private persistence of the last results (getFilesDir()/last_results.bin, written through
 * AtomicFile so a crash mid-write leaves the previous file intact) and of the "analysis running" flag
 * used to detect a scan interrupted by process death. The format itself lives in core.ResultStore.
 */
final class ResultFiles {
    private ResultFiles() {}

    private static final String NAME = "last_results.bin";
    private static final Object LOCK = new Object();
    /** Main thread: results are being loaded from disk. */
    static boolean loading;
    /** Main thread: they were read once, whatever came of it. */
    static boolean tried;

    private static AtomicFile file(Context c) { return new AtomicFile(new File(c.getFilesDir(), NAME)); }

    static boolean exists(Context c) {
        return new File(c.getFilesDir(), NAME).exists() || new File(c.getFilesDir(), NAME + ".bak").exists();
    }

    /** The scan result the file on disk belongs to (guarded by LOCK). */
    private static Object current;

    /** Blocking write of a NEW analysis (call off the main thread). Never throws; returns false on failure. */
    static boolean save(Context c, ResultStore.Saved s) {
        synchronized (LOCK) {
            current = s.result;      // any pending re-save of older results is now stale
            return write(c, s);
        }
    }

    private static boolean write(Context c, ResultStore.Saved s) { return write(file(c), s); }

    /** Writes results in the same form to a file of their own (new shots, NewShots). */
    static boolean write(AtomicFile af, ResultStore.Saved s) {
        synchronized (LOCK) {
            FileOutputStream fos = null;
            try {
                fos = af.startWrite();
                BufferedOutputStream out = new BufferedOutputStream(fos, 1 << 16);
                ResultStore.write(out, s);
                out.flush();
                af.finishWrite(fos);
                return true;
            } catch (Throwable t) {
                if (fos != null) af.failWrite(fos);
                return false;
            }
        }
    }

    /** Blocking read (call off the main thread). Null if missing, unreadable or another format version. */
    static ResultStore.Saved load(Context c) {
        synchronized (LOCK) {
            ResultStore.Saved s = read(file(c));
            if (s != null) { current = s.result; prefs(c).edit().remove(REFUSED).apply(); }
            return s;
        }
    }

    /** A new analysis ended at once because the results are there but can't be read; the next one may replace them. */
    private static final String REFUSED = "unreadable";

    /** Whether an analysis was refused for that before; if not, the next time it was. Kept until the results can be read again. */
    static boolean refused(Context c) {
        if (prefs(c).getBoolean(REFUSED, false)) return true;
        prefs(c).edit().putBoolean(REFUSED, true).commit();
        return false;
    }

    static ResultStore.Saved read(AtomicFile af) {
        FileInputStream in = null;
        try {
            in = af.openRead();
            return ResultStore.tryRead(in);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Loads the saved results into Session, for the app or for the daily check, whichever comes first; the open app is told
     * when they are there (or could not be read). Main thread; nothing happens when they are loading already.
     */
    static void open(Context c) {
        if (loading) return;
        loading = true;
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                ResultStore.Saved s = load(app);
                UnitBuilder ub = null;
                final int rulesVersion = RulesStore.version();
                if (s != null) {
                    try { ub = new UnitBuilder(s.result, s.est, s.sdk, RulesStore.get(app)); } catch (Throwable t) { ub = null; }
                }
                final ResultStore.Saved fs = s; final UnitBuilder fub = ub;
                AnalysisState.UI.post(new Runnable() {
                    public void run() {
                        loading = false; tried = true;
                        if (fs != null && fub != null && !Session.hasResults()) {
                            try {
                                Session.set(fs.result, fub, fs.est, fs.appStats, fs.sdk);
                                if (RulesStore.version() != rulesVersion) Session.rebuild(app, null);    // the rules were saved while the results loaded
                            } catch (Throwable t) { Session.result = null; Session.ub = null; }
                        }
                        CleanupRun.goOn(app);
                        MainActivity.resultsLoaded();
                    }
                });
            }
        }, "load-results").start();
    }

    /** Removes the saved results (an analysis thrown away: the next one starts from the beginning). */
    static void delete(Context c) {
        synchronized (LOCK) {
            current = null;
            file(c).delete();
            prefs(c).edit().remove(REFUSED).apply();
        }
    }

    /** Main thread: snapshot Session and write it in the background (e.g. after the plan mode changed). */
    static void saveSessionAsync(Context c) {
        if (!Session.hasResults()) return;
        final ResultStore.Saved s = snapshot();
        final Context app = c.getApplicationContext();
        Saver.run(new Runnable() {
            public void run() { synchronized (LOCK) { if (s.result == current) write(app, s); } }
        });
    }

    static ResultStore.Saved snapshot() {
        ResultStore.Saved s = new ResultStore.Saved();
        s.result = Session.result; s.est = Session.est;
        s.appStats = Session.appStats; s.sdk = Session.sdk;
        return s;
    }

    // ---------------- "running" flag (survives process death)
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("analysis", Context.MODE_PRIVATE); }

    static void setRunning(Context c, boolean running) { prefs(c).edit().putBoolean("running", running).commit(); }

    /** True once if the flag says an analysis was running but none is (the process died mid-scan); clears it. */
    static boolean consumeInterrupted(Context c) {
        if (AnalysisState.running || !prefs(c).getBoolean("running", false)) return false;
        setRunning(c, false);
        return true;
    }
}
