package com.storageplanner.core;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Your decisions on pictures in the plan, kept as training data for the trained model (TasteModel and TasteTrainer):
 * - "you": you set a picture's action yourself (weight YOU);
 * - "seen": when you finalize, a picture you looked at (on screen about a second in the gallery, or its card shown) and
 *   left as it was. Weight SEEN where the trained model was unsure or said otherwise (you settled it), SEEN_SURE where it
 *   already said the same and was sure (that says little new). Pictures the model or the learner changed are not kept
 *   unless you change them: leaving them would teach the model its own answers.
 * Exported as a CSV in the format of "Train the model" (TrainSet.csv) plus source and weight columns, for
 * tools/learner-lab/train_dataset_model.py.
 *
 * Only pictures, by path; a later decision on a picture replaces an earlier one, except that a seen one never replaces
 * one you set yourself. Kept after the file is deleted (what you deleted is exactly what the model
 * should learn). No file names in the CSV: a short id made from the path. Pure Java; the app saves it (toText).
 */
public final class Decisions {
    public static final double YOU = 1.0, SEEN = 1.0, SEEN_SURE = 0.3;
    /** Earlier name of SEEN_SURE. */
    public static final double ACCEPTED = SEEN_SURE;
    public static final String SOURCE_YOU = "you", SOURCE_SEEN = "seen";
    /** At most this many pictures are kept; the oldest seen ones go first, then the oldest of yours. */
    public static final int MAX = 20000;

    static final class D {
        String place, type, label, rules, reason;
        long sizeKb, when;
        double weight;
        boolean you;
        String[] tags;
    }

    private final LinkedHashMap<String, D> by = new LinkedHashMap<String, D>();
    private int version;

    public int size() { return by.size(); }
    public int version() { return version; }

    /** Pictures whose action you set yourself. */
    public int yours() { int n = 0; for (D d : by.values()) if (d.you) n++; return n; }

    /** Your own decision (source "you"), see record. */
    public boolean record(FileItem f, String label, double weight, String rules, String reason, String[] tags, long when) {
        return record(f, label, weight, weight >= YOU, rules, reason, tags, when);
    }

    /**
     * Keeps a decision; you: you set it yourself (else: seen and left). False when it is not kept (not a picture, not an
     * action, the same as what is there, or a seen one over one of yours).
     */
    public boolean record(FileItem f, String label, double weight, boolean you, String rules, String reason, String[] tags, long when) {
        if (f == null || tags == null || !TrainSet.isAction(label) || !Tags.IMAGE.equals(Tags.kind(f)) || !(weight > 0)) return false;
        if (f.rel.indexOf('\t') >= 0 || f.rel.indexOf('\n') >= 0) return false;
        D old = by.get(f.rel);
        if (old != null && old.you && !you) return false;
        if (old != null && old.label.equals(label) && old.weight == weight && old.you == you) return false;
        D d = new D();
        d.place = f.area == null ? "" : f.area; d.type = f.type == null ? "" : f.type; d.sizeKb = f.size / 1000;
        d.label = label; d.weight = weight; d.you = you; d.rules = TrainSet.isAction(rules) ? rules : FinalPlan.KEEP;
        d.reason = reason == null ? "" : reason; d.tags = tags; d.when = when;
        by.remove(f.rel);
        by.put(f.rel, d);
        trim();
        version++;
        return true;
    }

    private void trim() {
        for (int pass = 0; pass < 2; pass++) {
            Iterator<D> it = by.values().iterator();
            while (by.size() > MAX && it.hasNext()) if (!it.next().you || pass == 1) it.remove();
        }
    }

    public void clear() { by.clear(); version++; }

    /** Every picture you reviewed, as training rows for the phone's trainer (TasteTrainer): yours explicit, seen not. */
    public java.util.List<TasteTrainer.Row> rows() {
        java.util.List<TasteTrainer.Row> out = new java.util.ArrayList<TasteTrainer.Row>();
        for (Map.Entry<String, D> e : by.entrySet()) {
            D d = e.getValue();
            out.add(new TasteTrainer.Row(d.label, d.weight, d.tags, true, d.you, TrainSet.id(e.getKey()), d.rules));
        }
        return out;
    }

    /** A copy to save or export off the main thread (the pictures' tags are shared: they are never changed). */
    public Decisions copy() {
        Decisions out = new Decisions();
        out.by.putAll(by);
        out.version = version;
        return out;
    }

    /** The CSV: TrainSet's columns, then source ("you" or "seen") and weight. Yours first, then the seen ones. */
    public String csv() {
        StringBuilder b = new StringBuilder("n,id,place,file_type,size_kb,label,rules_action,rules_reason,tags,source,weight\n");
        int n = 0;
        for (int pass = 0; pass < 2; pass++)
            for (Map.Entry<String, D> e : by.entrySet()) {
                D d = e.getValue();
                if (d.you != (pass == 0)) continue;
                n++;
                b.append(n).append(',').append(TrainSet.id(e.getKey())).append(',').append(TrainSet.q(d.place)).append(',').append(TrainSet.q(d.type)).append(',')
                        .append(d.sizeKb).append(',').append(d.label).append(',').append(d.rules).append(',').append(TrainSet.q(d.reason)).append(',')
                        .append(TrainSet.q(TrainSet.join(d.tags))).append(',').append(d.you ? SOURCE_YOU : SOURCE_SEEN).append(',').append(d.weight).append('\n');
            }
        return b.toString();
    }

    // ------------------------------------------------------------------ saving

    /** One line per picture: path, place, type, size kB, label, weight, rules' action, reason, when, tags, source. */
    public String toText() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, D> e : by.entrySet()) {
            D d = e.getValue();
            b.append(e.getKey()).append('\t').append(d.place).append('\t').append(d.type).append('\t').append(d.sizeKb).append('\t')
                    .append(d.label).append('\t').append(d.weight).append('\t').append(d.rules).append('\t').append(d.reason.replace('\t', ' ').replace('\n', ' '))
                    .append('\t').append(d.when).append('\t').append(TrainSet.join(d.tags)).append('\t').append(d.you ? SOURCE_YOU : SOURCE_SEEN).append('\n');
        }
        return b.toString();
    }

    /** Reads what toText wrote (lines before 3.13 have no source: weight 1 was yours); bad lines are skipped. */
    public static Decisions fromText(String s) {
        Decisions out = new Decisions();
        if (s == null) return out;
        for (String ln : s.split("\n")) {
            String[] p = ln.split("\t", -1);
            if ((p.length != 10 && p.length != 11) || !TrainSet.isAction(p[4])) continue;
            try {
                D d = new D();
                d.place = p[1]; d.type = p[2]; d.sizeKb = Long.parseLong(p[3]); d.label = p[4]; d.weight = Double.parseDouble(p[5]);
                d.rules = TrainSet.isAction(p[6]) ? p[6] : FinalPlan.KEEP; d.reason = p[7]; d.when = Long.parseLong(p[8]);
                d.tags = p[9].isEmpty() ? new String[0] : p[9].split(" ");
                d.you = p.length == 11 ? SOURCE_YOU.equals(p[10]) : d.weight >= YOU;
                out.by.put(p[0], d);
            } catch (NumberFormatException ignored) {}
        }
        out.trim();
        return out;
    }
}
