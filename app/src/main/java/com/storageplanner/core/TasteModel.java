package com.storageplanner.core;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The trained model: what you would do with a picture, from its tags. Multinomial logistic regression over one-hot tags
 * (Features). The base is trained on a computer (tools/learner-lab/train_dataset_model.py) and downloaded from this
 * project's GitHub releases (model-N); the phone goes on from its weights with your own choices (TasteTrainer). It has a say
 * only where it is over SURE sure whether to delete, only in the places it was trained on, never over your own choices, and
 * within ModelLimits.
 *
 * Its columns are named on the "actions" line (delete, compress and extra_compress: "keep it, small is enough"). There is
 * no column for keep: your "keep" counts as compress, so its answer is delete or not. A file may have a keep column later.
 *
 * Format 4 (model 5 on): the weights are all there is; the owner tags, the temperature, the thresholds and the training
 * pictures of formats 1 to 3 are gone. The file is checked when read: its own "check" lines must give the same answers here
 * as in the trainer, else it is refused (a damaged or mismatched file never changes a plan).
 */
public final class TasteModel {
    /** How sure whether to delete or not it must be (more than this) before its answer changes a suggestion. */
    public static final double SURE = 0.90;
    public static final int FORMAT = 4;
    public static final String EXTRA_COMPRESS = TrainSet.EXTRA_COMPRESS;

    /** What each column means. */
    public String[] labels;
    public int version, examples;
    public String trained = "";
    /** Right on delete or not on the owner's test labels (accuracyOf of them): the model and the rules. */
    public double accuracy, rulesAccuracy;
    public int accuracyOf;
    /** Trained on this phone: from how many of your choices (0 = as published), when, and its last comparison: of
     *  comparedOf of your choices it had not seen, right by this model and by the one before. */
    public int phoneRows, right, rightBefore, comparedOf;
    public String phoneTrained = "";
    public final java.util.Set<String> places = new java.util.TreeSet<String>();
    double[] bias;
    final Map<String, double[]> weights = new HashMap<String, double[]>();

    /** An answer for one file. */
    public static final class Says {
        /** label: delete, or the likeliest of its other columns when it is not one; action: what that means for the plan. */
        public String action, label, why;
        /** p: how sure of that column; pDelete: how sure that it is a delete. */
        public double p, pDelete;
        /** From the file's tags, for ModelLimits: a copy whose original stays; a picture that is never deleted. */
        public boolean copy, guarded;
        /** The model that said it (SureCount). */
        public TasteModel from;

        /** Its answer to "delete or not": more likely a delete than everything else together. */
        public boolean delete() { return pDelete > 0.5; }
        /** Sure enough whether to delete it, either way. */
        public boolean sure() { return Math.max(pDelete, 1 - pDelete) > SURE; }
    }

    /** What the model says for each file it knows about, by path (run off the main thread: tags for every picture). */
    public static Map<String, Says> sayAll(TasteModel m, java.util.Collection<FileItem> files, Tags.Context ctx, long now) {
        Map<String, Says> out = new HashMap<String, Says>();
        for (FileItem f : files) {
            if (!m.places.contains(f.area) || !Tags.IMAGE.equals(Tags.kind(f))) continue;
            Says s = m.says(f, Features.of(Tags.of(f, ctx, now)));
            if (s != null) out.put(f.rel, s);
        }
        return out;
    }

    /** Probabilities of its columns (labels) for these tags; tags it does not know are ignored. */
    public double[] probs(String[] tags) {
        double[] z = bias.clone();
        for (String t : tags) { double[] v = weights.get(t); if (v != null) for (int k = 0; k < z.length; k++) z[k] += v[k]; }
        double m = Double.NEGATIVE_INFINITY, s = 0;
        for (double x : z) m = Math.max(m, x);
        for (int k = 0; k < z.length; k++) { z[k] = Math.exp(z[k] - m); s += z[k]; }
        for (int k = 0; k < z.length; k++) z[k] /= s;
        return z;
    }

    /** What the model says for a file (however sure); null when the file is not something it was trained on. */
    public Says says(FileItem f, String[] tags) {
        if (!places.contains(f.area) || !Tags.IMAGE.equals(Tags.kind(f))) return null;
        double[] p = probs(tags);
        int d = column(FinalPlan.DELETE), b = d;
        if (p[d] <= 0.5) { b = d == 0 ? 1 : 0; for (int k = 0; k < p.length; k++) if (k != d && p[k] > p[b]) b = k; }
        Says s = new Says();
        s.from = this; s.action = action(b); s.label = labels[b]; s.p = p[b]; s.pDelete = p[d];
        for (String t : tags) {
            if (t.equals("duplicate=yes") || t.equals("burst_extra=yes") || t.equals("sent_copy=yes")) s.copy = true;
            if (t.equals("favourite=yes") || t.equals("id_document=yes") || t.equals("category=people") || t.startsWith("faces=") && !t.equals("faces=0")
                    || t.startsWith("mirage_people=") && !t.equals("mirage_people=0")) s.guarded = true;
        }
        s.why = String.format(Locale.US, "The trained model (version %d%s) is %d%% sure %s", version,
                phoneRows > 0 ? ", trained on this phone with " + phoneRows + " of your choices" : "", Math.min(99, Math.round(100 * Math.max(s.pDelete, 1 - s.pDelete))),
                s.delete() ? "you would delete it" : "you would not delete it") + because(tags, s.delete()) + ".";
        return s;
    }

    /** The column of a label: its own, else (keep, extra_compress without one) compress; -1 for none. */
    int column(String label) {
        for (int k = 0; k < labels.length; k++) if (labels[k].equals(label)) return k;
        return FinalPlan.COMPRESS.equals(label) || !TrainSet.isLabel(label) ? -1 : FinalPlan.DELETE.equals(label) ? -1 : column(FinalPlan.COMPRESS);
    }

    /** Its answer to "delete or not" for these tags, as Says.delete. */
    public boolean deletes(String[] tags) { return probs(tags)[column(FinalPlan.DELETE)] > 0.5; }

    /** What column k means for a plan: extra_compress is compress (the plan has no smaller-copy action). */
    public String action(int k) { return EXTRA_COMPRESS.equals(labels[k]) ? FinalPlan.COMPRESS : labels[k]; }

    /** A column's answer in words: "keep", "compress", "extra compress (small is enough)", "delete". */
    public static String word(String label) {
        if (EXTRA_COMPRESS.equals(label)) return "extra compress (small is enough)";
        return FinalPlan.actionLabel(label).toLowerCase(Locale.ROOT);
    }

    /** How far a tag pushes toward delete (negative: away from it). */
    private double toDelete(double[] v) {
        int d = column(FinalPlan.DELETE);
        double rest = 0;
        for (int k = 0; k < v.length; k++) if (k != d) rest += v[k];
        return v[d] - rest / (v.length - 1);
    }

    /** "; mainly because of size_mb=0-1, area=wa_image": the two tags that pushed most toward delete, or away from it. */
    private String because(String[] tags, boolean delete) {
        String[] best = new String[2]; double[] bv = {0, 0};
        for (String t : tags) {
            double[] v = weights.get(t);
            if (v == null) continue;
            double x = delete ? toDelete(v) : -toDelete(v);
            if (x > bv[0]) { bv[1] = bv[0]; best[1] = best[0]; bv[0] = x; best[0] = t; }
            else if (x > bv[1]) { bv[1] = x; best[1] = t; }
        }
        return best[0] == null ? "" : "; mainly because of " + best[0] + (best[1] != null ? ", " + best[1] : "");
    }

    /** "area=wa_image (+2.1), size_mb=0-1 (+1.4)": the n tags pushing most toward delete (or, delete=false, away from it). */
    public String pushes(String[] tags, boolean delete, int n) {
        java.util.List<Object[]> l = new java.util.ArrayList<Object[]>();
        for (String t : tags) {
            double[] v = weights.get(t);
            if (v == null) continue;
            double x = toDelete(v);
            if (delete ? x > 0.01 : x < -0.01) l.add(new Object[] {t, x});
        }
        java.util.Collections.sort(l, new java.util.Comparator<Object[]>() {
            public int compare(Object[] a, Object[] b) { return Double.compare(Math.abs((Double) b[1]), Math.abs((Double) a[1])); }
        });
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(n, l.size()); i++)
            b.append(i == 0 ? "" : ", ").append(l.get(i)[0]).append(String.format(Locale.US, " (%+.2f)", (Double) l.get(i)[1]));
        return b.length() == 0 ? "nothing" : b.toString();
    }

    // ------------------------------------------------------------------ the file

    /** Reads a model file; throws with the reason when it is not a usable model. */
    public static TasteModel parse(String text) throws Exception {
        if (text == null || text.isEmpty()) throw new Exception("empty");
        TasteModel m = new TasteModel();
        boolean format = false;
        java.util.List<String[]> checks = new java.util.ArrayList<String[]>();
        for (String ln : text.split("\n")) {
            String[] p = ln.split("\t");
            if (p.length < 2) continue;
            switch (p[0]) {
                case "format": {
                    int v;
                    try { v = Integer.parseInt(p[1]); } catch (NumberFormatException e) { throw new Exception("not a model file"); }
                    if (v != FORMAT) throw new Exception("format " + v + " is " + (v < FORMAT ? "of an older app" : "newer than this app"));
                    format = true;
                    break;
                }
                case "actions": {
                    String[] a = p[1].split(",");
                    for (String x : a) if (!TrainSet.isLabel(x)) throw new Exception("unknown action " + x);
                    if (new java.util.HashSet<String>(java.util.Arrays.asList(a)).size() != a.length) throw new Exception("an action twice");
                    m.labels = a;
                    if (m.column(FinalPlan.DELETE) < 0 || m.column(FinalPlan.COMPRESS) < 0) throw new Exception("needs delete and compress");
                    break;
                }
                case "version": m.version = Integer.parseInt(p[1]); break;
                case "trained": m.trained = p[1]; break;
                case "examples": m.examples = Integer.parseInt(p[1]); break;
                case "places": for (String s : p[1].split(",")) if (!s.isEmpty()) m.places.add(s); break;
                case "accuracy":
                    m.accuracy = number(p[1]);
                    if (p.length > 2) m.rulesAccuracy = number(p[2]);
                    if (p.length > 3) m.accuracyOf = Integer.parseInt(p[3]);
                    break;
                case "bias": m.bias = numbers(p, 1); break;
                case "w": m.weights.put(p[1], numbers(p, 2)); break;
                case "check": checks.add(p); break;
                case "phone":
                    m.phoneRows = Integer.parseInt(p[1]); m.phoneTrained = p[2];
                    m.right = Integer.parseInt(p[3]); m.rightBefore = Integer.parseInt(p[4]); m.comparedOf = Integer.parseInt(p[5]);
                    break;
                default: break;                                  // lines a later trainer adds are ignored
            }
        }
        if (!format || m.labels == null || m.bias == null || m.version <= 0) throw new Exception("not a model file");
        int n = m.labels.length;
        if (m.bias.length != n) throw new Exception("bad bias line");
        for (double[] v : m.weights.values()) if (v.length != n) throw new Exception("bad weight line");
        if (checks.isEmpty()) throw new Exception("no check lines");
        for (String[] c : checks) {
            if (c.length != n + 2) throw new Exception("bad check line");
            double[] p = m.probs(c[n + 1].split(" "));
            for (int k = 0; k < n; k++) if (!(Math.abs(p[k] - number(c[1 + k])) <= 0.002)) throw new Exception("its check answers do not match");
        }
        return m;
    }

    private static double number(String s) throws Exception {
        double v = Double.parseDouble(s);
        if (Double.isNaN(v) || Double.isInfinite(v)) throw new Exception("a number is missing");
        return v;
    }

    private static double[] numbers(String[] p, int from) throws Exception {
        double[] v = new double[p.length - from];
        for (int k = 0; k < v.length; k++) v[k] = number(p[from + k]);
        return v;
    }

    /** The file; checks: tags of a few pictures, whose answers the reader compares. */
    public String toText(java.util.List<String[]> checks) {
        StringBuilder s = new StringBuilder("format\t" + FORMAT + "\nactions\t");
        for (int k = 0; k < labels.length; k++) s.append(k == 0 ? "" : ",").append(labels[k]);
        s.append("\nversion\t").append(version).append("\ntrained\t").append(trained).append("\nexamples\t").append(examples).append("\nplaces\t");
        String sep = "";
        for (String p : places) { s.append(sep).append(p); sep = ","; }
        s.append(String.format(Locale.US, "\naccuracy\t%.3f\t%.3f\t%d\n", accuracy, rulesAccuracy, accuracyOf));
        if (phoneRows > 0) s.append("phone\t").append(phoneRows).append('\t').append(phoneTrained).append('\t').append(right).append('\t').append(rightBefore).append('\t').append(comparedOf).append('\n');
        s.append("bias").append(join(bias)).append('\n');
        for (String t : new java.util.TreeSet<String>(weights.keySet())) s.append("w\t").append(t).append(join(weights.get(t))).append('\n');
        for (String[] c : checks) s.append("check").append(join(probs(c))).append('\t').append(TrainSet.join(c)).append('\n');
        return s.toString();
    }

    private static String join(double[] v) { StringBuilder b = new StringBuilder(); for (double x : v) b.append(String.format(Locale.US, "\t%.6f", x)); return b.toString(); }

    public int size() { return weights.size(); }
}
