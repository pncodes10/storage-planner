package com.storageplanner.test;

import com.storageplanner.core.*;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import javax.imageio.ImageIO;

/** The rules new in 4.6: empty files, broken pictures, a payment QR stand, and no app cache under 1 MB. */
public final class NewRulesTest {
    static int checks, fails;
    static final long NOW = 1792000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static byte[] picture(String format, int seed) throws Exception {
        BufferedImage im = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        Random r = new Random(seed);
        for (int i = 0; i < 300; i++) { g.setColor(new Color(r.nextInt(0xFFFFFF))); g.fillRect(r.nextInt(640), r.nextInt(480), 60, 40); }
        g.dispose();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ImageIO.write(im, format, o);
        return o.toByteArray();
    }

    static File put(File dev, String rel, byte[] b, double ageDays) throws Exception {
        File f = new File(dev, "sdcard/" + rel);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), b);
        f.setLastModified(NOW - Math.round(ageDays * DAY));
        return f;
    }

    static final Scanner.Progress QUIET = new Scanner.Progress() { public void update(String s, int d, int t) {} public boolean cancelled() { return false; } };

    static String reason(UnitBuilder ub, String rel) {
        for (Unit u : ub.units) if (u.id.equals(rel)) for (Option o : u.options) if (o.action.equals("delete")) return o.technique;
        return null;
    }

    static FileItem item(Scanner.Result r, String rel) { for (FileItem f : r.files) if (f.rel.equals(rel)) return f; return null; }

    public static void main(String[] args) throws Exception {
        emptyAndBroken();
        System.out.println("NewRulesTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static void emptyAndBroken() throws Exception {
        File dev = Files.createTempDirectory("newrules").toFile();
        new File(dev, "meta").mkdirs();
        Files.write(new File(dev, "meta/usagestats.json").toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        byte[] none = new byte[0], jpg = picture("jpg", 1), png = picture("png", 2);
        byte[] junk = new byte[9000]; new Random(4).nextBytes(junk);
        for (int i = 0; i < junk.length; i++) if (junk[i] == (byte) 0xFF) junk[i] = 1;
        byte[] noise = junk.clone(); noise[0] = (byte) 0xFF; noise[1] = (byte) 0xD8; noise[2] = (byte) 0xFF; noise[3] = (byte) 0xE0;
        byte[] badPng = junk.clone(); System.arraycopy(png, 0, badPng, 0, 8);
        byte[] zeros = new byte[30000]; System.arraycopy(noise, 0, zeros, 0, 4);
        byte[] half = Arrays.copyOf(jpg, jpg.length / 2);
        byte[] rare = junk.clone();                                                   // a lossless JPEG: rare, so never called broken
        byte[] head = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xC3, 0, 11, 8, 0, 16, 0, 16, 1, 1, 0x11, 0};
        System.arraycopy(head, 0, rare, 0, head.length);
        byte[] preview = Arrays.copyOf(noise, noise.length + jpg.length); System.arraycopy(jpg, 0, preview, noise.length, jpg.length);
        // empty
        put(dev, "Download/note.txt", none, 5); put(dev, "Download/today.txt", none, 0.4); put(dev, "Pictures/Album/.nomedia", none, 50);
        put(dev, "Documents/.config/state", none, 50); put(dev, "DCIM/Camera/IMG_0.jpg", none, 5); put(dev, "WhatsApp/Databases/x.lock", none, 50);
        put(dev, "Music/song.mp3", none, 9);
        // pictures
        put(dev, "DCIM/Camera/good.jpg", jpg, 5); put(dev, "DCIM/Camera/noise.jpg", noise, 5); put(dev, "DCIM/Camera/noise_new.jpg", noise, 0.5);
        put(dev, "Pictures/bad.png", badPng, 40); put(dev, "Download/zeros.jpg", zeros, 40); put(dev, "DCIM/Camera/half.jpg", half, 5);
        put(dev, "Pictures/rare.jpg", rare, 40); put(dev, "Pictures/preview.jpg", preview, 40); put(dev, "Pictures/.hidden/noise.jpg", Arrays.copyOf(noise, 8000), 40);
        byte[] webp = junk.clone(); System.arraycopy("RIFF____WEBP".getBytes("US-ASCII"), 0, webp, 0, 12);
        put(dev, "Pictures/cannot_tell.webp", webp, 40);
        JvmPlatform pf = new JvmPlatform(dev.getPath());
        Scanner.Result r = Scanner.scan(pf, QUIET);
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34);
        check("an empty file older than a day goes", Techniques.EMPTY.equals(reason(ub, "Download/note.txt")) && Techniques.EMPTY.equals(reason(ub, "DCIM/Camera/IMG_0.jpg")) && Techniques.EMPTY.equals(reason(ub, "Music/song.mp3")));
        check("one from today stays", reason(ub, "Download/today.txt") == null);
        check("hidden ones stay (.nomedia, a file in a hidden folder)", reason(ub, "Pictures/Album/.nomedia") == null && reason(ub, "Documents/.config/state") == null);
        check("so do an app's own markers", "wa_other".equals(item(r, "WhatsApp/Databases/x.lock").area) && reason(ub, "WhatsApp/Databases/x.lock") == null);
        check("a picture of which nothing shows is broken: noise, zeros, a damaged PNG", Techniques.EMPTY.equals(reason(ub, "DCIM/Camera/noise.jpg"))
                && Techniques.EMPTY.equals(reason(ub, "Download/zeros.jpg")) && Techniques.EMPTY.equals(reason(ub, "Pictures/bad.png")));
        check("from today, or hidden: not yet, never", !Techniques.EMPTY.equals(reason(ub, "DCIM/Camera/noise_new.jpg")) && item(r, "DCIM/Camera/noise_new.jpg").opens == BrokenCheck.BROKEN
                && reason(ub, "Pictures/.hidden/noise.jpg") == null);
        check("a picture cut off halfway still shows its upper part: not broken", item(r, "DCIM/Camera/half.jpg").opens != BrokenCheck.BROKEN && !Techniques.EMPTY.equals(reason(ub, "DCIM/Camera/half.jpg")));
        check("a rare kind of JPEG, one with a preview inside, a format this device does not show: no answer", item(r, "Pictures/rare.jpg").opens == BrokenCheck.UNKNOWN
                && item(r, "Pictures/preview.jpg").opens == BrokenCheck.UNKNOWN && item(r, "Pictures/cannot_tell.webp").opens == BrokenCheck.UNKNOWN);
        check("a sound picture is not asked about", item(r, "DCIM/Camera/good.jpg").opens == BrokenCheck.UNKNOWN && Boolean.FALSE.equals(Tags.of(item(r, "DCIM/Camera/good.jpg"), Tags.context(r, ub.det), NOW).brokenPicture));
        for (Unit u : ub.units) if (u.file != null) for (Option o : u.options)
            if (o.technique.equals(Techniques.EMPTY)) check("in the 100% sure group: " + u.id, Sureness.SURE.equals(o.group) && o.saved == u.file.size);
        FinalPlan.Entry e = null;
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        for (FinalPlan.Entry x : FinalPlan.build(r.files, units, null, null, null)) if (x.file.rel.equals("Download/note.txt")) e = x;
        check("it has a pile and a section of its own", FinalPlan.DELETE.equals(e.action) && Piles.EMPTY.equals(Piles.of(e)) && "empty".equals(ReviewPlan.sectionOf(e))
                && Piles.why(e).contains("nothing in it") && Piles.title(Piles.EMPTY).equals(ReviewPlan.sectionTitle("empty")));

        // ---- the format before this one: nothing asked yet. The next analysis, also one that goes on, asks once
        ResultStore.Saved sv = new ResultStore.Saved();
        sv.result = r; sv.est = new Estimates();
        ByteArrayOutputStream o18 = new ByteArrayOutputStream(), o19 = new ByteArrayOutputStream();
        ResultStore.write(o18, sv, 18); ResultStore.write(o19, sv);
        Scanner.Result r18 = ResultStore.read(new ByteArrayInputStream(o18.toByteArray())).result, r19 = ResultStore.read(new ByteArrayInputStream(o19.toByteArray())).result;
        check("kept in the results; unknown in results of 4.6.1 (format 18)", item(r19, "DCIM/Camera/noise.jpg").opens == BrokenCheck.BROKEN && item(r18, "DCIM/Camera/noise.jpg").opens == BrokenCheck.UNKNOWN);
        Scanner.Options opt = new Scanner.Options();
        opt.previous = new HashMap<String, FileItem>();
        for (FileItem f : r18.files) opt.previous.put(f.rel, f);
        final int[] asked = {0};
        JvmPlatform counting = new JvmPlatform(dev.getPath()) { @Override public int opens(FileItem f) { asked[0]++; return super.opens(f); } };
        Scanner.Result next = Scanner.scan(counting, QUIET, opt);
        check("pictures an older version was done with are asked about once", item(next, "DCIM/Camera/noise.jpg").opens == BrokenCheck.BROKEN && next.resumed > 5 && asked[0] >= 5 && asked[0] <= 9);
        put(dev, "DCIM/Camera/noise.jpg", noise, 5);
        opt.previous = new HashMap<String, FileItem>();
        for (FileItem f : next.files) opt.previous.put(f.rel, f);
        JvmPlatform blind = new JvmPlatform(dev.getPath()) { @Override public int opens(FileItem f) { return BrokenCheck.UNKNOWN; } };
        check("a broken answer is asked again in every analysis, never copied", item(Scanner.scan(blind, QUIET, opt), "DCIM/Camera/noise.jpg").opens == BrokenCheck.UNKNOWN);

        // ---- anything else that could be the reason: no answer
        FileItem f = item(r, "DCIM/Camera/noise.jpg");
        check("a decoder that fails, or cannot show a sound picture now: no answer", BrokenCheck.look(f, decoder(true, null)) == BrokenCheck.UNKNOWN && BrokenCheck.look(f, decoder(false, false)) == BrokenCheck.UNKNOWN
                && BrokenCheck.look(f, decoder(true, false)) == BrokenCheck.BROKEN && BrokenCheck.look(f, decoder(true, true)) == BrokenCheck.OPENS);
        FileItem other = new FileItem(f.rel, f.abs, f.size + 1, f.mtime); other.type = "jpeg";
        FileItem heic = new FileItem(f.rel, f.abs, f.size, f.mtime); heic.type = "heic";
        check("a file that is not as it was, and HEIC: no answer", BrokenCheck.look(other, decoder(true, false)) == BrokenCheck.UNKNOWN && BrokenCheck.look(heic, decoder(true, false)) == BrokenCheck.UNKNOWN);
    }

    static BrokenCheck.Decoder decoder(final boolean works, final Boolean shows) {
        return new BrokenCheck.Decoder() {
            public boolean works(String type) { return works; }
            public boolean shows(String path) { if (shows == null) throw new OutOfMemoryError("test"); return shows; }
        };
    }
}
