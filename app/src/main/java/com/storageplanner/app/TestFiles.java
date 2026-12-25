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

import java.io.ByteArrayOutputStream;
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
 * picture, a broken one and one cut in half, a photo of a payment stand, screenshots, an old document, empty files,
 * installers, a download that never finished. "Many" adds 500 plain photos, so that an analysis takes long enough to be
 * paused and reviewed meanwhile; "rule advice" adds files to change a rule's suggestions with. Written only into the test folder; making them again writes the same files again.
 */
final class TestFiles {
    private TestFiles() {}

    static volatile boolean busy;

    interface Done { void done(String message); }

    /** The sets: one of each kind; 500 plain photos; files to change a rule's suggestions with (core/RuleAdvice); files whose smaller copies take a while. */
    static final int SMALL = 0, MANY = 1, ADVICE = 2, CLEANUP = 3;

    static void make(Context ctx, final int set, final Done d) {
        if (!TestMode.on() || busy) return;
        final Context c = ctx.getApplicationContext();
        busy = true;
        new Thread(new Runnable() {
            public void run() {
                String msg;
                List<String> made = new ArrayList<String>();
                try {
                    if (set == MANY) many(TestMode.folder(), made); else if (set == ADVICE) advice(TestMode.folder(), made); else if (set == CLEANUP) cleanup(TestMode.folder(), made); else write(c, TestMode.folder(), made);
                    msg = "Made " + String.format(Locale.US, "%,d", made.size()) + " test files in " + com.storageplanner.core.TestFolder.NAME + ". Now analyse.";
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
        // 4.6: nothing in it, but from today (stays); a folder an app hides from the gallery, with a picture of its own (both stay)
        bytes(root, "Documents/empty-today.txt", 0, null, new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new java.util.Date()), made);
        bytes(root, "Pictures/Hidden from gallery/.nomedia", 0, null, "2025-01-01 10:00:00", made);
        jpeg(root, "Pictures/Hidden from gallery/IMG_20250105_110000.jpg", scene(5, 0, 1600), "2025-01-05 11:00:00", made);
        // a broken picture (goes), and one cut off halfway, which still shows its upper part (stays)
        byte[] noise = new byte[24000];
        new Random(404).nextBytes(noise);
        for (int i = 0; i < noise.length; i++) if (noise[i] == (byte) 0xFF) noise[i] = 0;
        System.arraycopy(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}, 0, noise, 0, 4);
        put(root, cam + "IMG_20250404_120000.jpg", noise, "2025-04-04 12:00:00", made);
        ByteArrayOutputStream whole = new ByteArrayOutputStream();
        Bitmap cut = scene(6, 0, 2000);
        cut.compress(Bitmap.CompressFormat.JPEG, 92, whole);
        cut.recycle();
        put(root, cam + "IMG_20250405_120000.jpg", java.util.Arrays.copyOf(whole.toByteArray(), whole.size() / 2), "2025-04-05 12:00:00", made);
        // a shop's payment stand
        jpeg(root, cam + "IMG_20250510_190000.jpg", stand(), "2025-05-10 19:00:00", made);
        // installers: this app's, again and a newer one (all go, it is installed); one of an app that is not, twice, and an older one (one stays)
        copy(new File(c.getPackageCodePath()), root, "Download/storage-planner (1).apk", "2025-05-06 10:00:00", made);
        bundle(root, "Download/storage-planner-new.xapk", c.getPackageName(), 999999, 1, "2025-05-07 10:00:00", made);
        bundle(root, "Download/test-game_1.0.xapk", "com.example.testgame", 1, 2, "2025-04-01 10:00:00", made);
        File game = bundle(root, "Download/test-game_2.0.xapk", "com.example.testgame", 2, 3, "2025-04-20 10:00:00", made);
        copy(game, root, "Documents/test-game_2.0 (1).xapk", "2025-04-21 10:00:00", made);
    }

    /** 200 photos of a scene each, a day apart, all again in Download and half of them as WhatsApp sent copies. */
    private static void many(File root, List<String> made) throws Exception {
        if (root.getParentFile().getUsableSpace() < 1L << 30) throw new Exception("this needs 1 GB of free space");
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US), name = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
        long first = day.parse("2024-01-01 09:00:00").getTime();
        for (int i = 0; i < 200; i++) {
            java.util.Date d = new java.util.Date(first + i * 86400000L);
            String when = day.format(d), n = name.format(d);
            File f = jpeg(root, "DCIM/Camera/IMG_" + n + ".jpg", scene(1000 + i, 0, 960 + 4 * (i % 40)), when, made);
            copy(f, root, "Download/IMG_" + n + ".jpg", when, made);
            if (i % 2 == 0) copy(f, root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent/IMG-" + n.substring(0, 8) + "-WA0001.jpg", when, made);
        }
    }

    /**
     * For advice on a rule: old downloads (rule "Old large download": more than 180 days, 1 MB or more), eight to keep, of which one
     * is much older, and three to agree with; and six received chat pictures of this week, to keep instead of making them smaller.
     */
    private static void advice(File root, List<String> made) throws Exception {
        SimpleDateFormat t = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US), day = new SimpleDateFormat("yyyyMMdd", Locale.US);
        long now = System.currentTimeMillis();
        int[] keep = {190, 195, 200, 205, 210, 215, 220, 900}, go = {300, 400, 500};
        for (int i = 0; i < keep.length; i++) bytes(root, "Download/keep-" + (i + 1) + ".zip", 4 << 20, new byte[]{'P', 'K', 3, 4}, t.format(new java.util.Date(now - keep[i] * 86400000L)), made);
        for (int i = 0; i < go.length; i++) bytes(root, "Download/agree-" + (i + 1) + ".zip", 2 << 20, new byte[]{'P', 'K', 3, 4}, t.format(new java.util.Date(now - go[i] * 86400000L)), made);
        for (int i = 0; i < 6; i++) {
            java.util.Date d = new java.util.Date(now - (i / 2 + 2) * 86400000L);
            jpeg(root, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-" + day.format(d) + "-WA01" + (10 + i) + ".jpg", scene(700 + i, 0, 1600), t.format(d), made);
        }
    }

    /**
     * For a clean-up long enough to stop, leave or cut: six scanned papers of six pages to make smaller (a few seconds each),
     * and six old downloads to remove. Each time under names of their own: a smaller copy of the time before would stand in
     * the way of a new one. What is left of the times before goes first, so a round has only its own files.
     */
    private static void cleanup(File root, List<String> made) throws Exception {
        SimpleDateFormat t = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        long now = System.currentTimeMillis();
        int round = TestMode.nextRound(new String[]{"scanned-notes-", "old-things-"});
        int w = 2480, h = 3508;                                               // A4 at 300 dpi, with the grain of paper
        int[] grain = new int[w * 64];
        Random r = new Random(27);
        for (int i = 0; i < grain.length; i++) { int g = 246 + r.nextInt(6); grain[i] = Color.rgb(g, g, g - 4); }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.rgb(40, 40, 60));
            for (int f = 1; f <= 6; f++) {
                String rel = "Download/scanned-notes-" + round + "-" + f + ".pdf";
                File out = target(root, rel);
                com.storageplanner.tools.PdfWriter pdf = new com.storageplanner.tools.PdfWriter(new FileOutputStream(out));
                try {
                    for (int page = 1; page <= 6; page++) {
                        for (int y = 0; y < h; y += 64) b.setPixels(grain, 0, w, 0, y, w, Math.min(64, h - y));
                        p.setTextSize(150); c.drawText("Garden notes " + f + ", page " + page, 200, 300, p);
                        p.setTextSize(110);
                        for (int k = 0; k < 11; k++) c.drawText("Row " + (k + 1) + ": water the plants in the morning", 200, 620 + k * 250, p);
                        ByteArrayOutputStream j = new ByteArrayOutputStream();
                        b.compress(Bitmap.CompressFormat.JPEG, 97, j);
                        pdf.addPage(j.toByteArray(), w, h, 595, 842, false);
                    }
                } finally { pdf.close(); }
                finish(out, t.format(new java.util.Date(now - (20 + f) * 86400000L)), made);
            }
        } finally { b.recycle(); }
        for (int i = 1; i <= 6; i++) bytes(root, "Download/old-things-" + round + "-" + i + ".zip", 3 << 20, new byte[]{'P', 'K', 3, 4}, t.format(new java.util.Date(now - (400 + i) * 86400000L)), made);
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

    private static File put(File root, String rel, byte[] b, String when, List<String> made) throws Exception {
        File f = target(root, rel);
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
        finish(f, when, made);
        return f;
    }

    /** An invented .xapk: it says which app and version, and holds 3 MB of nothing. */
    private static File bundle(File root, String rel, String pkg, int version, int seed, String when, List<String> made) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(b);
        z.putNextEntry(new java.util.zip.ZipEntry("manifest.json"));
        z.write(("{\"xapk_version\":2,\"package_name\":\"" + pkg + "\",\"name\":\"Test\",\"version_code\":\"" + version + "\"}").getBytes("UTF-8"));
        z.closeEntry();
        byte[] body = new byte[3 << 20];
        new Random(seed).nextBytes(body);
        z.putNextEntry(new java.util.zip.ZipEntry("base.apk"));
        z.write(body);
        z.closeEntry();
        z.close();
        return put(root, rel, b.toByteArray(), when, made);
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

    /** A counter with a payment stand on it: a coloured card, a shop's name and a payment code with an invented address (TestFolder.QR). */
    private static Bitmap stand() {
        int w = 1600, h = 1200, n = com.storageplanner.core.TestFolder.QR.length, cell = 14, x0 = (w - n * cell) / 2, y0 = 400;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random r = new Random(11);
        c.drawColor(Color.rgb(100, 72, 48));
        for (int i = 0; i < 2500; i++) {
            p.setColor(Color.rgb(80 + r.nextInt(70), 55 + r.nextInt(50), 35 + r.nextInt(40)));
            float x = r.nextInt(w), y = r.nextInt(h);
            c.drawRect(x, y, x + 20 + r.nextInt(60), y + 3, p);
        }
        p.setColor(Color.rgb(95, 37, 159)); c.drawRect(480, 90, 1120, 1120, p);
        p.setColor(Color.WHITE); p.setTextSize(64); c.drawText("Test Pay", 670, 200, p);
        p.setTextSize(40); c.drawText("Test Shop", 710, 1050, p);
        c.drawRect(x0 - 50, y0 - 50, x0 + n * cell + 50, y0 + n * cell + 50, p);
        p.setColor(Color.BLACK); p.setAntiAlias(false);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) if (com.storageplanner.core.TestFolder.QR[y].charAt(x) == '#')
            c.drawRect(x0 + x * cell, y0 + y * cell, x0 + (x + 1) * cell, y0 + (y + 1) * cell, p);
        int[] px = new int[w * h];                                            // grain, as in a photo
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) { int d = r.nextInt(11) - 5; px[i] = Color.rgb(clip(Color.red(px[i]) + d), clip(Color.green(px[i]) + d), clip(Color.blue(px[i]) + d)); }
        b.setPixels(px, 0, w, 0, 0, w, h);
        return b;
    }

    private static int clip(int v) { return Math.max(0, Math.min(255, v)); }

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
