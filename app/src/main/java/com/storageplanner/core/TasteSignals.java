package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Half of the two-part answer to "delete or not" (TasteMix; the other half is SoftVotes): one logistic regression, learned
 * only from your own labels, over everything the app knows about a picture: its tags, the numbers as numbers, what it is in
 * which place, the dates, Mirage's words, and what the rules suggest. It uses no published model.
 *
 * It is the Python method of the training race (soft-votes-and-signals, the signals half) step by step, with the same
 * answers but for the order of the rows, which it sorts first: the same labels give the same model. How strong the pull to
 * zero is (STRENGTHS) is chosen on your labels: five parts, look-alikes always in the same part, the smallest error on the
 * pictures from PLACES. The parts are drawn with the same fixed random numbers as in Python (Pcg).
 */
public final class TasteSignals {
    /** The places the model is asked about: only these count when the strength is chosen. */
    static final Set<String> PLACES = new HashSet<String>(Arrays.asList("camera", "pictures", "screenshot", "wa_image", "wa_sent"));
    static final double[] STRENGTHS = {.03, .1, .3};
    static final int PARTS = 5, MIN_COUNT = 3, STEPS = 25, TRIES = 1000;

    private static final Set<String> DROP = new HashSet<String>(Arrays.asList("age_days", "taken_days", "text_read", "mirage_scene", "source", "favourite",
            "mirage_objects", "mirage_concept", "mirage_group", "kind"));
    private static final Set<String> DATES = new HashSet<String>(Arrays.asList("age_days", "taken_days", "text_read", "favourite"));
    private static final String[] NUMBERS = {"age_days", "taken_days", "megapixels", "faces", "eyes_open", "blur", "brightness", "dark_share", "glare_share",
            "colourfulness", "graphic_share", "paper_share", "ink_share", "size_mb", "bits_per_pixel", "aesthetic", "smiling", "looking_at_camera", "mirage_people"};
    private static final Set<String> PERCENT = new HashSet<String>(Arrays.asList("blur", "brightness", "dark_share", "glare_share", "graphic_share", "paper_share", "ink_share"));
    private static final String[] BY_PLACE = {"category", "scene", "mirage_category", "mirage_style", "text_amount", "age_days", "burst_extra", "duplicate", "sent_copy",
            "reference_photo", "file_type"}, BY_AGE = {"category", "scene", "mirage_category", "screenshot_app"};
    /** How much a feature of Mirage's words counts, against 1 for every other. */
    private static final double OBJECTS = .5;

    private double bias, strength;
    /** Feature -> its weight, and for numbers {weight, mean, spread}. */
    private final Map<String, double[]> weights = new HashMap<String, double[]>();

    public double strength() { return strength; }
    public int size() { return weights.size(); }

    // ------------------------------------------------------------------ learning

    /**
     * Learns from your labels. rows: those the strength is judged on (Train the model); older: more of your choices, learned
     * from the same way but not judged on. Null without a row.
     */
    public static TasteSignals train(List<Dataset.Row> rows, List<Dataset.Row> older) {
        List<Dataset.Row> all = sorted(rows);
        all.addAll(sorted(older));
        int n = rows.size(), N = all.size();
        if (N == 0) return null;
        List<Map<String, Double>> x = new ArrayList<Map<String, Double>>(N);
        double[] y = new double[N];
        for (int i = 0; i < N; i++) { x.add(features(all.get(i))); y[i] = all.get(i).delete() ? 1 : 0; }
        int[] part = parts(groups(all), y, n);
        double[] error = new double[STRENGTHS.length];
        for (int k = 0; k < PARTS; k++) {
            boolean asks = false;
            for (int i = 0; i < n; i++) asks |= part[i] == k && PLACES.contains(all.get(i).place);
            if (!asks) continue;                                        // nothing to judge in this part
            Table t = new Table(x, y, part, k);
            for (int c = 0; c < STRENGTHS.length; c++) {
                TasteSignals m = t.fit(STRENGTHS[c]);
                for (int i = 0; i < n; i++) if (part[i] == k && PLACES.contains(all.get(i).place)) {
                    double p = Math.min(1 - 1e-3, Math.max(1e-3, m.chance(x.get(i))));
                    error[c] -= y[i] > .5 ? Math.log(p) : Math.log(1 - p);
                }
            }
        }
        int best = 0;
        for (int c = 1; c < error.length; c++) if (error[c] < error[best]) best = c;
        return new Table(x, y, part, -2).fit(STRENGTHS[best]);
    }

    /** In the order of what is in them, so that the same labels give the same model in whatever order they come. */
    private static List<Dataset.Row> sorted(List<Dataset.Row> rows) {
        final Map<Dataset.Row, String> key = new java.util.IdentityHashMap<Dataset.Row, String>();
        for (Dataset.Row r : rows) { String[] t = r.tags.clone(); Arrays.sort(t); key.put(r, r.place + ' ' + r.type + ' ' + r.sizeKb + ' ' + r.delete() + ' ' + r.rules + ' ' + r.reason + ' ' + Arrays.toString(t)); }
        List<Dataset.Row> out = new ArrayList<Dataset.Row>(rows);
        Collections.sort(out, new java.util.Comparator<Dataset.Row>() { @Override public int compare(Dataset.Row a, Dataset.Row b) { return key.get(a).compareTo(key.get(b)); } });
        return out;
    }

    /** The rows it learns from as numbers: names, means and spread come from these rows only. */
    private static final class Table {
        final String[] names; final double[] scale, mean, spread, y;
        /** Each row's features (columns, growing) and their values. */
        final int[][] at; final double[][] v;

        /** Without the rows of part `without`. */
        Table(List<Map<String, Double>> all, double[] ys, int[] part, int without) {
            List<Map<String, Double>> x = new ArrayList<Map<String, Double>>();
            double[] yy = new double[ys.length];
            for (int i = 0; i < ys.length; i++) if (part[i] != without) { yy[x.size()] = ys[i]; x.add(all.get(i)); }
            int n = x.size();
            y = Arrays.copyOf(yy, n);
            TreeMap<String, int[]> count = new TreeMap<String, int[]>();
            for (Map<String, Double> m : x) for (String f : m.keySet()) { int[] c = count.get(f); if (c == null) count.put(f, c = new int[1]); c[0]++; }
            Map<String, Integer> col = new HashMap<String, Integer>();
            List<String> l = new ArrayList<String>();
            for (Map.Entry<String, int[]> e : count.entrySet()) if (e.getValue()[0] >= MIN_COUNT) { col.put(e.getKey(), l.size()); l.add(e.getKey()); }
            names = l.toArray(new String[0]);
            int p = names.length;
            scale = new double[p]; mean = new double[p]; spread = new double[p];
            for (int j = 0; j < p; j++) { scale[j] = objects(names[j]) ? OBJECTS : 1; spread[j] = 1; }
            at = new int[n][]; v = new double[n][];
            for (int i = 0; i < n; i++) {
                int[] a = new int[x.get(i).size()]; int k = 0;
                for (String f : x.get(i).keySet()) { Integer j = col.get(f); if (j != null) a[k++] = j; }
                at[i] = Arrays.copyOf(a, k); Arrays.sort(at[i]);
                v[i] = new double[k];
                for (int q = 0; q < k; q++) v[i][q] = x.get(i).get(names[at[i][q]]);
            }
            double[] s = new double[p];
            for (int i = 0; i < n; i++) for (int q = 0; q < at[i].length; q++) if (number(names[at[i][q]])) mean[at[i][q]] += v[i][q] / count.get(names[at[i][q]])[0];
            for (int i = 0; i < n; i++) for (int q = 0; q < at[i].length; q++) { double d = v[i][q] - mean[at[i][q]]; s[at[i][q]] += d * d; }
            for (int j = 0; j < p; j++) if (number(names[j])) spread[j] = Math.sqrt(s[j] / count.get(names[j])[0]) + 1e-6;
            for (int i = 0; i < n; i++) for (int q = 0; q < at[i].length; q++) { int j = at[i][q]; v[i][q] = scale[j] * (v[i][q] - mean[j]) / spread[j]; }
        }

        /** The minimum of |w|^2 / 2 + C * (sum of the rows' log errors), by Newton steps. */
        TasteSignals fit(double C) {
            int n = y.length, p = names.length;
            double[] a = new double[n], f = new double[n], W = new double[n], g = new double[n], w = new double[p + 1];      // w[p]: the bias
            double small = 0;
            for (int it = 0; it < STEPS; it++) {
                double[] r = new double[p + 1], d = new double[p + 1], old = f.clone();
                Arrays.fill(d, 0, p, 1);
                for (int j = 0; j < p; j++) r[j] = -w[j];
                for (int i = 0; i < n; i++) {
                    double q = sigmoid(f[i]);
                    W[i] = Math.max(C * q * (1 - q), 1e-9); g[i] = C * (y[i] - q);
                    r[p] += g[i]; d[p] += W[i];
                    for (int k = 0; k < at[i].length; k++) { int j = at[i][k]; double x = v[i][k]; r[j] += g[i] * x; d[j] += W[i] * x * x; }
                }
                if (it == 0) small = 1e-20 * dot(r, r, d);
                double[] step = solve(W, r, d, small);
                double moved = Math.abs(step[p]), most = 0;
                for (int j = 0; j <= p; j++) w[j] += step[j];
                for (int i = 0; i < n; i++) {
                    f[i] = times(i, w);
                    double a2 = g[i] + W[i] * (old[i] - f[i]);
                    most = Math.max(most, Math.abs(a2 - a[i]));
                    a[i] = a2;
                }
                if (most + moved < 1e-5) break;
            }
            TasteSignals m = new TasteSignals();
            m.bias = w[p]; m.strength = C;
            for (int j = 0; j < p; j++) m.weights.put(names[j], number(names[j]) ? new double[] {w[j] * scale[j], mean[j], spread[j]} : new double[] {w[j] * scale[j]});
            return m;
        }

        /**
         * One Newton step: (1 + X'WX) s = r, by conjugate gradients, each feature by its own share d of the diagonal. Only the tags a
         * row has are touched, so the time grows with the rows and not with the square of the features. Ends when what is left of r is small.
         */
        private double[] solve(double[] W, double[] r, double[] d, double small) {
            int p = names.length;
            double[] s = new double[p + 1], u = new double[p + 1];
            double left = dot(r, r, d), before = 0;
            for (int k = 0; k < TRIES && left > small; k++) {
                double b = k == 0 ? 0 : left / before, uh = 0;
                for (int j = 0; j <= p; j++) u[j] = r[j] / d[j] + b * u[j];
                double[] h = u.clone();
                h[p] = 0;
                for (int i = 0; i < W.length; i++) {
                    double t = W[i] * times(i, u);
                    h[p] += t;
                    int[] c = at[i]; double[] x = v[i];
                    for (int q = 0; q < c.length; q++) h[c[q]] += t * x[q];
                }
                for (int j = 0; j <= p; j++) uh += u[j] * h[j];
                double t = left / uh;
                for (int j = 0; j <= p; j++) { s[j] += t * u[j]; r[j] -= t * h[j]; }
                before = left; left = dot(r, r, d);
            }
            return s;
        }

        /** Row i times w, the bias (w's last) included. */
        private double times(int i, double[] w) {
            double s = w[w.length - 1];
            int[] c = at[i]; double[] x = v[i];
            for (int q = 0; q < c.length; q++) s += w[c[q]] * x[q];
            return s;
        }

        private static double dot(double[] a, double[] b, double[] over) { double s = 0; for (int j = 0; j < a.length; j++) s += a[j] * b[j] / over[j]; return s; }
    }

    // ------------------------------------------------------------------ answering

    /** The chance that you would delete a picture, from its place, size, what the rules suggest and why, and its tags; its label isn't looked at. */
    public double chance(Dataset.Row r) { return chance(features(r)); }

    private double chance(Map<String, Double> x) {
        double z = bias;
        for (Map.Entry<String, Double> e : x.entrySet()) {
            double[] w = weights.get(e.getKey());
            if (w != null) z += w.length == 1 ? w[0] * e.getValue() : w[0] * (e.getValue() - w[1]) / w[2];
        }
        return sigmoid(z);
    }

    static double sigmoid(double z) { return 1 / (1 + Math.exp(-Math.max(-30, Math.min(30, z)))); }

    // ------------------------------------------------------------------ what it knows about a picture

    // The first letters of a feature's name are its block, so that the same words in two blocks stay two features.
    private static final String TAG = "t|", NUMBER = "n|", CROSS = "x|", DATE = "d|", OBJECT = "o|", RULE = "r|";
    private static boolean number(String f) { return f.startsWith(NUMBER); }
    private static boolean objects(String f) { return f.startsWith(OBJECT); }

    private static Map<String, Double> features(Dataset.Row r) {
        String place = r.place, rules = r.rules, reason = Dataset.reasonOut(r.reason);      // a rule of yours without its name, as in the exports it was tried on
        Map<String, String> first = new HashMap<String, String>();
        Map<String, Double> x = new LinkedHashMap<String, Double>();
        for (String t : r.tags) {
            if (t.isEmpty()) continue;
            int eq = t.indexOf('=');
            String id = eq < 0 ? t : t.substring(0, eq), v = eq < 0 ? "" : t.substring(eq + 1);
            if (!first.containsKey(id)) first.put(id, v);
            if (!DROP.contains(id)) x.put(TAG + t, 1.);
            if (DATES.contains(id)) x.put(DATE + t, 1.);
            if (id.equals("mirage_objects")) {
                x.put(OBJECT + "o:" + v, 1.);
                for (String w : v.split("_", -1)) x.put(OBJECT + "w:" + w, 1.);
            } else if (id.equals("mirage_scene")) {
                for (String w : v.split("[_;:,]+", -1)) if (w.length() > 2) x.put(OBJECT + "s:" + w, 1.);
            }
        }
        for (String k : NUMBERS) {
            double v = low(first.get(k));
            if (v >= 0) x.put(NUMBER + k, PERCENT.contains(k) ? v / 20 : k.equals("aesthetic") ? v : log2(1 + v));
        }
        x.put(NUMBER + "size_kb", log2(1 + r.sizeKb));
        double age = low(first.get("age_days")), taken = low(first.get("taken_days"));
        if (age >= 0 && taken >= 0) x.put(NUMBER + "age-taken", log2(1 + age) - log2(1 + taken));
        for (String k : BY_PLACE) x.put(CROSS + place + '&' + k + '=' + or(first, k), 1.);
        for (String k : BY_AGE) x.put(CROSS + "age=" + or(first, "age_days") + '&' + k + '=' + or(first, k), 1.);
        String seen = or(first, "mirage_people");
        x.put(CROSS + place + "&people=" + (or(first, "category").equals("people") || !seen.equals("0") && !seen.equals("-") ? "yes" : "no"), 1.);
        x.put(RULE + "ra=" + rules, 1.);
        x.put(RULE + "rr=" + reason, 1.);
        x.put(RULE + place + "&ra=" + rules, 1.);
        return x;
    }

    private static String or(Map<String, String> m, String k) { String v = m.get(k); return v == null ? "-" : v; }
    /** The lower end of a range ("16-32"), -1 without one. */
    private static double low(String range) {
        if (range == null || range.isEmpty()) return -1;
        int i = range.indexOf('-');
        try { return Double.parseDouble(i < 0 ? range : range.substring(0, i)); } catch (NumberFormatException e) { return -1; }
    }
    private static double log2(double v) { return Math.log(v) / Math.log(2); }

    // ------------------------------------------------------------------ look-alikes and parts

    /** The same number for rows that look alike (85% of the tags the same; or 60%, one place and the same size over 50 kB), chained. */
    static int[] groups(List<Dataset.Row> rows) {
        int n = rows.size();
        Map<String, Integer> ids = new HashMap<String, Integer>();
        List<Set<Integer>> sets = new ArrayList<Set<Integer>>();
        for (Dataset.Row r : rows) {
            Set<Integer> s = new LinkedHashSet<Integer>();
            for (String t : r.tags) if (!t.isEmpty()) { Integer i = ids.get(t); if (i == null) ids.put(t, i = ids.size()); s.add(i); }
            sets.add(s);
        }
        long[][] bits = new long[n][];
        int[] size = new int[n], up = new int[n];
        for (int i = 0; i < n; i++) {
            int top = 0;
            for (int t : sets.get(i)) top = Math.max(top, t);
            bits[i] = new long[top / 64 + 1];
            for (int t : sets.get(i)) bits[i][t >> 6] |= 1L << (t & 63);
            size[i] = sets.get(i).size(); up[i] = i;
        }
        for (int i = 0; i < n; i++) for (int j = 0; j < i; j++) {
            if (Math.min(size[i], size[j]) < .6 * Math.max(size[i], size[j]) - 1e-6) continue;      // can't reach 60%
            int both = 0;
            long[] a = bits[i], b = bits[j];
            for (int k = 0, m = Math.min(a.length, b.length); k < m; k++) both += Long.bitCount(a[k] & b[k]);
            double q = (double) both / (size[i] + size[j] - both);
            if (q < .6) continue;
            Dataset.Row r = rows.get(i), s = rows.get(j);
            if (q >= .85 || r.place.equals(s.place) && r.sizeKb == s.sizeKb && r.sizeKb > 50) { int t = root(up, j); up[root(up, i)] = t; }
        }
        int[] g = new int[n];
        for (int i = 0; i < n; i++) g[i] = root(up, i);
        return g;
    }
    private static int root(int[] up, int i) { while (up[i] != i) i = up[i]; return i; }

    /**
     * The part of each row: the groups of the first n rows, biggest first, each to the part with the fewest rows of its kind. The
     * other rows go with their look-alikes, or are learned from in every part (-1).
     */
    static int[] parts(final int[] group, double[] y, int n) {
        Pcg rnd = new Pcg();
        final Map<Integer, double[]> count = new TreeMap<Integer, double[]>();              // group -> kept, delete
        for (int i = 0; i < n; i++) { double[] c = count.get(group[i]); if (c == null) count.put(group[i], c = new double[2]); c[y[i] > .5 ? 1 : 0]++; }
        List<Integer> order = new ArrayList<Integer>(count.keySet());
        for (int i = order.size() - 1; i > 0; i--) Collections.swap(order, i, rnd.below(i));
        Collections.sort(order, new java.util.Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) { double[] p = count.get(a), q = count.get(b); return Double.compare(q[0] + q[1], p[0] + p[1]); }
        });
        double[][] have = new double[PARTS][2];
        Map<Integer, Integer> part = new HashMap<Integer, Integer>();
        for (int g : order) {
            double[] c = count.get(g);
            int best = 0; double least = Double.POSITIVE_INFINITY;
            for (int k = 0; k < PARTS; k++) {
                double v = (have[k][0] * c[0] + have[k][1] * c[1]) * 3 + (have[k][0] + have[k][1]) + rnd.next() * .1;
                if (v < least) { least = v; best = k; }
            }
            have[best][0] += c[0]; have[best][1] += c[1];
            part.put(g, best);
        }
        int[] out = new int[group.length];
        for (int i = 0; i < out.length; i++) { Integer k = part.get(group[i]); out[i] = k == null ? -1 : k; }
        return out;
    }

    /** numpy's random numbers for the seed 1 (PCG64), so that the parts are the ones of the Python method. */
    static final class Pcg {
        private static final java.math.BigInteger TWO128 = java.math.BigInteger.ONE.shiftLeft(128), MUL = new java.math.BigInteger("2360ed051fc65da44385df649fccf645", 16),
                ADD = new java.math.BigInteger("922af2da2645f895a19857b95740937b", 16);
        private java.math.BigInteger state = new java.math.BigInteger("9c5b484bfedb756c2a6e7d6f320fbc7e", 16);
        private boolean half; private long kept;

        long bits() {
            state = state.multiply(MUL).add(ADD).mod(TWO128);
            return Long.rotateRight(state.shiftRight(64).longValue() ^ state.longValue(), state.shiftRight(122).intValue());
        }
        /** 0 up to 1. */
        double next() { return (bits() >>> 11) * (1.0 / (1L << 53)); }
        private long bits32() { if (half) { half = false; return kept; } long v = bits(); half = true; kept = v >>> 32; return v & 0xffffffffL; }
        /** 0 to most (1 or more), both included. */
        int below(int most) {
            int mask = (Integer.highestOneBit(most) << 1) - 1, v;
            do v = (int) (bits32() & mask); while (v > most);
            return v;
        }
    }

    // ------------------------------------------------------------------ the file

    private static final String HEADER = "storage-planner-signals", FORMAT = "1";

    /** One line per feature, every digit kept: read back it gives exactly the same answers. */
    public String toText() {
        StringBuilder b = new StringBuilder(HEADER).append('\t').append(FORMAT).append('\t').append(strength).append('\t').append(bias).append('\t').append(weights.size()).append('\n');
        for (Map.Entry<String, double[]> e : new TreeMap<String, double[]>(weights).entrySet()) {
            b.append(e.getKey());
            for (double v : e.getValue()) b.append('\t').append(v);
            b.append('\n');
        }
        return b.toString();
    }

    /** Reads a file of toText; an IOException when it is not one, or damaged. */
    public static TasteSignals parse(String text) throws java.io.IOException {
        try {
            String[] l = text.split("\n"), h = l[0].split("\t");
            if (!HEADER.equals(h[0]) || !FORMAT.equals(h[1])) throw new java.io.IOException("Not a signals file");
            TasteSignals m = new TasteSignals();
            m.strength = Double.parseDouble(h[2]); m.bias = Double.parseDouble(h[3]);
            for (int i = 1; i < l.length; i++) {
                String[] p = l[i].split("\t");
                double[] w = new double[p.length - 1];
                for (int k = 0; k < w.length; k++) w[k] = Double.parseDouble(p[k + 1]);
                if (w.length != (number(p[0]) ? 3 : 1)) throw new java.io.IOException("A damaged line");
                m.weights.put(p[0], w);
            }
            if (m.weights.size() != Integer.parseInt(h[4])) throw new java.io.IOException("Lines are missing");
            return m;
        } catch (RuntimeException e) { throw new java.io.IOException("A damaged signals file"); }
    }
}
