package com.storageplanner.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Layers on top of what Mirage names. Mirage says things in free text ("suv", "car", "trees", "wooden table"); this keeps its
 * word (the object) and adds a concept (the common noun: suv is a car, trees are a tree, a wooden table is a table) and a
 * group (one of about 25 broad groups: vehicle, person, plant, furniture...). Words are never merged: man and woman stay two
 * objects and two concepts, both in the group person.
 *
 * The table is a small text file made on a desktop by tools/mirage-groups/build_groups.py (assets/mirage/mirage_groups.tsv):
 * one line per word, "word TAB concept TAB group" (concept empty when it is the word itself). {@link #of} looks the name up
 * the same way tools/mirage-groups/mirage_groups.py does: lower case, the whole phrase, then shorter endings ("wooden table"
 * is "table" with the description "wooden"), the last word made singular. A name the table does not know keeps only its own
 * words: concept = the cleaned name, no group; such names are remembered (see {@link #unknown}) so the app can log them.
 * Pure Java, nothing is sent anywhere.
 */
public final class MirageGroups {
    /** What one name means. */
    public static final class Result {
        /** Mirage's word as it said it (lower case, letters and digits only). */
        public final String object;
        /** The common noun: "car" for "suv", "tree" for "trees". */
        public final String concept;
        /** The broad group ("vehicle"); null when the table does not know the word. */
        public final String group;
        /** Words in front of the thing that only describe it ("wooden" in "wooden table"); empty when none. */
        public final List<String> descriptions;
        Result(String object, String concept, String group, List<String> descriptions) {
            this.object = object; this.concept = concept; this.group = group; this.descriptions = descriptions;
        }
        @Override public String toString() { return object + " -> " + concept + " -> " + group + (descriptions.isEmpty() ? "" : " + " + descriptions); }
    }

    /** The groups the table uses, for people who read it (the table itself is the authority). */
    public static final String[] GROUPS = {"person", "body part", "animal", "food", "drink", "plant", "vehicle", "clothing", "accessory",
            "electronics", "appliance", "kitchenware", "furniture", "lighting", "decor", "document", "sign", "toy", "sport", "music",
            "tool", "container", "building", "landscape", "sky", "other"};

    private static final String[] NONE = new String[0];
    private static final MirageGroups EMPTY = new MirageGroups(new HashMap<String, String[]>());
    private static volatile MirageGroups current = EMPTY;
    private static final Object LOCK = new Object();
    private static final int UNKNOWN_CAP = 500;
    private static final Set<String> UNKNOWN = new LinkedHashSet<String>();
    private static final int CACHE_CAP = 20000;

    private final Map<String, String[]> rows;                 // word -> {concept, group or ""}
    private final Map<String, Result> cache = new HashMap<String, Result>();

    private MirageGroups(Map<String, String[]> rows) { this.rows = rows; }

    /** Reads the table text (UTF-8 lines "word TAB concept TAB group"; lines starting with # are comments). */
    public static MirageGroups parse(String text) {
        Map<String, String[]> rows = new HashMap<String, String[]>(4096);
        int from = 0, n = text.length();
        while (from < n) {
            int nl = text.indexOf('\n', from);
            if (nl < 0) nl = n;
            String line = text.substring(from, nl);
            from = nl + 1;
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            if (line.isEmpty() || line.charAt(0) == '#') continue;
            String[] p = line.split("\t", -1);
            if (p[0].isEmpty()) continue;
            rows.put(p[0], new String[]{p.length > 1 && !p[1].isEmpty() ? p[1] : p[0], p.length > 2 ? p[2] : ""});
        }
        return new MirageGroups(rows);
    }

    /** Reads the table from a stream (closes it). */
    public static MirageGroups load(InputStream in) throws IOException {
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder(1 << 15);
            char[] buf = new char[8192];
            for (int k; (k = r.read(buf)) > 0; ) b.append(buf, 0, k);
            return parse(b.toString());
        } finally { try { in.close(); } catch (IOException ignored) {} }
    }

    /** Makes this the table the whole app uses (search, tags panel, learner features). */
    public static void install(MirageGroups g) { synchronized (LOCK) { current = g == null ? EMPTY : g; UNKNOWN.clear(); } }

    /** The installed table; an empty one (nothing grouped) until the app or a test installs one. */
    public static MirageGroups current() { return current; }

    /** Words in the table. */
    public int size() { return rows.size(); }

    /** The name with its concept and group by the installed table. */
    public static Result of(String name) { return current.lookup(name); }

    /** The name with its concept and group by this table. */
    public Result lookup(String name) {
        String obj = TagLexicon.normalize(name);
        synchronized (cache) {
            Result c = cache.get(obj);
            if (c != null) return c;
        }
        Result r = resolve(obj);
        synchronized (cache) {
            if (cache.size() >= CACHE_CAP) cache.clear();
            cache.put(obj, r);
        }
        if (r.group == null && !obj.isEmpty() && this == current) {
            synchronized (LOCK) { if (UNKNOWN.size() < UNKNOWN_CAP) UNKNOWN.add(obj); }
        }
        return r;
    }

    private Result resolve(String obj) {
        if (obj.isEmpty()) return new Result("", "", null, new ArrayList<String>());
        String[] t = obj.split(" ");
        for (int i = 0; i < t.length; i++) {
            String[] row = find(t, i);
            if (row != null)
                return new Result(obj, row[0], row[1].isEmpty() ? null : row[1], i == 0 ? new ArrayList<String>() : new ArrayList<String>(java.util.Arrays.asList(t).subList(0, i)));
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.length - 1; i++) b.append(t[i]).append(' ');
        b.append(TagLexicon.singular(t[t.length - 1]));
        return new Result(obj, b.toString(), null, new ArrayList<String>());
    }

    /** The row for the words from index i to the end: as said, then with the last word singular. */
    private String[] find(String[] t, int i) {
        StringBuilder b = new StringBuilder();
        for (int k = i; k < t.length; k++) { if (k > i) b.append(' '); b.append(t[k]); }
        String[] r = rows.get(b.toString());
        if (r != null) return r;
        b.setLength(b.length() - t[t.length - 1].length());
        b.append(TagLexicon.singular(t[t.length - 1]));
        return rows.get(b.toString());
    }

    /** Names seen since the table was installed that it has no group for (at most 500), in the order seen; removes them from the list. */
    public static List<String> takeUnknown() {
        synchronized (LOCK) {
            List<String> l = new ArrayList<String>(UNKNOWN);
            UNKNOWN.clear();
            return Collections.unmodifiableList(l);
        }
    }

    /** The distinct concepts and groups of a list of names (Mirage's comma-separated objects), in order, without repeats. */
    public static List<String> concepts(String objects) { return layer(objects, false); }
    public static List<String> groups(String objects) { return layer(objects, true); }

    private static List<String> layer(String objects, boolean group) {
        Set<String> out = new LinkedHashSet<String>();
        if (objects != null && !objects.isEmpty())
            for (String o : objects.split(",")) {
                Result r = of(o);
                String v = group ? r.group : r.concept;
                if (v != null && !v.isEmpty()) out.add(v);
            }
        return new ArrayList<String>(out);
    }
}
