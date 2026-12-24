package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Trains the trained model on the phone, on your own choices only (Dataset): it starts at the published model's (the
 * base's) weights and learns from your rows, each counting the same, with a pull back to the base's weights so that a few
 * choices do not throw away what it knew. Pure Java.
 *
 * What is tried against what:
 *  - round: enough new choices came in (Dataset.due). A random fifth of them is held back; the new model learns from all the
 *    others and what was learned before, then both it and the model in use answer the held-back ones. More right on delete or
 *    not: it is used. Else the rows wait for more; the second round, at Dataset.LAST, takes its model whatever it scores.
 *  - newBase: a new base came in. Without a model trained here, one is trained once there are Dataset.ROUND learned rows, and
 *    must beat the bare base on a held-back fifth of them. With one, it is trained again from the new base and compared
 *    with the one in use on the rows that were held back for it; as good is good enough.
 * The model used is exactly the one compared. Its settings are not chosen on the phone: PULL, EPOCHS and RATE were chosen on
 * a computer by cross-validation (PhoneTrainingLab), with a base from the Drive pictures and the owner's labels as the user.
 */
public final class TasteTrainer {
    private TasteTrainer() {}

    /** Tags not learned from, as in the base's trainer: dates, the same thing twice, Mirage's many single words. */
    static final Set<String> DROP_IDS = new HashSet<String>(Arrays.asList("age_days", "taken_days", "text_read", "mirage_scene", "source",
            "favourite", "mirage_objects", "mirage_concept", "mirage_group"));
    /** The pull back to the base's weights, passes over your rows, and the size of a step (falling with each pass). */
    public static final double PULL = 0.2, RATE = 0.005;
    public static final int EPOCHS = 30;
    /** A tag the base does not know is learned once this many of your rows have it; a place it was not trained on joins at NEW_PLACE. */
    public static final int MIN_COUNT = 5, NEW_PLACE = 30;
    /** One in this many rows is held back for the comparison. */
    public static final int HELD_SHARE = 5;

    /** What a training came to. model: the one to use from now on, null = keep what is in use. */
    public static final class Result {
        public TasteModel model;
        /** The model as its file has it. */
        public String text;
        /** Right on delete or not on the held-back rows (of of them): the new model and the one before it. */
        public int right, before, of;
        /** The rows it learned from, and those held back for it (what Dataset.learned takes over when it is used). */
        public List<Dataset.Row> learned = new ArrayList<Dataset.Row>(), held = new ArrayList<Dataset.Row>();
        /** Whether the second round took it whatever it scored. */
        public boolean last;

        public String numbers() {
            return "right on " + right + " of " + of + " held-back choices, the model before it on " + before + "; learned from " + learned.size();
        }
    }

    /**
     * What a training came to, in a sentence. match: a new downloaded model met your choices; last: the round at Dataset.LAST, used
     * whatever it scores; next: how many new choices the next round takes now (Dataset.needed).
     */
    public static String words(boolean last, boolean match, boolean used, int next) {
        if (match) return used ? "The new model learned from your choices and is in use." : "The one from before did better, so it stays.";
        if (!used) return "It wasn't better, so the earlier one stays. Next try at " + next + " new choices.";
        return last ? "It learned from all your choices and is in use." : "It did better, so the new one is in use.";
    }

    /** A round on the new rows (see the class). learned: learned and held-back rows of before; last: Dataset.tried and LAST rows. */
    public static Result round(TasteModel base, TasteModel inUse, List<Dataset.Row> learned, List<Dataset.Row> fresh, boolean last, String today, Random rnd) throws Exception {
        List<Dataset.Row> l = new ArrayList<Dataset.Row>(fresh);
        Collections.shuffle(l, rnd);
        int k = l.size() / HELD_SHARE;
        Result r = new Result();
        r.last = last;
        r.held.addAll(l.subList(0, k));
        r.learned.addAll(learned);
        r.learned.addAll(l.subList(k, l.size()));
        TasteModel m = train(base, r.learned, today);
        compare(r, m, inUse, r.held);
        if (last || r.right > r.before) use(r, m);
        return r;
    }

    /**
     * A new base (see the class). inUse: the model trained here before, or null; held: the rows held back for it. Null when
     * there is nothing to train: the bare base is used. A result without a model: with inUse, keep that one; without, the bare base.
     */
    public static Result newBase(TasteModel base, TasteModel inUse, List<Dataset.Row> learned, List<Dataset.Row> held, String today, Random rnd) throws Exception {
        if (inUse != null && !held.isEmpty()) {
            Result r = new Result();
            r.learned.addAll(learned); r.held.addAll(held);
            TasteModel m = train(base, r.learned, today);
            compare(r, m, inUse, r.held);
            if (r.right >= r.before) use(r, m);
            return r;
        }
        if (learned.size() < Dataset.ROUND) return null;
        Result r = round(base, base, Collections.<Dataset.Row>emptyList(), learned, false, today, rnd);
        return r;
    }

    private static void compare(Result r, TasteModel m, TasteModel before, List<Dataset.Row> held) {
        r.of = held.size();
        for (Dataset.Row x : held) {
            if (m.deletes(x.tags) == x.delete()) r.right++;
            if (before.deletes(x.tags) == x.delete()) r.before++;
        }
        m.right = r.right; m.rightBefore = r.before; m.comparedOf = r.of;
    }

    /** Takes the model as its file will have it (rounded weights, check answers), so what is used after a restart is the same. */
    private static void use(Result r, TasteModel m) throws Exception {
        List<String[]> checks = new ArrayList<String[]>();
        for (int i = 0; i < Math.min(5, r.learned.size()); i++) checks.add(clean(r.learned.get(i * (r.learned.size() / Math.min(5, r.learned.size()))).tags));
        r.text = m.toText(checks);
        r.model = TasteModel.parse(r.text);
    }

    /** The base, gone on learning from these rows. */
    public static TasteModel train(TasteModel base, List<Dataset.Row> rows, String today) { return train(base, rows, today, PULL, EPOCHS, RATE); }

    public static TasteModel train(TasteModel base, List<Dataset.Row> rows, String today, double pull, int epochs, double rate) {
        TasteModel m = new TasteModel();
        m.labels = base.labels.clone(); m.version = base.version; m.trained = base.trained; m.examples = base.examples;
        m.accuracy = base.accuracy; m.rulesAccuracy = base.rulesAccuracy; m.accuracyOf = base.accuracyOf;
        m.phoneRows = rows.size(); m.phoneTrained = today;
        m.places.addAll(base.places);
        m.bias = base.bias.clone();
        for (Map.Entry<String, double[]> e : base.weights.entrySet()) m.weights.put(e.getKey(), e.getValue().clone());
        int n = m.labels.length;

        Map<String, Integer> count = new HashMap<String, Integer>(), places = new HashMap<String, Integer>();
        String[][] xs = new String[rows.size()][];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = clean(rows.get(i).tags);
            for (String t : xs[i]) add(count, t);
            add(places, rows.get(i).place);
        }
        for (Map.Entry<String, Integer> e : places.entrySet()) if (e.getValue() >= NEW_PLACE && !e.getKey().isEmpty()) m.places.add(e.getKey());
        for (Map.Entry<String, Integer> e : count.entrySet()) if (e.getValue() >= MIN_COUNT && !m.weights.containsKey(e.getKey())) m.weights.put(e.getKey(), new double[n]);

        int[] ys = new int[xs.length];
        double[][][] ws = new double[xs.length][][], home = new double[xs.length][][];       // each row's weights, and where they started
        double[] none = new double[n];
        for (int i = 0; i < xs.length; i++) {
            ys[i] = m.column(rows.get(i).label);
            List<double[]> w = new ArrayList<double[]>(), h = new ArrayList<double[]>();
            for (String t : xs[i]) {
                double[] v = m.weights.get(t);
                if (v == null) continue;
                double[] b = base.weights.get(t);
                w.add(v); h.add(b == null ? none : b);
            }
            ws[i] = w.toArray(new double[0][]); home[i] = h.toArray(new double[0][]);
        }
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < xs.length; i++) order.add(i);
        Random rnd = new Random(42);
        double[] p = new double[n];
        for (int e = 0; e < epochs; e++) {
            Collections.shuffle(order, rnd);
            double step = rate / (1 + 0.1 * e);
            for (int i : order) {
                double max = Double.NEGATIVE_INFINITY, sum = 0;
                for (int k = 0; k < n; k++) { p[k] = m.bias[k]; for (double[] v : ws[i]) p[k] += v[k]; max = Math.max(max, p[k]); }
                for (int k = 0; k < n; k++) { p[k] = Math.exp(p[k] - max); sum += p[k]; }
                for (int k = 0; k < n; k++) {
                    double g = p[k] / sum - (k == ys[i] ? 1 : 0);
                    m.bias[k] -= step * (g + pull * (m.bias[k] - base.bias[k]));
                    for (int j = 0; j < ws[i].length; j++) ws[i][j][k] -= step * (g + pull * (ws[i][j][k] - home[i][j][k]));
                }
            }
        }
        return m;
    }

    private static void add(Map<String, Integer> m, String k) { Integer c = m.get(k); m.put(k, c == null ? 1 : c + 1); }

    /** The tags it learns from: without the ids it leaves out. */
    static String[] clean(String[] tags) {
        List<String> out = new ArrayList<String>();
        for (String t : tags) if (!t.isEmpty() && !DROP_IDS.contains(Features.id(t))) out.add(t);
        return out.toArray(new String[0]);
    }
}
