package com.storageplanner.core;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads a zip archive front to back from a plain stream, one entry at a time, without a temporary copy and without the
 * central directory at the end (a Google Takeout part is several GB and comes from the system file picker as a stream).
 * Handles stored and deflated entries, sizes given after the data (bit 3), Zip64 sizes, and UTF-8 or old DOS names.
 * Memory use is a 64 KiB buffer whatever the archive's size. Not for archives that were appended to or are encrypted
 * (an encrypted entry is reported and skipped when its size is known).
 *
 * <pre>
 * ZipStream z = new ZipStream(in);
 * for (ZipStream.Entry e; (e = z.next()) != null; ) { if (wanted(e)) read(z.data()); }
 * </pre>
 */
public final class ZipStream implements java.io.Closeable {
    public static final int LOCAL = 0x04034b50, CENTRAL = 0x02014b50, END = 0x06054b50, DESCRIPTOR = 0x08074b50,
            END64 = 0x06064b50, SPLIT = 0x08074b50;

    /** One entry: its path inside the archive, sizes (-1 when only known after the data) and method (0 stored, 8 deflated). */
    public static final class Entry {
        public final String name;
        public final int method, flags;
        public long size, compressedSize;
        public final long dosTime;
        Entry(String name, int method, int flags, long size, long csize, long dosTime) {
            this.name = name; this.method = method; this.flags = flags; this.size = size; this.compressedSize = csize; this.dosTime = dosTime;
        }
        public boolean isDirectory() { return name.endsWith("/"); }
        public boolean encrypted() { return (flags & 1) != 0; }
        /** Whether the data can be read: stored or deflated, not encrypted. */
        public boolean readable() { return !encrypted() && (method == 0 || method == 8); }
        @Override public String toString() { return name + " (" + size + " bytes)"; }
    }

    private final InputStream in;
    private final byte[] buf = new byte[65536];
    private int pos, lim;
    private long consumed;                       // bytes of the archive read so far (for progress)
    private Entry cur;
    private EntryData data;
    private boolean done;

    public ZipStream(InputStream in) { this.in = in; }

    /** Bytes of the archive read so far. */
    public long position() { return consumed - (lim - pos); }

    // ------------------------------------------------------------------ low-level reading with push-back
    private boolean fill() throws IOException {
        if (pos < lim) return true;
        int n = in.read(buf, 0, buf.length);
        if (n <= 0) return false;
        pos = 0; lim = n; consumed += n;
        return true;
    }

    private int u8() throws IOException { if (!fill()) throw new EOFException("zip ends early"); return buf[pos++] & 0xFF; }
    private int u16() throws IOException { return u8() | (u8() << 8); }
    private long u32() throws IOException { return (u16() & 0xFFFFL) | ((long) u16() << 16); }
    private long u64() throws IOException { return u32() | (u32() << 32); }

    private void readFully(byte[] b, int off, int len) throws IOException {
        while (len > 0) {
            if (!fill()) throw new EOFException("zip ends early");
            int n = Math.min(len, lim - pos);
            System.arraycopy(buf, pos, b, off, n);
            pos += n; off += n; len -= n;
        }
    }

    private void skipRaw(long n) throws IOException {
        while (n > 0) {
            if (pos < lim) { int k = (int) Math.min(n, lim - pos); pos += k; n -= k; continue; }
            long s = in.skip(n);
            if (s > 0) { n -= s; consumed += s; continue; }
            if (!fill()) throw new EOFException("zip ends early");
        }
    }

    // ------------------------------------------------------------------ entries
    /** The next entry, or null at the end of the entries (the central directory or the end of the stream). */
    public Entry next() throws IOException {
        if (done) return null;
        if (cur != null) finishEntry();
        cur = null; data = null;
        int sig;
        try {
            if (!fill()) { done = true; return null; }
            sig = (int) u32();
        } catch (EOFException e) { done = true; return null; }
        if (sig == SPLIT && position() == 4) sig = (int) u32();          // the marker some split archives start with
        if (sig != LOCAL) { done = true; return null; }                  // central directory, end record or junk: no more entries
        u16();                                                           // version needed
        int flags = u16(), method = u16();
        long dos = u32();
        u32();                                                           // crc
        long csize = u32(), size = u32();
        int nameLen = u16(), extraLen = u16();
        byte[] nb = new byte[nameLen];
        readFully(nb, 0, nameLen);
        byte[] extra = new byte[extraLen];
        readFully(extra, 0, extraLen);
        if (csize == 0xFFFFFFFFL || size == 0xFFFFFFFFL) {               // Zip64: the real sizes are in the extra field
            for (int i = 0; i + 4 <= extraLen; ) {
                int id = (extra[i] & 0xFF) | ((extra[i + 1] & 0xFF) << 8), len = (extra[i + 2] & 0xFF) | ((extra[i + 3] & 0xFF) << 8);
                if (id == 0x0001) {
                    int p = i + 4;
                    if (size == 0xFFFFFFFFL && p + 8 <= i + 4 + len) { size = le64(extra, p); p += 8; }
                    if (csize == 0xFFFFFFFFL && p + 8 <= i + 4 + len) { csize = le64(extra, p); }
                    break;
                }
                i += 4 + len;
            }
        }
        boolean later = (flags & 8) != 0;
        if (later && method == 8 && csize <= 0) { csize = -1; size = -1; }    // only given after the data: inflate to find the end
        else if (later && method == 0 && csize <= 0 && size <= 0) { csize = -1; size = -1; }
        cur = new Entry(name(nb, (flags & 0x800) != 0), method, flags, size, csize, dos);
        return cur;
    }

    private static long le64(byte[] b, int p) {
        long v = 0;
        for (int k = 7; k >= 0; k--) v = (v << 8) | (b[p + k] & 0xFF);
        return v;
    }

    /** Entry names: UTF-8 when flagged, and also when they simply are valid UTF-8 (many writers forget the flag), else DOS. */
    static String name(byte[] b, boolean utf8) {
        if (utf8) return new String(b, StandardCharsets.UTF_8);
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            return new String(b, StandardCharsets.ISO_8859_1);
        }
    }

    /** The current entry's data (uncompressed). Read it or not: next() moves past whatever is left. */
    public InputStream data() throws IOException {
        if (cur == null) throw new IllegalStateException("no entry");
        if (data == null) {
            if (!cur.readable()) throw new IOException("cannot read " + cur.name + (cur.encrypted() ? " (encrypted)" : " (method " + cur.method + ")"));
            data = new EntryData(cur);
        }
        return data;
    }

    private void finishEntry() throws IOException {
        Entry e = cur;
        boolean later = (e.flags & 8) != 0;
        if (data == null && e.compressedSize >= 0) {
            skipRaw(e.compressedSize);                                   // never read: jump over it
        } else {
            if (data == null) {
                if (!e.readable()) throw new IOException("cannot find the end of " + e.name);
                data = new EntryData(e);
            }
            data.drain();
        }
        if (later) readDescriptor(e);
    }

    /**
     * After data with bit 3: [signature] crc, compressed size, size; the sizes are 4 bytes each, or 8 each in Zip64. Which
     * form it is follows from the sizes already known from reading the data.
     */
    private void readDescriptor(Entry e) throws IOException {
        long c = data != null ? data.rawRead : e.compressedSize;
        long u = data != null ? data.out : (e.method == 0 ? e.compressedSize : e.size);
        if (peek32() == DESCRIPTOR) u32();
        u32();                                                           // crc
        u32();                                                           // compressed size, low 4 bytes
        long x = u32();                                                  // 4-byte form: size; Zip64: compressed size, high 4 bytes
        boolean zip64 = c >= 0x100000000L || u >= 0x100000000L || (u >= 0 && x != (u & 0xFFFFFFFFL));
        if (!zip64 && x == 0 && u == 0) {                                // empty entry: 4-byte form unless a header does not follow
            int nx = peek32();
            zip64 = nx != LOCAL && nx != CENTRAL && nx != END && nx != END64;
        }
        if (zip64) { u32(); u32(); }                                     // the 8-byte size
        if (u >= 0) e.size = u;
        if (c >= 0) e.compressedSize = c;
    }

    /** Makes at least n bytes (n <= the buffer) readable from pos without taking them; returns how many are (fewer at the end). */
    private int ensure(int n) throws IOException {
        if (lim - pos < n) {
            int have = lim - pos;
            System.arraycopy(buf, pos, buf, 0, have);
            pos = 0; lim = have;
            while (lim < n) {
                int k = in.read(buf, lim, buf.length - lim);
                if (k <= 0) break;
                lim += k; consumed += k;
            }
        }
        return lim - pos;
    }

    /** The next 4 bytes without taking them (0 at the end of the stream). */
    private int peek32() throws IOException {
        if (ensure(4) < 4) return 0;
        return le32(pos);
    }

    private int le32(int p) { return (buf[p] & 0xFF) | ((buf[p + 1] & 0xFF) << 8) | ((buf[p + 2] & 0xFF) << 16) | ((buf[p + 3] & 0xFF) << 24); }

    @Override public void close() throws IOException { in.close(); }

    /** The data of one entry; stored: exactly compressedSize bytes; deflated: until the inflater says it is finished. */
    private final class EntryData extends InputStream {
        final Entry e;
        final Inflater inf;
        long left;                 // stored: bytes left (-1: not given, found by its descriptor)
        final java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        long rawRead, out;         // compressed bytes taken from the archive, bytes given out
        boolean eof;
        final byte[] one = new byte[1];

        EntryData(Entry e) {
            this.e = e;
            if (e.method == 8) { inf = new Inflater(true); left = -1; } else { inf = null; left = e.compressedSize; }
        }

        @Override public int read() throws IOException { int n = read(one, 0, 1); return n <= 0 ? -1 : one[0] & 0xFF; }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (eof || len == 0) return eof ? -1 : 0;
            if (inf == null && left < 0) return scan(b, off, len);
            if (inf == null) {
                if (left <= 0) { eof = true; return -1; }
                if (!fill()) throw new EOFException("zip ends inside " + e.name);
                int n = (int) Math.min(len, Math.min(left, lim - pos));
                System.arraycopy(buf, pos, b, off, n);
                pos += n; left -= n; rawRead += n; out += n;
                return n;
            }
            try {
                while (true) {
                    int n = inf.inflate(b, off, len);
                    if (n > 0) { out += n; return n; }
                    if (inf.finished() || inf.needsDictionary()) {
                        int rem = inf.getRemaining();                     // bytes past the end of the entry: give them back
                        pos -= rem; rawRead -= rem;
                        eof = true;
                        inf.end();
                        return -1;
                    }
                    if (inf.needsInput()) {
                        if (!fill()) throw new EOFException("zip ends inside " + e.name);
                        int take = lim - pos;
                        inf.setInput(buf, pos, take);
                        pos += take; rawRead += take;
                    }
                }
            } catch (DataFormatException x) {
                throw new IOException("damaged data in " + e.name + ": " + x.getMessage());
            }
        }

        /**
         * Stored data whose size comes only after it (some writers do this): the data ends where a descriptor follows
         * whose size and CRC match the bytes so far, checked at each "PK 7 8" signature in the data.
         */
        private int scan(byte[] b, int off, int len) throws IOException {
            if (eof) return -1;
            if (ensure(16) == 0) throw new EOFException("zip ends inside " + e.name);
            int n = 0, limit = Math.min(len, lim - pos);
            while (n < limit) {
                int q = pos + n;
                if (buf[q] == 'P') {
                    if (lim - q < 16) {                                  // too near the buffer's end to check
                        if (n > 0) break;                                // give what is before it; check it after a refill
                        if (ensure(16) < 16) throw new EOFException("zip ends inside " + e.name);
                        limit = Math.min(len, lim - pos);
                        continue;
                    }
                    if (le32(q) == DESCRIPTOR && (le32(q + 8) & 0xFFFFFFFFL) == ((out + n) & 0xFFFFFFFFL)) {
                        crcUpTo(n);
                        if ((le32(q + 4) & 0xFFFFFFFFL) == crc.getValue()) {
                            if (n == 0) { eof = true; return -1; }
                            break;
                        }
                    }
                }
                n++;
            }
            return emit(b, off, n);
        }

        private int checked;              // bytes from pos already added to crc

        private void crcUpTo(int n) { if (n > checked) { crc.update(buf, pos + checked, n - checked); checked = n; } }

        private int emit(byte[] b, int off, int n) {
            crcUpTo(n);
            System.arraycopy(buf, pos, b, off, n);
            pos += n; out += n; rawRead += n; checked = 0;
            return n;
        }

        void drain() throws IOException {
            if (inf == null && left < 0) { byte[] tmp = new byte[16384]; while (read(tmp, 0, tmp.length) >= 0) { } return; }
            if (inf == null) { if (left > 0) { long n = left; left = 0; rawRead += n; out += n; skipRaw(n); } eof = true; return; }
            byte[] tmp = new byte[16384];
            while (read(tmp, 0, tmp.length) >= 0) { /* inflate to the end */ }
        }

        @Override public void close() { /* the archive stays open; next() moves on */ }
    }
}
