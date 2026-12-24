package com.storageplanner.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Train the model": a fixed set of pictures (the newest from each place: camera, screenshots, downloads, WhatsApp...,
 * about the same number from each, 1,000 in all) that the user labels keep / compress / extra compress / delete one by
 * one while the
 * normal analysis measures them in the background. The labels with the pictures' tags are exported as a CSV to build a
 * real training dataset. Plain data and text here; the app part is TrainRun and TrainScreen.
 */
public final class TrainSet {
    public static final int SIZE = 1000;
    public static final String[] ACTIONS = {FinalPlan.KEEP, FinalPlan.COMPRESS, FinalPlan.DELETE};
    /** "Keep it, but small is enough" (about 480p): a training label only, not an action the plan carries out. */
    public static final String EXTRA_COMPRESS = "extra_compress";
    /** The answers "Train the model" takes: the plan's actions and extra_compress. */
    public static final String[] LABELS = {FinalPlan.KEEP, FinalPlan.COMPRESS, EXTRA_COMPRESS, FinalPlan.DELETE};

    /** The pictures, in the order they are shown (the places taken in turn, newest first in each). */
    public final List<FileItem> files = new ArrayList<FileItem>();
    /** Path -> keep / compress / extra_compress / delete, in the order given. */
    public final Map<String, String> labels = new LinkedHashMap<String, String>();
    /** Path -> what the analysis found (filled as pictures are analysed). */
    public final Map<String, Row> rows = new HashMap<String, Row>();

    /** One analysed picture: its tags and what the rules suggest for it. */
    public static final class Row {
        public String type, rules, reason;
        /** The file's size in kB; 0 on rows saved before 4.6. */
        public long sizeKb;
        public String[] tags;
    }

    // ------------------------------------------------------------------ picking

    /**
     * How many to take from each place: the same share for every place, and what a place lacks goes to the others.
     * available: pictures in each place (the map's order is kept); total: how many in all.
     */
    public static Map<String, Integer> split(Map<String, Integer> available, int total) {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (String a : available.keySet()) out.put(a, 0);
        int left = total;
        while (left > 0) {
            List<String> open = new ArrayList<String>();
            for (Map.Entry<String, Integer> e : available.entrySet()) if (out.get(e.getKey()) < e.getValue()) open.add(e.getKey());
            if (open.isEmpty()) break;
            int share = Math.max(1, left / open.size());
            for (String a : open) {
                if (left == 0) break;
                int take = Math.min(share, Math.min(left, available.get(a) - out.get(a)));
                out.put(a, out.get(a) + take);
                left -= take;
            }
        }
        return out;
    }

    /** The set: the newest pictures of each place (counts from split), the places taken in turn so every kind comes early. */
    public static TrainSet pick(Map<String, List<FileItem>> byPlace, int total) {
        Map<String, Integer> avail = new LinkedHashMap<String, Integer>();
        for (Map.Entry<String, List<FileItem>> e : byPlace.entrySet()) avail.put(e.getKey(), e.getValue().size());
        Map<String, Integer> n = split(avail, total);
        List<List<FileItem>> lists = new ArrayList<List<FileItem>>();
        for (Map.Entry<String, List<FileItem>> e : byPlace.entrySet()) lists.add(Sample.newest(e.getValue(), n.get(e.getKey())));
        TrainSet s = new TrainSet();
        for (int i = 0; ; i++) {
            boolean any = false;
            for (List<FileItem> l : lists) if (i < l.size()) { s.files.add(l.get(i)); any = true; }
            if (!any) break;
        }
        return s;
    }

    /** The limit that makes the analysis take the same pictures (the newest so many from each place). */
    public Sample.Limit limit() {
        Sample.Limit l = new Sample.Limit();
        l.newest = true;
        for (FileItem f : files) { Integer c = l.counts.get(f.area); l.counts.put(f.area, c == null ? 1 : c + 1); }
        return l;
    }

    // ------------------------------------------------------------------ labelling

    public int labelled() { return labels.size(); }
    public int analysed() { int n = 0; for (FileItem f : files) if (rows.containsKey(f.rel)) n++; return n; }

    /** The first picture from i on without a label; files.size() when all have one. */
    public int nextUnlabelled(int i) {
        for (int k = Math.max(0, i); k < files.size(); k++) if (!labels.containsKey(files.get(k).rel)) return k;
        return files.size();
    }

    /** Pictures both labelled and analysed: the rows a CSV holds now. */
    public int ready() { int n = 0; for (String p : labels.keySet()) if (rows.containsKey(p)) n++; return n; }

    // ------------------------------------------------------------------ the CSV

    /**
     * One line per picture that is both labelled and analysed (pictures still waiting for the analysis are left out),
     * in the order shown. No file names: a short id made from the path, the place, the file type and size, the label,
     * what the rules suggest, and the tags as id=value separated by spaces.
     */
    public String csv() {
        StringBuilder b = new StringBuilder("n,id,place,file_type,size_kb,label,rules_action,rules_reason,tags\n");
        int n = 0;
        for (FileItem f : files) {
            String label = labels.get(f.rel);
            Row r = rows.get(f.rel);
            if (label == null || r == null) continue;
            n++;
            b.append(n).append(',').append(csvLine(f.rel, f.area, r.type, f.size / 1000, label, r.rules, r.reason, r.tags)).append('\n');
        }
        return b.toString();
    }

    /** One picture in an export, id to tags: no name, no word from the picture and none of yours (Dataset.closed, reasonOut). */
    static String csvLine(String path, String place, String type, long sizeKb, String label, String rules, String reason, String[] tags) {
        return id(path) + ',' + q(place) + ',' + q(type) + ',' + sizeKb + ',' + label + ',' + q(rules) + ',' + q(Dataset.reasonOut(reason)) + ',' + q(join(Dataset.closed(tags)));
    }

    public static String join(String[] t) {
        if (t == null) return "";
        StringBuilder b = new StringBuilder();
        for (String s : t) { if (b.length() > 0) b.append(' '); b.append(s); }
        return b.toString();
    }

    /** A CSV field, quoted when it needs to be. */
    static String q(String s) {
        if (s == null) return "";
        if (s.indexOf(',') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0 && s.indexOf('\r') < 0) return s;
        return '"' + s.replace("\"", "\"\"").replace('\n', ' ').replace('\r', ' ') + '"';
    }

    /** 12 hex digits of the path's SHA-1: the same picture gets the same id in every export. */
    public static String id(String rel) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(rel.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 6; i++) b.append(String.format(Locale.ROOT, "%02x", d[i] & 0xff));
            return b.toString();
        } catch (Exception e) { return Integer.toHexString(rel.hashCode()); }
    }

    // ------------------------------------------------------------------ saving (text; the app writes it with AtomicFile)

    /** The pictures: rel, abs, size, mtime, place per line. */
    public String filesText() {
        StringBuilder b = new StringBuilder();
        for (FileItem f : files) b.append(f.rel).append('\t').append(f.abs).append('\t').append(f.size).append('\t').append(f.mtime).append('\t').append(f.area).append('\n');
        return b.toString();
    }

    public String labelsText() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : labels.entrySet()) b.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        return b.toString();
    }

    /** The analysed pictures, so the phone's trainer can read them without the Train screen: rel, type, rules, reason, tags, size in kB per line. */
    public static String rowsText(Map<String, Row> rows) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Row> e : rows.entrySet()) {
            Row r = e.getValue();
            if (r == null || r.tags == null || e.getKey().indexOf('\t') >= 0 || e.getKey().indexOf('\n') >= 0) continue;
            b.append(e.getKey()).append('\t').append(clean(r.type)).append('\t').append(clean(r.rules)).append('\t').append(clean(r.reason))
                    .append('\t').append(join(r.tags)).append('\t').append(r.sizeKb).append('\n');
        }
        return b.toString();
    }

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }

    /** Reads what rowsText wrote; bad lines are skipped. */
    public static Map<String, Row> rowsFromText(String text) {
        Map<String, Row> out = new LinkedHashMap<String, Row>();
        if (text == null) return out;
        for (String ln : text.split("\n")) {
            String[] p = ln.split("\t", -1);
            if (p.length != 5 && p.length != 6 || p[0].isEmpty()) continue;              // 5: before 4.6, without the size
            Row r = new Row();
            r.type = p[1]; r.rules = p[2]; r.reason = p[3]; r.tags = p[4].isEmpty() ? new String[0] : p[4].split(" ");
            if (p.length == 6) try { r.sizeKb = Long.parseLong(p[5]); } catch (NumberFormatException bad) { continue; }
            out.put(p[0], r);
        }
        return out;
    }

    /** Your labels as labelsText wrote them: path -> label, in the order given; bad lines are skipped. */
    public static Map<String, String> labelsFromText(String text) {
        Map<String, String> labels = new LinkedHashMap<String, String>();
        if (text != null) for (String ln : text.split("\n")) {
            String[] p = ln.split("\t");
            if (p.length == 2 && isLabel(p[1])) { labels.remove(p[0]); labels.put(p[0], p[1]); }
        }
        return labels;
    }

    /** A label with its picture's row, for the trained model's dataset. */
    public static Dataset.Row datasetRow(String path, String label, Row r, long when) {
        String place = "";
        for (String t : r.tags) if (t.startsWith("area=")) place = t.substring(5);
        return new Dataset.Row(path, place, r.type, r.sizeKb, label, Dataset.LABEL, r.rules, r.reason, "", "", r.tags, when);
    }

    /** Reads what filesText and labelsText wrote; bad lines are skipped. Null when there are no pictures. */
    public static TrainSet fromText(String files, String labels) {
        if (files == null) return null;
        TrainSet s = new TrainSet();
        for (String ln : files.split("\n")) {
            String[] p = ln.split("\t");
            if (p.length < 5) continue;
            try {
                FileItem f = new FileItem(p[0], p[1], Long.parseLong(p[2]), Long.parseLong(p[3]));
                f.area = p[4];
                s.files.add(f);
            } catch (NumberFormatException ignored) {}
        }
        if (s.files.isEmpty()) return null;
        if (labels != null) for (String ln : labels.split("\n")) {
            String[] p = ln.split("\t");
            if (p.length == 2 && isLabel(p[1])) s.labels.put(p[0], p[1]);
        }
        return s;
    }

    public static boolean isAction(String a) { for (String x : ACTIONS) if (x.equals(a)) return true; return false; }

    /** An answer "Train the model" takes (isAction, or extra_compress). */
    public static boolean isLabel(String a) { for (String x : LABELS) if (x.equals(a)) return true; return false; }

    /** The rows for the analysed pictures of a scan: tags as the trained model reads them, and the rules' suggestion. */
    public static Map<String, Row> rows(Scanner.Result r, Map<String, Unit> units, Tags.Context ctx) {
        Map<String, Row> out = new HashMap<String, Row>();
        List<FinalPlan.Entry> plan = FinalPlan.build(r.files, units, new HashMap<String, String>(), new java.util.HashSet<String>(), new HashMap<String, String>());
        Map<FileItem, FinalPlan.Entry> by = new HashMap<FileItem, FinalPlan.Entry>();
        for (FinalPlan.Entry e : plan) by.put(e.file, e);
        for (FileItem f : r.files) {
            if (f.pending) continue;
            Row row = new Row();
            row.type = f.type; row.sizeKb = f.size / 1000;
            FinalPlan.Entry e = by.get(f);
            row.rules = e == null || e.suggestedAction == null ? FinalPlan.KEEP : e.suggestedAction;
            row.reason = e == null ? "" : e.reason();
            row.tags = Features.of(Tags.of(f, ctx, r.now));
            out.put(f.rel, row);
        }
        return out;
    }
}
