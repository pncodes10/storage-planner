package com.storageplanner.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * Whether a picture is broken: a JPEG, PNG or WebP that this phone can show in general, read in full, and of which it shows
 * nothing at all. A picture cut off halfway still shows its upper part, so it is not broken. Whenever something else could
 * be the reason (not enough memory, a read error, a file that changes, a rare kind of the format), there is no answer.
 */
public final class BrokenCheck {
    private BrokenCheck() {}

    public static final int UNKNOWN = -1, BROKEN = 0, OPENS = 1;

    /** Decoding on this device. */
    public interface Decoder {
        /** Whether a small sound picture of this type ("jpeg", "png", "webp") shows right now. */
        boolean works(String type);
        /** True: at least part of the picture shows; false: every decoder here reads the file and gives nothing. Anything else is thrown. */
        boolean shows(String path) throws Throwable;
    }

    /** The formats that are asked about; HEIC and AVIF never are (whether they show depends on the phone). */
    public static boolean asks(String type) { return "jpeg".equals(type) || "png".equals(type) || "webp".equals(type); }

    public static int look(FileItem f, Decoder d) {
        try {
            if (!asks(f.type) || f.size == 0 || !unchanged(f)) return UNKNOWN;
            if (!plain(f)) return UNKNOWN;
            if (d.shows(f.abs)) return OPENS;
            return d.works(f.type) && unchanged(f) ? BROKEN : UNKNOWN;
        } catch (Throwable t) { return UNKNOWN; }
    }

    private static boolean unchanged(FileItem f) { File a = new File(f.abs); return a.isFile() && a.length() == f.size && a.lastModified() == f.mtime; }

    /**
     * Reads the whole file: false when it cannot be read to its end, is a kind of its format that phones do not show (a JPEG
     * that is not baseline, extended or progressive; Apple's own PNG), or holds a second JPEG (a preview that could be saved).
     */
    static boolean plain(FileItem f) throws IOException {
        boolean jpeg = "jpeg".equals(f.type);
        FileInputStream in = new FileInputStream(f.abs);
        try {
            byte[] buf = new byte[1 << 16];
            long n = 0;
            int k, a = 0, b = 0;                                 // the two bytes before this one
            byte[] head = new byte[24];
            while ((k = in.read(buf)) > 0) {
                for (int i = 0; i < k; i++) {
                    int c = buf[i] & 255;
                    if (n + i < head.length) head[(int) (n + i)] = buf[i];
                    if (n + i > 4 && a == 0xFF && b == 0xD8 && c == 0xFF) return false;
                    a = b; b = c;
                }
                n += k;
            }
            if (n != f.size) return false;
            if ("png".equals(f.type) && n > 16 && head[12] == 'C' && head[13] == 'g' && head[14] == 'B' && head[15] == 'I') return false;
        } finally { in.close(); }
        return !jpeg || frame(f.abs) != RARE;
    }

    private static final int NONE = 0, COMMON = 1, RARE = 2;

    /** The JPEG's frame header: one phones show, a rare one, or none before the picture data. */
    private static int frame(String path) throws IOException {
        java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(new FileInputStream(path), 1 << 16));
        try {
            in.readUnsignedShort();                              // FF D8
            while (true) {
                int m = in.read();
                if (m < 0) return NONE;
                if (m != 0xFF) return NONE;                      // not a marker where one has to be: damaged
                while (m == 0xFF) m = in.read();
                if (m < 0 || m == 0xDA || m == 0xD9) return NONE;
                if (m == 0x01 || m >= 0xD0 && m <= 0xD7) continue;
                if (m >= 0xC0 && m <= 0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) return m <= 0xC2 ? COMMON : RARE;
                int len = in.readUnsignedShort() - 2;
                if (len < 0) return NONE;
                while (len > 0) { long s = in.skip(len); if (s <= 0) { if (in.read() < 0) return NONE; s = 1; } len -= s; }
            }
        } catch (java.io.EOFException e) { return NONE; }
        finally { in.close(); }
    }
}
