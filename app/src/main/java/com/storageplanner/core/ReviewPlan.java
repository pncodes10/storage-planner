package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The review flow's view of the plan (pure Java, no plan logic): which files are "planned" (the plan changes them: delete
 * or compress, plus the ones the plan suggested acting on that you moved to keep), how far you are in reviewing them, and
 * the sections of a file type (exact copies, shots of the same moment, blurry...), by the reasons the rules gave. Reviewed
 * is a set of paths the app fills: the planned files you looked at with the action they have now (ReviewMarks).
 */
public final class ReviewPlan {
    private ReviewPlan() {}

    /** Id of the section of the files nothing is planned for ("Everything else, kept"). */
    public static final String REST = "rest";

    /** A file the plan acts on, or acted on before you moved it to keep; not one an earlier clean-up is done with. */
    public static boolean planned(FinalPlan.Entry e) {
        if (e.settled && FinalPlan.KEEP.equals(e.action)) return false;
        return !FinalPlan.KEEP.equals(e.action) || !FinalPlan.KEEP.equals(e.suggestedAction);
    }

    /** Planned files out of all, and how many of them are reviewed. */
    public static final class Progress {
        public int planned, reviewed;
        public boolean done() { return planned > 0 && reviewed >= planned; }
        public int percent() { return planned == 0 ? 0 : (int) (100L * reviewed / planned); }
    }

    /** Progress over the planned files of a type (null: all types). */
    public static Progress progress(List<FinalPlan.Entry> all, String type, Set<String> reviewed) {
        Progress p = new Progress();
        for (FinalPlan.Entry e : all) {
            if (type != null && !type.equals(e.type)) continue;
            if (!planned(e)) continue;
            p.planned++;
            if (reviewed.contains(e.file.rel)) p.reviewed++;
        }
        return p;
    }

    /**
     * What finalizing the plan covers: only the planned files you have reviewed. They leave the plan: deleted, made
     * smaller, or kept for good. Unreviewed files are left exactly as they are (not removed, not made smaller, not
     * counted) and stay open to review and finalize later. A file with a day to delete it on (Later) is in neither: it
     * waits for that day.
     */
    public static final class Finalization {
        public final List<FinalPlan.Entry> reviewed = new ArrayList<FinalPlan.Entry>();    // planned and reviewed
        public final List<FinalPlan.Entry> acting = new ArrayList<FinalPlan.Entry>();      // of those: to delete or compress
        public final List<FinalPlan.Entry> kept = new ArrayList<FinalPlan.Entry>();        // of those: planned, and you keep them
        public final List<FinalPlan.Entry> unreviewed = new ArrayList<FinalPlan.Entry>();  // planned, not reviewed: untouched
        public int planned() { return reviewed.size() + unreviewed.size(); }
        /** Of the files acted on, those with this action: what the page counts, its list shows and the clean-up takes. */
        public List<FinalPlan.Entry> acting(String action) {
            List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
            for (FinalPlan.Entry e : acting) if (action.equals(e.action)) l.add(e);
            return l;
        }
        /** Every file with what happens to it, as text: another one means that the page shows an older plan. */
        public String files() {
            StringBuilder b = new StringBuilder();
            for (FinalPlan.Entry e : reviewed) b.append(e.action).append('\t').append(e.file.rel).append('\n');
            return b.toString();
        }
        /** Nothing reviewed: there is nothing to finalize. */
        public boolean canFinalize() { return !reviewed.isEmpty(); }
        /** "Finalize 1,000 reviewed of 2,000". */
        public String summary() {
            return "Finalize " + String.format(java.util.Locale.US, "%,d", reviewed.size()) + " reviewed of "
                    + String.format(java.util.Locale.US, "%,d", planned());
        }
    }

    /** Splits the planned files into the reviewed ones (finalized) and the rest (untouched); reviewed holds file paths (rel). */
    public static Finalization finalization(List<FinalPlan.Entry> all, Set<String> reviewed) {
        Finalization f = new Finalization();
        for (FinalPlan.Entry e : all) {
            if (!planned(e) || e.later != 0) continue;
            if (reviewed.contains(e.file.rel)) {
                f.reviewed.add(e);
                (FinalPlan.KEEP.equals(e.action) ? f.kept : f.acting).add(e);
            } else f.unreviewed.add(e);
        }
        return f;
    }

    /** What the reviewed ones of these files free. */
    public static long freed(List<FinalPlan.Entry> l, Set<String> reviewed) {
        long b = 0;
        for (FinalPlan.Entry e : l) if (e.later == 0 && reviewed.contains(e.file.rel)) b += e.saved();
        return b;
    }

    /** Totals of the reviewed files the plan acts on (null: all types): what a clean-up does now. */
    public static FinalPlan.Totals reviewedTotals(List<FinalPlan.Entry> all, String type, Set<String> reviewed) {
        return FinalPlan.totals(finalization(all, reviewed).acting, type);
    }

    /** Totals of the planned files of a type (null: all): counts and bytes by their final action, and what they free; not the files that wait for their day (Later). */
    public static FinalPlan.Totals plannedTotals(List<FinalPlan.Entry> all, String type) {
        List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : all) if (planned(e) && e.later == 0) l.add(e);
        return FinalPlan.totals(l, type);
    }

    /** One section of a type: the planned files with one reason. */
    public static final class Section {
        public final String id, title;
        public final List<FinalPlan.Entry> files = new ArrayList<FinalPlan.Entry>();
        public long bytes;
        Section(String id, String title) { this.id = id; this.title = title; }

        public int count(String action) { int n = 0; for (FinalPlan.Entry e : files) if (action.equals(e.action)) n++; return n; }
        public long saved() { long b = 0; for (FinalPlan.Entry e : files) if (e.later == 0) b += e.saved(); return b; }

        /** What its suggestions free, whatever you chose: the sections are in this order. */
        public long worth() { long b = 0; for (FinalPlan.Entry e : files) b += SortOrder.worth(e); return b; }

        /** The group all its files are in (Sureness), or null when they are in several or in none. */
        public String group() {
            String g = files.isEmpty() ? null : Sureness.of(files.get(0));
            for (FinalPlan.Entry e : files) if (g == null || !g.equals(Sureness.of(e))) return null;
            return g;
        }

        /** The action the rules suggest for most of the section's files. */
        public String action() {
            int d = 0, c = 0;
            for (FinalPlan.Entry e : files) { if (FinalPlan.DELETE.equals(e.suggestedAction)) d++; else if (FinalPlan.COMPRESS.equals(e.suggestedAction)) c++; }
            if (d == 0 && c == 0) return files.isEmpty() ? FinalPlan.KEEP : files.get(0).action;
            return c > d ? FinalPlan.COMPRESS : FinalPlan.DELETE;
        }

        /** What the reviewed files of this section free. */
        public long freed(Set<String> reviewed) { return ReviewPlan.freed(files, reviewed); }

        public Progress progress(Set<String> reviewed) {
            Progress p = new Progress();
            for (FinalPlan.Entry e : files) { p.planned++; if (reviewed.contains(e.file.rel)) p.reviewed++; }
            return p;
        }
    }

    /** The section id of a planned file (a reason, or "smaller" / "picked" / "other"). */
    public static String sectionOf(FinalPlan.Entry e) {
        if (FinalPlan.COMPRESS.equals(e.suggestedAction)) return "smaller";
        if (FinalPlan.KEEP.equals(e.suggestedAction)) return "picked";
        String t = e.reason();
        if (t == null) return "other";
        switch (t) {
            case Techniques.DUPLICATES: return "copies";
            case Techniques.BURSTS: return "bursts";
            case Techniques.SENT: return "sent";
            case Techniques.BLURRY: case Techniques.ACCIDENTAL: case Techniques.ACCIDENTAL_CLIPS: return "blurry";
            case Techniques.FORWARDS: case Techniques.GREETINGS: case Techniques.FORWARD_VIDEOS: case Techniques.TELEGRAM: return "forwards";
            case Techniques.OTP_SHOTS: case Techniques.OLD_PAYMENTS: case Techniques.QR_STANDS: case Techniques.EXPIRED_TICKETS: case Techniques.REFERENCE: return "screens";
            case Techniques.PDF_TICKETS: case Techniques.PDF_PAYMENTS: case Techniques.PDF_CODES: return "papers";
            case Techniques.PDF_LARGE_READING: case Techniques.PDF_LARGE_OLD: return "bigpdf";
            case Techniques.OLD_DOWNLOADS: case Techniques.INSTALLED_APK: case Techniques.INSTALLER_EXTRAS: return "downloads";
            case Techniques.JUNK: case Techniques.TRASH: case Techniques.WA_BACKUP: case Techniques.CACHE: return "junk";
            case Techniques.EMPTY: return "empty";
            case Techniques.PICKED: return "picked";
            default: return "other";
        }
    }

    public static String sectionTitle(String id) {
        switch (id) {
            case "copies": return "Exact copies";
            case "bursts": return "Shots of the same moment";
            case "sent": return "Sent copies";
            case "blurry": return "Blurry and accidental";
            case "forwards": return "Memes and forwards";
            case "screens": return "Old screenshots and tickets";
            case "papers": return "Old tickets, receipts and bills";
            case "bigpdf": return "Large PDFs";
            case "downloads": return "Old downloads and installers";
            case "empty": return "Empty and broken files";
            case "junk": return "Leftovers and old backups";
            case "smaller": return "Make smaller";
            case "picked": return "Files you picked";
            case REST: return "Everything else, kept";
            default: return "Other files";
        }
    }

    /** What a section is, in a few words (after its counts). */
    public static String sectionHint(String id) {
        switch (id) {
            case "copies": return "the best copy is kept";
            case "bursts": return "the best shot is kept";
            case "sent": return "the original is kept";
            case "blurry": return "blurry, dark or taken by mistake";
            case "forwards": return "from chats";
            case "screens": return "codes, payments, past tickets";
            case "papers": return "PDFs past their date";
            case "bigpdf": return "books, manuals, brochures";
            case "downloads": return "installers and old files";
            case "empty": return "nothing in them to lose";
            case "junk": return "temp files and old backups";
            case "smaller": return "saved smaller, look the same";
            case "picked": return "you chose these";
            case REST: return "nothing planned for these";
            default: return "";
        }
    }

    /** Whether a section's files are copies of each other (one card per group). */
    public static boolean copySection(String id) { return "copies".equals(id) || "bursts".equals(id) || "sent".equals(id); }

    public static List<Section> sections(List<FinalPlan.Entry> all, String type) { return sections(all, type, null); }

    /**
     * The sections of a type (planned files only), biggest saving first; empty ones left out. keyer: which files are copies of
     * each other; the best copy of a group, once you set it to delete, is shown with its group and nowhere else.
     */
    public static List<Section> sections(List<FinalPlan.Entry> all, String type, Keyer keyer) {
        Map<String, Section> m = new LinkedHashMap<String, Section>();
        Map<String, String> groupIn = new java.util.HashMap<String, String>();        // group -> the copy section it is in
        if (keyer != null) for (FinalPlan.Entry e : all) {
            if (!type.equals(e.type) || !planned(e) || !copySection(sectionOf(e))) continue;
            String k = keyer.of(e);
            if (k != null && !groupIn.containsKey(k)) groupIn.put(k, sectionOf(e));
        }
        for (FinalPlan.Entry e : all) {
            if (!type.equals(e.type) || !planned(e)) continue;
            String id = sectionOf(e);
            if (!groupIn.isEmpty() && FinalPlan.DELETE.equals(e.action) && !FinalPlan.DELETE.equals(e.suggestedAction)) {
                String k = keyer.of(e), in = k == null ? null : groupIn.get(k);
                if (in != null) id = in;
            }
            Section s = m.get(id);
            if (s == null) { s = new Section(id, sectionTitle(id)); m.put(id, s); }
            s.files.add(e);
            s.bytes += e.file.size;
        }
        List<Section> out = new ArrayList<Section>(m.values());
        final Map<Section, Long> worth = new java.util.HashMap<Section, Long>();
        for (Section s : out) worth.put(s, s.worth());
        Collections.sort(out, new Comparator<Section>() {
            public int compare(Section x, Section y) {
                long a = worth.get(x), b = worth.get(y);
                if (a != b) return a > b ? -1 : 1;
                if (x.bytes != y.bytes) return x.bytes > y.bytes ? -1 : 1;
                return x.id.compareTo(y.id);
            }
        });
        return out;
    }

    /** The file types, the one whose suggestions free most first (the usual order on a tie). */
    public static List<String> types(List<FinalPlan.Entry> all) {
        final Map<String, Long> worth = new java.util.HashMap<String, Long>();
        List<String> out = new ArrayList<String>();
        for (String t : FinalPlan.TYPES) { out.add(t); worth.put(t, 0L); }
        for (FinalPlan.Entry e : all) if (planned(e) && worth.containsKey(e.type)) worth.put(e.type, worth.get(e.type) + SortOrder.worth(e));
        Collections.sort(out, new Comparator<String>() { public int compare(String x, String y) { return Long.compare(worth.get(y), worth.get(x)); } });
        return out;
    }

    /** The files of a type nothing is planned for (kept as they are), biggest first. */
    public static List<FinalPlan.Entry> rest(List<FinalPlan.Entry> all, String type) {
        List<FinalPlan.Entry> out = new ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : all) if (type.equals(e.type) && !planned(e)) out.add(e);
        Collections.sort(out, new Comparator<FinalPlan.Entry>() {
            public int compare(FinalPlan.Entry x, FinalPlan.Entry y) { return x.file.size == y.file.size ? 0 : x.file.size > y.file.size ? -1 : 1; }
        });
        return out;
    }

    /** The planned files of one section of a type (the REST id gives {@link #rest}). */
    public static List<FinalPlan.Entry> section(List<FinalPlan.Entry> all, String type, String id) { return section(all, type, id, null); }

    public static List<FinalPlan.Entry> section(List<FinalPlan.Entry> all, String type, String id, Keyer keyer) {
        if (REST.equals(id)) return rest(all, type);
        for (Section s : sections(all, type, keyer)) if (s.id.equals(id)) return s.files;
        return new ArrayList<FinalPlan.Entry>();
    }

    /** The first type and section (by the order shown) with a planned file not reviewed: {type, section id}; null when all are reviewed. */
    public static String[] firstOpen(List<FinalPlan.Entry> all, Set<String> reviewed) { return firstOpen(all, reviewed, null); }

    public static String[] firstOpen(List<FinalPlan.Entry> all, Set<String> reviewed, Keyer keyer) {
        for (String type : types(all)) {
            for (Section s : sections(all, type, keyer)) if (!s.progress(reviewed).done()) return new String[]{type, s.id};
        }
        return null;
    }

    /** The first section of this type not fully reviewed, or null. */
    public static String firstOpenSection(List<FinalPlan.Entry> all, String type, Set<String> reviewed, Keyer keyer) {
        for (Section s : sections(all, type, keyer)) if (!s.progress(reviewed).done()) return s.id;
        return null;
    }

    /** Which entries belong together (copies of one photo or moment): the key, or null for a file on its own. */
    public interface Keyer { String of(FinalPlan.Entry e); }

    /** Entries in groups by key, in the order of each group's first entry; entries with no key are groups of one. */
    public static List<List<FinalPlan.Entry>> groups(List<FinalPlan.Entry> l, Keyer keyer) {
        Map<String, List<FinalPlan.Entry>> by = new LinkedHashMap<String, List<FinalPlan.Entry>>();
        List<List<FinalPlan.Entry>> out = new ArrayList<List<FinalPlan.Entry>>();
        for (FinalPlan.Entry e : l) {
            String k = keyer == null ? null : keyer.of(e);
            if (k == null) { List<FinalPlan.Entry> one = new ArrayList<FinalPlan.Entry>(1); one.add(e); out.add(one); continue; }
            List<FinalPlan.Entry> g = by.get(k);
            if (g == null) { g = new ArrayList<FinalPlan.Entry>(); by.put(k, g); out.add(g); }
            g.add(e);
        }
        return out;
    }

    /** Whether every entry is reviewed. */
    public static boolean allReviewed(List<FinalPlan.Entry> l, Set<String> reviewed) {
        for (FinalPlan.Entry e : l) if (!reviewed.contains(e.file.rel)) return false;
        return !l.isEmpty();
    }

    /** The paths of these entries. */
    public static Set<String> rels(List<FinalPlan.Entry> l) {
        Set<String> s = new HashSet<String>();
        for (FinalPlan.Entry e : l) s.add(e.file.rel);
        return s;
    }

    /**
     * The group decision "delete the others": the entries to delete are all but the keeper (the ★ copy, by path); the
     * keeper is never in it. If no entry is the keeper, all but the first are returned (a group always keeps one copy).
     */
    public static List<FinalPlan.Entry> others(List<FinalPlan.Entry> group, String keeperRel) {
        List<FinalPlan.Entry> out = new ArrayList<FinalPlan.Entry>();
        boolean has = false;
        for (FinalPlan.Entry e : group) if (e.file.rel.equals(keeperRel)) has = true;
        boolean skippedFirst = false;
        for (FinalPlan.Entry e : group) {
            if (has ? e.file.rel.equals(keeperRel) : !skippedFirst) { skippedFirst = true; continue; }
            out.add(e);
        }
        return out;
    }
}
