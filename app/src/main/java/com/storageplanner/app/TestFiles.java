package com.storageplanner.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.pdf.PdfDocument;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Test mode's test files (debug builds, Settings > Developer > Make test files): a small invented set, drawn here, that
 * gives every kind of suggestion something to find: exact copies, a sent copy, a burst, a blank, a dark and a blurry
 * picture, screenshots, an old document, an installer, a download that never finished. Written only into the test
 * folder; making them again writes the same files again.
 */
final class TestFiles {
    private TestFiles() {}

    static volatile boolean busy;

    interface Done { void done(String message); }

    static void make(Context ctx, final Done d) {
        if (!TestMode.on() || busy) return;
        final Context c = ctx.getApplicationContext();
        busy = true;
        new Thread(new Runnable() {
            public void run() {
                String msg;
                List<String> made = new ArrayList<String>();
                try {
                    write(c, TestMode.folder(), made);
                    msg = "Made " + made.size() + " test files in " + com.storageplanner.core.TestFolder.NAME + ". Now analyse.";
                } catch (Throwable t) { msg = "Could not make the test files: " + t.getMessage(); }
                if (!made.isEmpty()) MediaScannerConnection.scanFile(c, made.toArray(new String[0]), null, null);
                final String m = msg;
                AnalysisState.UI.post(new Runnable() { public void run() { busy = false; d.done(m); } });
            }
        }, "test-files").start();
    }

    /** A blank and a blurry photo taken just now, for the daily look at new shots. Under names of their own each time. */
    static void badShots(Context ctx, final Done d) {
        if (!TestMode.on() || busy) return;
        final Context c = ctx.getApplicationContext();
        busy = true;
        new Thread(new Runnable() { public void run() {
            String msg;
            List<String> made = new ArrayList<String>();
            try {
                long now = System.currentTimeMillis();
                SimpleDateFormat n = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US), w = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
                java.util.Date one = new java.util.Date(now - 120000), two = new java.util.Date(now - 60000);
                jpeg(TestMode.folder(), "DCIM/Camera/IMG_" + n.format(one) + ".jpg", plain(Color.rgb(4, 4, 5), 1600), w.format(one), made);
                jpeg(TestMode.folder(), "DCIM/Camera/IMG_" + n.format(two) + ".jpg", blurry(scene(4, 0, 1600)), w.format(two), made);
                msg = "Made a blank and a blurry photo from a minute ago.";
            } catch (Throwable t) { msg = "Could not make them: " + t.getMessage(); }
            if (!made.isEmpty()) MediaScannerConnection.scanFile(c, made.toArray(new String[0]), null, null);
            final String m = msg;
            AnalysisState.UI.post(new Runnable() { public void run() { busy = false; d.done(m); } });
        } }, "test-files").start();
    }

    private static void write(Context c, File root, List<String> made) throws Exception {
        String cam = "DCIM/Camera/", shots = "DCIM/Screenshots/", wa = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/";
        // two good photos; the first one also as an exact copy in Download and as a WhatsApp sent copy
        File one = jpeg(root, cam + "IMG_20250314_101500.jpg", scene(1, 0, 2400), "2025-03-14 10:15:00", made);
        jpeg(root, cam + "IMG_20250602_173000.jpg", scene(2, 0, 2400), "2025-06-02 17:30:00", made);
        copy(one, root, "Download/IMG_20250314_101500.jpg", "2025-03-15 09:00:00", made);
        copy(one, root, wa + "Sent/IMG-20250315-WA0001.jpg", "2025-03-15 09:05:00", made);
        // a burst: the same scene three times within two seconds
        for (int i = 0; i < 3; i++)
            jpeg(root, cam + "IMG_20250820_08300" + i + ".jpg", scene(3, i * 4, 2400), "2025-08-20 08:30:0" + i, made);
        // pictures that went wrong
        jpeg(root, cam + "IMG_20250401_220000.jpg", plain(Color.rgb(4, 4, 5), 1600), "2025-04-01 22:00:00", made);
        jpeg(root, cam + "IMG_20250402_120000.jpg", plain(Color.rgb(236, 236, 236), 1600), "2025-04-02 12:00:00", made);
        jpeg(root, cam + "IMG_20250403_120000.jpg", blurry(scene(4, 0, 1600)), "2025-04-03 12:00:00", made);
        // screenshots
        png(root, shots + "Screenshot_20250110_120000.png", screenshot("Payment successful", new String[]{"Paid Rs. 450 to Test Shop", "UPI transaction ID 000011112222",
                "10 January 2025, 12:00 PM", "Debited from Test Bank", "Completed"}), "2025-01-10 12:00:00", made);
        png(root, shots + "Screenshot_20250212_183000.png", screenshot("Shopping list", new String[]{"Milk", "Bread", "Rice 5 kg", "Soap", "Light bulbs"}), "2025-02-12 18:30:00", made);
        // other files
        pdf(root, "Download/washing-machine-user-manual.pdf", "2024-11-05 10:00:00", made);
        copy(new File(c.getPackageCodePath()), root, "Download/storage-planner.apk", "2025-05-05 10:00:00", made);     // the installer of an app that is installed
        bytes(root, "Download/movie.mp4.crdownload", 5 << 20, null, "2025-02-01 10:00:00", made);
        bytes(root, "Download/old-backup.zip", 12 << 20, new byte[]{'P', 'K', 3, 4}, "2024-06-01 10:00:00", made);
        bytes(root, "Documents/empty-note.txt", 0, null, "2025-01-01 10:00:00", made);
    }

    // ------------------------------------------------------------------ writing
    private static File target(File root, String rel) throws Exception {
        File f = new File(root, rel);
        if (!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs()) throw new Exception("cannot create " + f.getParent());
        if (!TestMode.allows(f.getPath())) throw new Exception("not in the test folder");
        return f;
    }

    private static void finish(File f, String when, List<String> made) throws Exception {
        f.setLastModified(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(when).getTime());
        made.add(f.getPath());
    }

    private static File jpeg(File root, String rel, Bitmap b, String when, List<String> made) throws Exception {
        File f = target(root, rel);
        FileOutputStream o = new FileOutputStream(f);
        try { b.compress(Bitmap.CompressFormat.JPEG, 92, o); } finally { o.close(); }
        b.recycle();
        ExifInterface e = new ExifInterface(f.getPath());
        String t = when.replace('-', ':');
        e.setAttribute(ExifInterface.TAG_DATETIME, t);
        e.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, t);
        e.setAttribute(ExifInterface.TAG_MAKE, "Test");
        e.setAttribute(ExifInterface.TAG_MODEL, "Test camera");
        e.saveAttributes();
        finish(f, when, made);
        return f;
    }

    private static void png(File root, String rel, Bitmap b, String when, List<String> made) throws Exception {
        File f = target(root, rel);
        FileOutputStream o = new FileOutputStream(f);
        try { b.compress(Bitmap.CompressFormat.PNG, 100, o); } finally { o.close(); }
        b.recycle();
        finish(f, when, made);
    }

    private static void copy(File from, File root, String rel, String when, List<String> made) throws Exception {
        File f = target(root, rel);
        InputStream in = new FileInputStream(from);
        try {
            FileOutputStream o = new FileOutputStream(f);
            try { byte[] buf = new byte[1 << 16]; int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n); } finally { o.close(); }
        } finally { in.close(); }
        finish(f, when, made);
    }

    private static void bytes(File root, String rel, int size, byte[] head, String when, List<String> made) throws Exception {
        File f = target(root, rel);
        FileOutputStream o = new FileOutputStream(f);
        try {
            Random r = new Random(rel.hashCode());
            byte[] buf = new byte[1 << 16];
            for (int left = size; left > 0; left -= buf.length) {
                r.nextBytes(buf);
                if (left == size && head != null) System.arraycopy(head, 0, buf, 0, head.length);
                o.write(buf, 0, Math.min(left, buf.length));
            }
        } finally { o.close(); }
        finish(f, when, made);
    }

    private static void pdf(File root, String rel, String when, List<String> made) throws Exception {
        File f = target(root, rel);
        PdfDocument doc = new PdfDocument();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        try {
            for (int i = 1; i <= 12; i++) {
                PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(595, 842, i).create());
                Canvas c = page.getCanvas();
                p.setTextSize(22); c.drawText(i == 1 ? "Washing machine: user manual" : "Chapter " + i, 50, 80, p);
                p.setTextSize(12);
                for (int k = 0; k < 30; k++) c.drawText("Step " + (k + 1) + ". Read the instructions before you use the machine.", 50, 120 + k * 22, p);
                doc.finishPage(page);
            }
            FileOutputStream o = new FileOutputStream(f);
            try { doc.writeTo(o); } finally { o.close(); }
        } finally { doc.close(); }
        finish(f, when, made);
    }

    // ------------------------------------------------------------------ drawing
    /** A landscape with a lot of fine detail (so it is sharp), different for each seed; shift moves it a little, as in a burst. */
    private static Bitmap scene(int seed, int shift, int w) {
        int h = w * 3 / 4;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Random r = new Random(seed * 7919L);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float hue = r.nextInt(360);
        p.setShader(new LinearGradient(0, 0, 0, h, Color.HSVToColor(new float[]{hue, 0.5f, 0.95f}), Color.HSVToColor(new float[]{(hue + 40) % 360, 0.25f, 1f}), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        c.translate(shift, shift / 2f);
        p.setColor(Color.rgb(255, 240, 190));
        c.drawCircle(w * (0.2f + 0.6f * r.nextFloat()), h * 0.22f, w * 0.05f, p);
        for (int k = 0; k < 3; k++) {                                         // hills
            Path hill = new Path();
            float y = h * (0.45f + 0.13f * k), x = -w * 0.1f;
            hill.moveTo(x, h * 1.1f); hill.lineTo(x, y);
            while (x < w * 1.1f) { x += w * 0.03f; y += (r.nextFloat() - 0.5f) * h * 0.05f; hill.lineTo(x, y); }
            hill.lineTo(w * 1.1f, h * 1.1f); hill.close();
            p.setColor(Color.HSVToColor(new float[]{(hue + 150 + 25 * k) % 360, 0.45f, 0.65f - 0.13f * k}));
            c.drawPath(hill, p);
        }
        for (int i = 0; i < 2600; i++) {                                      // grass and leaves
            float x = r.nextFloat() * w, y = h * (0.62f + 0.4f * r.nextFloat()), s = w * (0.002f + 0.006f * r.nextFloat());
            p.setColor(Color.HSVToColor(new float[]{(hue + 90 + r.nextInt(70)) % 360, 0.6f, 0.25f + 0.7f * r.nextFloat()}));
            c.drawRect(x, y, x + s * 0.4f, y + s * 2.5f, p);
        }
        return b;
    }

    private static Bitmap plain(int color, int w) {
        Bitmap b = Bitmap.createBitmap(w, w * 3 / 4, Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        return b;
    }

    private static Bitmap blurry(Bitmap b) {
        Bitmap small = Bitmap.createScaledBitmap(b, 48, 36, true);
        Bitmap out = Bitmap.createScaledBitmap(small, b.getWidth(), b.getHeight(), true);
        b.recycle(); small.recycle();
        return out;
    }

    private static Bitmap screenshot(String title, String[] lines) {
        Bitmap b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.rgb(30, 90, 200));
        c.drawRect(0, 0, 1080, 260, p);
        p.setColor(Color.WHITE); p.setTextSize(64);
        c.drawText(title, 60, 180, p);
        p.setColor(Color.rgb(30, 30, 30)); p.setTextSize(46);
        for (int i = 0; i < lines.length; i++) c.drawText(lines[i], 60, 400 + i * 110, p);
        return b;
    }
}
