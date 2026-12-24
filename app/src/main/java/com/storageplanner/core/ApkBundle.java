package com.storageplanner.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Installer files: an .apk, or a bundle with an app in several parts (.xapk, .apks). Which app is in a bundle, and which
 * version, is said by a small text file in it, else by the manifest of its main APK. The bundle is read as a stream, only
 * so far as needed, and nothing is unpacked. Whatever cannot be read gives no answer.
 */
public final class ApkBundle {
    private ApkBundle() {}

    // "app.apk", and what browsers and file managers make of a second one: "app.apk (1)", "app.apk.1", "app.apk.1.1"
    private static final Pattern NAME = Pattern.compile(".*\\.(apk|apks|xapk)( ?\\(\\d{1,3}\\)|(\\.\\d{1,3})+)?"),
            BUNDLE = Pattern.compile(".*\\.(apks|xapk)( ?\\(\\d{1,3}\\)|(\\.\\d{1,3})+)?");
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final int MAX_TEXT = 1 << 20, MAX_MANIFEST = 4 << 20;
    private static final long MAX_READ = 64L << 20;

    /** Quick no for nearly every file. */
    private static boolean apk(String rel) { return rel != null && rel.toLowerCase(Locale.ROOT).contains("apk"); }

    /** Whether a file with this name is an installer (its first bytes have to say "zip" as well). */
    public static boolean installer(String rel) { return apk(rel) && NAME.matcher(rel.toLowerCase(Locale.ROOT)).matches(); }

    /** Whether it is a bundle, which Android itself cannot read. */
    public static boolean bundle(String rel) { return apk(rel) && BUNDLE.matcher(rel.toLowerCase(Locale.ROOT)).matches(); }

    /** {package, versionCode} of the app in a bundle; null when it cannot be told. */
    public static String[] info(String path) {
        ZipFile z = null;
        try {
            z = new ZipFile(path);
            String[] r = text(z, "manifest.json", "package_name", "version_code");
            if (r == null) r = text(z, "meta.sai_v2.json", "package", "version_code");
            if (r == null) r = text(z, "meta.sai_v1.json", "package", "version_code");
            if (r == null) r = main(z);
            return r;
        } catch (Throwable t) {
            return null;
        } finally {
            if (z != null) try { z.close(); } catch (IOException ignored) {}
        }
    }

    private static String[] text(ZipFile z, String name, String pkgKey, String versionKey) {
        try {
            ZipEntry e = z.getEntry(name);
            if (e == null) return null;
            Object o = Json.parse(new String(read(z.getInputStream(e), MAX_TEXT), StandardCharsets.UTF_8));
            if (!(o instanceof Map)) return null;
            Object p = ((Map<?, ?>) o).get(pkgKey), v = ((Map<?, ?>) o).get(versionKey);
            long code = v instanceof Number ? ((Number) v).longValue() : v instanceof String ? Long.parseLong(((String) v).trim()) : -1;
            return p instanceof String ? result((String) p, code) : null;
        } catch (Exception e) { return null; }
    }

    private static String[] result(String pkg, long version) {
        return pkg != null && pkg.length() < 256 && PACKAGE.matcher(pkg).matches() && version >= 0 ? new String[]{pkg, String.valueOf(version)} : null;
    }

    /** The manifest of the main APK in the bundle: base.apk, else the only one, else the biggest one that is no part ("config."). */
    private static String[] main(ZipFile z) throws IOException {
        ZipEntry base = null;
        for (Enumeration<? extends ZipEntry> l = z.entries(); l.hasMoreElements(); ) {
            ZipEntry e = l.nextElement();
            String n = e.getName().toLowerCase(Locale.ROOT);
            n = n.substring(n.lastIndexOf('/') + 1);
            if (e.isDirectory() || !n.endsWith(".apk") || n.startsWith("config.") || n.startsWith("split_")) continue;
            if (n.equals("base.apk") || n.equals("base-master.apk")) { base = e; break; }
            if (base == null || e.getSize() > base.getSize()) base = e;
        }
        if (base == null) return null;
        ZipInputStream in = new ZipInputStream(new Capped(z.getInputStream(base), MAX_READ));
        try {
            for (ZipEntry e; (e = in.getNextEntry()) != null; )
                if (e.getName().equals("AndroidManifest.xml")) return manifest(read(in, MAX_MANIFEST));
            return null;
        } finally { in.close(); }
    }

    /** Reads at most max bytes; more is an error. */
    private static byte[] read(InputStream in, int max) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); if (o.size() > max) throw new IOException("too big"); }
        return o.toByteArray();
    }

    private static final class Capped extends java.io.FilterInputStream {
        private long left;
        Capped(InputStream in, long max) { super(in); left = max; }
        @Override public int read() throws IOException { if (left-- <= 0) throw new IOException("read enough"); return super.read(); }
        @Override public int read(byte[] b, int o, int l) throws IOException {
            if (left <= 0) throw new IOException("read enough");
            int n = super.read(b, o, (int) Math.min(l, left));
            if (n > 0) left -= n;
            return n;
        }
    }

    // ------------------------------------------------------------------ Android's binary XML, only its first element
    private static final int VERSION_CODE = 0x0101021b, VERSION_CODE_MAJOR = 0x01010576;

    /** {package, versionCode} from a binary AndroidManifest.xml; null when it is not one. */
    static String[] manifest(byte[] b) {
        try {
            if (u16(b, 0) != 3) return null;
            int at = u16(b, 2), end = Math.min(b.length, i32(b, 4)), pool = -1, ids = -1, idCount = 0;
            while (at + 8 <= end) {
                int type = u16(b, at), size = i32(b, at + 4);
                if (size < 8) return null;
                if (type == 1) pool = at;
                else if (type == 0x180) { ids = at + u16(b, at + 2); idCount = (size - u16(b, at + 2)) / 4; }
                else if (type == 0x102) {                                    // the first element: <manifest>
                    int e = at + u16(b, at + 2);
                    if (pool < 0 || !"manifest".equals(string(b, pool, i32(b, e + 4)))) return null;
                    int first = e + u16(b, e + 8), each = u16(b, e + 10), count = u16(b, e + 12);
                    String pkg = null;
                    long low = 0, high = 0;
                    for (int k = 0; k < count; k++) {
                        int a = first + k * each, name = i32(b, a + 4), kind = b[a + 15] & 255, data = i32(b, a + 16);
                        int id = name >= 0 && name < idCount ? i32(b, ids + name * 4) : 0;
                        if (kind == 3 && id == 0 && "package".equals(string(b, pool, name))) pkg = string(b, pool, data);
                        else if (id == VERSION_CODE && kind >= 0x10 && kind <= 0x1f) low = data & 0xffffffffL;
                        else if (id == VERSION_CODE_MAJOR && kind >= 0x10 && kind <= 0x1f) high = data & 0x7fffffffL;
                    }
                    return result(pkg, high << 32 | low);
                }
                at += size;
            }
            return null;
        } catch (RuntimeException e) { return null; }                       // damaged: an index outside the file
    }

    private static int u16(byte[] b, int i) { return b[i] & 255 | (b[i + 1] & 255) << 8; }
    private static int i32(byte[] b, int i) { return u16(b, i) | u16(b, i + 2) << 16; }

    private static String string(byte[] b, int pool, int index) {
        if (index < 0 || index >= i32(b, pool + 8)) return null;
        boolean utf8 = (i32(b, pool + 16) & 0x100) != 0;
        int at = pool + i32(b, pool + 20) + i32(b, pool + u16(b, pool + 2) + index * 4);
        if (utf8) {
            at += (b[at] & 0x80) != 0 ? 2 : 1;                              // length in letters, then in bytes
            int n = b[at] & 255;
            if ((n & 0x80) != 0) { n = (n & 0x7f) << 8 | b[at + 1] & 255; at++; }
            return new String(b, at + 1, n, StandardCharsets.UTF_8);
        }
        int n = u16(b, at);
        if ((n & 0x8000) != 0) { n = (n & 0x7fff) << 16 | u16(b, at + 2); at += 2; }
        if (n > 100000) return null;
        return new String(b, at + 2, n * 2, StandardCharsets.UTF_16LE);
    }
}
