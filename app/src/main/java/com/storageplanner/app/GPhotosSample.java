package com.storageplanner.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Environment;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Developer mode: writes a small made-up Google Takeout export (Download/StoragePlanner/takeout-sample.zip) to try the
 * Google Photos check on a phone without a real export. It holds an album copy, an exact copy, two shots of the same
 * moment, a blurry photo, a screenshot, a 120 MB video (zeros, so the zip stays small) and Takeout's name quirks.
 */
final class GPhotosSample {
    private GPhotosSample() {}

    static final String P = "Takeout/Google Photos/";

    static File make() throws Exception {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "StoragePlanner");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("cannot make " + dir);
        File f = new File(dir, "takeout-sample.zip");
        long t0 = 1546340400L;
        ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f));
        try {
            byte[] one = jpeg(scene(1, 0, false));
            put(z, P + "Photos from 2019/IMG_0001.jpg", one);
            json(z, P + "Photos from 2019/IMG_0001.jpg.json", "IMG_0001.jpg", "sample-A", t0);
            put(z, P + "Photos from 2019/IMG_0002.jpg", jpeg(scene(1, 6, false)));
            json(z, P + "Photos from 2019/IMG_0002.jpg.supplemental-metadata.json", "IMG_0002.jpg", "sample-B", t0 + 4);
            put(z, P + "Trip to the sea/IMG_0001.jpg", one);
            json(z, P + "Trip to the sea/IMG_0001.jpg.json", "IMG_0001.jpg", "sample-A", t0);
            put(z, P + "Trip to the sea/metadata.json", "{\"title\": \"Trip to the sea\"}".getBytes(StandardCharsets.UTF_8));
            put(z, P + "Photos from 2020/IMG_0001(1).jpg", one);
            json(z, P + "Photos from 2020/IMG_0001.jpg(1).json", "IMG_0001.jpg", "sample-C", t0 + 86400L * 400);
            put(z, P + "Photos from 2020/IMG_0006.jpg", jpeg(scene(3, 0, true)));
            json(z, P + "Photos from 2020/IMG_0006.jpg.json", "IMG_0006.jpg", "sample-F", t0 + 86400L * 401);
            put(z, P + "Photos from 2020/Screenshot_20200101-101010.png", png(scene(4, 0, false)));
            json(z, P + "Photos from 2020/Screenshot_20200101-101010.png.json", "Screenshot_20200101-101010.png", "sample-S", t0 + 86400L * 402);
            String longName = "PXL_20230615_123456789.NIGHT.PORTRAIT-01.COVER.jpg";
            put(z, P + "Photos from 2023/" + longName, jpeg(scene(5, 0, false)));
            json(z, P + "Photos from 2023/" + (longName + ".supplemental-metadata").substring(0, 46) + ".json", longName, "sample-D", t0 + 86400L * 1600);
            for (int i = 0; i < 22; i++) {
                String n = "IMG_10" + (i < 10 ? "0" : "") + i + ".jpg";
                put(z, P + "Photos from 2021/" + n, jpeg(scene(20 + i, 0, false)));
                json(z, P + "Photos from 2021/" + n + ".json", n, "sample-G" + i, t0 + 86400L * (800 + i));
            }
            ZipEntry v = new ZipEntry(P + "Photos from 2021/VID_0001.mp4");
            z.putNextEntry(v);
            byte[] zeros = new byte[1 << 20];
            for (int i = 0; i < 120; i++) z.write(zeros);
            z.closeEntry();
            json(z, P + "Photos from 2021/VID_0001.mp4.json", "VID_0001.mp4", "sample-V", t0 + 86400L * 900);
            put(z, "Takeout/archive_browser.html", "<html></html>".getBytes(StandardCharsets.UTF_8));
        } finally { z.close(); }
        return f;
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }

    /** A .json like Takeout's; the address is made up (it opens Google Photos, which will not find it). */
    private static void json(ZipOutputStream z, String path, String title, String id, long taken) throws Exception {
        String s = "{\n  \"title\": \"" + title + "\",\n  \"description\": \"\",\n  \"imageViews\": \"0\",\n"
                + "  \"creationTime\": {\"timestamp\": \"" + (taken + 60) + "\"},\n  \"photoTakenTime\": {\"timestamp\": \"" + taken + "\"},\n"
                + "  \"url\": \"https://photos.google.com/photo/" + id + "\"\n}";
        put(z, path, s.getBytes(StandardCharsets.UTF_8));
    }

    /** A made-up photo: shapes and fine dots (sharp); shift brightens it a little; blurry draws it small and stretches it. */
    private static Bitmap scene(long seed, int shift, boolean blurry) {
        Random r = new Random(seed);
        Bitmap b = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        c.drawColor(Color.rgb(r.nextInt(200) + shift, r.nextInt(200) + shift, r.nextInt(200) + shift));
        for (int i = 0; i < 60; i++) {
            p.setColor(Color.rgb(Math.min(255, r.nextInt(240) + shift), Math.min(255, r.nextInt(240) + shift), Math.min(255, r.nextInt(240) + shift)));
            float x = r.nextInt(1200), y = r.nextInt(900), w = 30 + r.nextInt(300), h = 30 + r.nextInt(300);
            if (r.nextBoolean()) c.drawRect(x, y, x + w, y + h, p); else c.drawOval(x, y, x + w, y + h, p);
        }
        for (int i = 0; i < 20000; i++) b.setPixel(r.nextInt(1200), r.nextInt(900), r.nextBoolean() ? Color.WHITE : Color.BLACK);
        if (!blurry) return b;
        Bitmap s = Bitmap.createScaledBitmap(b, 75, 56, true);
        Bitmap out = Bitmap.createScaledBitmap(s, 1200, 900, true);
        b.recycle(); s.recycle();
        return out;
    }

    private static byte[] jpeg(Bitmap b) { ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 90, o); b.recycle(); return o.toByteArray(); }

    private static byte[] png(Bitmap b) { ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o); b.recycle(); return o.toByteArray(); }
}
