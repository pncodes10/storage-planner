package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The notifications that suggest something to delete: what may be in one, and what is remembered of them. Three kinds: the
 * biggest file the plan deletes, new blurry or blank photos, and files you set to delete later whose day has come.
 *
 * A notification is stricter than the plan ({@link #refuse}): people, favourites and ID documents never come in one, not
 * even a copy of such a file, and a file whose checks for them have not run does not come either: not known means no.
 *
 * Remembered (the app keeps it in notices.tsv): what each notification offered, with size, date and reason, so a tap acts
 * on exactly that or not at all; answers "Keep" the model still has to learn from; and files you said No to in the app,
 * which stay out for a week. Pure Java.
 */
public final class Notices {
    public static final String BIG = "big", SHOTS = "shots", LATER = "later";
    /** The kinds that offer files. */
    public static final String[] KINDS = {BIG, SHOTS, LATER};
    /** The reminder to carry on with a paused analysis: it offers no file, so nothing of it is kept here. */
    public static final String RESUME = "resume";
    /** Not in the first hour after a pause: you have only just paused it. */
    public static final long PAUSED_FOR_MS = 3600000L;

    /**
     * Whether the reminder is due: files are left, nothing analyses them now, and it has rested for an hour. at: when it was
     * paused, or last saved before Android stopped it; 0 when that is not known (paused by an older version). A clock set
     * back since doesn't hold it up.
     */
    public static boolean resumeDue(int left, boolean running, long at, long now) {
        return left > 0 && !running && (at <= 0 || now < at || now - at >= PAUSED_FOR_MS);
    }

    /** What the reminder says: {title, text}. */
    public static String[] resumeWords(int left, int total) {
        String n = String.format(java.util.Locale.US, "%,d", left);
        return new String[]{"Analysis paused: " + n + (left == 1 ? " file left" : " files left"),
                String.format(java.util.Locale.US, "%,d of %,d are done. It carries on where it stopped.", Math.max(0, total - left), total)};
    }

    /** What a suggestion adds while files are left; "" when all are analysed. */
    public static String soFar(int left) {
        return left <= 0 ? "" : String.format(java.util.Locale.US, "The biggest found so far: %,d %s not analysed yet.", left, left == 1 ? "file is" : "files are");
    }

    /** The biggest file is worth a notification from this size. */
    public static final long MIN_BYTES = 10000000L;
    /** New shots: at most this far back, and at most so many looked at. */
    public static final long SHOTS_BACK_MS = 2 * 86400000L;
    public static final int SHOTS_MAX = 80;
    /** After a No in the app a file is left out for this many days. */
    public static final int NO_DAYS = 7;
    static final int OWED_MAX = 200;

    // ------------------------------------------------------------------ what may be in a notification
    public static final String PROTECTED = "photos of people, favourites and ID documents never come in a notification",
            PEOPLE = "there are people in it", UNCHECKED = "it has not been checked for people and ID documents yet",
            FAVOURITE_UNKNOWN = "the gallery did not say whether it is a favourite", PAPER = "it may be an important paper";

    /** Protected in the plan too, there with exceptions for copies; here without. */
    static boolean guarded(FileItem f) { return Protection.of(f) != Protection.NONE; }

    /**
     * Why this file may not come in a notification; null when it may. favourite: what the gallery says now (null: it did
     * not say), asked again each time because you may have marked it since the analysis.
     */
    public static String refuse(FileItem f, Boolean favourite) {
        if (guarded(f) || Boolean.TRUE.equals(favourite)) return PROTECTED;
        if (f.pending) return UNCHECKED;                      // the analysis has not come to it yet
        String kind = Tags.kind(f);
        boolean image = Tags.IMAGE.equals(kind), video = Tags.VIDEO.equals(kind);
        if ((image || video) && (favourite == null || f.favourite == null)) return FAVOURITE_UNKNOWN;
        if (image) {
            if (f.faces > 0 || f.miragePeople > 0) return PEOPLE;
            // sorted by today's rules with no text left to read (an ID card is known by its text), and Mirage looked
            if (!Sorter.current(f) || f.mirageVersion <= 0 || f.miragePeople < 0) return UNCHECKED;
            // faces are counted on camera photos, but not on ones with nothing visible in them; and not on screenshots or
            // drawings: for those Mirage's count, just asked, is the answer
            if ("camera".equals(f.area) && f.faces < 0 && !blank(f)) return UNCHECKED;
        } else if (video) {
            if (f.vPeople > 0) return PEOPLE;
            if (f.videoVersion <= 0 || f.vPeople < 0) return UNCHECKED;
        } else if (PdfCheck.worthy(f)) {
            if (PdfCheck.IMPORTANT.equals(f.category)) return PAPER;
            if (f.pdfVersion <= 0 || f.category == null || PdfCheck.UNREAD.equals(f.category)) return UNCHECKED;
        } else if (Tags.OTHER.equals(kind)) {
            // a photo, video or PDF in a place the analysis doesn't look inside (Telegram's folder, Documents) shows only by its first bytes
            String m = Classifier.magic(f.abs, f.size);
            if (MEDIA.contains(m) || Sample.pictureName(f.name())) return UNCHECKED;
            if (PdfCheck.IMPORTANT.equals(PdfCheck.fromName(f.name().replaceAll("\\.[^.]*$", "")))) return PAPER;
        }
        return null;
    }

    /** A photo with nothing visible in it: dark, or one even colour (by the measures of PhotoCategory.accidental). */
    static boolean blank(FileItem f) {
        ImageSignals.S s = f.signals;
        return PhotoCategory.ACCIDENTAL.equals(f.category) || s != null && s.textBlobs < 20 && (s.contrast < 16 && !s.page() || s.meanLuma < 25 && s.contrast < 30);
    }

    private static final java.util.Set<String> MEDIA = new java.util.HashSet<String>(java.util.Arrays.asList("jpeg", "png", "webp", "heic", "avif", "mp4", "mkv", "pdf"));

    /** The plan deletes it because the app says so (a rule, or the model when it is over TasteModel.SURE sure, whatever strength is set for the plan), not only because you picked it, and now. */
    public static boolean suggested(FinalPlan.Entry e) {
        return FinalPlan.DELETE.equals(e.action) && !e.settled && e.later == 0 && (FinalPlan.DELETE.equals(e.suggestedAction) || e.byModel && e.model != null && e.model.sure());
    }

    /** The files that could be the biggest one, biggest first; the first one that passes every check is it. */
    public List<FinalPlan.Entry> biggest(List<FinalPlan.Entry> plan, long today) {
        List<FinalPlan.Entry> out = new ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : plan) if (suggested(e) && e.saved() >= MIN_BYTES && !saidNo(e.file, today)) out.add(e);
        Collections.sort(out, Piles.BY_SAVING);
        return out;
    }

    /** Whether this is a shot gone wrong: blurry, dark or with nothing in it. */
    public static boolean badShot(FinalPlan.Entry e) {
        String t = e.option == null ? "" : e.option.technique;
        return suggested(e) && Tags.IMAGE.equals(e.type) && (Techniques.BLURRY.equals(t) || Techniques.ACCIDENTAL.equals(t));
    }

    /** A new shot: a camera photo from after since and not in the future. No rule calls a screenshot blurry or blank. */
    public static boolean newShot(FileItem f, long since, long now) {
        return "camera".equals(f.area) && f.mtime > since && f.mtime <= now + 60000L;
    }

    // ------------------------------------------------------------------ what is remembered
    /** One file as a notification showed it. */
    public static final class Item {
        public final String rel, abs, action, pile, why;
        public final long size, mtime;

        Item(String rel, String abs, long size, long mtime, String action, String pile, String why) {
            this.rel = rel; this.abs = abs; this.size = size; this.mtime = mtime; this.action = action; this.pile = pile; this.why = why;
        }

        public static Item of(FinalPlan.Entry e) {
            String p = Piles.of(e), w = Piles.why(e);
            return new Item(e.file.rel, e.file.abs, e.file.size, e.file.mtime, e.action, p == null ? "" : p, w == null ? "" : w);
        }

        /** Whether this is still that file. */
        public boolean same(FileItem f) { return rel.equals(f.rel) && size == f.size && Math.abs(mtime - f.mtime) <= Settled.SAME_MS; }
        /** Whether the plan still says what the notification said, for the same kind of reason. */
        public boolean same(FinalPlan.Entry e) {
            String p = Piles.of(e);
            return same(e.file) && action.equals(e.action) && pile.equals(p == null ? "" : p);
        }
        /** The file by itself, for what needs no analysis (Settled, History). */
        public FileItem file() { return new FileItem(rel, abs, size, mtime); }
        public String name() { return rel.substring(rel.lastIndexOf('/') + 1); }
    }

    /** One notification that is up, or was swiped away unanswered. */
    public static final class Notice {
        public final String kind;
        public final long at;                  // when it was made; the tap has to name it
        public final List<Item> items = new ArrayList<Item>();
        public Notice(String kind, long at) { this.kind = kind; this.at = at; }
        public long bytes() { long b = 0; for (Item i : items) b += i.size; return b; }
    }

    private final Map<String, Notice> open = new LinkedHashMap<String, Notice>();
    /** Kept in a notification while the plan was not loaded: the model learns from them when it is. */
    public final List<Item> owed = new ArrayList<Item>();
    private final Map<String, long[]> no = new LinkedHashMap<String, long[]>();          // path -> {size, date, first day it may come again}

    /** Remembers what a notification offers; the older one of its kind is replaced on the screen, and here. */
    public void show(Notice n) { open.put(n.kind, n); }
    /** The notification a tap came from; null when it is not that one any more. */
    public Notice find(String kind, long at) { Notice n = open.get(kind); return n != null && n.at == at ? n : null; }
    public Notice open(String kind) { return open.get(kind); }
    public Notice close(String kind) { return open.remove(kind); }

    public void owe(Collection<Item> l) { owed.addAll(l); while (owed.size() > OWED_MAX) owed.remove(0); }

    /** You said No to these in the app: not again for a week. */
    public void sayNo(Collection<Item> l, long today) {
        for (Iterator<long[]> i = no.values().iterator(); i.hasNext(); ) { long d = i.next()[2]; if (d <= today || d > today + NO_DAYS) i.remove(); }
        for (Item i : l) no.put(i.rel, new long[]{i.size, i.mtime, today + NO_DAYS});
    }

    public boolean saidNo(FileItem f, long today) {
        long[] n = no.get(f.rel);
        // a day more than a week ahead comes from a clock that was wrong
        return n != null && n[0] == f.size && Math.abs(n[1] - f.mtime) <= Settled.SAME_MS && today < n[2] && n[2] <= today + NO_DAYS;
    }

    // ------------------------------------------------------------------ text: a first line, then one line per thing
    private static final String HEAD = "notices 1";

    private static String esc(String s) { return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r"); }

    private static String unesc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) { char n = s.charAt(++i); b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n == 'r' ? '\r' : n); } else b.append(c);
        }
        return b.toString();
    }

    private static void line(StringBuilder b, Item i) {
        b.append('\t').append(i.size).append('\t').append(i.mtime).append('\t').append(esc(i.action)).append('\t').append(esc(i.pile)).append('\t')
         .append(esc(i.why)).append('\t').append(esc(i.abs)).append('\t').append(esc(i.rel)).append('\n');
    }

    private static Item item(String[] p, int at) {
        return new Item(unesc(p[at + 6]), unesc(p[at + 5]), Long.parseLong(p[at]), Long.parseLong(p[at + 1]), unesc(p[at + 2]), unesc(p[at + 3]), unesc(p[at + 4]));
    }

    public String toText() {
        StringBuilder b = new StringBuilder(HEAD).append('\n');
        for (Notice n : open.values()) for (Item i : n.items) { b.append("open\t").append(n.kind).append('\t').append(n.at); line(b, i); }
        for (Item i : owed) { b.append("owed"); line(b, i); }
        for (Map.Entry<String, long[]> e : no.entrySet())
            b.append("no\t").append(e.getValue()[0]).append('\t').append(e.getValue()[1]).append('\t').append(e.getValue()[2]).append('\t').append(esc(e.getKey())).append('\n');
        return b.toString();
    }

    /** Reads what toText wrote; a line that cannot be read is left out (a tap then finds nothing, and nothing happens). */
    public static Notices fromText(String s) {
        Notices out = new Notices();
        if (s == null || !s.startsWith(HEAD + "\n")) return out;
        for (String ln : s.split("\n")) {
            String[] p = ln.split("\t", -1);
            try {
                if ("open".equals(p[0]) && p.length == 10) {
                    Notice n = out.open.get(p[1]);
                    if (n == null) out.open.put(p[1], n = new Notice(p[1], Long.parseLong(p[2])));
                    n.items.add(item(p, 3));
                } else if ("owed".equals(p[0]) && p.length == 8) out.owed.add(item(p, 1));
                else if ("no".equals(p[0]) && p.length == 5) out.no.put(unesc(p[4]), new long[]{Long.parseLong(p[1]), Long.parseLong(p[2]), Long.parseLong(p[3])});
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
