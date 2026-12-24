package com.storageplanner.tools;

import com.storageplanner.core.Lasting;

import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Makes a checked smaller copy of a scanned or picture-heavy PDF: each page is drawn at DPI and saved again as a JPEG at
 * QUALITY, into a new PDF of the same page sizes (PdfWriter); when a page does not look the same, it tries once more at
 * DPI2/QUALITY2. A copy is kept only if it has every page, up to
 * SAMPLES pages spread over it look the same as the original (SSIM of the grey page at 600 px, at least MIN_SSIM), and it
 * saves at least 30%. The copy is written to a hidden work file next to out and renamed into place; the original is never
 * touched. Only for scans (core/PdfScan): a PDF with real text would have its text turned into pictures.
 */
public final class PdfShrinker {
    private PdfShrinker() {}

    /** Resolution of the pages in the copy: sharp for print-size text, far smaller than the 300-600 dpi phone scans use. */
    public static final int DPI = 200;
    public static final int QUALITY = 80;
    /** A second try when a page does not look the same at DPI/QUALITY (fine print, designed pages): sharper and finer. */
    public static final int DPI2 = 300, QUALITY2 = 90;
    /** The longest a page may be in pixels (a poster-size page is not drawn at 200 dpi). */
    public static final int MAX_EDGE = 3300;
    /** The copy must be at most this share of the original. */
    public static final double MAX_RATIO = 0.7;
    public static final double MIN_SSIM = 0.93;
    public static final int SAMPLES = 6, CHECK_EDGE = 600;

    public static final class Outcome {
        public boolean ok;
        public String output;          // the copy's path, when ok
        public String skipped;         // why there is no copy (the original is untouched)
        public Lasting lasting;        // set when that will not be different next time
        public long before, after, ms;
        public int pages;
        public double worstSsim = -1;
        public final List<String> trace = new ArrayList<String>();
        Outcome fail(String why) { ok = false; skipped = why; trace.add("no copy: " + why); return this; }
        Outcome fail(String why, Lasting l) { lasting = l; return fail(why); }
    }

    public static Outcome shrink(File src, File out) {
        long t0 = System.nanoTime();
        Outcome o = new Outcome();
        o.before = src.length();
        File tmp = new File(CopyPaths.tempPath(out.getPath()));
        try {
            if (!src.isFile()) return o.fail("no longer on the phone");
            if (out.exists()) return o.fail("a file already exists at " + out.getName());
            String why = null;
            int[][] tries = {{DPI, QUALITY}, {DPI2, QUALITY2}};
            for (int t = 0; t < tries.length; t++) {
                if (tmp.exists()) tmp.delete();
                o.worstSsim = -1;
                write(src, tmp, o, tries[t][0], tries[t][1]);
                if (o.skipped != null) return o;
                o.after = tmp.length();
                o.trace.add(String.format(Locale.US, "%d dpi, quality %d: %d pages, %d -> %d bytes (%.0f%%)", tries[t][0], tries[t][1], o.pages, o.before, o.after,
                        100.0 * o.after / Math.max(1, o.before)));
                if (o.after > MAX_RATIO * o.before) return o.fail("it is already about as small as it can be (the copy would save under 30%)", Lasting.SMALL);
                why = check(src, tmp, o);
                if (why == null) break;
                o.trace.add("try " + (t + 1) + ": " + why);
            }
            if (why != null) return o.fail(why, why.startsWith("page ") ? Lasting.LOOKS : null);
            tmp.setLastModified(src.lastModified());
            if (out.exists()) return o.fail("a file already exists at " + out.getName());
            if (!tmp.renameTo(out)) return o.fail("could not put the copy in place");
            out.setLastModified(src.lastModified());
            o.output = out.getPath();
            o.ok = true;
            return o;
        } catch (OutOfMemoryError e) {
            return o.fail("not enough memory");
        } catch (Throwable t) {
            return o.fail("could not be made smaller (" + t.getClass().getSimpleName() + (t.getMessage() != null ? ": " + t.getMessage() : "") + ")");
        } finally {
            if (tmp.exists()) tmp.delete();
            o.ms = (System.nanoTime() - t0) / 1000000;
        }
    }

    /** Every page drawn at DPI and saved as a JPEG page of the copy. */
    private static void write(File src, File tmp, Outcome o, int dpi, int quality) throws Exception {
        ParcelFileDescriptor fd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer r;
        try { r = new PdfRenderer(fd); }
        catch (Throwable t) { fd.close(); o.fail("it cannot be opened (password-protected or damaged)"); return; }
        PdfWriter w = new PdfWriter(new FileOutputStream(tmp));
        try {
            o.pages = r.getPageCount();
            if (o.pages < 1) { o.fail("it has no pages"); return; }
            for (int i = 0; i < o.pages; i++) {
                PdfRenderer.Page p = r.openPage(i);
                Bitmap b = null;
                try {
                    double ptW = p.getWidth(), ptH = p.getHeight();
                    double s = Math.min(dpi / 72.0, (dpi > DPI ? MAX_EDGE * 1.5 : MAX_EDGE) / Math.max(ptW, ptH));
                    int pw = Math.max(1, (int) Math.round(ptW * s)), ph = Math.max(1, (int) Math.round(ptH * s));
                    b = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
                    b.eraseColor(0xFFFFFFFF);
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                    ByteArrayOutputStream jpg = new ByteArrayOutputStream();
                    b.compress(Bitmap.CompressFormat.JPEG, quality, jpg);
                    w.addPage(jpg.toByteArray(), pw, ph, ptW, ptH, false);
                } finally {
                    p.close();
                    if (b != null) b.recycle();
                }
            }
        } finally {
            w.close();
            r.close();
        }
    }

    /** Null when the copy has every page and the sampled pages look the same; else why not. */
    private static String check(File src, File copy, Outcome o) throws Exception {
        PdfRenderer a = new PdfRenderer(ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY));
        PdfRenderer b = null;
        try {
            try { b = new PdfRenderer(ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)); }
            catch (Throwable t) { return "the copy could not be opened"; }
            if (b.getPageCount() != a.getPageCount()) return "the copy has " + b.getPageCount() + " pages, the original " + a.getPageCount();
            int n = a.getPageCount(), k = Math.min(SAMPLES, n);
            for (int j = 0; j < k; j++) {
                int i = k == 1 ? 0 : (int) Math.round(j * (n - 1) / (double) (k - 1));
                double[] x = grey(a, i), y = grey(b, i);
                if (x.length != y.length) return "page " + (i + 1) + " changed size";
                PdfRenderer.Page p = a.openPage(i);
                double ar = p.getWidth() / (double) p.getHeight();
                p.close();
                int[] wh = size(ar);
                double s = Ssim.ssim(x, y, wh[0], wh[1]);
                o.worstSsim = o.worstSsim < 0 ? s : Math.min(o.worstSsim, s);
                o.trace.add(String.format(Locale.US, "page %d: SSIM %.4f", i + 1, s));
                if (s < MIN_SSIM) return String.format(Locale.US, "page %d would not look the same (SSIM %.3f)", i + 1, s);
            }
            return null;
        } finally {
            a.close();
            if (b != null) b.close();
        }
    }

    private static int[] size(double aspect) {
        int w = aspect >= 1 ? CHECK_EDGE : Math.max(1, (int) Math.round(CHECK_EDGE * aspect));
        int h = aspect >= 1 ? Math.max(1, (int) Math.round(CHECK_EDGE / aspect)) : CHECK_EDGE;
        return new int[]{w, h};
    }

    /** A page drawn on white at CHECK_EDGE, as brightness 0..255. */
    private static double[] grey(PdfRenderer r, int i) {
        PdfRenderer.Page p = r.openPage(i);
        try {
            int[] wh = size(p.getWidth() / (double) p.getHeight());
            Bitmap bm = Bitmap.createBitmap(wh[0], wh[1], Bitmap.Config.ARGB_8888);
            bm.eraseColor(0xFFFFFFFF);
            p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            int[] px = new int[wh[0] * wh[1]];
            bm.getPixels(px, 0, wh[0], 0, 0, wh[0], wh[1]);
            bm.recycle();
            double[] g = new double[px.length];
            for (int k = 0; k < px.length; k++) {
                int c = px[k];
                g[k] = 0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255);
            }
            return g;
        } finally {
            p.close();
        }
    }
}
