package com.storageplanner.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Files that are done: a clean-up carried out what you decided for them, so the plan does not bring them up again. Moved
 * to the Recycle bin (one you put back stays), made smaller (the original and the new copy), reviewed and kept, or never
 * to be made smaller ({@link Lasting}). By path, with size and date: a file that changed is a new file. A choice you make
 * afterwards wins (FinalPlan.build). Pure Java; the app keeps it in settled.tsv.
 */
public final class Settled {
    /** Dates may be stored in steps of up to two seconds. */
    public static final long SAME_MS = 2000;

    private final Map<String, long[]> by = new LinkedHashMap<String, long[]>();       // path -> {size, date}

    public int size() { return by.size(); }

    public void add(String rel, long size, long mtime) {
        if (rel.indexOf('\t') < 0 && rel.indexOf('\n') < 0) by.put(rel, new long[]{size, mtime});
    }

    public boolean has(FileItem f) {
        long[] s = by.get(f.rel);
        return s != null && s[0] == f.size && Math.abs(s[1] - f.mtime) <= SAME_MS;
    }

    public void remove(String rel) { by.remove(rel); }
    public void clear() { by.clear(); }

    /** A copy for another thread. */
    public Settled copy() { Settled c = new Settled(); c.by.putAll(by); return c; }

    /** One "size TAB date TAB path" a line. */
    public String toText() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, long[]> e : by.entrySet()) b.append(e.getValue()[0]).append('\t').append(e.getValue()[1]).append('\t').append(e.getKey()).append('\n');
        return b.toString();
    }

    public static Settled fromText(String s) {
        Settled out = new Settled();
        if (s == null) return out;
        for (String ln : s.split("\n")) {
            String[] p = ln.split("\t", 3);
            if (p.length != 3 || p[2].isEmpty()) continue;
            try { out.add(p[2], Long.parseLong(p[0]), Long.parseLong(p[1])); } catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
