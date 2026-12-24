package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Trains the trained model on the phone: the same method as tools/learner-lab/train_dataset_model.py (multinomial
 * logistic regression over one-hot tags; delete / compress / extra_compress), on the model's own starting data (its "d"
 * lines: the pictures it was trained on, tags and labels only) plus every picture you reviewed (your plan decisions and
 * Train the model labels). Pure Java.
 *
 * - Tags left out as in the trainer: age_days, taken_days, text_read, mirage_scene, source, favourite, mirage_objects, mirage_concept, mirage_group;
 *   tags with one value in all training pictures; tags seen in fewer than MIN_COUNT training pictures (in each fold).
 * - Your pictures get the owner tags (owner=yes, owner_area=<area>), as in the trainer; the file says "owner yes".
 * - One row per picture (by id): yours replace the starting data's, your own decisions replace seen ones.
 * - Your "keep" counts as compress (the model's "keep it" answer); rows are weighted: your decisions 1.0, pictures you
 *   saw and left 1.0 or 0.3 (Decisions), the starting data by the labeller's confidence. The seen pictures together
 *   weigh at most SEEN_SHARE of your own decisions: there can be thousands, and they mostly repeat the suggestion.
 * - L2 is picked by grouped 5-fold cross-validation (pictures with the same tags, Mirage aside, stay in one fold); then a
 *   temperature, the delete threshold (the lowest P(delete) at which allowed cross-validated deletes are right at least
 *   TARGET of the time) and the protect threshold (as the trainer's protect_threshold, on your pictures).
 * - Places: the published model's, plus a place where you decided at least NEW_PLACE pictures yourself.
 * - Gate (see better): the new model replaces the published one only if, on your own decisions (explicit only: not the
 *   seen pictures) that the published model did not learn from, the new model (cross-validated, so never tested on a
 *   picture it learned from) is at least as right as the published one, and the deletes it would make there are right
 *   (all of them when fewer than 5, else at least TARGET).
 */
public final class TasteTrainer {
    private TasteTrainer() {}

    public static final String[] LABELS = {FinalPlan.DELETE, FinalPlan.COMPRESS, TrainSet.EXTRA_COMPRESS};
    // mirage_scene is still left out, but it is usable now: Learner gives one feature per Mirage field ("mirage_scene=time_of_day:day",
    // see MirageScene), no longer one unique whole-scene value per picture. The next model is evaluated with it separately.
    // mirage_concept and mirage_group (Learner, see MirageGroups) are left out like mirage_objects: tools/learner-lab/MIRAGE-GROUPS.md.
    static final Set<String> DROP_IDS = new HashSet<String>(java.util.Arrays.asList("age_days", "taken_days", "text_read", "mirage_scene", "source",
            "favourite", "mirage_objects", "mirage_concept", "mirage_group"));
    public static final int MIN_COUNT = 5, EPOCHS = 30, FOLDS = 5, NEW_PLACE = 30;
    public static final double TARGET = 0.95, RATE = 0.2, SEEN_SHARE = 0.5;
    static final double PROTECT_TARGET = 0.85, PROTECT_FLOOR = 0.6;
    static final int PROTECT_MIN = 10;
    static final double[] L2S = {0.002, 0.008, 0.03, 0.1, 0.3};
    /** At least this many of your own decisions (that the published model did not learn from) before the phone trains. */
    public static final int MIN_MINE = 20;

    /**
     * One training picture. mine: one of yours (gets the owner tags); explicit: you decided it yourself (a plan change
     * or a Train the model label: only these count in the gate); id: the picture's TrainSet.id ("" if none); rules: the
     * rules' suggestion ("" if not known).
     */
    public static final class Row {
        public String label, id, rules;
        public double weight;
        public String[] tags;
        public boolean mine, explicit;
        /** From the published model's starting data. */
        boolean base;
        String group;
        String[] x;
        int y;
        double w;

        public Row(String label, double weight, String[] tags, boolean mine) { this(label, weight, tags, mine, mine, "", ""); }

        public Row(String label, double weight, String[] tags, boolean mine, boolean explicit, String id, String rules) {
            this.label = FinalPlan.KEEP.equals(label) ? FinalPlan.COMPRESS : label;
            this.weight = weight; this.tags = tags; this.mine = mine; this.explicit = mine && explicit;
            this.id = id == null ? "" : id; this.rules = rules == null ? "" : rules;
        }
    }

    public interface Progress { void step(String what); boolean cancelled(); }

    /** What a training gave: the model's file text (null when it was not better, see why) and the numbers. */
    public static final class Result {
        public String text, why;
        public boolean better;
        /** rows trained on; mine: your pictures among them; explicit: your own decisions; tested: those in the gate. */
        public int rows, mine, explicit, tested;
        public double l2, temperature, threshold, protect, cvAccuracy, seenScale = 1;
        /** On your own decisions the published model did not learn from: the new model (cross-validated), the published
         *  one and the rules, delete-or-keep right. */
        public double mineNew, mineOld, mineRules;
        /** Deletes the new model would make on your pictures, and how many of them you deleted too. */
        public int mineDeletes, mineDeletesRight;
    }

    // ------------------------------------------------------------------ the starting data and your pictures

    /** Tags as the trainer uses them: without the ids it leaves out. */
    static String[] clean(String[] tags) {
        List<String> out = new ArrayList<String>();
        for (String t : tags) if (!t.isEmpty() && !DROP_IDS.contains(id(t))) out.add(t);
        return out.toArray(new String[0]);
    }

    static String id(String t) { int i = t.indexOf('='); return i < 0 ? t : t.substring(0, i); }

    /** The owner tags for one of your pictures (as TasteModel.withOwner and the trainer's owner_tags). */
    static String[] owner(String[] x) {
        String area = null;
        for (String t : x) { if (t.equals("owner=yes")) return x; if (area == null && t.startsWith("area=")) area = t.substring(5); }
        String[] out = java.util.Arrays.copyOf(x, x.length + (area == null ? 1 : 2));
        out[x.length] = "owner=yes";
        if (area != null) out[x.length + 1] = "owner_area=" + area;
        return out;
    }

    static boolean has(String[] x, String t) { for (String s : x) if (s.equals(t)) return true; return false; }

    /** The model's starting data ("d" lines) as rows (a row that has the owner tags was the owner's: mine, not explicit). */
    public static List<Row> base(TasteModel m) {
        List<Row> out = new ArrayList<Row>();
        for (String[] d : m.data) {
            String[] t = d[2].isEmpty() ? new String[0] : d[2].split(" ");
            Row r = new Row(d[0], Double.parseDouble(d[1]), t, false, false, d.length > 3 ? d[3] : "", "");
            r.mine = has(t, "owner=yes");
            r.base = true;
            out.add(r);
        }
        return out;
    }

    /** One row per picture id: yours over the starting data's, your decisions over seen ones, else the later one. */
    static List<Row> dedupe(List<Row> all) {
        Map<String, Row> by = new LinkedHashMap<String, Row>();
        List<Row> out = new ArrayList<Row>();
        int anon = 0;
        for (Row r : all) {
            if (r.id.isEmpty()) { by.put("\u0000" + (anon++), r); continue; }
            Row old = by.get(r.id);
            if (old != null && rank(r) < rank(old)) continue;
            by.remove(r.id);
            by.put(r.id, r);
        }
        out.addAll(by.values());
        return out;
    }

    static int rank(Row r) { return r.explicit ? 2 : r.base ? 0 : 1; }

    // ------------------------------------------------------------------ training

    /** Trains on these rows; published: the model to beat on your decisions (also gives the starting data's lines). */
    public static Result train(List<Row> all, TasteModel published, int version, String today, Progress pr) {
        return train(all, published, version, today, pr, TARGET);
    }

    /** As above with another bar for the deletes in the gate (tests). */
    public static Result train(List<Row> all, TasteModel published, int version, String today, Progress pr, double target) {
        Result res = new Result();
        List<Row> rows = new ArrayList<Row>();
        for (Row r : dedupe(all)) {
            int y = index(r.label);
            if (y < 0 || r.tags == null || !(r.weight > 0)) continue;
            r.y = y; r.x = clean(r.tags);
            if (r.mine) r.x = owner(r.x);
            StringBuilder g = new StringBuilder();
            List<String> s = new ArrayList<String>();
            for (String t : r.x) if (!t.startsWith("mirage_")) s.add(t);
            Collections.sort(s);
            for (String t : s) g.append(t).append(' ');
            r.group = g.toString();
            rows.add(r);
        }
        // the seen pictures weigh at most SEEN_SHARE of your own decisions
        double wSeen = 0, wYou = 0;
        for (Row r : rows) { if (r.explicit) wYou += r.weight; else if (r.mine && !r.base) wSeen += r.weight; }
        res.seenScale = wSeen > SEEN_SHARE * wYou ? (wYou > 0 ? SEEN_SHARE * wYou / wSeen : 0) : 1;
        List<Row> kept = new ArrayList<Row>();
        for (Row r : rows) {
            r.w = r.mine && !r.base && !r.explicit ? r.weight * res.seenScale : r.weight;
            if (r.w > 0) kept.add(r);
        }
        rows = kept;
        Set<String> learned = new HashSet<String>();                     // pictures the published model learned from
        if (published != null) for (String[] d : published.data) if (d.length > 3 && !d[3].isEmpty()) learned.add(d[3]);
        res.rows = rows.size();
        for (Row r : rows) {
            if (r.mine && !r.base) res.mine++;
            if (r.explicit) { res.explicit++; if (r.id.isEmpty() || !learned.contains(r.id)) res.tested++; }
        }
        if (res.tested < MIN_MINE) {
            res.why = "needs at least " + MIN_MINE + " pictures you decided yourself that the published model has not learned from (has " + res.tested + ")";
            return res;
        }

        double bestLoss = Double.MAX_VALUE; double[][] bestCv = null;
        for (double l2 : L2S) {
            if (pr != null) { if (pr.cancelled()) { res.why = "stopped"; return res; } pr.step("trying L2 " + l2); }
            double[][] cv = crossValidated(rows, l2, pr);
            if (cv == null) { res.why = "stopped"; return res; }
            double t = bestTemp(rows, cv), loss = nll(rows, cv, t);
            if (loss < bestLoss) { bestLoss = loss; bestCv = cv; res.l2 = l2; res.temperature = t; }
        }
        double[][] p = new double[rows.size()][];
        int right = 0;
        for (int i = 0; i < rows.size(); i++) { p[i] = softmax(bestCv[i], res.temperature); if (argmax(p[i]) == rows.get(i).y) right++; }
        res.cvAccuracy = (double) right / rows.size();
        res.threshold = deleteThreshold(rows, p);
        res.protect = protectThreshold(rows, p);

        // your own decisions the published model did not learn from: the new model (cross-validated), the published one, the rules
        double wNew = 0, wOld = 0, wRules = 0, wAll = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (!r.explicit || (!r.id.isEmpty() && learned.contains(r.id))) continue;
            boolean del = r.y == 0;
            wAll += r.w;
            if ((argmax(p[i]) == 0) == del) wNew += r.w;
            if (FinalPlan.DELETE.equals(r.rules) == del) wRules += r.w;
            if (published != null) {
                double[] q = published.probs(r.tags);
                if (FinalPlan.DELETE.equals(published.action(argmax(q))) == del) wOld += r.w;
            }
            if (argmax(p[i]) == 0 && p[i][0] >= res.threshold && !guarded(r.tags)) { res.mineDeletes++; if (del) res.mineDeletesRight++; }
        }
        res.mineNew = wAll > 0 ? wNew / wAll : 0;
        res.mineOld = wAll > 0 ? wOld / wAll : 0;
        res.mineRules = wAll > 0 ? wRules / wAll : 0;
        // fewer than 5 deletes are too few to measure a rate: then every one of them must be right
        boolean precise = res.mineDeletes < 5 ? res.mineDeletesRight == res.mineDeletes
                : (double) res.mineDeletesRight / res.mineDeletes >= target;
        res.better = res.mineNew + 1e-9 >= res.mineOld && precise;
        if (!res.better) {
            res.why = !precise ? String.format(Locale.US, "its deletes on your pictures were right %d of %d times, below %.0f%%", res.mineDeletesRight, res.mineDeletes, 100 * target)
                    : String.format(Locale.US, "on your pictures it was right %.1f%% of the time, the published model %.1f%%", 100 * res.mineNew, 100 * res.mineOld);
            return res;
        }
        if (pr != null) pr.step("training the final model");
        Map<String, double[]> w = new HashMap<String, double[]>();
        double[] b = new double[3];
        fit(rows, null, res.l2, w, b);
        res.text = text(w, b, res, rows, published, version, today);
        return res;
    }

    static int index(String label) { for (int k = 0; k < 3; k++) if (LABELS[k].equals(label)) return k; return -1; }

    static boolean guarded(String[] tags) {
        for (String t : tags)
            if (t.equals("favourite=yes") || t.equals("id_document=yes") || (t.startsWith("faces=") && !t.equals("faces=0"))
                    || (t.startsWith("mirage_people=") && !t.equals("mirage_people=0"))) return true;
        return false;
    }

    /** Tags kept for training these rows: seen MIN_COUNT times, minus ids with one value in all of them. */
    static Set<String> vocab(List<Row> rows) {
        Map<String, Integer> count = new HashMap<String, Integer>();
        for (Row r : rows) for (String t : new HashSet<String>(java.util.Arrays.asList(r.x))) { Integer c = count.get(t); count.put(t, c == null ? 1 : c + 1); }
        Map<String, Set<String>> values = new HashMap<String, Set<String>>();
        for (String t : count.keySet()) { Set<String> s = values.get(id(t)); if (s == null) values.put(id(t), s = new HashSet<String>()); s.add(t); }
        Set<String> single = new HashSet<String>();
        for (Map.Entry<String, Set<String>> e : values.entrySet())
            if (e.getValue().size() == 1 && count.get(e.getValue().iterator().next()) == rows.size()) single.add(e.getKey());
        Set<String> out = new HashSet<String>();
        for (Map.Entry<String, Integer> e : count.entrySet()) if (e.getValue() >= MIN_COUNT && !single.contains(id(e.getKey()))) out.add(e.getKey());
        return out;
    }

    /** SGD over the rows (all of them when idx is null). */
    static void fit(List<Row> all, List<Integer> idx, double l2, Map<String, double[]> w, double[] b) {
        List<Row> rows = new ArrayList<Row>();
        if (idx == null) rows.addAll(all); else for (int i : idx) rows.add(all.get(i));
        Set<String> voc = vocab(rows);
        String[][] xs = new String[rows.size()][];
        for (int i = 0; i < rows.size(); i++) {
            List<String> l = new ArrayList<String>();
            for (String t : rows.get(i).x) if (voc.contains(t)) l.add(t);
            xs[i] = l.toArray(new String[0]);
        }
        for (String t : voc) w.put(t, new double[3]);
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < rows.size(); i++) order.add(i);
        Random rnd = new Random(42);
        for (int e = 0; e < EPOCHS; e++) {
            Collections.shuffle(order, rnd);
            double lr = RATE / (1 + 0.1 * e);
            for (int i : order) {
                Row r = rows.get(i);
                double[] p = softmax(logits(w, b, xs[i]), 1);
                for (int k = 0; k < 3; k++) {
                    double g = r.w * (p[k] - (k == r.y ? 1 : 0));
                    b[k] -= lr * g;
                    for (String t : xs[i]) { double[] v = w.get(t); v[k] -= lr * (g + l2 * v[k]); }
                }
            }
        }
    }

    /** Logits for every row from a model that did not see its group (FOLDS folds). */
    static double[][] crossValidated(List<Row> rows, double l2, Progress pr) {
        List<String> groups = new ArrayList<String>(new java.util.TreeSet<String>(groupsOf(rows)));
        Collections.shuffle(groups, new Random(100));
        Map<String, Integer> fold = new HashMap<String, Integer>();
        for (int i = 0; i < groups.size(); i++) fold.put(groups.get(i), i % FOLDS);
        double[][] out = new double[rows.size()][];
        for (int f = 0; f < FOLDS; f++) {
            if (pr != null && pr.cancelled()) return null;
            List<Integer> tr = new ArrayList<Integer>();
            for (int i = 0; i < rows.size(); i++) if (fold.get(rows.get(i).group) != f) tr.add(i);
            Map<String, double[]> w = new HashMap<String, double[]>();
            double[] b = new double[3];
            fit(rows, tr, l2, w, b);
            for (int i = 0; i < rows.size(); i++) if (fold.get(rows.get(i).group) == f) out[i] = logits(w, b, rows.get(i).x);
        }
        return out;
    }

    static Set<String> groupsOf(List<Row> rows) { Set<String> s = new HashSet<String>(); for (Row r : rows) s.add(r.group); return s; }

    static double[] logits(Map<String, double[]> w, double[] b, String[] x) {
        double[] z = b.clone();
        for (String t : x) { double[] v = w.get(t); if (v != null) for (int k = 0; k < 3; k++) z[k] += v[k]; }
        return z;
    }

    static double[] softmax(double[] z, double temp) {
        double m = Double.NEGATIVE_INFINITY;
        double[] e = new double[3];
        for (int k = 0; k < 3; k++) m = Math.max(m, z[k] / temp);
        double s = 0;
        for (int k = 0; k < 3; k++) { e[k] = Math.exp(z[k] / temp - m); s += e[k]; }
        for (int k = 0; k < 3; k++) e[k] /= s;
        return e;
    }

    static int argmax(double[] p) { int b = 0; for (int k = 1; k < 3; k++) if (p[k] > p[b]) b = k; return b; }

    static double nll(List<Row> rows, double[][] cv, double temp) {
        double s = 0, w = 0;
        for (int i = 0; i < rows.size(); i++) { Row r = rows.get(i); s += r.w * -Math.log(Math.max(1e-12, softmax(cv[i], temp)[r.y])); w += r.w; }
        return s / w;
    }

    static double bestTemp(List<Row> rows, double[][] cv) {
        double best = 1, bl = Double.MAX_VALUE;
        for (int i = 0; i < 46; i++) { double t = 0.5 + 0.1 * i, l = nll(rows, cv, t); if (l < bl) { bl = l; best = t; } }
        return best;
    }

    static double deleteThreshold(List<Row> rows, double[][] p) {
        for (int i = 0; i < 60; i++) {
            double t = 0.40 + 0.01 * i;
            int n = 0, right = 0;
            for (int j = 0; j < rows.size(); j++)
                if (p[j][0] >= t && argmax(p[j]) == 0 && !guarded(rows.get(j).tags)) { n++; if (rows.get(j).y == 0) right++; }
            if (n >= 20 && (double) right / n >= TARGET) return Math.round(t * 100) / 100.0;
        }
        return 0.99;
    }

    static boolean copy(String[] tags) {
        for (String t : tags) if (t.equals("duplicate=yes") || t.equals("burst_extra=yes") || t.equals("sent_copy=yes")) return true;
        return false;
    }

    /** As the trainer's protect_threshold, on the rows whose rules' suggestion is known (yours). */
    static double protectThreshold(List<Row> rows, double[][] p) {
        int steps = (int) Math.round((0.99 - PROTECT_FLOOR) * 100);
        for (int i = 0; i <= steps; i++) {
            double t = PROTECT_FLOOR + 0.01 * i;
            int n = 0, kept = 0;
            for (int j = 0; j < rows.size(); j++) {
                Row r = rows.get(j);
                if (FinalPlan.DELETE.equals(r.rules) && 1 - p[j][0] >= t - 1e-9 && !copy(r.tags)) { n++; if (r.y != 0) kept++; }
            }
            if (n >= PROTECT_MIN && (double) kept / n >= PROTECT_TARGET) return Math.round(t * 100) / 100.0;
        }
        return 0.99;
    }

    // ------------------------------------------------------------------ the file

    /** The model file (format 3), with check lines and the published model's starting data, so it can train again. */
    static String text(Map<String, double[]> w, double[] b, Result res, List<Row> rows, TasteModel published, int version, String today) {
        StringBuilder s = new StringBuilder();
        // places: the published model's, and where you decided at least NEW_PLACE pictures yourself
        Set<String> places = new java.util.TreeSet<String>(published == null ? new HashSet<String>() : published.places);
        Map<String, Integer> yours = new HashMap<String, Integer>();
        for (Row r : rows) if (r.explicit || published == null) for (String t : r.x) if (t.startsWith("area=")) {
            Integer c = yours.get(t.substring(5)); yours.put(t.substring(5), c == null ? 1 : c + 1);
        }
        for (Map.Entry<String, Integer> e : yours.entrySet()) if (published == null || e.getValue() >= NEW_PLACE) places.add(e.getKey());
        s.append("format\t3\nactions\t").append(LABELS[0]).append(',').append(LABELS[1]).append(',').append(LABELS[2]).append('\n');
        s.append("version\t").append(version).append('\n').append("trained\t").append(today).append('\n');
        s.append("examples\t").append(rows.size()).append('\n');
        s.append("places\t");
        boolean first = true;
        for (String p : places) { if (!first) s.append(','); s.append(p); first = false; }
        s.append('\n');
        s.append(String.format(Locale.US, "temperature\t%.3f\nthreshold\t%.2f\nprotect\t%.2f\nowner\tyes\nl2\t%s\naccuracy\t%.3f\t%.3f\t%d\n",
                res.temperature, res.threshold, res.protect, res.l2, res.mineNew, res.mineRules, res.tested));
        s.append("phone\t").append(res.mine).append('\t').append(today).append('\n');
        s.append(String.format(Locale.US, "bias\t%.6f\t%.6f\t%.6f\n", b[0], b[1], b[2]));
        for (String t : new java.util.TreeSet<String>(w.keySet())) {
            double[] v = w.get(t);
            if (Math.abs(v[0]) > 1e-4 || Math.abs(v[1]) > 1e-4 || Math.abs(v[2]) > 1e-4)
                s.append(String.format(Locale.US, "w\t%s\t%.6f\t%.6f\t%.6f\n", t, v[0], v[1], v[2]));
        }
        Map<String, double[]> kept = new LinkedHashMap<String, double[]>();
        for (String t : w.keySet()) { double[] v = w.get(t); if (Math.abs(v[0]) > 1e-4 || Math.abs(v[1]) > 1e-4 || Math.abs(v[2]) > 1e-4) kept.put(t, v); }
        Random rnd = new Random(7);
        for (int c = 0; c < Math.min(5, rows.size()); c++) {
            Row r = rows.get(rnd.nextInt(rows.size()));
            String[] cx = owner(r.x);                                    // as the phone reads them: every picture is yours
            double[] z = b.clone();
            for (String t : cx) { double[] v = kept.get(t); if (v != null) for (int k = 0; k < 3; k++) z[k] += Double.parseDouble(String.format(Locale.US, "%.6f", v[k])); }
            for (int k = 0; k < 3; k++) z[k] = Double.parseDouble(String.format(Locale.US, "%.6f", b[k])) + (z[k] - b[k]);
            double[] p = softmax(z, Double.parseDouble(String.format(Locale.US, "%.3f", res.temperature)));
            s.append(String.format(Locale.US, "check\t%.6f\t%.6f\t%.6f\t", p[0], p[1], p[2])).append(TrainSet.join(cx)).append('\n');
        }
        if (published != null) for (String[] d : published.data) {
            s.append("d\t").append(d[0]).append('\t').append(d[1]).append('\t').append(d[2]);
            if (d.length > 3 && !d[3].isEmpty()) s.append('\t').append(d[3]);
            s.append('\n');
        }
        return s.toString();
    }
}
