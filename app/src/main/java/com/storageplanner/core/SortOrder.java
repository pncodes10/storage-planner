package com.storageplanner.core;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * The orders a list of the plan can be in. Everything it goes by is about the file and what is suggested for it, not
 * about what you chose, so nothing moves away under your finger. Pure Java.
 */
public final class SortOrder {
    private SortOrder() {}

    /** What the suggestion frees, the biggest first: how every list starts out. */
    public static final String SAVING = "saving";
    public static final String NEWEST = "newest", OLDEST = "oldest";
    /** By group (Sureness), and in each the biggest saving first. */
    public static final String SURE = "sure";
    /** Installed apps only: by when you last opened them. */
    public static final String UNUSED = "unused", USED = "used";

    public static final String[] FILES = {SAVING, NEWEST, OLDEST, SURE}, APPS = {SAVING, UNUSED, USED};

    public static String label(String order) {
        switch (order) {
            case NEWEST: return "Newest first";
            case OLDEST: return "Oldest first";
            case SURE: return "Most sure first";
            case UNUSED: return "Longest unused first";
            case USED: return "Last used first";
            default: return "Biggest saving first";
        }
    }

    /** This order if the list has it, else the usual one (a saved choice from a list that has more of them). */
    public static String of(String order, String[] have) {
        for (String o : have) if (o.equals(order)) return o;
        return SAVING;
    }

    /** The orders of a section: how sure a delete is says nothing about files made smaller, ones you picked, or kept ones. */
    public static String[] forSection(String id) {
        return "smaller".equals(id) || "picked".equals(id) || ReviewPlan.REST.equals(id) ? new String[] {SAVING, NEWEST, OLDEST} : FILES;
    }

    /** What the suggestion for a file frees, whatever you chose; for one with no suggestion, its size; nothing now for one with a day to delete it on. */
    public static long worth(FinalPlan.Entry e) { return e.later != 0 ? 0 : e.suggested != null ? e.suggested.saved : e.file.size; }

    /** What one place in the list goes by: a file, or a group of copies. */
    public static final class Key {
        final long worth, date;
        final int sure;
        final String name;
        /** The group it is listed under when sorted by {@link #SURE}; null: made smaller, or kept. */
        public final String group;
        /** What the files are listed by, given one by one (a kept {@link Place}). */
        Key(long worth, long date, String group, String name) { this.worth = worth; this.date = date; this.group = group; this.sure = Sureness.order(group); this.name = name; }
    }

    /** The key of these files, listed together: their saving added up, the newest date, the least sure group. */
    public static Key key(Collection<FinalPlan.Entry> files) {
        long worth = 0, all = 0, date = Long.MIN_VALUE;
        boolean any = false;
        String group = null, name = "";
        for (FinalPlan.Entry e : files) {
            all += e.file.size;
            if (e.suggested != null) { worth += e.suggested.saved; any = true; }
            date = Math.max(date, e.file.mtime);
            String g = Sureness.of(e);
            if (g != null && (group == null || Sureness.order(g) > Sureness.order(group))) group = g;
            if (name.isEmpty() || e.file.rel.compareTo(name) < 0) name = e.file.rel;
        }
        return new Key(any ? worth : all, date, group, name);
    }

    public static Comparator<Key> by(final String order) {
        return new Comparator<Key>() {
            public int compare(Key x, Key y) {
                if (NEWEST.equals(order) && x.date != y.date) return x.date > y.date ? -1 : 1;
                if (OLDEST.equals(order) && x.date != y.date) return x.date < y.date ? -1 : 1;
                if (SURE.equals(order) && x.sure != y.sure) return x.sure < y.sure ? -1 : 1;
                if (x.worth != y.worth) return x.worth > y.worth ? -1 : 1;
                return x.name.compareTo(y.name);
            }
        };
    }

    // ------------------------------------------------------------------ installed apps
    /** An installed app in a list: what its suggestions free (also when you keep it), its size, when you last opened it. */
    public static final class AppKey {
        final long worth, size, used;
        final String name;
        public AppKey(AppItem a, List<Unit> units) {
            long w = 0;
            for (Unit u : units) { Option o = AppPlan.suggestion(u); if (o != null) w += o.saved; }
            worth = w; size = a.codeBytes + a.dataBytes + a.cacheBytes;
            used = Math.max(a.lastUsed, a.firstInstall);        // as AppItem.idleDays: a new app is not an unused one
            name = a.label + "\t" + a.pkg;
        }
    }

    public static Comparator<AppKey> appsBy(final String order) {
        return new Comparator<AppKey>() {
            public int compare(AppKey x, AppKey y) {
                boolean ux = x.used > 0, uy = y.used > 0;
                if (UNUSED.equals(order) || USED.equals(order)) {
                    if (ux != uy) return ux ? -1 : 1;           // no date: last in both
                    if (x.used != y.used) return (x.used < y.used) == UNUSED.equals(order) ? -1 : 1;
                }
                if (x.worth != y.worth) return x.worth > y.worth ? -1 : 1;
                if (x.size != y.size) return x.size > y.size ? -1 : 1;
                return x.name.compareTo(y.name);
            }
        };
    }

    // ------------------------------------------------------------------ Home
    /** How much a file's saving counts for the biggest wins: a sure one in full, one to look at for half. */
    static double weight(FinalPlan.Entry e) {
        String g = Sureness.of(e);
        return Sureness.SURE.equals(g) ? 1 : Sureness.CERTAIN.equals(g) ? 0.75 : 0.5;
    }

    /** One of the biggest wins: a section of a type. */
    public static final class Win {
        public final String type;
        public final ReviewPlan.Section section;
        public final double score;
        Win(String type, ReviewPlan.Section section) {
            this.type = type; this.section = section;
            double s = 0;
            for (FinalPlan.Entry e : section.files) s += worth(e) * weight(e);
            score = s;
        }
    }

    /** The sections worth most, big and sure first; at most n. */
    public static List<Win> wins(List<FinalPlan.Entry> all, ReviewPlan.Keyer keyer, int n) {
        List<Win> l = new java.util.ArrayList<Win>();
        for (String type : FinalPlan.TYPES) for (ReviewPlan.Section s : ReviewPlan.sections(all, type, keyer)) { Win w = new Win(type, s); if (w.score > 0) l.add(w); }
        Collections.sort(l, new Comparator<Win>() {
            public int compare(Win x, Win y) { return Double.compare(y.score, x.score); }        // a tie: in the order of the types
        });
        return l.size() > n ? new java.util.ArrayList<Win>(l.subList(0, n)) : l;
    }
}
