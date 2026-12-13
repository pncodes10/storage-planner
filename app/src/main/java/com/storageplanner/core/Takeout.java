package com.storageplanner.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Google Photos, from a Google Takeout export: reads the photos and videos and the ".json" files Takeout writes next to
 * them, matches the two (Takeout shortens long names and moves the "(1)" of a duplicate name to the end), and finds
 * exact copies, similar shots, blurry photos, big videos and screenshots, as in the review of the phone's own files.
 *
 * <p>Nothing here can delete anything: Google offers no way for an app to delete from Google Photos. Each finding
 * carries the item's address on photos.google.com (from its .json), which the app opens so the user deletes it there.
 * Everything runs on the device; the export is read as a stream, one file at a time.
 *
 * <p>Use: a {@link Reader} takes every entry (from {@link ZipStream} or a folder), {@link Reader#finish} gives the
 * {@link Result}. The pixels are measured by a {@link Measurer} (Android: BitmapFactory; tests: ImageIO).
 */
public final class Takeout {
    private Takeout() {}

    public static final String COPIES = "copies", SIMILAR = "similar", BLURRY = "blurry", BIG_VIDEOS = "big_videos", SCREENSHOTS = "screenshots";
    public static final String[] SECTIONS = {COPIES, SIMILAR, BLURRY, BIG_VIDEOS, SCREENSHOTS};

    public static String title(String section) {
        switch (section) {
            case COPIES: return "Exact copies";
            case SIMILAR: return "Similar shots";
            case BLURRY: return "Blurry photos";
            case BIG_VIDEOS: return "Big videos";
            case SCREENSHOTS: return "Screenshots";
            default: return section;
        }
    }

    public static String explain(String section) {
        switch (section) {
            case COPIES: return "The same file is in Google Photos more than once. The one marked Keep stays; delete the others.";
            case SIMILAR: return "Shots of the same moment that look nearly the same. The sharpest one is marked Keep.";
            case BLURRY: return "Much blurrier than your other photos.";
            case BIG_VIDEOS: return "Videos over " + Report.size(Options.DEFAULT_BIG_VIDEO) + ". Delete the ones you don't need, or keep them.";
            case SCREENSHOTS: return "Screenshots are often only needed for a short time.";
            default: return "";
        }
    }

    // ------------------------------------------------------------------ names
    private static final Set<String> IMAGES = new HashSet<String>(java.util.Arrays.asList(
            "jpg", "jpeg", "png", "heic", "heif", "webp", "gif", "bmp", "dng", "tif", "tiff", "avif", "raw", "cr2", "nef", "arw"));
    private static final Set<String> VIDEOS = new HashSet<String>(java.util.Arrays.asList(
            "mp4", "mov", "m4v", "3gp", "3g2", "mkv", "avi", "webm", "mts", "m2ts", "mpg", "mpeg", "wmv", "mp"));
    /** Photos the phone can decode for their fingerprint and sharpness. */
    private static final Set<String> DECODABLE = new HashSet<String>(java.util.Arrays.asList("jpg", "jpeg", "png", "heic", "heif", "webp", "bmp", "gif"));

    /** The extension in lower case, without the dot ("" if none). */
    public static String ext(String name) {
        int s = name.lastIndexOf('/'), d = name.lastIndexOf('.');
        return d > s + 1 ? name.substring(d + 1).toLowerCase(Locale.ROOT) : "";
    }

    /** 'i' for a photo, 'v' for a video, 0 for anything else. */
    public static char kind(String name) {
        String e = ext(name);
        return IMAGES.contains(e) ? 'i' : VIDEOS.contains(e) ? 'v' : 0;
    }

    public static boolean decodable(String name) { return DECODABLE.contains(ext(name)); }

    public static String fileName(String path) { int s = path.lastIndexOf('/'); return s >= 0 ? path.substring(s + 1) : path; }

    /** The folder an entry is in, by its name only (album or "Photos from 2019"): the same in every part of an export. */
    public static String folder(String path) {
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        int s = p.lastIndexOf('/');
        if (s < 0) return "";
        String d = p.substring(0, s);
        int t = d.lastIndexOf('/');
        return t >= 0 ? d.substring(t + 1) : d;
    }

    private static final Pattern PRODUCT = Pattern.compile("(?i).*(photo|foto|фото|φωτο|相簿|相册|フォト|포토|תמונות|صور).*");

    /**
     * Whether a path in an export is Google Photos: under "Takeout/" only the Google Photos folder (named in the account's
     * language: "Google Photos", "Google Fotos", ...), not Drive or Mail; a path with no "Takeout" folder is taken as is
     * (the user picked a Google Photos folder or album).
     */
    public static boolean isPhotosPath(String path) {
        String[] seg = path.split("/");
        for (int i = 0; i < seg.length - 1; i++)
            if (seg[i].equalsIgnoreCase("Takeout")) return i + 1 < seg.length - 1 && PRODUCT.matcher(seg[i + 1]).matches();
        return true;
    }

    /** A screenshot by its name or folder (any language Takeout uses for them). */
    public static boolean screenshot(String path) {
        String l = path.toLowerCase(Locale.ROOT);
        return l.contains("screenshot") || l.contains("screen shot") || l.contains("screen_shot") || l.contains("bildschirmfoto")
                || l.contains("captura de pantalla") || l.contains("capture d") && l.contains("cran") || l.contains("schermafbeelding")
                || l.contains("скриншот") || l.contains("스크린샷") || l.contains("スクリーンショット") || l.contains("截图") || l.contains("截圖");
    }

    private static final String SUPPLEMENTAL = ".supplemental-metadata";
    private static final Pattern NUMBERED = Pattern.compile("^(.*)\\((\\d+)\\)$");
    /** Takeout cuts a .json file's name to this many characters, ".json" included. */
    static final int JSON_NAME_LIMIT = 51;
    /** "-edited" in the languages Takeout uses: the edited copy has no .json of its own, it shares the original's. */
    private static final String[] EDITED = {"-edited", "-bearbeitet", "-modifié", "-modificato", "-editado", "-editada", "-bewerkt",
            "-redigerad", "-redigeret", "-redigert", "-muokattu", "-edytowane", "-upraveno", "-upravené", "-szerkesztett", "-düzenlendi",
            "-изменено", "-編集済み", "-편집됨", "-已修改", "-已編輯", "-diedit", "-chỉnh sửa"};

    /** Names of .json files that describe an album or the account, not a photo. */
    private static final Set<String> NOT_SIDECARS = new HashSet<String>(java.util.Arrays.asList(
            "metadata.json", "print-subscriptions.json", "shared_album_comments.json", "user-generated-memory-titles.json",
            "metadaten.json", "métadonnées.json", "metadatos.json"));

    /**
     * What a .json file's name says about the photo it describes: {name of the photo, possibly cut short; the duplicate
     * number ("" for none); "cut" if the name was cut to the limit}. Null if it is not a photo's .json.
     * "IMG_1.jpg.json", "IMG_1.jpg.supplemental-metadata.json", "IMG_1.jpg.supplemental-me.json", "IMG_1.jpg(1).json",
     * "IMG_1.jpg.supplemental-metadata(1).json" all describe IMG_1.jpg (the last two: IMG_1(1).jpg).
     */
    public static String[] sidecarKey(String name) {
        if (!name.toLowerCase(Locale.ROOT).endsWith(".json") || NOT_SIDECARS.contains(name.toLowerCase(Locale.ROOT))) return null;
        String base = name.substring(0, name.length() - 5), n = "";
        Matcher m = NUMBERED.matcher(base);
        if (m.matches()) { base = m.group(1); n = m.group(2); }
        boolean cut = name.length() - (n.isEmpty() ? 0 : n.length() + 2) >= JSON_NAME_LIMIT - 1;
        int d = base.lastIndexOf('.');
        if (d > 0) {
            String suf = base.substring(d).toLowerCase(Locale.ROOT);
            if (suf.length() >= 2 && SUPPLEMENTAL.startsWith(suf)) {
                base = base.substring(0, d);
                if (n.isEmpty()) { m = NUMBERED.matcher(base); if (m.matches()) { base = m.group(1); n = m.group(2); } }
            }
        }
        if (base.isEmpty()) return null;
        return new String[]{base, n, cut ? "cut" : ""};
    }

    /** A photo's file name as {name without the "(n)", n or ""}: "IMG_1(2).jpg" gives {"IMG_1.jpg", "2"}. */
    public static String[] mediaKey(String name) {
        int d = name.lastIndexOf('.');
        String stem = d > 0 ? name.substring(0, d) : name, ext = d > 0 ? name.substring(d) : "";
        Matcher m = NUMBERED.matcher(stem);
        if (m.matches()) return new String[]{m.group(1) + ext, m.group(2)};
        return new String[]{name, ""};
    }

    /** The original's name for an edited copy ("IMG_1-edited.jpg" gives "IMG_1.jpg"), else null. */
    public static String unedited(String name) {
        int d = name.lastIndexOf('.');
        String stem = d > 0 ? name.substring(0, d) : name, ext = d > 0 ? name.substring(d) : "";
        String low = stem.toLowerCase(Locale.ROOT);
        for (String e : EDITED) if (low.endsWith(e) && stem.length() > e.length()) return stem.substring(0, stem.length() - e.length()) + ext;
        return null;
    }

    private static String stem(String name) { int d = name.lastIndexOf('.'); return d > 0 ? name.substring(0, d) : name; }

    // ------------------------------------------------------------------ the .json next to a photo
    public static final class Sidecar {
        public String folder, file, key, n, title = "", url = "", description = "";
        public boolean cut, trashed, favourite, archived;
        public long taken, created;          // ms since 1970; 0 when not given
        boolean used;
    }

    /** Reads a .json file of Takeout; null when it is not a photo's (no title nor url) or not JSON. */
    public static Sidecar parseSidecar(String path, String text) {
        String[] k = sidecarKey(fileName(path));
        if (k == null) return null;
        Object o;
        try { o = Json.parse(text); } catch (RuntimeException e) { return null; }
        if (!(o instanceof Map)) return null;
        Sidecar s = new Sidecar();
        s.folder = folder(path); s.file = fileName(path); s.key = k[0]; s.n = k[1]; s.cut = !k[2].isEmpty();
        String t = Json.str(o, "title"), u = Json.str(o, "url"), d = Json.str(o, "description");
        s.title = t == null ? "" : t; s.url = u == null ? "" : u; s.description = d == null ? "" : d;
        if (s.title.isEmpty() && s.url.isEmpty()) return null;
        s.taken = stamp(o, "photoTakenTime");
        s.created = stamp(o, "creationTime");
        s.trashed = Boolean.TRUE.equals(((Map<?, ?>) o).get("trashed"));
        s.favourite = Boolean.TRUE.equals(((Map<?, ?>) o).get("favorited"));
        s.archived = Boolean.TRUE.equals(((Map<?, ?>) o).get("archived"));
        return s;
    }

    private static long stamp(Object o, String key) {
        Map<String, Object> m = Json.obj(o, key);
        if (m == null) return 0;
        Object v = m.get("timestamp");
        try {
            long sec = v instanceof String ? Long.parseLong(((String) v).trim()) : v instanceof Number ? ((Number) v).longValue() : 0;
            return sec > 0 ? sec * 1000L : 0;
        } catch (NumberFormatException e) { return 0; }
    }

    /** Finds the .json of each photo or video in the same folder (see {@link #sidecarKey}, {@link #mediaKey}). */
    public static final class SidecarIndex {
        private final Map<String, Sidecar> exact = new HashMap<String, Sidecar>();
        private final Map<String, List<Sidecar>> byFolder = new HashMap<String, List<Sidecar>>();
        private final Map<String, Sidecar> byTitle = new HashMap<String, Sidecar>();

        public void add(Sidecar s) {
            exact.put(s.folder + "\n" + s.key + "\n" + s.n, s);
            List<Sidecar> l = byFolder.get(s.folder);
            if (l == null) { l = new ArrayList<Sidecar>(); byFolder.put(s.folder, l); }
            l.add(s);
            if (s.n.isEmpty() && !s.title.isEmpty()) {
                String tk = s.folder + "\n" + s.title;
                if (!byTitle.containsKey(tk)) byTitle.put(tk, s);
            }
        }

        public int size() { return exact.size(); }

        /** The .json for a photo at {@code path}, or null. */
        public Sidecar find(String path) {
            String folder = folder(path), name = fileName(path);
            Sidecar s = find(folder, name);
            if (s == null) { String o = unedited(name); if (o != null) s = find(folder, o); }
            return s;
        }

        private Sidecar find(String folder, String name) {
            String[] mk = mediaKey(name);
            String full = mk[0], n = mk[1];
            Sidecar s = exact.get(folder + "\n" + full + "\n" + n);
            if (s != null) return s;
            if (!n.isEmpty()) { s = exact.get(folder + "\n" + name + "\n"); if (s != null) return s; }   // a real "(1)" in the name
            if (n.isEmpty()) { s = byTitle.get(folder + "\n" + name); if (s != null) return s; }
            List<Sidecar> l = byFolder.get(folder);
            if (l == null) return null;
            Sidecar best = null;
            for (Sidecar c : l) {                       // the name of the .json was cut short: the longest that fits
                if (!c.cut || !c.n.equals(n) || !full.startsWith(c.key)) continue;
                if (best == null || c.key.length() > best.key.length()) best = c;
            }
            if (best != null) return best;
            String st = stem(full);                     // the video of a live photo: IMG_1.MP4 shares IMG_1.HEIC.json
            for (Sidecar c : l) if (c.n.equals(n) && !stem(c.key).isEmpty() && stem(c.key).equals(st)) return c;
            for (Sidecar c : l)                         // the photo's own name was cut too: the title has it in full
                if (c.n.equals(n) && st.length() >= 20 && c.title.startsWith(st) && ext(c.title).equals(ext(full))) return c;
            return null;
        }
    }

    // ------------------------------------------------------------------ one photo or video
    public static final class Item {
        /** The export part or folder it was read from, and its path inside. */
        public String source = "", path = "";
        public String name = "", folder = "";
        public long size;
        public char kind;                    // 'i' photo, 'v' video
        public String sha = "";              // SHA-256 of the file, hex
        public long phash;
        public boolean hasPhash;
        public double sharp = -1;
        public int width, height;
        public long taken;                   // from the .json (ms), 0 if unknown
        public String url = "", title = "";
        public boolean screenshot, trashed, favourite, matched;
        /** Other places the same item is in the export (an album holds the same item as its year folder). */
        public int aliases;

        /** What identifies this item in Google Photos: its address, else its name and content. */
        public String id() { return (!url.isEmpty() ? url : !sha.isEmpty() ? sha : "size:" + size) + "|" + name; }

        /** Names the small picture of this item: by content when known, else by id. */
        public String thumbKey() { return !sha.isEmpty() ? sha : "id-" + Integer.toHexString(id().hashCode()); }

        public boolean video() { return kind == 'v'; }
    }

    /** Measures a photo from its bytes: fills width, height, phash, hasPhash and sharp of {@code it}. */
    public interface Measurer {
        /** {@code b[0..len)} is the whole file. Returns false when it cannot be decoded (it is still counted, by size). */
        boolean measure(byte[] b, int len, Item it);
    }

    public static final class Options {
        public static final long DEFAULT_BIG_VIDEO = 100L * 1000 * 1000;
        public long bigVideoBytes = DEFAULT_BIG_VIDEO;
        /** Photos bigger than this are counted and hashed but not decoded. */
        public long maxDecodeBytes = 60L * 1000 * 1000;
        /** Blurry is judged against the user's other photos: only with at least this many measured. */
        public int minForBlur = 20;
        public long similarWindowMs = UnitBuilder.BURST_WINDOW_MS;
    }

    // ------------------------------------------------------------------ reading an export
    /** A photo or video read but not yet measured: its bytes (photos only) wait for {@link Reader#measure}. */
    public static final class Pending {
        public final Item item;
        byte[] bytes;
        int len;
        Pending(Item it) { item = it; }
        public boolean needsMeasure() { return bytes != null; }
        public int bytesHeld() { return bytes == null ? 0 : bytes.length; }
    }

    /**
     * Collects an export. {@link #read} is called with each entry in turn (one thread); {@link #measure} may run on other
     * threads; {@link #add} stores the measured item. {@link #entry} does all three for callers with one thread.
     */
    public static final class Reader {
        private final Measurer measurer;
        public final Options opt;
        private final SidecarIndex sidecars = new SidecarIndex();
        private final List<Item> items = new ArrayList<Item>();
        private final List<String> notes = new ArrayList<String>();
        public volatile int media, jsons, skipped, unreadable;
        public volatile long mediaBytes;

        public Reader(Measurer m, Options o) { measurer = m; opt = o == null ? new Options() : o; }

        /** What could not be read, for the log (at most 50 lines). */
        public synchronized List<String> notes() { return new ArrayList<String>(notes); }

        public synchronized void note(String s) { if (notes.size() < 50) notes.add(s); }

        /** Reads one entry; returns the photo or video to measure and add, or null (a .json, or not Google Photos). */
        public Pending read(String source, String path, long size, InputStream in) throws IOException {
            String name = fileName(path);
            if (name.isEmpty() || name.startsWith(".") || !isPhotosPath(path)) { skipped++; return null; }
            if (name.toLowerCase(Locale.ROOT).endsWith(".json")) {
                if (sidecarKey(name) == null) { skipped++; return null; }
                byte[] b = readUpTo(in, 4 << 20);
                Sidecar s = b == null ? null : parseSidecar(path, new String(b, StandardCharsets.UTF_8));
                if (s != null) synchronized (this) { sidecars.add(s); jsons++; } else skipped++;
                return null;
            }
            char k = kind(name);
            if (k == 0) { skipped++; return null; }
            Item it = new Item();
            it.source = source; it.path = path; it.name = name; it.folder = folder(path); it.kind = k;
            it.screenshot = k == 'i' && screenshot(path);
            Pending p = new Pending(it);
            boolean keep = k == 'i' && decodable(name) && (size < 0 || size <= opt.maxDecodeBytes);
            MessageDigest md;
            try { md = MessageDigest.getInstance("SHA-256"); } catch (Exception e) { throw new IOException(e); }
            byte[] chunk = new byte[65536];
            ByteArrayOutputStream hold = keep ? new ByteArrayOutputStream(size > 0 ? (int) size : 1 << 20) : null;
            long total = 0;
            for (int n; (n = in.read(chunk)) > 0; ) {
                md.update(chunk, 0, n);
                total += n;
                if (hold != null) {
                    if (total > opt.maxDecodeBytes) hold = null;
                    else hold.write(chunk, 0, n);
                }
            }
            it.size = total;
            it.sha = hex(md.digest());
            if (hold != null && total > 0) {
                p.bytes = hold.toByteArray();
                p.len = p.bytes.length;
            }
            media++; mediaBytes += total;
            return p;
        }

        /**
         * A photo or video known by its size only (picked in Google Photos and not downloaded: a big video): no
         * content hash, so it is never an exact copy. Returned to be added.
         */
        public Pending known(String source, String path, long size) {
            String name = fileName(path);
            Item it = new Item();
            it.source = source; it.path = path; it.name = name; it.folder = folder(path); it.kind = kind(name) == 0 ? 'i' : kind(name);
            it.size = Math.max(0, size);
            it.screenshot = it.kind == 'i' && screenshot(path);
            media++; mediaBytes += it.size;
            return new Pending(it);
        }

        /** Measures a photo's pixels (thread-safe; may run on several threads). */
        public void measure(Pending p) {
            if (p.bytes == null) return;
            try {
                if (!measurer.measure(p.bytes, p.len, p.item)) { unreadable++; note("could not decode " + p.item.path); }
            } catch (Throwable t) {
                unreadable++;
                note("could not decode " + p.item.path + ": " + t);
            } finally { p.bytes = null; }
        }

        public synchronized void add(Pending p) { if (p != null) items.add(p.item); }

        /** read, measure and add in one go. */
        public void entry(String source, String path, long size, InputStream in) throws IOException {
            Pending p = read(source, path, size, in);
            if (p == null) return;
            measure(p);
            add(p);
        }

        /** Every entry of one zip part of the export. */
        public void zip(String source, InputStream in, Progress pr) throws IOException {
            ZipStream z = new ZipStream(in);
            for (ZipStream.Entry e; (e = z.next()) != null; ) {
                if (pr != null && pr.cancelled()) return;
                if (e.isDirectory()) continue;
                if (!e.readable()) { skipped++; note("cannot read " + e.name + " in " + source); continue; }
                entry(source, e.name, e.size, z.data());
                if (pr != null) pr.at(source, e.name, z.position());
            }
        }

        public Result finish() {
            List<Item> all;
            synchronized (this) { all = new ArrayList<Item>(items); }
            Collections.sort(all, new Comparator<Item>() {
                public int compare(Item a, Item b) { int c = a.path.compareTo(b.path); return c != 0 ? c : a.source.compareTo(b.source); }
            });
            int matched = 0;
            for (Item it : all) {
                Sidecar s = sidecars.find(it.path);
                if (s == null) continue;
                matched++;
                s.used = true;
                it.matched = true;
                it.url = s.url; it.title = s.title; it.taken = s.taken; it.trashed = s.trashed; it.favourite = s.favourite;
            }
            Result r = Result.build(all, opt);
            r.jsons = jsons; r.matched = matched; r.unreadable = unreadable; r.skipped = skipped;
            return r;
        }
    }

    /** Progress of reading a zip (for the screen) and the way to stop. */
    public interface Progress {
        void at(String source, String entry, long bytesRead);
        boolean cancelled();
    }

    static byte[] readUpTo(InputStream in, int max) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) {
            if (o.size() + n > max) return null;
            o.write(b, 0, n);
        }
        return o.toByteArray();
    }

    static String hex(byte[] d) {
        StringBuilder s = new StringBuilder(d.length * 2);
        for (byte x : d) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    // ------------------------------------------------------------------ what was found
    /** A group of findings: copies or similar shots (keeper = the one to keep), or one file (keeper null). */
    public static final class Group {
        public final List<Item> items = new ArrayList<Item>();
        public Item keeper;
        /** The items suggested for deletion: all but the keeper. */
        public List<Item> suggested() {
            List<Item> l = new ArrayList<Item>();
            for (Item i : items) if (i != keeper) l.add(i);
            return l;
        }
        public long bytes() { long b = 0; for (Item i : suggested()) b += i.size; return b; }
    }

    public static final class Section {
        public final String id;
        public final List<Group> groups = new ArrayList<Group>();
        Section(String id) { this.id = id; }
        public int count() { int n = 0; for (Group g : groups) n += g.suggested().size(); return n; }
        public long bytes() { long b = 0; for (Group g : groups) b += g.bytes(); return b; }
        public List<Item> suggested() { List<Item> l = new ArrayList<Item>(); for (Group g : groups) l.addAll(g.suggested()); return l; }
    }

    public static final class Result {
        /** One entry per item in Google Photos (an album's copy of a year folder's item is not counted twice). */
        public final List<Item> items = new ArrayList<Item>();
        public final Map<String, Section> sections = new LinkedHashMap<String, Section>();
        public long bytes, photoBytes, videoBytes, created;
        public int photos, videos, jsons, matched, unreadable, skipped, inTrash;
        public String sources = "";

        public Section section(String id) { return sections.get(id); }

        /** Every item suggested in any section, once, in section order. */
        public List<Item> suggested() {
            Map<String, Item> m = new LinkedHashMap<String, Item>();
            for (Section s : sections.values()) for (Item i : s.suggested()) if (!m.containsKey(i.id())) m.put(i.id(), i);
            return new ArrayList<Item>(m.values());
        }

        public long suggestedBytes() { long b = 0; for (Item i : suggested()) b += i.size; return b; }

        /** Builds the sections from the items as read (aliases folded together). */
        static Result build(List<Item> read, Options opt) {
            Result r = new Result();
            Map<String, Item> byId = new LinkedHashMap<String, Item>();
            for (Item it : read) {
                Item had = byId.get(it.id());
                if (had == null) { byId.put(it.id(), it); continue; }
                had.aliases++;
                if (yearFolder(it.folder) && !yearFolder(had.folder)) {      // show it where it is in the library, not in an album
                    it.aliases = had.aliases; byId.put(it.id(), it);
                }
            }
            for (Item it : byId.values()) {
                if (it.trashed) { r.inTrash++; continue; }
                r.items.add(it);
                r.bytes += it.size;
                if (it.video()) { r.videos++; r.videoBytes += it.size; } else { r.photos++; r.photoBytes += it.size; }
            }
            r.group(opt);
            return r;
        }

        void group(Options opt) {
            for (String s : SECTIONS) sections.put(s, new Section(s));
            Set<String> inCopies = new HashSet<String>();
            // exact copies: the same bytes, different items
            Map<String, List<Item>> bySha = new LinkedHashMap<String, List<Item>>();
            for (Item it : items) {
                if (it.size == 0 || it.sha.isEmpty()) continue;
                List<Item> l = bySha.get(it.sha);
                if (l == null) { l = new ArrayList<Item>(); bySha.put(it.sha, l); }
                l.add(it);
            }
            for (List<Item> l : bySha.values()) {
                if (l.size() < 2) continue;
                Group g = new Group();
                g.items.addAll(l);
                g.keeper = oldestFirst(l);
                sections.get(COPIES).groups.add(g);
                for (Item i : l) if (i != g.keeper) inCopies.add(i.id());
            }
            // similar shots: near-identical fingerprints, taken within minutes of each other
            List<Item> pics = new ArrayList<Item>();
            for (Item it : items) if (!it.video() && it.hasPhash && !it.screenshot && !inCopies.contains(it.id())) pics.add(it);
            Collections.sort(pics, new Comparator<Item>() {
                public int compare(Item a, Item b) { return a.taken != b.taken ? (a.taken < b.taken ? -1 : 1) : a.path.compareTo(b.path); }
            });
            int[] parent = new int[pics.size()];
            for (int i = 0; i < parent.length; i++) parent[i] = i;
            for (int i = 0; i < pics.size(); i++) {
                Item a = pics.get(i);
                for (int j = i + 1; j < pics.size(); j++) {
                    Item b = pics.get(j);
                    if (b.taken - a.taken > opt.similarWindowMs) break;
                    if (a.taken == 0 && j - i > 2000) break;               // no dates: compare with the next ones only
                    if (a.sha.equals(b.sha)) continue;
                    boolean sameShape = a.width == b.width && a.height == b.height || a.width * (long) b.height == a.height * (long) b.width;
                    if (sameShape && ImageFeatures.hamming(a.phash, b.phash) <= UnitBuilder.NEAR_DUP_BITS) union(parent, i, j);
                }
            }
            Map<Integer, Group> clusters = new LinkedHashMap<Integer, Group>();
            for (int i = 0; i < pics.size(); i++) {
                int root = find(parent, i);
                Group g = clusters.get(root);
                if (g == null) { g = new Group(); clusters.put(root, g); }
                g.items.add(pics.get(i));
            }
            Set<String> inSimilar = new HashSet<String>();
            for (Group g : clusters.values()) {
                if (g.items.size() < 2) continue;
                g.keeper = sharpest(g.items);
                sections.get(SIMILAR).groups.add(g);
                for (Item i : g.items) if (i != g.keeper) inSimilar.add(i.id());
            }
            // blurry: much softer than the user's other photos
            List<Double> sh = new ArrayList<Double>();
            for (Item it : items) if (!it.video() && !it.screenshot && it.sharp >= 0) sh.add(it.sharp);
            if (sh.size() >= opt.minForBlur) {
                Collections.sort(sh);
                double med = sh.get(sh.size() / 2);
                for (Item it : items)
                    if (!it.video() && !it.screenshot && it.sharp >= 0 && it.sharp < UnitBuilder.BLUR_REL * med
                            && !inCopies.contains(it.id()) && !inSimilar.contains(it.id()) && !it.favourite)
                        single(BLURRY, it);
            }
            // big videos, biggest first; screenshots
            List<Item> big = new ArrayList<Item>();
            for (Item it : items) if (it.video() && it.size >= opt.bigVideoBytes && !inCopies.contains(it.id())) big.add(it);
            Collections.sort(big, new Comparator<Item>() {
                public int compare(Item a, Item b) { return a.size != b.size ? (a.size > b.size ? -1 : 1) : a.path.compareTo(b.path); }
            });
            for (Item it : big) single(BIG_VIDEOS, it);
            for (Item it : items) if (it.screenshot && !inCopies.contains(it.id()) && !it.favourite) single(SCREENSHOTS, it);
        }

        private void single(String section, Item it) {
            Group g = new Group();
            g.items.add(it);
            sections.get(section).groups.add(g);
        }
    }

    private static final Pattern YEAR = Pattern.compile(".*\\D((19|20)\\d\\d)$");

    /** "Photos from 2019" in any language: a folder whose name ends with a year (albums are named by people). */
    public static boolean yearFolder(String folder) {
        return YEAR.matcher(folder).matches() && folder.replaceAll("[^0-9]", "").length() == 4 && folder.length() <= 30;
    }

    static Item oldestFirst(List<Item> l) {
        Item best = l.get(0);
        for (Item i : l) {
            if (yearFolder(i.folder) != yearFolder(best.folder)) { if (yearFolder(i.folder)) best = i; continue; }
            if (i.favourite != best.favourite) { if (i.favourite) best = i; continue; }
            long a = i.taken == 0 ? Long.MAX_VALUE : i.taken, b = best.taken == 0 ? Long.MAX_VALUE : best.taken;
            if (a < b) best = i;
        }
        return best;
    }

    static Item sharpest(List<Item> l) {
        Item best = l.get(0);
        for (Item i : l) {
            if (i.favourite != best.favourite) { if (i.favourite) best = i; continue; }
            if (i.sharp > best.sharp || i.sharp == best.sharp && i.size > best.size) best = i;
        }
        return best;
    }

    private static int find(int[] p, int i) { while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; } return i; }
    private static void union(int[] p, int a, int b) { p[find(p, a)] = find(p, b); }

    // ------------------------------------------------------------------ the list to delete in Google Photos
    /** "Delete these N in Google Photos (X MB)" with one line per item: name, date, size, address. done: ids already done. */
    public static String deleteList(Result r, Set<String> done, java.util.TimeZone tz) {
        Set<Item> todo = new java.util.LinkedHashSet<Item>();
        long bytes = 0;
        for (Item i : r.suggested()) if (done == null || !done.contains(i.id())) { todo.add(i); bytes += i.size; }
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d MMM yyyy HH:mm", Locale.US);
        if (tz != null) f.setTimeZone(tz);
        StringBuilder s = new StringBuilder();
        s.append("Delete these ").append(todo.size()).append(" in Google Photos (").append(Report.size(bytes)).append(")\n");
        s.append("Found by Storage Planner in a Google Takeout export. Open each link, check it, and delete it in Google Photos.\n");
        for (String sec : SECTIONS) {
            boolean head = false;
            for (Item i : r.section(sec).suggested()) {
                if (!todo.remove(i)) continue;
                if (!head) { s.append('\n').append(title(sec)).append(":\n"); head = true; }
                s.append("- ").append(i.name).append(" · ").append(i.taken > 0 ? f.format(new java.util.Date(i.taken)) : "date unknown")
                        .append(" · ").append(Report.size(i.size));
                if (!i.url.isEmpty()) s.append(" · ").append(i.url);
                s.append('\n');
            }
        }
        return s.toString();
    }

    // ------------------------------------------------------------------ saving and loading a result
    public static final String MAGIC = "storageplanner-takeout\t1";

    /** The result as text (items only; the sections are worked out again when it is read). */
    public static String save(Result r) {
        StringBuilder s = new StringBuilder(MAGIC).append('\n');
        s.append("meta\t").append(r.created).append('\t').append(r.jsons).append('\t').append(r.matched).append('\t').append(r.unreadable)
                .append('\t').append(r.skipped).append('\t').append(r.inTrash).append('\t').append(esc(r.sources)).append('\n');
        for (Item i : r.items) {
            s.append("item\t").append(esc(i.source)).append('\t').append(esc(i.path)).append('\t').append(i.size).append('\t').append(i.kind)
                    .append('\t').append(i.sha).append('\t').append(i.hasPhash ? Long.toHexString(i.phash) : "").append('\t').append(i.sharp)
                    .append('\t').append(i.width).append('\t').append(i.height).append('\t').append(i.taken).append('\t').append(esc(i.url))
                    .append('\t').append(esc(i.title)).append('\t').append(i.favourite ? 1 : 0).append(i.matched ? 1 : 0).append('\t').append(i.aliases).append('\n');
        }
        return s.toString();
    }

    public static Result load(String text, Options opt) {
        String[] lines = text.split("\n");
        if (lines.length == 0 || !lines[0].equals(MAGIC)) return null;
        List<Item> items = new ArrayList<Item>();
        long created = 0; int jsons = 0, matched = 0, unreadable = 0, skipped = 0, trash = 0; String sources = "";
        for (int k = 1; k < lines.length; k++) {
            String[] f = lines[k].split("\t", -1);
            try {
                if (f[0].equals("meta") && f.length >= 8) {
                    created = Long.parseLong(f[1]); jsons = Integer.parseInt(f[2]); matched = Integer.parseInt(f[3]);
                    unreadable = Integer.parseInt(f[4]); skipped = Integer.parseInt(f[5]); trash = Integer.parseInt(f[6]); sources = unesc(f[7]);
                } else if (f[0].equals("item") && f.length >= 15) {
                    Item i = new Item();
                    i.source = unesc(f[1]); i.path = unesc(f[2]); i.name = fileName(i.path); i.folder = folder(i.path);
                    i.size = Long.parseLong(f[3]); i.kind = f[4].charAt(0); i.sha = f[5];
                    if (!f[6].isEmpty()) { i.phash = Long.parseUnsignedLong(f[6], 16); i.hasPhash = true; }
                    i.sharp = Double.parseDouble(f[7]); i.width = Integer.parseInt(f[8]); i.height = Integer.parseInt(f[9]);
                    i.taken = Long.parseLong(f[10]); i.url = unesc(f[11]); i.title = unesc(f[12]);
                    i.favourite = f[13].length() > 0 && f[13].charAt(0) == '1'; i.matched = f[13].length() > 1 && f[13].charAt(1) == '1';
                    i.aliases = Integer.parseInt(f[14]);
                    i.screenshot = i.kind == 'i' && screenshot(i.path);
                    items.add(i);
                }
            } catch (RuntimeException ignored) { /* a damaged line: leave it out */ }
        }
        Result r = new Result();
        for (Item i : items) {
            r.items.add(i);
            r.bytes += i.size;
            if (i.video()) { r.videos++; r.videoBytes += i.size; } else { r.photos++; r.photoBytes += i.size; }
        }
        r.group(opt == null ? new Options() : opt);
        r.created = created; r.jsons = jsons; r.matched = matched; r.unreadable = unreadable; r.skipped = skipped; r.inTrash = trash; r.sources = sources;
        return r;
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
    }

    static String unesc(String s) {
        StringBuilder o = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) { o.append(c); continue; }
            char d = s.charAt(++i);
            o.append(d == 't' ? '\t' : d == 'n' ? '\n' : d == 'r' ? '\r' : d);
        }
        return o.toString();
    }
}
