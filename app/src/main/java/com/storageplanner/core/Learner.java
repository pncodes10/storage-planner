package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Learns from your changes to the plan. Every time you change what the rules suggested for a file (or leave it as it is
 * and finalize), the file's tags and your action are kept as an example; a small model (multinomial logistic regression
 * over the tags, trained on the phone) then predicts, for the other files the rules suggest deleting or compressing,
 * what you would choose.
 *
 * Safety rails:
 *  - it only makes an action milder: delete -> compress or keep, compress -> keep. It never adds a delete or a compress
 *    the rules did not suggest;
 *  - it changes a suggestion only when it is confident (at least {@link #MIN_P}) and you made at least
 *    {@link #MIN_CORRECTIONS} changes of that same kind (same reason, same new action) yourself;
 *  - your own choices always win; a learned change is labelled and can be flipped like any suggestion.
 *
 * Pure Java: the app keeps the examples in a file (toText / fromText) and asks predict() while building the plan.
 */
public final class Learner {
    public static final String[] LABELS = {FinalPlan.DELETE, FinalPlan.COMPRESS, FinalPlan.KEEP};
    /** Confidence needed to change a suggestion. */
    public static final double MIN_P = 0.8;
    /** Changes of the same kind (reason -> action) you must have made before the model may make one. */
    public static final int MIN_CORRECTIONS = 3;
    /** Weight of an example you set yourself, and of one you left as suggested and finalized. */
    public static final double EXPLICIT = 1.0, IMPLICIT = 0.3;
    /** At most this many examples are kept (oldest go first). */
    public static final int MAX_EXAMPLES = 5000;

    static final int EPOCHS = 30;
    static final double RATE = 0.2, L2 = 0.002;

    /** One file you decided on. */
    public static final class Example {
        public final String path, label, suggested, technique;
        public final double weight;
        public final String[] feats;
        Example(String path, String label, double weight, String suggested, String technique, String[] feats) {
            this.path = path; this.label = label; this.weight = weight; this.suggested = suggested; this.technique = technique; this.feats = feats;
        }
        /** You set an action other than the rules' suggestion. */
        public boolean correction() { return weight >= EXPLICIT && !label.equals(suggested); }
    }

    /** A prediction for one file: the action, how sure, and why in words; null action = leave the suggestion. */
    public static final class Prediction {
        public String action;
        public double p;
        public String why;
    }

    /** Gives the features of a plan entry (the app computes the file's tags). */
    public interface Features { String[] of(FinalPlan.Entry e); }

    private final LinkedHashMap<String, Example> examples = new LinkedHashMap<String, Example>();
    private Map<String, double[]> w;                 // weights per feature, one per label; null = to train
    private int version;

    /** Changes each time the examples change (the app re-applies what was learned when it changed). */
    public int version() { return version; }

    public int size() { return examples.size(); }

    public int corrections() {
        int n = 0;
        for (Example e : examples.values()) if (e.correction()) n++;
        return n;
    }

    public List<Example> examples() { return new ArrayList<Example>(examples.values()); }

    public void clear() { examples.clear(); w = null; version++; }

    /**
     * Keeps your action on a file. An implicit example (left as suggested at finalize) never replaces one you set
     * yourself. Labels other than delete / compress / keep, or a suggestion of keep, are ignored: the model only learns
     * about files the rules want to change.
     */
    public void record(String path, String label, double weight, String suggested, String technique, String[] feats) {
        if (path == null || path.indexOf('\t') >= 0 || path.indexOf('\n') >= 0 || feats == null) return;
        if (index(label) < 0 || index(suggested) < 0 || FinalPlan.KEEP.equals(suggested)) return;
        Example old = examples.get(path);
        if (old != null && weight < old.weight) return;
        if (old != null && old.label.equals(label) && old.weight == weight) return;
        examples.remove(path);
        examples.put(path, new Example(path, label, weight, suggested, technique == null ? "" : technique, feats));
        while (examples.size() > MAX_EXAMPLES) { Iterator<String> it = examples.keySet().iterator(); it.next(); it.remove(); }
        w = null;
        version++;
    }

    /** Forgets one file (it is gone). */
    public void forget(String path) { if (examples.remove(path) != null) { w = null; version++; } }

    // ------------------------------------------------------------------ features
    /** Tags that say nothing about what you want (sizes in pixels and bytes are covered by megapixels and MB). */
    private static final Set<String> SKIP = new java.util.HashSet<String>(Arrays.asList(Tags.SIZE_BYTES, Tags.WIDTH, Tags.HEIGHT,
            Tags.MIRAGE_LOOKED, Tags.VIDEO_LOOKED));

    /**
     * The features of a file: each known tag as "id=value" (numbers in ranges), each crossed with the suggested action and
     * with the reason, so the model learns both "you keep chat images with faces" and "you keep chat images with faces
     * when they are suggested as old memes".
     */
    public static String[] features(FinalPlan.Entry e, Tags.T t) {
        List<String> base = base(t);
        String sa = e.suggestedAction.substring(0, 1).toUpperCase(Locale.ROOT);
        String tech = "T:" + clean(e.reason());
        List<String> out = new ArrayList<String>(base.size() * 2 + 2);
        out.add(sa + "|");
        out.add(tech + "|");
        for (String b : base) { out.add(sa + "|" + b); out.add(tech + "|" + b); }
        return out.toArray(new String[0]);
    }

    static List<String> base(Tags.T t) {
        Set<String> out = new LinkedHashSet<String>();
        for (Tags.Entry e : t.all()) {
            if (!e.known || SKIP.contains(e.id)) continue;
            Tags.Type type = Tags.typeOf(e.id);
            if (type == Tags.Type.FLAG) {
                Boolean v = t.flagTag(e.id);
                if (v != null) out.add(e.id + "=" + (v ? "yes" : "no"));
            } else if (type == Tags.Type.NUMBER) {
                double v = t.numTag(e.id);
                if (v >= 0) out.add(e.id + "=" + bin(e.id, v));
            } else {
                String v = t.textTag(e.id);
                if (v == null) continue;
                if (Tags.MIRAGE_OBJECTS.equals(e.id) || Tags.MIRAGE_SCENE.equals(e.id)) {
                    for (String s : v.split(",")) if (!s.trim().isEmpty()) out.add(e.id + "=" + clean(s));
                } else out.add(e.id + "=" + clean(v));
            }
        }
        return new ArrayList<String>(out);
    }

    private static final Set<String> PERCENT = new java.util.HashSet<String>(Arrays.asList(Tags.BLUR, Tags.BRIGHTNESS, Tags.DARK_SHARE,
            Tags.GLARE_SHARE, Tags.GRAPHIC_SHARE, Tags.PAPER_SHARE, Tags.INK_SHARE, Tags.VIDEO_JUNK));

    /** A number as a range: scores 0..100 in fifths, the aesthetic score by whole points, the rest in doubling steps (1-2, 2-4...). */
    static String bin(String id, double v) {
        if (PERCENT.contains(id)) { int b = (int) Math.min(4, Math.floor(v / 20)); return (b * 20) + "-" + (b * 20 + 20); }
        if (Tags.AESTHETIC.equals(id)) { int b = (int) Math.floor(v); return b + "-" + (b + 1); }
        if (v < 1) return "0";
        int k = (int) Math.floor(Math.log(v) / Math.log(2));
        return (1L << k) + "-" + (1L << (k + 1));
    }

    static String clean(String s) {
        String c = s.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s|=]+", "_");
        return c.length() > 40 ? c.substring(0, 40) : c;
    }

    // ------------------------------------------------------------------ model
    static int index(String label) {
        for (int i = 0; i < LABELS.length; i++) if (LABELS[i].equals(label)) return i;
        return -1;
    }

    /** The labels a file may get: its suggestion and the milder ones it can have. */
    static boolean[] allowed(String suggested, boolean canCompress) {
        boolean[] ok = new boolean[3];
        ok[2] = true;
        if (FinalPlan.DELETE.equals(suggested)) { ok[0] = true; ok[1] = canCompress; }
        else if (FinalPlan.COMPRESS.equals(suggested)) ok[1] = true;
        return ok;
    }

    private double[] probs(String[] feats, boolean[] ok) {
        double[] z = new double[3];
        for (String f : feats) {
            double[] wf = w.get(f);
            if (wf != null) for (int k = 0; k < 3; k++) z[k] += wf[k];
        }
        double max = Double.NEGATIVE_INFINITY;
        for (int k = 0; k < 3; k++) if (ok[k]) max = Math.max(max, z[k]);
        double sum = 0;
        double[] p = new double[3];
        for (int k = 0; k < 3; k++) { p[k] = ok[k] ? Math.exp(z[k] - max) : 0; sum += p[k]; }
        for (int k = 0; k < 3; k++) p[k] /= sum;
        return p;
    }

    /** Trains from scratch on every example (stochastic gradient descent, fixed order seed: same examples, same model). */
    void train() {
        w = new HashMap<String, double[]>();
        List<Example> l = new ArrayList<Example>(examples.values());
        if (l.isEmpty()) return;
        Random rnd = new Random(42);
        for (int ep = 0; ep < EPOCHS; ep++) {
            Collections.shuffle(l, rnd);
            double rate = RATE / (1 + ep * 0.1);
            for (Example ex : l) {
                boolean[] ok = allowed(ex.suggested, true);
                int y = index(ex.label);
                if (!ok[y]) continue;
                for (String f : ex.feats) if (!w.containsKey(f)) w.put(f, new double[3]);
                double[] p = probs(ex.feats, ok);
                for (String f : ex.feats) {
                    double[] wf = w.get(f);
                    for (int k = 0; k < 3; k++) {
                        if (!ok[k]) continue;
                        double g = ((k == y ? 1 : 0) - p[k]) * ex.weight;
                        wf[k] += rate * (g - L2 * wf[k]);
                    }
                }
            }
        }
    }

    /** How many times you changed a file with this reason and suggestion to this action. */
    int corrections(String suggested, String technique, String label) {
        int n = 0;
        for (Example e : examples.values())
            if (e.correction() && e.suggested.equals(suggested) && e.technique.equals(technique) && e.label.equals(label)) n++;
        return n;
    }

    /**
     * What you would choose for this entry, or null to leave the rules' suggestion: only for files the rules suggest
     * deleting or compressing, only milder, only when confident and backed by enough changes of yours of that kind.
     */
    public Prediction predict(FinalPlan.Entry e, String[] feats) {
        if (FinalPlan.KEEP.equals(e.suggestedAction) || corrections() < MIN_CORRECTIONS) return null;
        if (w == null) train();
        boolean[] ok = allowed(e.suggestedAction, FinalPlan.possible(e, FinalPlan.COMPRESS));
        double[] p = probs(feats, ok);
        int best = 0;
        for (int k = 1; k < 3; k++) if (p[k] > p[best]) best = k;
        String label = LABELS[best];
        if (label.equals(e.suggestedAction) || p[best] < MIN_P) return null;
        int n = corrections(e.suggestedAction, e.reason(), label);
        if (n < MIN_CORRECTIONS) return null;
        Prediction out = new Prediction();
        out.action = label;
        out.p = p[best];
        out.why = why(feats, best, index(e.suggestedAction), n, e.reason(), label);
        return out;
    }

    /** In words: how many like it you changed, and the two tags that count most for it. */
    private String why(String[] feats, int to, int from, int n, String technique, String label) {
        List<String[]> top = new ArrayList<String[]>();
        Set<String> seen = new java.util.HashSet<String>();
        for (String f : feats) {
            int bar = f.indexOf('|');
            String b = f.substring(bar + 1);
            if (b.isEmpty()) continue;
            double[] wf = w.get(f);
            if (wf == null) continue;
            double c = wf[to] - wf[from];
            if (c > 0.05) top.add(new String[]{b, String.valueOf(c)});
        }
        Collections.sort(top, new java.util.Comparator<String[]>() {
            public int compare(String[] x, String[] y) { return Double.compare(Double.parseDouble(y[1]), Double.parseDouble(x[1])); }
        });
        StringBuilder s = new StringBuilder();
        s.append("You changed ").append(n).append(n == 1 ? " file" : " files").append(" like this (").append(technique).append(") to ")
                .append(FinalPlan.actionLabel(label).toLowerCase(Locale.ROOT));
        int k = 0;
        for (String[] t : top) {
            if (!seen.add(t[0])) continue;
            s.append(k == 0 ? "; most alike in " : ", ").append(describe(t[0]));
            if (++k == 2) break;
        }
        return s.toString();
    }

    /** A feature in words ("Source: wa_image"). */
    public static String describe(String base) {
        int eq = base.indexOf('=');
        if (eq < 0) return base;
        String id = base.substring(0, eq), v = base.substring(eq + 1).replace('_', ' ');
        Tags.Info info = null;
        for (Tags.Info i : Tags.list()) if (i.id.equals(id)) { info = i; break; }
        return (info == null ? id : info.label) + ": " + v;
    }

    // ------------------------------------------------------------------ saved form, one example a line:
    // label <TAB> weight <TAB> suggested <TAB> technique <TAB> path <TAB> features (space separated)
    public String toText() {
        StringBuilder b = new StringBuilder();
        for (Example e : examples.values()) {
            b.append(e.label).append('\t').append(e.weight).append('\t').append(e.suggested).append('\t').append(e.technique.replace('\t', ' '))
                    .append('\t').append(e.path).append('\t');
            for (int i = 0; i < e.feats.length; i++) b.append(i == 0 ? "" : " ").append(e.feats[i]);
            b.append('\n');
        }
        return b.toString();
    }

    public static Learner fromText(String s) {
        Learner l = new Learner();
        if (s == null) return l;
        for (String line : s.split("\n")) {
            String[] p = line.split("\t", -1);
            if (p.length != 6) continue;
            double weight;
            try { weight = Double.parseDouble(p[1]); } catch (NumberFormatException x) { continue; }
            l.record(p[4], p[0], weight, p[2], p[3], p[5].isEmpty() ? new String[0] : p[5].split(" "));
        }
        l.version = 0;
        return l;
    }
}
