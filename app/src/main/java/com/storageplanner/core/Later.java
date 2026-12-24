package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Files you want to delete later: each with the day (an epoch day) you set. Nothing happens by itself on that day: the app
 * reminds you once and asks. Until then a clean-up leaves the file alone, and the plan does not count what it would free.
 * By path, with size and date: a file that changed is a new file, and its day is gone. Pure Java; the app keeps it in
 * later.tsv.
 */
public final class Later {
    /** One file with its day. */
    public static final class Item {
        public final String rel, abs;
        public final long size, mtime, day;
        /** You were reminded; that happens once. */
        public boolean told;
        Item(String rel, String abs, long size, long mtime, long day, boolean told) {
            this.rel = rel; this.abs = abs; this.size = size; this.mtime = mtime; this.day = day; this.told = told;
        }
        public boolean same(FileItem f) { return rel.equals(f.rel) && size == f.size && Math.abs(mtime - f.mtime) <= Settled.SAME_MS; }
        public String name() { return rel.substring(rel.lastIndexOf('/') + 1); }
    }

    private final Map<String, Item> by = new LinkedHashMap<String, Item>();

    public int size() { return by.size(); }

    /** Sets the day, or another one. False for a path that cannot be stored. */
    public boolean set(FileItem f, long day) {
        if ((f.rel + f.abs).matches("(?s).*[\t\n\r].*")) return false;
        by.put(f.rel, new Item(f.rel, f.abs, f.size, f.mtime, day, false));
        return true;
    }

    /** The day set for this file; 0 when there is none, or when the file is another one by now. */
    public long day(FileItem f) { Item i = by.get(f.rel); return i != null && i.same(f) ? i.day : 0; }

    /** Forgets the day; false when there was none. */
    public boolean remove(String rel) { return by.remove(rel) != null; }
    public void clear() { by.clear(); }

    /** Every file with a day, the soonest first. */
    public List<Item> all() {
        List<Item> l = new ArrayList<Item>(by.values());
        Collections.sort(l, new Comparator<Item>() {
            public int compare(Item x, Item y) { return x.day != y.day ? Long.compare(x.day, y.day) : x.size != y.size ? Long.compare(y.size, x.size) : x.rel.compareTo(y.rel); }
        });
        return l;
    }

    /** The files whose day has come. fresh: only those you were not reminded of yet. */
    public List<Item> due(long today, boolean fresh) {
        List<Item> l = new ArrayList<Item>();
        for (Item i : all()) if (i.day <= today && !(fresh && i.told)) l.add(i);
        return l;
    }

    // ------------------------------------------------------------------ text: a first line, then "day told size date abs rel" a line
    private static final String HEAD = "later 1";

    public String toText() {
        StringBuilder b = new StringBuilder(HEAD).append('\n');
        for (Item i : by.values())
            b.append(i.day).append('\t').append(i.told ? 1 : 0).append('\t').append(i.size).append('\t').append(i.mtime).append('\t').append(i.abs).append('\t').append(i.rel).append('\n');
        return b.toString();
    }

    /** Reads what toText wrote; a line that cannot be read is left out. */
    public static Later fromText(String s) {
        Later out = new Later();
        if (s == null || !s.startsWith(HEAD + "\n")) return out;
        for (String ln : s.split("\n")) {
            String[] p = ln.split("\t", -1);
            if (p.length != 6 || p[5].isEmpty()) continue;
            try { out.by.put(p[5], new Item(p[5], p[4], Long.parseLong(p[2]), Long.parseLong(p[3]), Long.parseLong(p[0]), "1".equals(p[1]))); }
            catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
