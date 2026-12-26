package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.os.SystemClock;

import com.storageplanner.core.Estimates;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Savings;
import com.storageplanner.core.Scanner;
import com.storageplanner.tools.ImageCompressor;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Measures how much smaller pictures get on some of the user's own, at the start of an analysis: core/Savings chooses them
 * and does the sum, the clean-up's own tool makes the copies (with Android's WebP encoder only; HEIC can save more).
 * Read-only: a copy goes to the app's cache and is deleted at once. Analysis thread.
 */
final class Calibrator {
    private Calibrator() {}

    /** Set while it measures. Still there at the next start: the app was ended by it, maybe by one of the pictures. */
    private static final String MEASURING = "measuring";

    /** What the last run measured and how long each kind took, a line each, for the timing. */
    static String report = "";

    /**
     * Fills in what est has no measured value for. After a run that ended the app it is skipped once: what the last analysis
     * measured this way is used (last, may be null), else the fixed values.
     */
    static void run(Context c, List<FileItem> files, Estimates est, Estimates last, Scanner.Progress pr) {
        report = "";
        SharedPreferences p = c.getSharedPreferences("analysis", Context.MODE_PRIVATE);
        if (p.getBoolean(MEASURING, false)) {
            p.edit().remove(MEASURING).commit();
            est.take(last);
            report = "\nMeasuring pictures: skipped, the app was closed while it did that last time";
            return;
        }
        p.edit().putBoolean(MEASURING, true).commit();                         // on the phone before the first picture is opened
        try {
            StringBuilder b = new StringBuilder();
            for (Savings.Result r : Savings.measure(files, est, look(c), pr))
                b.append(String.format(Locale.US, "\n  Measured %d %s: %.1f%% smaller, %.1f s", r.n, r.kind.many, 100 * r.share(), r.ms / 1000.0));
            report = b.toString();
        } finally {
            p.edit().remove(MEASURING).commit();
        }
    }

    private static Savings.Look look(Context c) {
        final File work = new File(c.getCacheDir(), "measure");
        final boolean photos = ImageCompressor.available(ImageCompressor.Kind.PHOTO);
        final Map<Estimates.Kind, Map<String, Integer>> hints = new HashMap<Estimates.Kind, Map<String, Integer>>();
        for (Estimates.Kind k : Estimates.Kind.values()) hints.put(k, new HashMap<String, Integer>());
        return new Savings.Look() {
            public int[] size(FileItem f) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(f.abs, o);
                return o.outWidth > 0 && o.outHeight > 0 ? new int[]{o.outWidth, o.outHeight} : null;
            }
            public long copy(FileItem f, Estimates.Kind k) {
                if (k != Estimates.Kind.SCREENSHOT && !photos) return -1;
                try { return ImageCompressor.measure(new File(f.abs), k == Estimates.Kind.SCREENSHOT ? ImageCompressor.Kind.LOSSLESS : ImageCompressor.Kind.PHOTO, hints.get(k), work); }
                catch (Throwable t) { return -1; }
            }
            public long millis() { return SystemClock.elapsedRealtime(); }
        };
    }
}
