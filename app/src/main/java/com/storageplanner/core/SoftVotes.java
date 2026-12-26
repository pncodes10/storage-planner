package com.storageplanner.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * "Would you delete this picture?", from your own labelled pictures: each one votes, the more it is like the asked one the
 * more its vote counts, e^(-distance). The distance adds up 13 blocks of tags (what it is, people, light, the words in it
 * and so on), each with a weight. A base, a logistic model learned from other pictures, votes too: it decides when nothing
 * is near. The 13 weights and the base's say are learned on the phone (learn): every labelled picture is asked as if it had
 * no label, the ones that look like it hidden, and the weights are moved until the answers fit your labels best, with a
 * pull toward fixed starting values.
 *
 * The base and how rare each word is come with the app in a small text file (tools/learner-lab/soft_votes_prior.py).
 * No chance in it: the same rows give the same model. Once learned it is never changed, so any thread may ask it.
 * Pure Java. Time and memory of learn grow with the square of the number of rows: 1,000 take 30 MB while it learns, 3,000 take
 * 270 MB. With more rows than that allows, learn the weights from the newest and let all of them vote:
 * base.with(all, base.learn(newest).learned()).
 */
public final class SoftVotes {
    public static final int FORMAT = 1;

    /** A labelled picture: its tags ("area=camera") and whether you would delete it. */
    public static final class Row {
        final String[] tags; final boolean delete;
        public Row(String[] tags, boolean delete) { this.tags = tags; this.delete = delete; }
    }

    // ------------------------------------------------------------------ the blocks

    /** The tags of each block; the 13th block is the words. "#": compared as numbers, else the same or not. */
    private static final String[][] BLOCK = {
        {"area"},
        {"category", "scene", "mirage_category"},
        {"mirage_style", "screenshot_app"},
        {"#faces", "#mirage_people"},
        {"#eyes_open", "eyes_closed", "#smiling", "#looking_at_camera", "face_cut_off"},
        {"text_read", "#text_amount", "looks_like_page", "#paper_share", "#graphic_share"},
        {"#brightness", "#dark_share", "#glare_share", "#colourfulness"},
        {"#blur", "#aesthetic", "blurry_vs_your_photos"},
        {"#megapixels", "#size_mb", "#bits_per_pixel", "file_type"},
        {"#age_days", "#taken_days"},
        {"duplicate", "burst_extra", "burst_keeper", "sent_copy", "has_code"},
        {"reference_photo"}};
    static final int WORDS = BLOCK.length, BLOCKS = WORDS + 1;
    private static final int TAGS;
    /** For each tag of the blocks, one after the other: whether it is compared as a number. */
    private static final boolean[] NUMBER;
    static {
        int n = 0;
        for (String[] b : BLOCK) n += b.length;
        TAGS = n; NUMBER = new boolean[n]; n = 0;
        for (String[] b : BLOCK) for (String id : b) NUMBER[n++] = id.charAt(0) == '#';
    }
    /** Words that say nothing. */
    private static final Set<String> STOP = new HashSet<String>(Arrays.asList(("setting background lighting surface atmosphere at with"
            + " and of the a in on l li bl m no yes _whit text unspecified").split(" ")));

    /** What is learned: the logarithm of each block's weight, then of the base's vote, its shift, and the logarithm of its slope. */
    private static final int VOTE = BLOCKS, SHIFT = BLOCKS + 1, SLOPE = BLOCKS + 2, N = BLOCKS + 3;
    /** Where they start, how hard each is pulled back there, and the pull as a whole. */
    private static final double[] START = new double[N], HOLD = new double[N];
    static { Arrays.fill(START, 0, BLOCKS, Math.log(3)); START[VOTE] = -3; Arrays.fill(HOLD, 1); HOLD[VOTE] = 0.1; HOLD[SHIFT] = 0.3; }
    private static final double PULL = 3;
    /** Pictures with this share of their tags in common look alike. */
    private static final double ALIKE = 0.8;

    /** A picture ready to be compared. */
    private static final class Pic {
        /** For each tag of the blocks: the number (NaN: none), or a number that stands for its value. */
        final double[] v = new double[TAGS];
        /** Its known words (sorted) and how much each counts; the squares of all of them add up to 1. */
        int[] word; double[] much;
        /** What the base says, as a logit. */
        double base;
    }

    // ------------------------------------------------------------------ what comes with the app

    private int priorRows;
    private double bias;
    private Map<String, Double> weight = new HashMap<String, Double>();
    private Map<String, Integer> priorWords = new HashMap<String, Integer>();

    private SoftVotes() {}

    /** Reads the file that comes with the app; throws with the reason when it isn't one. The result only knows the base: learn. */
    public static SoftVotes parse(String text) throws Exception {
        SoftVotes s = new SoftVotes();
        int n = 0;
        boolean end = false, base = false;
        for (String ln : text.split("\n")) {
            String[] p = ln.split("\t");
            if (n == 0 && !(p.length == 2 && p[0].equals("format") && p[1].equals("" + FORMAT))) throw new Exception("not a soft votes file of format " + FORMAT);
            if (p[0].equals("end")) { end = Integer.parseInt(p[1]) == n; break; }
            if (p[0].equals("rows")) s.priorRows = Integer.parseInt(p[1]);
            else if (p[0].equals("bias")) { s.bias = Double.parseDouble(p[1]); base = true; }
            else if (p[0].equals("w")) s.weight.put(p[1], Double.parseDouble(p[2]));
            else if (p[0].equals("word")) s.priorWords.put(p[1], Integer.parseInt(p[2]));
            n++;
        }
        if (!end || !base || s.priorRows <= 0) throw new Exception("the soft votes file is damaged");
        s.t = START.clone();
        s.ready(new Pic[0]);
        return s;
    }

    // ------------------------------------------------------------------ what is learned

    /** The learned numbers (VOTE, SHIFT, ...), the blocks' weights themselves, your pictures and their labels (1: delete). */
    private double[] t, w;
    private Pic[] own;
    private double[] y;
    /** The words of all pictures, numbered, and how much each counts; other is for a word nobody has. */
    private Map<String, Integer> words = new HashMap<String, Integer>();
    private double[] rare = new double[0];
    private double other;
    /** A number for each value of the tags that aren't numbers. */
    private Map<String, Integer> values = new HashMap<String, Integer>();

    /** A model that has learned from these rows (your labels, all of them, in the order they came). Takes a while: not on the main thread. */
    public SoftVotes learn(List<Row> rows) {
        SoftVotes s = with(rows, START);
        if (rows.isEmpty()) return s;
        s.t = minimise(s.new Fit(alike(rows)), START);
        s.ready(s.own);
        return s;
    }

    /** The learned numbers, to keep and give to with(). */
    public double[] learned() { return t.clone(); }

    /** A model with the rows it learned from and what learned() gave then: ready at once, nothing is learned again. */
    public SoftVotes with(List<Row> rows, double[] learned) {
        if (learned.length != N) throw new IllegalArgumentException("not what learned() gave");
        SoftVotes s = new SoftVotes();
        s.priorRows = priorRows; s.bias = bias; s.weight = weight; s.priorWords = priorWords; s.t = learned.clone();
        int n = rows.size();
        Map<String, Integer> count = new HashMap<String, Integer>(priorWords);
        for (Row r : rows) for (String z : words(r.tags)) { Integer c = count.get(z); count.put(z, c == null ? 1 : c + 1); }
        s.rare = new double[count.size()];
        for (Map.Entry<String, Integer> e : count.entrySet()) {
            int i = s.words.size();
            s.words.put(e.getKey(), i);
            s.rare[i] = Math.log((n + priorRows + 1) / (e.getValue() + 0.5));
        }
        s.other = Math.log(2.0 * (n + priorRows + 1));
        for (Row r : rows) for (String x : r.tags) if (!s.values.containsKey(x)) s.values.put(x, s.values.size() + 1);
        s.y = new double[n];
        Pic[] p = new Pic[n];
        for (int i = 0; i < n; i++) { p[i] = s.pic(rows.get(i).tags); s.y[i] = rows.get(i).delete ? 1 : 0; }
        s.ready(p);
        return s;
    }

    private void ready(Pic[] p) {
        own = p;
        if (y == null) y = new double[0];
        w = new double[BLOCKS];
        for (int b = 0; b < BLOCKS; b++) w[b] = Math.exp(t[b]);
    }

    /** From how many of your labels it has learned. */
    public int rows() { return own.length; }

    /** How likely you would delete a picture with these tags, 0 to 1. */
    public double chance(String[] tags) {
        Pic a = pic(tags);
        double[] mine = new double[rare.length], d = new double[BLOCKS];
        for (int i = 0; i < a.word.length; i++) mine[a.word[i]] = a.much[i];
        double e0 = Math.exp(t[VOTE]), all = e0, del = e0 * says(t, a.base);
        for (int j = 0; j < own.length; j++) {
            distance(a, own[j], mine, d);
            double s = 0;
            for (int b = 0; b < BLOCKS; b++) s += w[b] * d[b];
            double e = Math.exp(-s);
            all += e; del += e * y[j];
        }
        return del / all;
    }

    /** The base's own chance after its shift and slope. */
    private static double says(double[] t, double base) { return sigmoid(Math.exp(t[SLOPE]) * base + t[SHIFT]); }

    private static double sigmoid(double z) { return 1 / (1 + Math.exp(-Math.max(-30, Math.min(30, z)))); }

    // ------------------------------------------------------------------ pictures and distances

    private Pic pic(String[] tags) {
        Pic p = new Pic();
        Map<String, String> m = new HashMap<String, String>();
        p.base = bias;
        Set<String> seen = new HashSet<String>();
        for (String x : tags) {
            int i = x.indexOf('=');
            if (i < 0) continue;
            m.put(x.substring(0, i), x.substring(i + 1));
            Double v = weight.get(x);
            if (v != null && seen.add(x)) p.base += v;
        }
        int k = 0;
        for (String[] b : BLOCK) for (String id : b) {
            boolean number = id.charAt(0) == '#';
            String v = m.get(number ? id.substring(1) : id);
            if (number) p.v[k++] = v == null ? Double.NaN : number(id.substring(1), v);
            else { Integer c = v == null || v.equals("?") ? Integer.valueOf(0) : values.get(id + "=" + v); p.v[k++] = c == null ? -1 : c; }
        }
        Set<String> z = words(tags);
        double sum = 0;
        int n = 0;
        int[] ids = new int[z.size()];
        for (String x : z) {
            Integer i = words.get(x);
            double r = i == null ? other : rare[i];
            sum += r * r;
            if (i != null) ids[n++] = i;
        }
        p.word = Arrays.copyOf(ids, n);
        Arrays.sort(p.word);
        p.much = new double[n];
        double len = Math.max(Math.sqrt(sum), 1e-9);
        for (int i = 0; i < n; i++) p.much[i] = rare[p.word[i]] / len;
        return p;
    }

    /** The words in its objects and scene, without the empty ones. */
    private static Set<String> words(String[] tags) {
        Set<String> s = new HashSet<String>();
        for (String x : tags) {
            if (!x.startsWith("mirage_objects=") && !x.startsWith("mirage_scene=")) continue;
            for (String z : x.substring(x.indexOf('=') + 1).toLowerCase(Locale.ROOT).split("[_;,-]+")) if (z.length() > 2 && !STOP.contains(z)) s.add(z);
        }
        return s;
    }

    /** A tag's value as a number on a scale where 1 is far apart: the low end of its range; NaN when it isn't one. */
    private static double number(String id, String v) {
        double a;
        if (v.equals("none")) a = 0;
        else if (v.equals("some")) a = 1;
        else if (v.equals("lots")) a = 2;
        else {
            int i = v.indexOf('-');
            String s = i < 0 ? v : v.substring(0, i);
            if (!s.matches("[0-9]+(\\.[0-9]*)?|\\.[0-9]+")) return Double.NaN;
            a = Double.parseDouble(s);
        }
        if (id.equals("text_amount") || id.equals("aesthetic")) return a / 2;
        if (id.equals("brightness") || id.equals("dark_share") || id.equals("glare_share") || id.equals("graphic_share") || id.equals("paper_share") || id.equals("blur")) return a / 40;
        return Math.log(a + 1) / Math.log(2) / (id.equals("age_days") || id.equals("taken_days") ? 5 : 2);
    }

    /** How far apart two pictures are in each block, 0 to 1; mine: how much each word counts in a. */
    private static void distance(Pic a, Pic c, double[] mine, double[] d) {
        int k = 0;
        for (int b = 0; b < WORDS; b++) {
            double s = 0;
            int of = BLOCK[b].length;
            for (int end = k + of; k < end; k++) {
                double x = a.v[k], z = c.v[k];
                if (x == z) continue;
                if (!NUMBER[k]) s += 1;
                else if (x != x || z != z) s += x != x && z != z ? 0 : 0.5;
                else { double far = x > z ? x - z : z - x; s += far < 1 ? far : 1; }
            }
            d[b] = s / of;
        }
        double s = 0;
        for (int i = 0; i < c.word.length; i++) s += mine[c.word[i]] * c.much[i];
        d[WORDS] = 1 - s;
    }

    /** Pictures that look alike (ALIKE of their tags the same, also by way of a third one) get the same number. */
    static int[] alike(List<Row> rows) {
        int n = rows.size();
        Map<String, Integer> ids = new HashMap<String, Integer>();
        int[][] g = new int[n][];
        for (int i = 0; i < n; i++) {
            Set<String> s = new HashSet<String>(Arrays.asList(rows.get(i).tags));
            g[i] = new int[s.size()];
            int k = 0;
            for (String x : s) { Integer v = ids.get(x); if (v == null) ids.put(x, v = ids.size()); g[i][k++] = v; }
        }
        int[] p = new int[n], mark = new int[ids.size()];
        for (int i = 0; i < n; i++) {
            p[i] = i;
            for (int x : g[i]) mark[x] = i + 1;
            for (int j = 0; j < i; j++) {
                int both = 0;
                for (int x : g[j]) if (mark[x] == i + 1) both++;
                if (both / (double) (g[i].length + g[j].length - both) >= ALIKE) p[top(p, i)] = top(p, j);
            }
        }
        for (int i = 0; i < n; i++) p[i] = top(p, i);
        return p;
    }

    private static int top(int[] p, int i) { while (p[i] != i) i = p[i]; return i; }

    // ------------------------------------------------------------------ learning

    /** How badly these numbers answer your own labels, the look-alikes hidden, and which way is downhill. */
    private final class Fit {
        final int n = own.length;
        final int[] group;
        /** For each two pictures j < i: their distances (d[i][j * BLOCKS + b]) and how much they count for each other. */
        final float[][] d = new float[n][];
        final double[][] e = new double[n][];

        Fit(int[] group) {
            this.group = group;
            double[] mine = new double[rare.length], z = new double[BLOCKS];
            for (int i = 0; i < n; i++) {
                d[i] = new float[i * BLOCKS]; e[i] = new double[i];
                for (int k = 0; k < own[i].word.length; k++) mine[own[i].word[k]] = own[i].much[k];
                for (int j = 0; j < i; j++) { distance(own[i], own[j], mine, z); for (int b = 0; b < BLOCKS; b++) d[i][j * BLOCKS + b] = (float) z[b]; }
                for (int x : own[i].word) mine[x] = 0;
            }
        }

        double at(double[] t, double[] g) {
            double[] w = new double[BLOCKS], all = new double[n], del = new double[n], p0 = new double[n], a = new double[n], c = new double[n];
            for (int b = 0; b < BLOCKS; b++) w[b] = Math.exp(t[b]);
            double e0 = Math.exp(t[VOTE]), slope = Math.exp(t[SLOPE]), loss = 0;
            Arrays.fill(g, 0);
            for (int i = 0; i < n; i++) {
                float[] di = d[i]; double[] ei = e[i];
                double s1 = 0, s2 = 0;
                for (int j = 0, q = 0; j < i; j++, q += BLOCKS) {
                    if (group[i] == group[j]) { ei[j] = 0; continue; }
                    double s = 0;
                    for (int b = 0; b < BLOCKS; b++) s += w[b] * di[q + b];
                    double x = ei[j] = Math.exp(-s);
                    s1 += x; s2 += x * y[j]; all[j] += x; del[j] += x * y[i];
                }
                all[i] += s1; del[i] += s2;
            }
            for (int i = 0; i < n; i++) {
                p0[i] = says(t, own[i].base);
                all[i] += e0;
                double p = Math.max(1e-4, Math.min(1 - 1e-4, (del[i] + e0 * p0[i]) / all[i]));
                loss -= Math.log(y[i] > 0 ? p : 1 - p) / n;
                double r = (p - y[i]) / (p * (1 - p)) / n;
                a[i] = r / all[i]; c[i] = p;
                g[VOTE] += e0 * (p0[i] - p) * a[i];
                double h = r * e0 / all[i] * p0[i] * (1 - p0[i]);
                g[SHIFT] += h; g[SLOPE] += h * slope * own[i].base;
            }
            double[] sum = new double[BLOCKS];
            for (int i = 0; i < n; i++) {
                float[] di = d[i]; double[] ei = e[i];
                for (int j = 0, q = 0; j < i; j++, q += BLOCKS) {
                    if (ei[j] == 0) continue;
                    double x = ei[j] * ((y[j] - c[i]) * a[i] + (y[i] - c[j]) * a[j]);
                    for (int b = 0; b < BLOCKS; b++) sum[b] += x * di[q + b];
                }
            }
            for (int b = 0; b < BLOCKS; b++) g[b] = -sum[b] * w[b];
            for (int k = 0; k < N; k++) { double r = t[k] - START[k]; loss += PULL / n * HOLD[k] * r * r; g[k] += 2 * PULL / n * HOLD[k] * r; }
            return loss;
        }
    }

    // ------------------------------------------------------------------ going downhill: L-BFGS

    /* The same steps as L-BFGS-B 3.0 (Byrd, Lu, Nocedal, Zhu; what scipy uses) takes without bounds, with its settings and its
       ends, so that a trial in Python and the phone stop at the same place. */
    private static final int STEPS = 60, MEMORY = 10, TRIES = 20;
    private static final double SMALL_GAIN = 2.220446049250313e-9, FLAT = 1e-5;

    private static double[] minimise(Fit fit, double[] start) {
        double[] x = start.clone(), g = new double[N], d = new double[N];
        double[][] s = new double[MEMORY][], u = new double[MEMORY][];     // the last steps, newest last, and how the slope changed over each
        double[] su = new double[MEMORY];
        int kept = 0;
        double f = fit.at(x, g);
        if (most(g) <= FLAT) return x;
        for (int it = 0; it < STEPS; ) {
            for (int k = 0; k < N; k++) d[k] = -g[k];
            double[] al = new double[MEMORY];
            for (int m = kept - 1; m >= 0; m--) { al[m] = dot(s[m], d) / su[m]; for (int k = 0; k < N; k++) d[k] -= al[m] * u[m][k]; }
            if (kept > 0) { double h = su[kept - 1] / dot(u[kept - 1], u[kept - 1]); for (int k = 0; k < N; k++) d[k] *= h; }
            for (int m = 0; m < kept; m++) { double be = dot(u[m], d) / su[m]; for (int k = 0; k < N; k++) d[k] += (al[m] - be) * s[m][k]; }

            double[] x0 = x.clone(), g0 = g.clone();
            double f0 = f, slope = dot(g, d), step = it == 0 ? Math.min(1 / Math.sqrt(dot(d, d)), Line.MAX) : 1;
            boolean ok = slope < 0;
            if (ok) {
                Line l = new Line(f, slope, step);
                int tries = 0;
                while (true) {
                    if (tries == TRIES) { ok = false; break; }
                    for (int k = 0; k < N; k++) x[k] = x0[k] + l.stp * d[k];
                    f = fit.at(x, g); tries++;
                    if (l.done(f, dot(g, d))) break;
                }
                step = l.stp;
            }
            if (!ok) {                                                     // no way down: forget what was remembered and try once more
                x = x0; g = g0; f = f0;
                if (kept == 0) return x;
                kept = 0;
                continue;
            }
            it++;
            if (most(g) <= FLAT || f0 - f <= SMALL_GAIN * Math.max(Math.max(Math.abs(f0), Math.abs(f)), 1)) return x;
            double dr = (dot(g, d) - slope) * step;
            if (dr <= Math.ulp(1.0) * -slope * step) continue;
            if (kept == MEMORY) {
                for (int m = 1; m < MEMORY; m++) { s[m - 1] = s[m]; u[m - 1] = u[m]; su[m - 1] = su[m]; }
                kept--;
            }
            s[kept] = new double[N]; u[kept] = new double[N]; su[kept] = dr;
            for (int k = 0; k < N; k++) { s[kept][k] = step * d[k]; u[kept][k] = g[k] - g0[k]; }
            kept++;
        }
        return x;
    }

    private static double dot(double[] a, double[] b) { double s = 0; for (int k = 0; k < a.length; k++) s += a[k] * b[k]; return s; }
    private static double most(double[] a) { double m = 0; for (double v : a) m = Math.max(m, Math.abs(v)); return m; }

    /** How far to go along one direction (More and Thuente's line search, dcsrch and dcstep of MINPACK-2). */
    private static final class Line {
        static final double MAX = 1e10, LESS = 1e-3, FLATTER = 0.9, CLOSE = 0.1;
        double stp;
        private final double f0, g0, want;
        private boolean between, second;
        private double stx, fx, gx, sty, fy, gy, lo, hi, width = MAX, width1 = 2 * MAX;

        Line(double f0, double g0, double stp) { this.f0 = f0; this.g0 = g0; this.stp = stp; want = LESS * g0; fx = fy = f0; gx = gy = g0; hi = 5 * stp; }

        /** The value and the slope at stp: true when that will do, else stp is the next to try. */
        boolean done(double f, double g) {
            double test = f0 + stp * want;
            if (!second && f <= test && g >= 0) second = true;
            if (between && (stp <= lo || stp >= hi || hi - lo <= CLOSE * hi)) return true;
            if (stp == MAX && f <= test && g <= want || stp == 0 && (f > test || g >= want)) return true;
            if (f <= test && Math.abs(g) <= FLATTER * -g0) return true;
            if (!second && f <= fx && f > test) {
                fx -= stx * want; fy -= sty * want; gx -= want; gy -= want;
                next(f - stp * want, g - want);
                fx += stx * want; fy += sty * want; gx += want; gy += want;
            } else next(f, g);
            if (between) {
                if (Math.abs(sty - stx) >= 0.66 * width1) stp = stx + 0.5 * (sty - stx);
                width1 = width; width = Math.abs(sty - stx);
                lo = Math.min(stx, sty); hi = Math.max(stx, sty);
            } else { lo = stp + 1.1 * (stp - stx); hi = stp + 4 * (stp - stx); }
            stp = Math.max(0, Math.min(MAX, stp));
            if (between && (stp <= lo || stp >= hi || hi - lo <= CLOSE * hi)) stp = stx;
            return false;
        }

        private void next(double fp, double dp) {
            double sgnd = dp * (gx / Math.abs(gx)), to;
            if (fp > fx) {
                double th = 3 * (fx - fp) / (stp - stx) + gx + dp, s = Math.max(Math.abs(th), Math.max(Math.abs(gx), Math.abs(dp)));
                double ga = s * Math.sqrt(th / s * (th / s) - gx / s * (dp / s));
                if (stp < stx) ga = -ga;
                double r = (ga - gx + th) / (ga - gx + ga + dp), c = stx + r * (stp - stx);
                double q = stx + gx / ((fx - fp) / (stp - stx) + gx) / 2 * (stp - stx);
                to = Math.abs(c - stx) < Math.abs(q - stx) ? c : c + (q - c) / 2;
                between = true;
            } else if (sgnd < 0) {
                double th = 3 * (fx - fp) / (stp - stx) + gx + dp, s = Math.max(Math.abs(th), Math.max(Math.abs(gx), Math.abs(dp)));
                double ga = s * Math.sqrt(th / s * (th / s) - gx / s * (dp / s));
                if (stp > stx) ga = -ga;
                double r = (ga - dp + th) / (ga - dp + ga + gx), c = stp + r * (stx - stp), q = stp + dp / (dp - gx) * (stx - stp);
                to = Math.abs(c - stp) > Math.abs(q - stp) ? c : q;
                between = true;
            } else if (Math.abs(dp) < Math.abs(gx)) {
                double th = 3 * (fx - fp) / (stp - stx) + gx + dp, s = Math.max(Math.abs(th), Math.max(Math.abs(gx), Math.abs(dp)));
                double ga = s * Math.sqrt(Math.max(0, th / s * (th / s) - gx / s * (dp / s)));
                if (stp > stx) ga = -ga;
                double r = (ga - dp + th) / (ga + (gx - dp) + ga), c = r < 0 && ga != 0 ? stp + r * (stx - stp) : stp > stx ? hi : lo;
                double q = stp + dp / (dp - gx) * (stx - stp);
                if (between) {
                    to = Math.abs(c - stp) < Math.abs(q - stp) ? c : q;
                    double far = stp + 0.66 * (sty - stp);
                    to = stp > stx ? Math.min(far, to) : Math.max(far, to);
                } else to = Math.max(lo, Math.min(hi, Math.abs(c - stp) > Math.abs(q - stp) ? c : q));
            } else if (between) {
                double th = 3 * (fp - fy) / (sty - stp) + gy + dp, s = Math.max(Math.abs(th), Math.max(Math.abs(gy), Math.abs(dp)));
                double ga = s * Math.sqrt(th / s * (th / s) - gy / s * (dp / s));
                if (stp > sty) ga = -ga;
                to = stp + (ga - dp + th) / (ga - dp + ga + gy) * (sty - stp);
            } else to = stp > stx ? hi : lo;
            if (fp > fx) { sty = stp; fy = fp; gy = dp; }
            else {
                if (sgnd < 0) { sty = stx; fy = fx; gy = gx; }
                stx = stp; fx = fp; gx = dp;
            }
            stp = to;
        }
    }
}
