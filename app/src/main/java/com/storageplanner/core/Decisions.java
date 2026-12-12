package com.storageplanner.core;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Your decisions on pictures in the plan, kept as training data for the trained model (TasteModel): when you set a
 * picture's action yourself (weight YOU), and, when you finalize, the pictures you left as suggested in the types you
 * looked at (weight ACCEPTED: you saw them and agreed, which says less). Exported as a CSV in the format of "Train the
 * model" (TrainSet.csv) plus source and weight columns, for tools/learner-lab/train_model.py.
 *
 * Only pictures, by path; a later decision on a picture replaces an earlier one, except that one you left as suggested
 * never replaces one you set yourself. Kept after the file is deleted (what you deleted is exactly what the model
 * should learn). No file names in the CSV: a short id made from the path. Pure Java; the app saves it (toText).
 */
public final class Decisions {
    public static final double YOU = 1.0, ACCEPTED = 0.3;
    /** At most this many pictures are kept; the oldest left-as-suggested ones go first, then the oldest of yours. */
    public static final int MAX = 20000;

    static final class D {
        String place, type, label, rules, reason;
        long sizeKb, when;
        double weight;
        String[] tags;
    }

    private final LinkedHashMap<String, D> by = new LinkedHashMap<String, D>();
    private int version;

    public int size() { return by.size(); }
    public int version() { return version; }

    /** Pictures whose action you set yourself. */
    public int yours() { int n = 0; for (D d : by.values()) if (d.weight >= YOU) n++; return n; }

    /** Keeps a decision; false when it is not kept (not a picture, not an action, or weaker than what is there). */
    public boolean record(FileItem f, String label, double weight, String rules, String reason, String[] tags, long when) {
        if (f == null || tags == null || !TrainSet.isAction(label) || !Tags.IMAGE.equals(Tags.kind(f))) return false;
        if (f.rel.indexOf('\t') >= 0 || f.rel.indexOf('\n') >= 0) return false;
        D old = by.get(f.rel);
        if (old != null && weight < old.weight) return false;
        if (old != null && old.label.equals(label) && old.weight == weight) return false;
        D d = new D();
        d.place = f.area == null ? "" : f.area; d.type = f.type == null ? "" : f.type; d.sizeKb = f.size / 1000;
        d.label = label; d.weight = weight; d.rules = TrainSet.isAction(rules) ? rules : FinalPlan.KEEP;
        d.reason = reason == null ? "" : reason; d.tags = tags; d.when = when;
        by.remove(f.rel);
        by.put(f.rel, d);
        trim();
        version++;
        return true;
    }

    private void trim() {
        for (double w : new double[] {ACCEPTED, YOU}) {
            Iterator<D> it = by.values().iterator();
            while (by.size() > MAX && it.hasNext()) if (it.next().weight <= w) it.remove();
        }
    }

    public void clear() { by.clear(); version++; }

    /** Every picture you reviewed, as training rows for the phone's trainer (TasteTrainer): label, weight, tags. */
    public java.util.List<TasteTrainer.Row> rows() {
        java.util.List<TasteTrainer.Row> out = new java.util.ArrayList<TasteTrainer.Row>();
        for (D d : by.values()) out.add(new TasteTrainer.Row(d.label, d.weight, d.tags, true));
        return out;
    }

    /** The CSV: TrainSet's columns, then source ("you" or "accepted") and weight. Yours first, then the accepted ones. */
    public String csv() {
        StringBuilder b = new StringBuilder("n,id,place,file_type,size_kb,label,rules_action,rules_reason,tags,source,weight\n");
        int n = 0;
        for (int pass = 0; pass < 2; pass++)
            for (Map.Entry<String, D> e : by.entrySet()) {
                D d = e.getValue();
                if ((d.weight >= YOU) != (pass == 0)) continue;
                n++;
                b.append(n).append(',').append(TrainSet.id(e.getKey())).append(',').append(TrainSet.q(d.place)).append(',').append(TrainSet.q(d.type)).append(',')
                        .append(d.sizeKb).append(',').append(d.label).append(',').append(d.rules).append(',').append(TrainSet.q(d.reason)).append(',')
                        .append(TrainSet.q(TrainSet.join(d.tags))).append(',').append(d.weight >= YOU ? "you" : "accepted").append(',').append(d.weight).append('\n');
            }
        return b.toString();
    }

    // ------------------------------------------------------------------ saving

    /** One line per picture: path, place, type, size kB, label, weight, rules' action, reason, when, tags. */
    public String toText() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, D> e : by.entrySet()) {
            D d = e.getValue();
            b.append(e.getKey()).append('\t').append(d.place).append('\t').append(d.type).append('\t').append(d.sizeKb).append('\t')
                    .append(d.label).append('\t').append(d.weight).append('\t').append(d.rules).append('\t').append(d.reason.replace('\t', ' ').replace('\n', ' '))
                    .append('\t').append(d.when).append('\t').append(TrainSet.join(d.tags)).append('\n');
        }
        return b.toString();
    }

    /** Reads what toText wrote; bad lines are skipped. */
    public static Decisions fromText(String s) {
        Decisions out = new Decisions();
        if (s == null) return out;
        for (String ln : s.split("\n")) {
            String[] p = ln.split("\t", -1);
            if (p.length != 10 || !TrainSet.isAction(p[4])) continue;
            try {
                D d = new D();
                d.place = p[1]; d.type = p[2]; d.sizeKb = Long.parseLong(p[3]); d.label = p[4]; d.weight = Double.parseDouble(p[5]);
                d.rules = TrainSet.isAction(p[6]) ? p[6] : FinalPlan.KEEP; d.reason = p[7]; d.when = Long.parseLong(p[8]);
                d.tags = p[9].isEmpty() ? new String[0] : p[9].split(" ");
                out.by.put(p[0], d);
            } catch (NumberFormatException ignored) {}
        }
        out.trim();
        return out;
    }
}
