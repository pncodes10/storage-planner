package com.storageplanner.core;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.zip.Inflater;

/**
 * Whether a PDF is a scan: its pages are pictures, with next to no real text (no more than a font or two). Read from the file itself, without
 * drawing it: every stream is found ("stream" ... "endstream"); an image's bytes are counted; fonts are looked for in the
 * dictionaries between streams and inside compressed object streams (PDF 1.5+), where a font may hide.
 *
 * A scan (most of the file is pictures, no fonts) can be saved again with smaller page pictures (tools/PdfShrinker)
 * and look the same; a PDF with real text is never treated as one (its text would become a picture). Plain Java.
 */
public final class PdfScan {
    private PdfScan() {}

    public static final class Info {
        public int images;          // image streams
        public long imageBytes;     // their bytes
        public int fonts;           // font dictionaries found (/BaseFont)
        public long size;
        public boolean readable;    // it looked like a PDF and was read to the end
        /**
         * A scan: at least 85% of the file is pictures, and at most 2 fonts (scanner apps add one for a watermark or an
         * unused page resource). A text PDF keeps its fonts and text outside pictures, so it stays well below that share.
         */
        public boolean scanned() { return readable && images > 0 && fonts <= 2 && imageBytes >= 0.85 * size; }
        /**
         * Mostly pictures (95% of the file or more), with or without text: a scan, a magazine, a brochure, a photo book.
         * Shrinking turns its pages into pictures, so any text in it can no longer be selected or searched.
         */
        public boolean pictureHeavy() { return readable && images > 0 && imageBytes >= 0.95 * size; }
        /** FileItem.pdfScan: 1 a scan, 2 mostly pictures with text, 0 neither. */
        public int kind() { return scanned() ? 1 : pictureHeavy() ? 2 : 0; }
        @Override public String toString() {
            return String.format(java.util.Locale.US, "%d images (%.0f%% of the file), %d fonts%s", images, size > 0 ? 100.0 * imageBytes / size : 0, fonts,
                    readable ? "" : ", not read to the end");
        }
    }

    private static final byte[] STREAM = bytes("stream"), END = bytes("endstream"), BASEFONT = bytes("/BaseFont"), OBJ = bytes(" obj");

    public static Info read(File f) {
        Info in = new Info();
        in.size = f.length();
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            FileChannel ch = raf.getChannel();
            long n = ch.size();
            if (n < 8 || n > Integer.MAX_VALUE) return in;
            MappedByteBuffer b = ch.map(FileChannel.MapMode.READ_ONLY, 0, n);
            if (b.get(0) != '%' || b.get(1) != 'P' || b.get(2) != 'D' || b.get(3) != 'F') return in;
            int len = (int) n, from = 0;
            while (true) {
                int s = find(b, STREAM, from, len);
                if (s < 0) { in.fonts += count(b, BASEFONT, from, len); break; }
                // "stream" as the keyword after a dictionary (">>" then optional spaces), not the end of "endstream"
                boolean keyword = !(s >= 3 && b.get(s - 3) == 'e' && b.get(s - 2) == 'n' && b.get(s - 1) == 'd') && endsDict(b, s);
                if (!keyword) { from = s + STREAM.length; continue; }
                in.fonts += count(b, BASEFONT, from, s);                 // dictionaries before this stream
                int data = s + STREAM.length;
                if (data < len && b.get(data) == '\r') data++;
                if (data < len && b.get(data) == '\n') data++;
                int e = find(b, END, data, len);
                if (e < 0) return in;
                String dict = dict(b, s);
                if (dict.contains("/Image") && dict.contains("/Subtype")) { in.images++; in.imageBytes += e - data; }
                else if (dict.contains("/ObjStm") && dict.contains("/FlateDecode") && e - data < (8 << 20)) in.fonts += fontsIn(b, data, e - data);
                from = e + END.length;
            }
            in.readable = true;
        } catch (Throwable ignored) {
        } finally {
            if (raf != null) try { raf.close(); } catch (Throwable ignored) {}
        }
        return in;
    }

    /** The dictionary just before a "stream" keyword (from the "obj" that opens it), as text. */
    private static String dict(MappedByteBuffer b, int s) {
        int start = Math.max(0, s - 2048);
        int o = lastIndex(b, OBJ, start, s);
        if (o >= 0) start = o;
        byte[] t = new byte[s - start];
        for (int i = 0; i < t.length; i++) t[i] = b.get(start + i);
        return new String(t, StandardCharsets.ISO_8859_1);
    }

    private static boolean endsDict(MappedByteBuffer b, int s) {
        int i = s - 1;
        while (i > 0 && (b.get(i) == ' ' || b.get(i) == '\r' || b.get(i) == '\n' || b.get(i) == '\t')) i--;
        return i > 0 && b.get(i) == '>' && b.get(i - 1) == '>';
    }

    /** Fonts inside a compressed object stream. */
    private static int fontsIn(MappedByteBuffer b, int at, int n) {
        byte[] src = new byte[n];
        for (int i = 0; i < n; i++) src[i] = b.get(at + i);
        Inflater inf = new Inflater();
        try {
            inf.setInput(src);
            byte[] out = new byte[Math.max(1024, n * 4)];
            StringBuilder s = new StringBuilder();
            while (!inf.finished() && s.length() < (32 << 20)) {
                int k = inf.inflate(out);
                if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                s.append(new String(out, 0, k, StandardCharsets.ISO_8859_1));
            }
            int c = 0, i = -1;
            while ((i = s.indexOf("/BaseFont", i + 1)) >= 0) c++;
            return c;
        } catch (Throwable t) {
            return 1;                                // could not look inside: assume it may hold text
        } finally {
            inf.end();
        }
    }

    private static int find(MappedByteBuffer b, byte[] p, int from, int to) {
        outer:
        for (int i = Math.max(0, from); i <= to - p.length; i++) {
            if (b.get(i) != p[0]) continue;
            for (int k = 1; k < p.length; k++) if (b.get(i + k) != p[k]) continue outer;
            return i;
        }
        return -1;
    }

    private static int lastIndex(MappedByteBuffer b, byte[] p, int from, int to) {
        outer:
        for (int i = to - p.length; i >= from; i--) {
            for (int k = 0; k < p.length; k++) if (b.get(i + k) != p[k]) continue outer;
            return i;
        }
        return -1;
    }

    private static int count(MappedByteBuffer b, byte[] p, int from, int to) {
        int c = 0, i = from;
        while ((i = find(b, p, i, to)) >= 0) { c++; i += p.length; }
        return c;
    }

    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
}
