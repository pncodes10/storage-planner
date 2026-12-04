package com.storageplanner.tools;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Writes a PDF whose pages are JPEG pictures, one per page, a page at a time (nothing is held in memory but the page being
 * written). Used by PdfShrinker to save a scanned PDF again with smaller page pictures. Plain Java, so it is tested on a
 * desktop (PdfShrinkTest).
 *
 * Layout: object 1 the catalog, object 2 the page tree (both written last), then per page an image (DCTDecode), its
 * content stream (draws the image over the whole page) and the page.
 */
public final class PdfWriter implements Closeable {
    private final OutputStream out;
    private long pos;
    private int next = 3;
    private final TreeMap<Integer, Long> offsets = new TreeMap<Integer, Long>();
    private final List<Integer> pages = new ArrayList<Integer>();
    private boolean closed;

    public PdfWriter(OutputStream out) throws IOException {
        this.out = out;
        write("%PDF-1.4\n");
        bytes(new byte[]{'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});   // marks the file as binary
    }

    public int pageCount() { return pages.size(); }

    /**
     * Adds a page showing this JPEG over the whole page. pxW x pxH: the JPEG's size; ptW x ptH: the page in points (1/72
     * inch), as on the original; grey: the JPEG has one channel.
     */
    public void addPage(byte[] jpeg, int pxW, int pxH, double ptW, double ptH, boolean grey) throws IOException {
        int img = next++, content = next++, page = next++;
        begin(img);
        write(String.format(Locale.US, "<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /%s /BitsPerComponent 8 "
                + "/Filter /DCTDecode /Length %d >>\nstream\n", pxW, pxH, grey ? "DeviceGray" : "DeviceRGB", jpeg.length));
        bytes(jpeg);
        write("\nendstream\nendobj\n");
        byte[] draw = String.format(Locale.US, "q %s 0 0 %s 0 0 cm /Im0 Do Q\n", num(ptW), num(ptH)).getBytes(StandardCharsets.US_ASCII);
        begin(content);
        write("<< /Length " + draw.length + " >>\nstream\n");
        bytes(draw);
        write("endstream\nendobj\n");
        begin(page);
        write(String.format(Locale.US, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %s %s] /Resources << /XObject << /Im0 %d 0 R >> >> /Contents %d 0 R >>\nendobj\n",
                num(ptW), num(ptH), img, content));
        pages.add(page);
    }

    /** Writes the page tree, the catalog and the cross-reference table, then closes the stream. */
    @Override public void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            begin(2);
            StringBuilder kids = new StringBuilder();
            for (int p : pages) kids.append(p).append(" 0 R ");
            write("<< /Type /Pages /Kids [" + kids.toString().trim() + "] /Count " + pages.size() + " >>\nendobj\n");
            begin(1);
            write("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
            long xref = pos;
            write("xref\n0 " + next + "\n0000000000 65535 f \n");
            for (int i = 1; i < next; i++) {
                Long o = offsets.get(i);
                write(String.format(Locale.US, "%010d 00000 %s \n", o == null ? 0 : o, o == null ? "f" : "n"));
            }
            write("trailer\n<< /Size " + next + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        } finally {
            out.close();
        }
    }

    private void begin(int obj) throws IOException {
        offsets.put(obj, pos);
        write(obj + " 0 obj\n");
    }

    private static String num(double v) {
        String s = String.format(Locale.US, "%.2f", v);
        return s.endsWith(".00") ? s.substring(0, s.length() - 3) : s;
    }

    private void write(String s) throws IOException { bytes(s.getBytes(StandardCharsets.ISO_8859_1)); }

    private void bytes(byte[] b) throws IOException { out.write(b); pos += b.length; }
}
