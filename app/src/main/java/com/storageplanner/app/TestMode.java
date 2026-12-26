package com.storageplanner.app;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Environment;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.TestFolder;

import java.io.File;
import java.util.TreeSet;
import java.util.Set;

/**
 * Test mode (debug builds only, Settings > Developer): the app works on a test folder with its own, separate data, so
 * every screen can be tried on a real phone, clean-up included, without touching the owner's files or decisions.
 *
 * - Files: the analysis sees only the test folder (core/TestFolder), as if it were a phone of its own, and a clean-up
 *   refuses any file outside it (TrashAction, CleanupRun).
 * - Data: every file the app keeps goes to files/testmode/ and every preference to one named test_*. That is done once,
 *   in the Context that the app, its activities and its services get, so no store needs to know about it.
 * - The switch is read once, when the app's process starts, and stays the same until it ends: turning it on or off
 *   first waits until everything is saved, then restarts the app.
 *
 * A release build has none of it, whatever a debug build saved: everything here needs Dev.TOOLS too.
 */
final class TestMode {
    private TestMode() {}

    private static final String DIR = "testmode", PREFIX = "test_", SWITCH = "testmode";
    /** Longest wait for the app's own files to be written before a restart. */
    private static final long WRITE_MS = 4000;

    private static boolean read, on;
    /** The preferences used since the app started: their waiting changes are written before a restart. */
    private static final Set<String> used = new TreeSet<String>();

    static boolean on() { return Dev.TOOLS && on; }

    /** The Context for the app (first of all, App): reads the switch once. */
    static Context start(Context base) {
        if (!Dev.TOOLS) return base;
        if (!read) { on = base.getSharedPreferences(SWITCH, Context.MODE_PRIVATE).getBoolean("on", false); read = true; }
        return wrap(base);
    }

    /** The Context for an activity or a service (their attachBaseContext). */
    static Context wrap(Context base) { return Dev.TOOLS ? new Data(base) : base; }

    /** Sends the app's files and preferences to test mode's own while it is on; otherwise only notes which preferences are used. */
    private static final class Data extends ContextWrapper {
        Data(Context base) { super(base); }

        @Override public File getFilesDir() {
            File real = super.getFilesDir();
            if (!on) return real;
            File d = new File(real, DIR);
            d.mkdirs();
            return d;
        }

        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            String n = on ? PREFIX + name : name;
            synchronized (used) { used.add(n); }
            return super.getSharedPreferences(n, mode);
        }
    }

    /** The app's real files folder, also in test mode: only for the Mirage model (22 MB, the same for both). */
    static File sharedFilesDir(Context c) { return on() ? c.getFilesDir().getParentFile() : c.getFilesDir(); }

    // ------------------------------------------------------------------ the test folder
    static File folder() { return new File(Environment.getExternalStorageDirectory(), TestFolder.NAME); }

    /** What the analysis takes as the phone's storage. */
    static String storageRoot() { return on() ? folder().getAbsolutePath() : Environment.getExternalStorageDirectory().getAbsolutePath(); }

    /** A file's path from the top of the phone's storage (in test mode the rel of an analysed file counts from the test folder). */
    static String fromTop(FileItem f) { return on() && TestFolder.inside(folder(), f.abs) ? TestFolder.NAME + "/" + f.rel : f.rel; }

    /** Whether a clean-up may touch this file: anything outside test mode, only the test folder's files in it. */
    static boolean allows(String path) { return !on() || TestFolder.inside(folder(), path); }

    // ------------------------------------------------------------------ on and off
    /** Why the app cannot restart now, or null: work is running that a restart would cut off. */
    private static String busy() {
        if (AnalysisState.running) return "An analysis is running. Pause it first.";
        if (CleanupRun.running()) return "A clean-up is running. Let it finish first.";
        if (!CleanupRun.known()) return "Your last clean-up is still being read. Try again in a moment.";
        if (TrainRun.running) return "Train the model is analysing its pictures. Pause it there first.";
        if (TrainedModel.training()) return "The model is being trained. Try again in a moment.";
        if (GPhotosRun.running) return "A Google Photos check is running. Stop it first.";
        if (MirageModel.busy() || Updater.busy() || Updater.modelBusy()) return "A download is running. Try again when it is done.";
        if (ResultFiles.loading) return "The saved plan is still loading. Try again in a moment.";
        return null;
    }

    /** Everything the app has not written yet is written now; false when it took too long. Main thread. */
    private static boolean saveAll(Context c) {
        PlanStore.flush();
        String[] names;
        synchronized (used) { names = used.toArray(new String[0]); }
        Context real = realContext(c);
        boolean ok = true;
        for (String n : names) ok &= real.getSharedPreferences(n, Context.MODE_PRIVATE).edit().commit();     // waits for its earlier apply() calls
        return Saver.drain(WRITE_MS) && ok;
    }

    private static Context realContext(Context c) {
        Context app = c.getApplicationContext();
        while (app instanceof ContextWrapper) {
            boolean data = app instanceof Data;
            app = ((ContextWrapper) app).getBaseContext();
            if (data) break;
        }
        return app;
    }

    /** Turns test mode on or off and restarts the app; the reason when it cannot now, else null (and the app is gone). */
    static String set(MainActivity a, boolean want) {
        if (!Dev.TOOLS) return null;
        String why = busy();
        if (why != null) return why;
        if (!saveAll(a)) return "The app's data could not be saved yet. Nothing was switched; try again.";
        DailyJob.cancel(a);                                     // the job and the notifications of this side; the other one sets its own
        NoticeStore.hideAll(a);
        if (!realContext(a).getSharedPreferences(SWITCH, Context.MODE_PRIVATE).edit().putBoolean("on", want).commit())
            return "The switch could not be saved. Nothing was switched.";
        restart(a);
        return null;
    }

    /** Test mode only: forgets test mode's own data (its plan, choices, history, settings; not the test files) and restarts. */
    static String clear(MainActivity a) {
        if (!Dev.TOOLS || !on) return null;
        String why = busy();
        if (why != null) return why;
        if (!saveAll(a)) return "The app's data could not be saved yet. Try again.";
        DailyJob.cancel(a);
        NoticeStore.hideAll(a);
        if (Dev.TOOLS) {
            File d = a.getFilesDir();
            if (!d.getName().equals(DIR)) return "Not in test mode.";
            empty(d);
            Context real = realContext(a);
            synchronized (used) { for (String n : used) if (n.startsWith(PREFIX)) real.deleteSharedPreferences(n); }
            File[] l = new File(d.getParentFile().getParentFile(), "shared_prefs").listFiles();
            if (l != null) for (File f : l) {
                String n = f.getName();
                if (n.startsWith(PREFIX) && n.endsWith(".xml")) real.deleteSharedPreferences(n.substring(0, n.length() - 4));
            }
        }
        restart(a);
        return null;
    }

    /** Everything inside test mode's own data folder (app-private); the audit allows this in the debug build only. */
    private static void empty(File dir) {
        if (Dev.TOOLS) {
            File[] l = dir.listFiles();
            if (l != null) for (File f : l) { if (f.isDirectory()) empty(f); f.delete(); }
        }
    }

    // ------------------------------------------------------------------ what happens to files between the review and the clean-up
    /** Test files a clean-up test changes or removes by hand (made by TestFiles): one the plan deletes, and the copy that stays of three. */
    static final String TO_CHANGE = "Download/old-backup.zip", KEPT_COPY = "DCIM/Camera/IMG_20250314_101500.jpg";

    /** Test mode only: adds a byte to one test file, as if another app had changed it after the analysis. Says what it did. */
    static String changeFile() {
        File f = new File(folder(), TO_CHANGE);
        if (!Dev.TOOLS || !on || !allows(f.getPath()) || !f.isFile()) return "Make the test files first.";
        try {
            java.io.FileOutputStream o = new java.io.FileOutputStream(f, true);
            try { o.write(0); } finally { o.close(); }
            return f.getName() + " is one byte larger now.";
        } catch (Exception e) { return "Could not change it: " + e.getMessage(); }
    }

    /** Test mode only: removes the copy that is kept of the test photo with copies; its copies must then stay. */
    static String removeKeptCopy() {
        File f = new File(folder(), KEPT_COPY);
        if (!Dev.TOOLS || !on || !allows(f.getPath()) || !f.isFile()) return "Make the test files first.";
        boolean ok = false;
        if (Dev.TOOLS) ok = f.delete();
        return ok ? f.getName() + " is gone." : "Could not remove it.";
    }

    /**
     * Test mode only, for a set of test files made again: removes what is left of earlier rounds from the test folder's
     * Download (files named PREFIX-ROUND-..., their smaller copies too; what is in the bin stays), and gives a round number no name has yet.
     */
    static int nextRound(String[] prefixes) {
        int last = 0;
        File d = new File(folder(), "Download");
        File[] l = d.listFiles();
        if (Dev.TOOLS) { if (on && l != null) for (File f : l) for (String p : prefixes) {
            int at = f.getName().indexOf(p), end = at < 0 ? -1 : f.getName().indexOf('-', at + p.length());
            if (end < 0) continue;
            try { last = Math.max(last, Integer.parseInt(f.getName().substring(at + p.length(), end))); } catch (NumberFormatException e) { continue; }
            if (at == 0 && f.isFile() && allows(f.getPath())) f.delete();
        } }
        return last + 1;
    }

    private static void restart(MainActivity a) {
        a.startActivity(Intent.makeRestartActivityTask(new android.content.ComponentName(a, MainActivity.class)));
        if (Dev.TOOLS) { Runtime.getRuntime().exit(0); }              // in a block, so that a release build has no way to end the app
    }

    // ------------------------------------------------------------------ ending the app in the middle of a clean-up
    /** What the button in Settings > Developer asked for; kept in memory only, so it can happen once and not at every start. */
    private static final int NOTHING = 0, NEXT_COPY = 1, FIRST_MOVED = 2;
    private static volatile int end;

    /** Test mode only: the app ends itself during the next smaller copy, or after the first files went to the bin. */
    static String endLater(boolean copy) {
        if (!on()) return "Only in test mode.";
        end = copy ? NEXT_COPY : FIRST_MOVED;
        return copy ? "The app will end while the next smaller copy is made." : "The app will end after the next files that move to the Recycle bin.";
    }

    /** From the clean-up, as a smaller copy begins. */
    static void copying() {
        if (Dev.TOOLS) {
            if (!on || end != NEXT_COPY) return;
            end = NOTHING;
            new Thread(new Runnable() { public void run() { try { Thread.sleep(700); } catch (InterruptedException e) { return; } endNow(); } }, "test-end").start();
        }
    }

    /** From the clean-up, right after files went to the bin and before it has noted that. */
    static void moved() {
        if (Dev.TOOLS) {
            if (!on || end != FIRST_MOVED) return;
            end = NOTHING;
            endNow();
        }
    }

    private static void endNow() { if (Dev.TOOLS) { Runtime.getRuntime().halt(0); } }
}
