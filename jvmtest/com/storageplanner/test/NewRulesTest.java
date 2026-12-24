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
        payments();
        caches();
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

    /** A photo of a card with a code on it: a coloured one on a counter (a shop's stand), or white paper all over with lines of print. */
    static byte[] codePhoto(boolean stand) throws Exception {
        int w = 1600, h = 1200, n = TestFolder.QR.length, cell = stand ? 14 : 8;
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        Random r = new Random(11);
        int x0, y0;
        if (stand) {
            g.setPaint(new java.awt.GradientPaint(0, 0, new Color(120, 85, 55), w, h, new Color(70, 50, 40))); g.fillRect(0, 0, w, h);
            for (int i = 0; i < 2500; i++) { g.setColor(new Color(80 + r.nextInt(70), 55 + r.nextInt(50), 35 + r.nextInt(40))); g.fillRect(r.nextInt(w), r.nextInt(h), 20 + r.nextInt(60), 3); }
            g.setColor(new Color(95, 37, 159)); g.fillRect(480, 90, 640, 1030);
            g.setColor(Color.WHITE); g.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 64)); g.drawString("Test Pay", 640, 200);
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 40)); g.drawString("Test Shop", 700, 1050);
            x0 = (w - n * cell) / 2; y0 = 400;
            g.fillRect(x0 - 50, y0 - 50, n * cell + 100, n * cell + 100);
        } else {
            g.setColor(new Color(238, 237, 234)); g.fillRect(0, 0, w, h);
            g.setColor(new Color(40, 40, 45)); g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 26));
            for (int i = 0; i < 26; i++) g.drawString((i + 1) + ". Item no " + (1000 + i * 7) + "   qty " + (1 + i % 4) + "   rate " + (20 + i) + ".00   amount " + (40 + 3 * i) + ".00", 90, 90 + i * 42);
            x0 = 1250; y0 = 850;
        }
        g.setColor(Color.BLACK);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) if (TestFolder.QR[y].charAt(x) == '#') g.fillRect(x0 + x * cell, y0 + y * cell, cell, cell);
        g.dispose();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {                    // grain, as in a photo
            int p = im.getRGB(x, y), d = r.nextInt(11) - 5;
            im.setRGB(x, y, clip((p >> 16 & 255) + d) << 16 | clip((p >> 8 & 255) + d) << 8 | clip((p & 255) + d));
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ImageIO.write(im, "jpg", o);
        return o.toByteArray();
    }

    static int clip(int v) { return Math.max(0, Math.min(255, v)); }

    static void payments() throws Exception {
        File dev = Files.createTempDirectory("newrules").toFile();
        new File(dev, "meta").mkdirs();
        Files.write(new File(dev, "meta/usagestats.json").toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        put(dev, "DCIM/Camera/stand.jpg", codePhoto(true), 30); put(dev, "DCIM/Camera/invoice.jpg", codePhoto(false), 30);
        Scanner.Result r = Scanner.scan(new JvmPlatform(dev.getPath()), QUIET);
        FileItem s = item(r, "DCIM/Camera/stand.jpg"), v = item(r, "DCIM/Camera/invoice.jpg");
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34);
        Tags.Context ctx = Tags.context(r, ub.det);
        System.out.println("  stand: " + s.category + ", " + s.code + ", faces " + s.faces + ", page " + Tags.of(s, ctx, NOW).looksLikePage + ", text " + Tags.of(s, ctx, NOW).textRead
                + "; invoice: " + v.category + ", " + v.code + ", page " + Tags.of(v, ctx, NOW).looksLikePage);
        check("the stand's code is read, and nothing else is in the photo", PhotoMeta.CODE_UPI.equals(PhotoMeta.codeType(s.code)) && PhotoCategory.QR.equals(s.category) && s.faces == 0);
        s.textPending = false;                                                       // no text reader on the desktop: say it was read, and gave little
        ub = new UnitBuilder(r, new Estimates(), 34);
        check("a photo of a payment stand goes", Techniques.QR_STANDS.equals(reason(ub, s.rel)));
        v.textPending = false;
        check("a printed invoice with the same code does not, whatever it is sorted as", PhotoMeta.CODE_UPI.equals(PhotoMeta.codeType(v.code)) && !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), v.rel)));
        v.category = PhotoCategory.QR;
        check("not even sorted as a code: it is a page", Boolean.TRUE.equals(Tags.of(v, ctx, NOW).looksLikePage) && !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), v.rel)));
        String[][] not = {{"bill", PhotoCategory.BILL}, {"receipt", PhotoCategory.RECEIPT}, {"document", PhotoCategory.DOCUMENT}};
        for (String[] x : not) { s.category = x[1]; check("a " + x[0] + " with a payment code stays", !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel))); }
        // with Mirage's answer deciding (4.6): what it reads as a paper is one, and so is what the app's own reader read as one
        String[] papers = {PhotoCategory.BILL, PhotoCategory.RECEIPT, PhotoCategory.PAYMENT, PhotoCategory.TICKET, PhotoCategory.DOCUMENT};
        for (String x : papers) for (int k = 0; k < 2; k++) {
            s.v2Category = k == 0 ? PhotoCategory.QR : x; s.v3Category = k == 0 ? x : PhotoCategory.QR; s.mirageVersion = AlgorithmV3.VERSION;
            PhotoCategory.settle(s);
            check("a " + x + " with a payment code stays, whichever reader saw it " + k, s.category.equals(x) && !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
        }
        s.v2Category = PhotoCategory.PHOTO; s.v3Category = PhotoCategory.QR; s.mirageProof = 0; PhotoCategory.settle(s);
        check("a stand only Mirage sorted as a code goes", Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
        s.v2Category = PhotoCategory.ID; PhotoCategory.settle(s);
        check("not when the app's own reader says ID document", !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
        s.v2Category = null; s.v3Category = null; s.mirageVersion = 0;
        standOrProof(r, s);
        s.category = PhotoCategory.QR;
        s.faces = 1;
        check("one with a face stays", !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
        s.faces = -1;
        check("so does one where faces were not looked for", !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
        s.faces = 0; s.textPending = true;
        check("and one whose text is still to be read (it may be a bill)", !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
        s.textPending = false; s.code = "Link example.com";
        check("another kind of code stays", !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
        s.code = "UPI payment code for Test Shop"; s.mirageVersion = AlgorithmV3.VERSION; s.mirageStyle = AlgorithmV3.PHOTOGRAPH; s.miragePeople = 0; s.mirageProof = 0; s.mirageReference = true; r.now = NOW + 60 * DAY;
        check("it is named a payment code, not only something to remember", Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
        s.area = "wa_image";
        check("one somebody sent you stays", !Techniques.QR_STANDS.equals(reason(new UnitBuilder(r, new Estimates(), 34), s.rel)));
    }

    /** The words in the picture, read by the app (own) or only by Mirage; the category each reader makes of them. */
    static String said(Scanner.Result r, FileItem s, String words, boolean own, boolean mirage) {
        TextRules.Words w = new TextRules.Words();
        for (String x : words.split(" ")) w.add(x, 95);
        TextRules.Verdict v = TextRules.classify(w, 0.75, true, false, NOW);
        String kind = v.kind == null || v.kind.equals(PhotoCategory.DOCUMENT) || v.kind.equals(PhotoCategory.GREETING) ? PhotoCategory.QR : v.kind;      // a square code (PhotoCategory.classify)
        s.v2Category = own ? kind : PhotoCategory.QR; s.v2Date = own ? v.date : 0; s.text = own ? words.toLowerCase(java.util.Locale.ROOT) : null;
        s.mirageVersion = mirage ? AlgorithmV3.VERSION : 0; s.v3Category = mirage ? kind : null; s.v3Date = mirage ? v.date : 0; s.mirageProof = -1; s.mirageStyle = mirage ? AlgorithmV3.PHOTOGRAPH : null;
        if (mirage) {                                                // what Mirage makes of these words, as a scan has it
            Mirage.Answer a = Mirage.read("{\"text\":[{\"string\":\"" + words + "\",\"score\":0.9}]}");
            AlgorithmV3.record(s, AlgorithmV3.sort(s, null, 0.75, true, a, NOW), a);
            s.mirageStyle = AlgorithmV3.PHOTOGRAPH;
        }
        return why(r, s);
    }

    static int record(FileItem s, String words) {
        Mirage.Answer a = Mirage.read("{\"text\":[{\"string\":\"" + words + "\",\"score\":0.9}]}");
        AlgorithmV3.record(s, AlgorithmV3.sort(s, null, 0.75, true, a, NOW), a);
        return s.mirageProof;
    }

    /** The picture after its results were saved in this format and read back. */
    static FileItem saved(Scanner.Result r, FileItem s, int format) throws Exception {
        ResultStore.Saved x = new ResultStore.Saved(); x.result = r; x.est = new Estimates();
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        ResultStore.write(o, x, format);
        for (FileItem f : ResultStore.read(new java.io.ByteArrayInputStream(o.toByteArray())).result.files) if (f.rel.equals(s.rel)) return f;
        return null;
    }

    static String why(Scanner.Result r, FileItem s) {
        PhotoCategory.settle(s);
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34);
        String why = null;
        for (Unit u : ub.units) if (u.file == s) for (Option o : u.options) if (o.action.equals("delete")) { why = o.technique; break; }
        return s.category + ":" + why;
    }

    /** A shop's stand names the payment apps, so it can be sorted as a payment: it goes. A payment that was made stays. */
    static void standOrProof(Scanner.Result r, FileItem s) throws Exception {
        String[] stands = {"PhonePe Google Pay Paytm BHIM UPI Scan & Pay", "UPI ID 9876543210@ybl PhonePe Accepted here", "Scan and pay using any UPI app", "Paytm accepted here paytmqr281005050101abcdefgh@paytm",
                "Sri Ganesh Stores PhonePe Google Pay Paytm UPI ID q123456789@ybl"};
        int paid = 0, sorted = 0;
        for (String t : stands) {
            String o = said(r, s, t, true, false), b = said(r, s, t, true, true);
            if (o.startsWith("payment")) sorted++;
            check("a stand goes: " + t + " -> " + o, o.endsWith(":" + Techniques.QR_STANDS) && b.endsWith(":" + Techniques.QR_STANDS));
            String m = said(r, s, t, false, true);
            check("a stand only Mirage could read goes -> " + m, m.endsWith(":" + Techniques.QR_STANDS));
        }
        check("some of them are sorted as payments (" + sorted + ")", sorted >= 2);
        String[] proofs = {"Paid to Sri Ganesh Stores PhonePe UPI ID 9876543210@ybl", "Payment successful Google Pay UPI transaction ID 412345678901", "PhonePe Paytm UTR 412345678901", "Transaction successful PhonePe Paytm BHIM",
                "Google Pay Completed UPI ID shop@ybl", "Paytm Google Pay ₹500 UPI ID shop@paytm", "Paytm Google Pay Rs 1,250.00 UPI ID shop@paytm", "PhonePe BHIM Debited from account XX12", "PhonePe Google Pay UPI ID x@ybl 412345678901",
                "To: Ganesh Stores From: Pranav Google Pay PhonePe UPI ID x@ybl", "Money sent GPay PhonePe UPI ref", "UPI ID shop@ybl Google Pay PhonePe 12 Nov 2025", "Successful", "₹ 240", "Paid",
                "Payment done Paytm Google Pay UPI ID shop@paytm", "GSTIN 27ABCDE PhonePe Google Pay UPI ID shop@ybl"};
        for (String t : proofs) {
            for (int k = 0; k < 3; k++) {                           // read by the app, by Mirage, by both
                String o = said(r, s, t, k != 1, k != 0);
                if (o.startsWith("payment")) paid++;
                check("a payment that was made stays (" + k + "): " + t + " -> " + o, o.endsWith(":null"));
            }
        }
        check("many of those are sorted as payments (" + paid + ")", paid >= 15);
        String bill = "Tax invoice GSTIN bill to total amount due PhonePe Google Pay Paytm UPI ID shop@ybl";
        for (int k = 0; k < 3; k++) check("a bill with a payment code stays " + k, said(r, s, bill, k != 1, k != 0).endsWith(":null"));
        said(r, s, stands[0], true, true); s.v2Category = PhotoCategory.BILL; s.v3Category = PhotoCategory.PAYMENT; PhotoCategory.settle(s);
        check("also when only the app's reader says bill and Mirage says payment", s.category.equals("payment") && Boolean.TRUE.equals(TextRules.paymentProof(s)));
        said(r, s, stands[0], true, true); s.v2Date = NOW - 30 * DAY; PhotoCategory.settle(s);
        check("a date either reader saw keeps it", Boolean.TRUE.equals(TextRules.paymentProof(s)));
        // the two readers see different words: one of them reading a payment is enough
        for (String t : proofs) {
            said(r, s, t, false, true);                             // Mirage reads the payment
            s.v2Category = PhotoCategory.PAYMENT; s.text = "phonepe google pay paytm bhim upi id shop@ybl";       // the app's reader only what a stand says too
            check("the app's reader sees a stand, Mirage \"" + t + "\": it stays", why(r, s).endsWith(":null") && Boolean.TRUE.equals(TextRules.paymentProof(s)));
        }
        said(r, s, stands[0], true, true); s.mirageProof = -1;
        check("looked at before 4.6: not known, so it stays, and Mirage looks again", why(r, s).endsWith(":null") && TextRules.paymentProof(s) == null);
        check("saved and read back", saved(r, s, 20).mirageProof == -1);
        s.mirageProof = 0; FileItem now20 = saved(r, s, 20), now19 = saved(r, s, 19);
        check("what Mirage read of a payment is saved; 4.6.1's and a 3a build's results have it as not known", now20.mirageProof == 0 && now19.mirageProof == -1 && now19.opens == s.opens);
        s.code = null; check("nothing to keep without a payment code", record(s, "Paid") == -1); s.code = "UPI payment code for Test Shop";
        check("kept with one", record(s, "Paid") == 1 && record(s, "Scan and pay") == 0);
        said(r, s, stands[0], true, true); s.code = "Link example.com";
        check("without a payment code nothing is said", TextRules.paymentProof(s) == null);
        s.code = "UPI payment code for Test Shop";
        s.v2Category = null; s.v2Date = 0; s.v3Category = null; s.v3Date = 0; s.catDate = 0; s.text = null; s.mirageVersion = 0; s.mirageStyle = null;
    }

    static void caches() {
        Scanner.Result r = RulesTest.scan();
        for (long b : new long[] {0, 999999, 1000000, 5000000}) { AppItem a = new AppItem("com.c" + b, "C" + b); a.cacheBytes = b; r.apps.add(a); }
        java.util.List<String> l = new java.util.ArrayList<String>();
        for (Unit u : new UnitBuilder(r, new Estimates(), 34).units) l.add(u.id);
        check("a cache under 1 MB is not in the plan", l.equals(Arrays.asList("cache:com.c1000000", "cache:com.c5000000")));
    }

    static BrokenCheck.Decoder decoder(final boolean works, final Boolean shows) {
        return new BrokenCheck.Decoder() {
            public boolean works(String type) { return works; }
            public boolean shows(String path) { if (shows == null) throw new OutOfMemoryError("test"); return shows; }
        };
    }
}
