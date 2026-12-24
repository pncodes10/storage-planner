package com.storageplanner.test;

import com.storageplanner.core.ImageFeatures;
import com.storageplanner.core.Takeout;
import com.storageplanner.core.ZipStream;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import javax.imageio.ImageIO;

/**
 * Google Photos from a Takeout export (core/Takeout, core/ZipStream): zips read as a stream (stored, deflated, sizes after
 * the data, Zip64), .json names with Takeout's quirks matched to their photos, albums not counted twice, and copies,
 * similar shots, blurry photos, big videos and screenshots found in a synthetic export split over two zip parts.
 */
public final class TakeoutTest {
    static int checks, fails;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) throws Exception {
        names();
        zipStream();
        export();
        many();
        System.out.println("TakeoutTest: " + (checks - fails) + " of " + checks + " passed");
        if (fails > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ names
    static String[] k(String s) { return Takeout.sidecarKey(s); }

    static void names() {
        check("classic json", eq(k("IMG_1.jpg.json"), "IMG_1.jpg", ""));
        check("supplemental", eq(k("IMG_1.jpg.supplemental-metadata.json"), "IMG_1.jpg", ""));
        check("supplemental cut", eq(k("IMG_20200101_123456_123.jpg.supplemental-metad.json"), "IMG_20200101_123456_123.jpg", ""));
        check("supplemental cut short", eq(k("IMG_1.jpg.suppl.json"), "IMG_1.jpg", ""));
        check("supplemental cut to the dot-s", eq(k("IMG_1.jpg.s.json"), "IMG_1.jpg", ""));
        check("numbered", eq(k("IMG_1.jpg(1).json"), "IMG_1.jpg", "1"));
        check("supplemental numbered", eq(k("IMG_1.jpg.supplemental-metadata(2).json"), "IMG_1.jpg", "2"));
        check("album metadata is not a sidecar", k("metadata.json") == null && k("print-subscriptions.json") == null);
        check("not json", k("IMG_1.jpg") == null);
        check("cut flagged", "cut".equals(k("PXL_20230615_123456789.NIGHT.PORTRAIT-01.COVER.jpg.json".substring(0, 46) + ".json")[2]));
        check("short not cut", "".equals(k("IMG_1.jpg.json")[2]));
        check("media key numbered", eq(Takeout.mediaKey("IMG_1(2).jpg"), "IMG_1.jpg", "2"));
        check("media key plain", eq(Takeout.mediaKey("IMG_1.jpg"), "IMG_1.jpg", ""));
        check("edited", "IMG_5.jpg".equals(Takeout.unedited("IMG_5-edited.jpg")) && "IMG_5.jpg".equals(Takeout.unedited("IMG_5-bearbeitet.jpg")));
        check("not edited", Takeout.unedited("IMG_5.jpg") == null);
        check("kinds", Takeout.kind("a/IMG.JPG") == 'i' && Takeout.kind("b/V.mp4") == 'v' && Takeout.kind("c/x.json") == 0 && Takeout.kind("x.MP") == 'v');
        check("photos path", Takeout.isPhotosPath("Takeout/Google Photos/Photos from 2019/a.jpg"));
        check("photos path, German", Takeout.isPhotosPath("Takeout/Google Fotos/Fotos von 2019/a.jpg"));
        check("drive is not photos", !Takeout.isPhotosPath("Takeout/Google Drive/a.jpg") && !Takeout.isPhotosPath("Takeout/Mail/a.jpg"));
        check("a picked album", Takeout.isPhotosPath("Trip/a.jpg") && Takeout.isPhotosPath("a.jpg"));
        check("folder", Takeout.folder("Takeout/Google Photos/Photos from 2019/a.jpg").equals("Photos from 2019") && Takeout.folder("a.jpg").equals(""));
        check("year folders", Takeout.yearFolder("Photos from 2019") && Takeout.yearFolder("Fotos von 2021") && !Takeout.yearFolder("Trip to the sea")
                && !Takeout.yearFolder("2019"));
        check("screenshots", Takeout.screenshot("Screenshot_20200101-101010.png") && Takeout.screenshot("Screenshots/IMG.png") && !Takeout.screenshot("IMG_1.jpg"));

        Takeout.Sidecar s = Takeout.parseSidecar("Takeout/Google Photos/Photos from 2019/IMG_1.jpg.json",
                json("IMG_1.jpg", "https://photos.google.com/photo/AF1", 1546340400L));
        check("sidecar parsed", s != null && s.title.equals("IMG_1.jpg") && s.url.endsWith("AF1") && s.taken == 1546340400000L && s.folder.equals("Photos from 2019"));
        check("not JSON", Takeout.parseSidecar("a/IMG_1.jpg.json", "{oops") == null);
        check("no title nor url", Takeout.parseSidecar("a/IMG_1.jpg.json", "{\"x\": 1}") == null);
    }

    static boolean eq(String[] got, String key, String n) { return got != null && got[0].equals(key) && got[1].equals(n); }

    static String json(String title, String url, long taken) {
        return "{\n  \"title\": \"" + title + "\",\n  \"description\": \"\",\n  \"imageViews\": \"3\",\n"
                + "  \"creationTime\": {\"timestamp\": \"" + (taken + 100) + "\", \"formatted\": \"x\"},\n"
                + "  \"photoTakenTime\": {\"timestamp\": \"" + taken + "\", \"formatted\": \"x\"},\n"
                + "  \"geoData\": {\"latitude\": 0.0, \"longitude\": 0.0},\n  \"url\": \"" + url + "\"\n}";
    }

    // ------------------------------------------------------------------ the zip reader
    static void zipStream() throws Exception {
        Random r = new Random(7);
        Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
        files.put("a/empty.txt", new byte[0]);
        files.put("a/text.txt", "hello hello hello hello hello".getBytes(StandardCharsets.UTF_8));
        byte[] rnd = new byte[300000]; r.nextBytes(rnd);
        files.put("b/random.bin", rnd);
        byte[] big = new byte[200000]; for (int i = 0; i < big.length; i++) big[i] = (byte) (i % 7);
        files.put("b/ünïcode name.bin", big);
        for (int method : new int[]{ZipEntry.DEFLATED, ZipEntry.STORED}) {
            byte[] zip = makeZip(files, method);
            Map<String, byte[]> got = readAll(zip, true);
            check("read back, method " + method, same(files, got));
            Map<String, byte[]> skipped = readAll(zip, false);
            check("skip unread entries, method " + method, skipped.keySet().equals(files.keySet()));
            // the same archive as ZipFile sees it
            File f = File.createTempFile("zipstream", ".zip");
            try { write(f, zip); ZipFile zf = new ZipFile(f); check("ZipFile agrees, method " + method, zf.size() == files.size()); zf.close(); }
            finally { f.delete(); }
        }
        // mixed: stored and deflated in one archive, read through a stream that gives a few bytes at a time
        byte[] mixed = makeMixed(files);
        check("mixed, trickling stream", same(files, readAll(new Trickle(mixed), true)));
        // a stored entry whose sizes are in a Zip64 extra field
        byte[] z64 = zip64Entry("big/one.bin", rnd);
        Map<String, byte[]> g64 = readAll(z64, true);
        check("zip64 sizes", g64.size() == 1 && java.util.Arrays.equals(g64.get("big/one.bin"), rnd));
        // stored entries whose sizes come after the data (bit 3), one with a fake descriptor signature inside its data
        byte[] tricky = new byte[70000]; r.nextBytes(tricky);
        byte[] fake = {'P', 'K', 7, 8, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12};
        System.arraycopy(fake, 0, tricky, 65530, fake.length);        // also across the reader's 64 KiB buffer
        System.arraycopy(fake, 0, tricky, 100, fake.length);
        Map<String, byte[]> later = new LinkedHashMap<String, byte[]>();
        later.put("s/one.bin", tricky);
        later.put("s/empty.bin", new byte[0]);
        later.put("s/two.txt", "second entry".getBytes(StandardCharsets.UTF_8));
        byte[] sl = storedLater(later);
        check("stored, sizes after the data", same(later, readAll(sl, true)));
        check("stored, sizes after the data, trickling", same(later, readAll(new Trickle(sl), true)));
        check("stored, sizes after the data, skipped", readAll(sl, false).keySet().equals(later.keySet()));
        // junk is not an archive: no entries, no exception
        check("not a zip", readAll("this is not a zip file".getBytes(StandardCharsets.UTF_8), true).isEmpty());
        // cut short in the middle of an entry: an error, not a hang
        byte[] cut = java.util.Arrays.copyOf(makeZip(files, ZipEntry.DEFLATED), 1000);
        boolean threw = false;
        try { readAll(cut, true); } catch (IOException e) { threw = true; }
        check("cut-short zip throws", threw);
    }

    static boolean same(Map<String, byte[]> a, Map<String, byte[]> b) {
        if (!a.keySet().equals(b.keySet())) { System.out.println("  names " + a.keySet() + " vs " + b.keySet()); return false; }
        for (String k : a.keySet()) if (!java.util.Arrays.equals(a.get(k), b.get(k))) { System.out.println("  differs: " + k); return false; }
        return true;
    }

    static Map<String, byte[]> readAll(byte[] zip, boolean read) throws IOException { return readAll(new ByteArrayInputStream(zip), read); }

    static Map<String, byte[]> readAll(InputStream in, boolean read) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipStream z = new ZipStream(in);
        for (ZipStream.Entry e; (e = z.next()) != null; ) {
            if (e.isDirectory()) continue;
            if (!read) { m.put(e.name, null); continue; }
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            InputStream d = z.data();
            byte[] b = new byte[777];
            for (int n; (n = d.read(b)) > 0; ) o.write(b, 0, n);
            m.put(e.name, o.toByteArray());
        }
        return m;
    }

    static byte[] makeZip(Map<String, byte[]> files, int method) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo, StandardCharsets.UTF_8);
        z.setMethod(method);
        for (Map.Entry<String, byte[]> f : files.entrySet()) put(z, f.getKey(), f.getValue(), method);
        z.close();
        return bo.toByteArray();
    }

    static byte[] makeMixed(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo, StandardCharsets.UTF_8);
        int i = 0;
        for (Map.Entry<String, byte[]> f : files.entrySet()) put(z, f.getKey(), f.getValue(), i++ % 2 == 0 ? ZipEntry.STORED : ZipEntry.DEFLATED);
        z.close();
        return bo.toByteArray();
    }

    static void put(ZipOutputStream z, String name, byte[] data, int method) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setMethod(method);
        if (method == ZipEntry.STORED) {
            CRC32 c = new CRC32(); c.update(data);
            e.setSize(data.length); e.setCompressedSize(data.length); e.setCrc(c.getValue());
        }
        z.putNextEntry(e);
        z.write(data);
        z.closeEntry();
    }

    /** One stored entry whose local header says 0xFFFFFFFF and gives the sizes in a Zip64 extra field. */
    static byte[] zip64Entry(String name, byte[] data) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] nb = name.getBytes(StandardCharsets.UTF_8);
        CRC32 c = new CRC32(); c.update(data);
        le(o, 0x04034b50, 4); le(o, 45, 2); le(o, 0x800, 2); le(o, 0, 2); le(o, 0, 4); le(o, c.getValue(), 4);
        le(o, 0xFFFFFFFFL, 4); le(o, 0xFFFFFFFFL, 4); le(o, nb.length, 2); le(o, 20, 2);
        o.write(nb);
        le(o, 1, 2); le(o, 16, 2); le(o, data.length, 8); le(o, data.length, 8);
        o.write(data);
        le(o, 0x02014b50, 4);                                            // the start of a central directory: the end of the entries
        return o.toByteArray();
    }

    /** Stored entries with bit 3: zero sizes in the local header, then the data, then a signed descriptor. */
    static byte[] storedLater(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (Map.Entry<String, byte[]> f : files.entrySet()) {
            byte[] nb = f.getKey().getBytes(StandardCharsets.UTF_8), data = f.getValue();
            CRC32 c = new CRC32(); c.update(data);
            le(o, 0x04034b50, 4); le(o, 20, 2); le(o, 0x808, 2); le(o, 0, 2); le(o, 0, 4); le(o, 0, 4);
            le(o, 0, 4); le(o, 0, 4); le(o, nb.length, 2); le(o, 0, 2);
            o.write(nb);
            o.write(data);
            le(o, 0x08074b50, 4); le(o, c.getValue(), 4); le(o, data.length, 4); le(o, data.length, 4);
        }
        le(o, 0x02014b50, 4);
        return o.toByteArray();
    }

    static void le(ByteArrayOutputStream o, long v, int n) { for (int i = 0; i < n; i++) o.write((int) (v >>> (8 * i)) & 0xFF); }

    /** A stream that hands out at most 5 bytes per read (like a slow pipe). */
    static final class Trickle extends InputStream {
        final byte[] b; int p;
        Trickle(byte[] b) { this.b = b; }
        public int read() { return p < b.length ? b[p++] & 0xFF : -1; }
        public int read(byte[] d, int off, int len) {
            if (p >= b.length) return -1;
            int n = Math.min(Math.min(len, 5), b.length - p);
            System.arraycopy(b, p, d, off, n); p += n; return n;
        }
    }

    // ------------------------------------------------------------------ a synthetic export
    /** The desktop's version of the phone's measuring: ImageIO decode, luma, the same fingerprint and sharpness. */
    static final class JvmMeasurer implements Takeout.Measurer {
        public boolean measure(byte[] b, int len, Takeout.Item it) {
            try {
                BufferedImage im = ImageIO.read(new ByteArrayInputStream(b, 0, len));
                if (im == null) return false;
                int w = im.getWidth(), h = im.getHeight();
                int[] l = new int[w * h];
                for (int y = 0; y < h; y++)
                    for (int x = 0; x < w; x++) {
                        int p = im.getRGB(x, y);
                        l[y * w + x] = (299 * ((p >> 16) & 255) + 587 * ((p >> 8) & 255) + 114 * (p & 255)) / 1000;
                    }
                it.width = w; it.height = h;
                it.phash = ImageFeatures.phash(l, w, h); it.hasPhash = true;
                it.sharp = ImageFeatures.sharpness(l, w, h);
                return true;
            } catch (IOException e) { return false; }
        }
    }

    static BufferedImage scene(long seed) {
        Random r = new Random(seed);
        BufferedImage im = new BufferedImage(512, 384, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        g.setColor(new Color(r.nextInt(256), r.nextInt(256), r.nextInt(256)));
        g.fillRect(0, 0, 512, 384);
        for (int i = 0; i < 40; i++) {
            g.setColor(new Color(r.nextInt(256), r.nextInt(256), r.nextInt(256)));
            int x = r.nextInt(512), y = r.nextInt(384), w = 20 + r.nextInt(150), h = 20 + r.nextInt(150);
            if (r.nextBoolean()) g.fillRect(x, y, w, h); else g.fillOval(x, y, w, h);
        }
        for (int i = 0; i < 4000; i++) {                                 // fine detail: a sharp photo
            int x = r.nextInt(512), y = r.nextInt(384);
            im.setRGB(x, y, r.nextBoolean() ? 0xFFFFFF : 0);
        }
        g.dispose();
        return im;
    }

    /** The same picture a little brighter here and there: another shot of the same moment. */
    static BufferedImage nudge(BufferedImage src) {
        BufferedImage im = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < src.getHeight(); y++)
            for (int x = 0; x < src.getWidth(); x++) {
                int p = src.getRGB(x, y), d = (x / 64 + y / 64) % 3 == 0 ? 6 : 0;
                int rr = Math.min(255, ((p >> 16) & 255) + d), gg = Math.min(255, ((p >> 8) & 255) + d), bb = Math.min(255, (p & 255) + d);
                im.setRGB(x, y, (rr << 16) | (gg << 8) | bb);
            }
        return im;
    }

    static BufferedImage blur(BufferedImage src, int rad) {
        int w = src.getWidth(), h = src.getHeight();
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int r = 0, g = 0, b = 0, n = 0;
                for (int dy = -rad; dy <= rad; dy += 2)
                    for (int dx = -rad; dx <= rad; dx += 2) {
                        int xx = Math.min(w - 1, Math.max(0, x + dx)), yy = Math.min(h - 1, Math.max(0, y + dy));
                        int p = src.getRGB(xx, yy);
                        r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255; n++;
                    }
                im.setRGB(x, y, ((r / n) << 16) | ((g / n) << 8) | (b / n));
            }
        return im;
    }

    static byte[] jpeg(BufferedImage im) throws IOException { ByteArrayOutputStream o = new ByteArrayOutputStream(); ImageIO.write(im, "jpg", o); return o.toByteArray(); }
    static byte[] png(BufferedImage im) throws IOException { ByteArrayOutputStream o = new ByteArrayOutputStream(); ImageIO.write(im, "png", o); return o.toByteArray(); }
    static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    static final String P = "Takeout/Google Photos/";
    static final long T0 = 1546340400L;            // 1 Jan 2019, seconds

    static void export() throws Exception {
        byte[] one = jpeg(scene(1)), oneAgain = jpeg(nudge(scene(1))), soft = jpeg(blur(scene(3), 9)), shot = png(scene(4));
        String longName = "PXL_20230615_123456789.NIGHT.PORTRAIT-01.COVER.jpg";
        String longJson = (longName + ".supplemental-metadata").substring(0, 46) + ".json";
        check("the cut name is Takeout's length", longJson.length() == 51);

        Map<String, byte[]> part1 = new LinkedHashMap<String, byte[]>(), part2 = new LinkedHashMap<String, byte[]>();
        part1.put(P + "Photos from 2019/IMG_0001.jpg", one);
        part1.put(P + "Photos from 2019/IMG_0001.jpg.json", utf8(json("IMG_0001.jpg", "https://photos.google.com/photo/A", T0)));
        part1.put(P + "Photos from 2019/IMG_0002.jpg", oneAgain);                              // similar to IMG_0001, 5 s later
        part1.put(P + "Photos from 2019/IMG_0002.jpg.supplemental-metadata.json", utf8(json("IMG_0002.jpg", "https://photos.google.com/photo/B", T0 + 5)));
        part1.put(P + "Trip to the sea/IMG_0001.jpg", one);                                    // the album's copy of A: the same item
        part1.put(P + "Trip to the sea/IMG_0001.jpg.json", utf8(json("IMG_0001.jpg", "https://photos.google.com/photo/A", T0)));
        part1.put(P + "Trip to the sea/metadata.json", utf8("{\"title\": \"Trip to the sea\"}"));
        part1.put(P + "Photos from 2020/IMG_0001(1).jpg", one);                                // uploaded twice: a real copy
        part1.put(P + "Photos from 2020/" + longJson, utf8(json(longName, "https://photos.google.com/photo/D", T0 + 86400 * 400)));
        part1.put(P + "Photos from 2020/VID_0001.mp4.json", utf8(json("VID_0001.mp4", "https://photos.google.com/photo/V", T0 + 86400 * 401)));
        part1.put(P + "Photos from 2020/IMG_0009.jpg.json", utf8(json("IMG_0009.jpg", "https://photos.google.com/photo/L", T0 + 86400 * 402)));
        part1.put("Takeout/Google Drive/notes/receipt.jpg", jpeg(scene(99)));                   // not Google Photos
        part1.put("Takeout/archive_browser.html", utf8("<html></html>"));

        part2.put(P + "Photos from 2020/IMG_0001.jpg(1).json", utf8(json("IMG_0001.jpg", "https://photos.google.com/photo/C", T0 + 86400 * 399)));
        part2.put(P + "Photos from 2020/" + longName, jpeg(scene(5)));
        part2.put(P + "Photos from 2020/IMG_0005-edited.jpg", jpeg(scene(6)));
        part2.put(P + "Photos from 2020/IMG_0005.jpg", jpeg(scene(7)));
        part2.put(P + "Photos from 2020/IMG_0005.jpg.json", utf8(json("IMG_0005.jpg", "https://photos.google.com/photo/E", T0 + 86400 * 500)));
        part2.put(P + "Photos from 2020/IMG_0006.jpg", soft);
        part2.put(P + "Photos from 2020/IMG_0006.jpg.json", utf8(json("IMG_0006.jpg", "https://photos.google.com/photo/F", T0 + 86400 * 501)));
        part2.put(P + "Photos from 2020/Screenshot_20200101-101010.png", shot);
        part2.put(P + "Photos from 2020/Screenshot_20200101-101010.png.json", utf8(json("Screenshot_20200101-101010.png", "https://photos.google.com/photo/S", T0 + 86400 * 502)));
        byte[] video = new byte[5000]; new Random(3).nextBytes(video);
        part2.put(P + "Photos from 2020/VID_0001.mp4", video);                                 // its .json is in part 1
        part2.put(P + "Photos from 2020/IMG_0009.jpg", jpeg(scene(9)));
        part2.put(P + "Photos from 2020/IMG_0009.MP4", new byte[1500]);                          // the live photo's video
        for (int i = 0; i < 6; i++) {                                                           // more ordinary photos (for "blurry")
            String n = "IMG_10" + i + ".jpg";
            part2.put(P + "Photos from 2020/" + n, jpeg(scene(20 + i)));
            part2.put(P + "Photos from 2020/" + n + ".json", utf8(json(n, "https://photos.google.com/photo/G" + i, T0 + 86400 * (600 + i))));
        }

        Takeout.Options opt = new Takeout.Options();
        opt.bigVideoBytes = 4000;
        opt.minForBlur = 5;
        Takeout.Reader rd = new Takeout.Reader(new JvmMeasurer(), opt);
        rd.zip("takeout-001.zip", new ByteArrayInputStream(makeZip(part1, ZipEntry.DEFLATED)), null);
        rd.zip("takeout-002.zip", new ByteArrayInputStream(makeMixed(part2)), null);
        Takeout.Result r = rd.finish();

        Map<String, Takeout.Item> byName = new LinkedHashMap<String, Takeout.Item>();
        for (Takeout.Item i : r.items) byName.put(i.folder + "/" + i.name, i);
        check("drive photo left out", !byName.containsKey("notes/receipt.jpg"));
        check("album copy folded into its year folder", !byName.containsKey("Trip to the sea/IMG_0001.jpg")
                && byName.get("Photos from 2019/IMG_0001.jpg").aliases == 1);
        check("items counted once: " + r.items.size(), r.items.size() == 17);
        check("photos and videos", r.videos == 2 && r.photos == 15);
        long total = 0; for (Takeout.Item i : r.items) total += i.size;
        check("total size", r.bytes == total && total > 0);
        check("sidecar: classic", "https://photos.google.com/photo/A".equals(byName.get("Photos from 2019/IMG_0001.jpg").url));
        check("sidecar: supplemental", "https://photos.google.com/photo/B".equals(byName.get("Photos from 2019/IMG_0002.jpg").url));
        check("sidecar: (1) moved to the end, other zip part", "https://photos.google.com/photo/C".equals(byName.get("Photos from 2020/IMG_0001(1).jpg").url));
        check("sidecar: cut name", "https://photos.google.com/photo/D".equals(byName.get("Photos from 2020/" + longName).url));
        check("sidecar: edited copy shares the original's", "https://photos.google.com/photo/E".equals(byName.get("Photos from 2020/IMG_0005-edited.jpg").url));
        check("sidecar: video's json in the other part", "https://photos.google.com/photo/V".equals(byName.get("Photos from 2020/VID_0001.mp4").url));
        check("sidecar: live photo's video", "https://photos.google.com/photo/L".equals(byName.get("Photos from 2020/IMG_0009.MP4").url));
        check("taken time from the json", byName.get("Photos from 2019/IMG_0001.jpg").taken == T0 * 1000L);
        check("matched count", r.matched >= 16);

        Takeout.Section copies = r.section(Takeout.COPIES);
        check("one group of copies", copies.groups.size() == 1 && copies.groups.get(0).items.size() == 2);
        check("the year-2019 one is kept", copies.groups.get(0).keeper.url.endsWith("/A") && copies.groups.get(0).suggested().get(0).url.endsWith("/C"));
        check("copies free one file", copies.bytes() == one.length);
        Takeout.Section similar = r.section(Takeout.SIMILAR);
        check("similar shots found", similar.groups.size() == 1 && similar.groups.get(0).items.size() == 2);
        Takeout.Section blurry = r.section(Takeout.BLURRY);
        check("blurry photo found", blurry.count() == 1 && blurry.suggested().get(0).name.equals("IMG_0006.jpg"));
        Takeout.Section big = r.section(Takeout.BIG_VIDEOS);
        check("big video found", big.count() == 1 && big.suggested().get(0).name.equals("VID_0001.mp4"));
        Takeout.Section scr = r.section(Takeout.SCREENSHOTS);
        check("screenshot found", scr.count() == 1 && scr.suggested().get(0).name.startsWith("Screenshot_"));
        check("nothing suggested twice", r.suggested().size() == copies.count() + similar.count() + blurry.count() + big.count() + scr.count());

        // the list to delete in Google Photos
        Set<String> done = new HashSet<String>();
        String list = Takeout.deleteList(r, done, java.util.TimeZone.getTimeZone("UTC"));
        check("delete list heading", list.startsWith("Delete these " + r.suggested().size() + " in Google Photos ("));
        check("delete list has links", list.contains("https://photos.google.com/photo/C") && list.contains("Exact copies:"));
        done.add(copies.groups.get(0).suggested().get(0).id());
        String rest = Takeout.deleteList(r, done, null);
        check("done items leave the list", !rest.contains("https://photos.google.com/photo/C") && rest.startsWith("Delete these " + (r.suggested().size() - 1) + " "));

        // saved and read back
        String saved = Takeout.save(r);
        Takeout.Result back = Takeout.load(saved, opt);
        check("loads back", back != null && back.items.size() == r.items.size() && back.bytes == r.bytes);
        for (String s : Takeout.SECTIONS)
            check("same " + s + " after loading", back.section(s).count() == r.section(s).count() && back.section(s).bytes() == r.section(s).bytes());
        check("names with tabs survive", Takeout.load(Takeout.MAGIC + "\nitem\ts\ta/b\\tc.jpg\t5\ti\tab\t\t-1.0\t0\t0\t0\t\t\t00\t0\n", opt).items.get(0).name.equals("b\tc.jpg"));
        check("not a saved result", Takeout.load("hello", opt) == null);
    }

    /** Thousands of files: streamed and grouped quickly, with only the list of items kept. */
    static void many() throws Exception {
        final int N = 6000;
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        Random r = new Random(1);
        for (int i = 0; i < N; i++) {
            byte[] b = new byte[200 + r.nextInt(300)]; r.nextBytes(b);
            put(z, P + "Photos from 2021/IMG_" + i + ".jpg", b, ZipEntry.DEFLATED);
            put(z, P + "Photos from 2021/IMG_" + i + ".jpg.json", utf8(json("IMG_" + i + ".jpg", "https://photos.google.com/photo/X" + i, 1600000000L + i * 60)), ZipEntry.DEFLATED);
        }
        z.close();
        // fake measuring: every picture gets its own fingerprint, except pairs (2k, 2k+1) which look alike
        Takeout.Reader rd = new Takeout.Reader(new Takeout.Measurer() {
            public boolean measure(byte[] b, int len, Takeout.Item it) {
                int n = Integer.parseInt(it.name.substring(4, it.name.indexOf('.')));
                it.width = 4000; it.height = 3000; it.hasPhash = true; it.sharp = 1;
                it.phash = n % 100 < 10 ? (n / 2) * 0x9E3779B97F4A7C15L : n * 0x9E3779B97F4A7C15L ^ n;
                return true;
            }
        }, null);
        long t = System.currentTimeMillis();
        final long[] last = {0};
        rd.zip("big.zip", new ByteArrayInputStream(bo.toByteArray()), new Takeout.Progress() {
            public void at(String source, String entry, long bytesRead) { last[0] = bytesRead; }
            public boolean cancelled() { return false; }
        });
        Takeout.Result res = rd.finish();
        long ms = System.currentTimeMillis() - t;
        check("all items read", res.items.size() == N && res.matched == N);
        check("progress reaches the end", last[0] > bo.size() / 2);
        check("pairs found as similar: " + res.section(Takeout.SIMILAR).groups.size(), res.section(Takeout.SIMILAR).groups.size() == N / 100 * 5);
        check("quick enough: " + ms + " ms", ms < 20000);
        // cancelling stops early
        Takeout.Reader rc = new Takeout.Reader(new JvmMeasurer(), null);
        final int[] seen = {0};
        rc.zip("big.zip", new ByteArrayInputStream(bo.toByteArray()), new Takeout.Progress() {
            public void at(String source, String entry, long bytesRead) { seen[0]++; }
            public boolean cancelled() { return seen[0] >= 10; }
        });
        check("cancel stops reading", seen[0] == 10);
    }

    static void write(File f, byte[] b) throws IOException { FileOutputStream o = new FileOutputStream(f); try { o.write(b); } finally { o.close(); } }
}
