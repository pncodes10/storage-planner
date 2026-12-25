package com.storageplanner.core;

import java.util.List;

/**
 * Where you left a list, so that it opens there again: the file at its top and how far it was scrolled, not a number, so
 * that other tiles, new files or a new analysis don't shift it. When the file is gone, the next one in the same order takes
 * its place ({@link #next}); apps, which are few, go by their number then. It holds only for the order it was left in.
 * Pure Java; app/Places keeps one per section on the phone.
 */
public final class Place {
    /** The order the list had (SortOrder). */
    public final String order;
    /** The file (its rel), or an app's package; "" for the end of the cards. */
    public final String id;
    /** Where the top of its row was, in pixels. */
    public final int top;
    private final int number;
    private final SortOrder.Key key;                      // null: an app, or the end

    private Place(String order, String id, int top, int number, SortOrder.Key key) { this.order = order; this.id = id; this.top = top; this.number = number; this.key = key; }

    /** At this file, listed by this key. */
    public static Place at(String order, String rel, int top, SortOrder.Key key) { return new Place(order, rel, top, 0, key); }

    /** At this app, the number-th of its list. */
    public static Place app(String order, String pkg, int top, int number) { return new Place(order, pkg, top, number, null); }

    /** Past the last card. */
    public static Place end(String order) { return new Place(order, "", 0, 0, null); }

    public boolean atEnd() { return id.isEmpty(); }

    /** The file is gone: the first of these that comes after it in this order, else the last one; -1 when there is none. keys: the list, in its order. */
    public int next(List<SortOrder.Key> keys) {
        if (key == null) return Math.min(number, keys.size() - 1);
        java.util.Comparator<SortOrder.Key> by = SortOrder.by(order);
        for (int i = 0; i < keys.size(); i++) if (by.compare(keys.get(i), key) >= 0) return i;
        return keys.size() - 1;
    }

    /** The same for a list without keys: its number, or the last one. */
    public int next(int size) { return Math.min(number, size - 1); }

    // ------------------------------------------------------------------ as text
    public String toText() {
        return order + "\t" + top + "\t" + number + "\t" + (key == null ? "\t\t" : key.worth + "\t" + key.date + "\t" + (key.group == null ? "" : key.group)) + "\t" + id;
    }

    /** null: nothing kept, or nothing that can be read. */
    public static Place fromText(String s) {
        if (s == null) return null;
        String[] p = s.split("\t", 7);                    // the path is last: it may hold anything
        if (p.length < 7) return null;
        try {
            SortOrder.Key k = p[3].isEmpty() ? null : new SortOrder.Key(Long.parseLong(p[3]), Long.parseLong(p[4]), p[5].isEmpty() ? null : p[5], p[6]);
            return new Place(p[0], p[6], Integer.parseInt(p[1]), Integer.parseInt(p[2]), k);
        } catch (NumberFormatException e) { return null; }
    }
}
