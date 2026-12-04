package com.storageplanner.test;

import com.storageplanner.core.PdfScan;
import com.storageplanner.tools.PdfWriter;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The plain-Java parts of shrinking scanned PDFs: PdfWriter writes a valid PDF of JPEG pages (cross-reference offsets
 * point at their objects, every page is there), and PdfScan tells a scan (pages are pictures) from a PDF with text.
 * When poppler's pdfinfo is installed, it also has to read the written PDF. Invented pictures only.
 */
public final class PdfShrinkTest {
    static int checks, fails;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static byte[] jpeg(int w, int h, int seed) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random r = new Random(seed);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int v = (y / 20) % 3 == 0 && x > 40 && x < w - 40 ? 40 : 235;      // lines of "text" on paper
                v = Math.max(0, Math.min(255, v + r.nextInt(17) - 8));
                img.setRGB(x, y, v << 16 | v << 8 | v);
            }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", o);
        return o.toByteArray();
    }

    static String text(File f) throws Exception { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.ISO_8859_1); }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("pdfshrink").toFile();

        // ---- a scan written by PdfWriter: two A4 pages of pictures
        File scan = new File(dir, "scan.pdf");
        PdfWriter w = new PdfWriter(new FileOutputStream(scan));
        w.addPage(jpeg(400, 566, 1), 400, 566, 595.28, 841.89, false);
        w.addPage(jpeg(400, 566, 2), 400, 566, 595.28, 841.89, false);
        check("two pages written", w.pageCount() == 2);
        w.close();
        String s = text(scan);
        check("a PDF header and end", s.startsWith("%PDF-1.4") && s.trim().endsWith("%%EOF"));
        Matcher m = Pattern.compile("startxref\\s+(\\d+)").matcher(s);
        boolean xrefOk = m.find() && s.startsWith("xref", Integer.parseInt(m.group(1)));
        check("startxref points at the cross-reference table", xrefOk);
        int x = s.indexOf("xref\n0 ");
        String[] head = s.substring(x + 5, s.indexOf('\n', x + 5)).split(" ");
        int n = Integer.parseInt(head[1]);
        boolean offsets = true;
        int line = s.indexOf('\n', x + 5) + 1;
        for (int i = 0; i < n; i++, line += 20) {
            String e = s.substring(line, line + 18);
            if (e.endsWith("f")) continue;
            int off = Integer.parseInt(e.substring(0, 10));
            offsets &= s.startsWith(i + " 0 obj", off);
        }
        check("every object's offset in the table points at it (" + n + " objects)", offsets);
        check("the page tree has both pages", s.contains("/Type /Pages /Kids [5 0 R 8 0 R] /Count 2"));
        PdfScan.Info si = PdfScan.read(scan);
        check("PdfScan: the written file is a scan (" + si + ")", si.scanned() && si.images == 2 && si.fonts == 0);

        // ---- a text PDF (fonts, no pictures) is not a scan
        File txt = new File(dir, "text.pdf");
        String body = "%PDF-1.4\n1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n"
                + "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 5 0 R >> >> /Contents 4 0 R >>\nendobj\n"
                + "4 0 obj\n<< /Length 44 >>\nstream\nBT /F1 12 Tf 72 720 Td (Example text) Tj ET\nendstream\nendobj\n"
                + "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\ntrailer\n<< /Root 1 0 R >>\n%%EOF\n";
        Files.write(txt.toPath(), body.getBytes(StandardCharsets.ISO_8859_1));
        PdfScan.Info ti = PdfScan.read(txt);
        check("PdfScan: a text PDF is not a scan (" + ti + ")", !ti.scanned() && ti.fonts == 1 && ti.images == 0);

        // ---- pictures plus a lot of text (a brochure with real fonts) is not a scan
        File mixed = new File(dir, "mixed.pdf");
        StringBuilder mb = new StringBuilder(body.replace("%%EOF\n", ""));
        for (int i = 0; i < 3; i++) mb.append(6 + i).append(" 0 obj\n<< /Type /Font /Subtype /TrueType /BaseFont /Example").append(i).append(" >>\nendobj\n");
        Files.write(mixed.toPath(), (mb + "%%EOF\n").getBytes(StandardCharsets.ISO_8859_1));
        check("PdfScan: several fonts is not a scan", !PdfScan.read(mixed).scanned());
        // a magazine: big pictures and some real text (fonts) is mostly pictures, not a scan
        File mag = new File(dir, "magazine.pdf");
        java.io.ByteArrayOutputStream mo = new java.io.ByteArrayOutputStream();
        PdfWriter mw = new PdfWriter(mo);
        mw.addPage(jpeg(800, 1100, 7), 800, 1100, 595, 842, false);
        mw.close();
        String mag1 = new String(mo.toByteArray(), StandardCharsets.ISO_8859_1).replace("%%EOF\n", "");
        for (int i = 0; i < 4; i++) mag1 += (100 + i) + " 0 obj\n<< /Type /Font /Subtype /TrueType /BaseFont /Mag" + i + " >>\nendobj\n";
        Files.write(mag.toPath(), (mag1 + "%%EOF\n").getBytes(StandardCharsets.ISO_8859_1));
        PdfScan.Info mi = PdfScan.read(mag);
        check("PdfScan: a magazine (pictures + 4 fonts) is mostly pictures, not a scan (" + mi + ")", !mi.scanned() && mi.pictureHeavy() && mi.kind() == 2);
        check("PdfScan: a scan is kind 1, a text PDF kind 0", si.kind() == 1 && ti.kind() == 0);

        // ---- not a PDF
        File junk = new File(dir, "junk.pdf");
        Files.write(junk.toPath(), "hello, not a pdf".getBytes(StandardCharsets.US_ASCII));
        check("PdfScan: not a PDF is not read", !PdfScan.read(junk).readable && !PdfScan.read(junk).scanned());

        // ---- poppler reads it, when it is there
        try {
            Process p = new ProcessBuilder("pdfinfo", scan.getPath()).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (p.waitFor() == 0 || out.contains("Pages")) check("pdfinfo reads the written PDF: 2 pages, A4", out.contains("Pages:") && out.matches("(?s).*Pages:\\s+2\\b.*")
                    && out.contains("595.28 x 841.89"));
            else System.out.println("  (pdfinfo not usable here: skipped)");
        } catch (Exception e) { System.out.println("  (no pdfinfo here: skipped)"); }

        System.out.println("PdfShrinkTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
