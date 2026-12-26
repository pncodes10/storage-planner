package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pictures that look alike to the app and got different answers from you, two by two, with what you say made the difference
 * (debug builds, app/PairsScreen). It is there to find out what the app doesn't know about a picture. Nothing learns from
 * the reasons, and no choice, label or mark changes. Plain Java and text; no file name leaves the phone's own file.
 */
public final class Pairs {
    /** How many pairs are asked about at most. */
    public static final int MAX = 20;
    /** The share of the same tags: from ALIKE on they count as look-alikes; from NEARLY on they fill up a round that is too short. */
    public static final double ALIKE = .85, NEARLY = .80;

    /** What can be said about a pair: id, words. The first ONLY are answers of their own; the others go together. */
    public static final String[][] REASONS = {
            {"both_keep", "I'd keep both now"}, {"both_delete", "I'd delete both now"}, {"none", "I can't say why"},
            {"people", "Who is in it"}, {"chat", "Who I sent it to or got it from"}, {"shot", "One is the better shot"}, {"elsewhere", "I have one of them elsewhere"},
            {"moment", "The moment or place"}, {"content", "What it shows or says"}, {"done", "One has served its purpose"}};
    private static final int ONLY = 3;

    public static final class Pair {
        /** The paths in your choices. */
        public final String kept, deleted, place;
        public final double alike;
        /** Ids from REASONS, and what you wrote yourself. */
        public final Set<String> reasons = new LinkedHashSet<String>();
        public String note = "";
        Pair(String kept, String deleted, String place, double alike) { this.kept = kept; this.deleted = deleted; this.place = place; this.alike = alike; }
        public boolean answered() { return !reasons.isEmpty() || !note.trim().isEmpty(); }

        /** Taps a reason on or off; an answer of its own takes the others off, and the other way round. */
        public void tap(String id) {
            if (reasons.remove(id)) return;
            for (int i = 0; i < REASONS.length; i++) if (only(id) || i < ONLY) reasons.remove(REASONS[i][0]);
            reasons.add(id);
        }
        private static boolean only(String id) { for (int i = 0; i < ONLY; i++) if (REASONS[i][0].equals(id)) return true; return false; }
    }

    /** Where a picture is now, or null when it is gone (looked up in the app). */
    public interface Finder { String find(String path); }

    public final List<Pair> pairs = new ArrayList<Pair>();
    /** Look-alike pairs with different answers, each picture in one at most: all there were, those with both pictures still there, and which side is gone in the rest. */
    public int found, there, keptGone, deletedGone;

    public int answered() { int n = 0; for (Pair p : pairs) if (p.answered()) n++; return n; }

    // ------------------------------------------------------------------ choosing

    /** An answer you gave on purpose for certain: a Train the model label, or a change of what the rules suggested. */
    private static boolean sure(Dataset.Row r) { return r.picture() && (Dataset.LABEL.equals(r.source) || Dataset.YOU.equals(r.source) && !r.label.equals(r.rules)); }

    private static final class Two { Dataset.Row kept, deleted; double alike; int labels; }

    /** The pairs to ask about: labels before changes in the plan, then the most alike. Slow with thousands of choices; not on the main thread. */
    public static Pairs choose(Collection<Dataset.Row> choices, Finder finder) {
        Map<String, Integer> ids = new HashMap<String, Integer>();
        Map<String, List<Dataset.Row>> kept = new LinkedHashMap<String, List<Dataset.Row>>(), deleted = new HashMap<String, List<Dataset.Row>>();
        Map<Dataset.Row, int[]> tags = new HashMap<Dataset.Row, int[]>();
        for (Dataset.Row r : choices) {
            if (!sure(r)) continue;
            Map<String, List<Dataset.Row>> m = r.delete() ? deleted : kept;
            List<Dataset.Row> l = m.get(r.place);
            if (l == null) m.put(r.place, l = new ArrayList<Dataset.Row>());
            l.add(r);
            Set<String> s = new HashSet<String>(Arrays.asList(r.tags));
            int[] t = new int[s.size()];
            int n = 0;
            for (String x : s) { Integer i = ids.get(x); if (i == null) ids.put(x, i = ids.size()); t[n++] = i; }
            Arrays.sort(t);
            tags.put(r, t);
        }
        List<Two> all = new ArrayList<Two>();
        for (Map.Entry<String, List<Dataset.Row>> e : kept.entrySet()) {
            List<Dataset.Row> d = deleted.get(e.getKey());
            if (d != null) for (Dataset.Row k : e.getValue()) for (Dataset.Row x : d) {
                double q = alike(tags.get(k), tags.get(x));
                if (q < NEARLY) continue;
                Two t = new Two();
                t.kept = k; t.deleted = x; t.alike = q; t.labels = (Dataset.LABEL.equals(k.source) ? 1 : 0) + (Dataset.LABEL.equals(x.source) ? 1 : 0);
                all.add(t);
            }
        }
        Collections.sort(all, new Comparator<Two>() { public int compare(Two a, Two b) {
            if (a.alike >= ALIKE != b.alike >= ALIKE) return a.alike >= ALIKE ? -1 : 1;
            if (a.labels != b.labels) return b.labels - a.labels;
            int c = Double.compare(b.alike, a.alike);
            if (c == 0) c = a.kept.path.compareTo(b.kept.path);
            return c != 0 ? c : a.deleted.path.compareTo(b.deleted.path);
        } });
        Map<String, Boolean> is = new HashMap<String, Boolean>();
        Pairs p = new Pairs();
        Set<String> used = new HashSet<String>();
        for (Two t : all) if (t.alike >= ALIKE && free(used, t)) {
            p.found++;
            if (!is(is, finder, t.kept.path)) p.keptGone++;
            if (!is(is, finder, t.deleted.path)) p.deletedGone++;
        }
        used.clear();
        for (Two t : all) {
            if (!is(is, finder, t.kept.path) || !is(is, finder, t.deleted.path) || !free(used, t)) continue;
            if (t.alike >= ALIKE) p.there++;
            if (p.pairs.size() < MAX) p.pairs.add(new Pair(t.kept.path, t.deleted.path, t.kept.place, t.alike));
        }
        return p;
    }

    /** Takes both pictures when neither is in a pair yet. */
    private static boolean free(Set<String> used, Two t) {
        if (used.contains(t.kept.path) || used.contains(t.deleted.path)) return false;
        used.add(t.kept.path); used.add(t.deleted.path);
        return true;
    }

    private static boolean is(Map<String, Boolean> known, Finder f, String path) {
        Boolean b = known.get(path);
        if (b == null) known.put(path, b = f.find(path) != null);
        return b;
    }

    /** The share of the same tags (both sorted). */
    private static double alike(int[] a, int[] b) {
        if (Math.min(a.length, b.length) < NEARLY * Math.max(a.length, b.length)) return 0;
        int i = 0, j = 0, both = 0;
        while (i < a.length && j < b.length) { if (a[i] == b[j]) { both++; i++; j++; } else if (a[i] < b[j]) i++; else j++; }
        int any = a.length + b.length - both;
        return any == 0 ? 0 : both / (double) any;
    }

    // ------------------------------------------------------------------ what came out

    /** "17 of 31 pairs still have both pictures...", for the first page and the result. */
    public String counts() {
        if (found == 0 && pairs.isEmpty()) return "None of the pictures you gave different answers look alike to the app.";
        int fill = 0;
        for (Pair p : pairs) if (p.alike < ALIKE) fill++;
        return found + (found == 1 ? " pair looks" : " pairs look") + " alike to the app and got different answers from you. " + there + " can be made with both pictures still on this phone. In the " + found + ", the one you'd delete is gone from "
                + deletedGone + ", the one you kept from " + keptGone + "." + (fill == 0 ? "" : " " + fill + " of the " + pairs.size() + " below " + (fill == 1 ? "is" : "are") + " a little less alike, to fill up.");
    }

    /** The reasons counted, all and by place, then your own words. No file names. */
    public String summary() {
        StringBuilder b = new StringBuilder("Answered: ").append(answered()).append(" of ").append(pairs.size());
        for (String[] r : REASONS) {
            Map<String, Integer> by = new LinkedHashMap<String, Integer>();
            int n = 0;
            for (Pair p : pairs) if (p.reasons.contains(r[0])) { n++; Integer c = by.get(p.place); by.put(p.place, c == null ? 1 : c + 1); }
            if (n > 0) b.append('\n').append(r[1]).append(": ").append(n).append(" (").append(places(by)).append(')');
        }
        for (Pair p : pairs) if (!p.note.trim().isEmpty()) b.append("\n“").append(p.note.trim()).append("” (").append(Sample.label(p.place)).append(')');
        Map<String, Integer> by = new LinkedHashMap<String, Integer>();
        for (Pair p : pairs) { Integer c = by.get(p.place); by.put(p.place, c == null ? 1 : c + 1); }
        return b.append("\nAsked about: ").append(places(by)).toString();
    }

    private static String places(Map<String, Integer> by) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : by.entrySet()) b.append(b.length() == 0 ? "" : ", ").append(Sample.label(e.getKey())).append(' ').append(e.getValue());
        return b.toString();
    }

    // ------------------------------------------------------------------ its file

    private static final String HEADER = "storage-planner-pairs";

    public String toText() {
        StringBuilder b = new StringBuilder(HEADER).append("\t1\t").append(found).append('\t').append(there).append('\t').append(keptGone).append('\t').append(deletedGone).append('\n');
        for (Pair p : pairs) {
            b.append(p.kept).append('\t').append(p.deleted).append('\t').append(p.place).append('\t').append(String.format(Locale.ROOT, "%.4f", p.alike)).append('\t');
            boolean first = true;
            for (String r : p.reasons) { b.append(first ? "" : ",").append(r); first = false; }
            b.append('\t').append(p.note.replaceAll("[\\t\\r\\n]+", " ")).append('\n');
        }
        return b.toString();
    }

    /** What toText wrote; null when it isn't that. A bad line is skipped. */
    public static Pairs fromText(String text) {
        if (text == null || !text.startsWith(HEADER + "\t1\t")) return null;
        Pairs p = new Pairs();
        try {
            String[] l = text.split("\n"), h = l[0].split("\t");
            p.found = Integer.parseInt(h[2]); p.there = Integer.parseInt(h[3]); p.keptGone = Integer.parseInt(h[4]); p.deletedGone = Integer.parseInt(h[5]);
            for (int i = 1; i < l.length; i++) {
                String[] f = l[i].split("\t", -1);
                if (f.length != 6 || f[0].isEmpty() || f[1].isEmpty()) continue;
                Pair x;
                try { x = new Pair(f[0], f[1], f[2], Double.parseDouble(f[3])); } catch (NumberFormatException bad) { continue; }
                for (String r : f[4].split(",")) for (String[] k : REASONS) if (k[0].equals(r)) x.reasons.add(r);
                x.note = f[5];
                p.pairs.add(x);
            }
            return p;
        } catch (RuntimeException e) { return null; }
    }
}
