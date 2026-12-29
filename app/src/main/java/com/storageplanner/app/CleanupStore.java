package com.storageplanner.app;

import android.content.Context;

import com.storageplanner.core.Cleanup;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Collection;

/**
 * Keeps one clean-up on the phone (core/Cleanup): the whole of it in one file, written at each step, and what became of
 * single files since in a second one, a line each. Both on the writer thread (Saver), in the order they were asked for.
 * Made from the clean-up on the main thread.
 */
final class CleanupStore {
    /** The plan's clean-up, and the one of a notification's Delete (saved from its yes on). */
    static final CleanupStore PLAN = new CleanupStore("cleanup.tsv", "cleanup-steps.tsv"), NOTICE = new CleanupStore("cleanup-notice.tsv", "cleanup-notice-steps.tsv");

    private final String whole, steps;
    /** Writer thread: a whole text that could not be written (no space); tried again before the next line. */
    private String again;

    private CleanupStore(String whole, String steps) { this.whole = whole; this.steps = steps; }

    /** The whole clean-up as it is now. */
    void save(final Context c, Cleanup d) {
        final String text = d.toText();
        final File dir = c.getFilesDir();
        final Context app = c.getApplicationContext();
        Saver.run(new Runnable() { public void run() {
            boolean ok = PlanStore.writeAtomic(new File(dir, whole), text);
            again = ok ? null : text;
            if (!ok) { LabLog.line(app, "Clean up: its progress could not be saved (is the phone full?)"); return; }
            File s = new File(dir, steps);
            if (s.length() > 0) try { new FileOutputStream(s).close(); } catch (Exception e) { /* its lines belong to an older text and don't count */ }
        } });
    }

    /** What these files are at now; written through to the phone's storage before the next thing on the writer thread. */
    void lines(final Context c, Cleanup d, Collection<Cleanup.Item> l) {
        final byte[] text = d.lines(l).getBytes(StandardCharsets.UTF_8);
        final File dir = c.getFilesDir();
        Saver.run(new Runnable() { public void run() {
            if (again != null && PlanStore.writeAtomic(new File(dir, whole), again)) again = null;
            try {
                RandomAccessFile f = new RandomAccessFile(new File(dir, steps), "rw");
                try {
                    long n = f.length();
                    if (n > 0) { f.seek(n - 1); if (f.read() != '\n') f.write('\n'); }          // the line before was cut
                    f.seek(f.length());
                    f.write(text);
                    f.getFD().sync();
                } finally { f.close(); }
            } catch (Exception e) { android.util.Log.w("StoragePlanner", "Clean up: a step could not be saved", e); }
        } });
    }

    /** Reads it back; null when there is none, or one that can't be read. Off the main thread. */
    Cleanup read(Context c) {
        File dir = c.getFilesDir();
        return Cleanup.read(PlanStore.readAtomic(new File(dir, whole)), PlanStore.readAtomic(new File(dir, steps)));
    }
}
