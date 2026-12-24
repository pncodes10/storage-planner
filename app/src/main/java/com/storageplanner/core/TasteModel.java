package com.storageplanner.core;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The trained model: keep / compress / delete from a picture's tags, trained off the phone on pictures labelled with
 * "Train the model" (tools/learner-lab/train_model.py) and downloaded from this project's GitHub releases (model-N).
 * Multinomial logistic regression with a calibrated temperature; it decides only when it is at least `threshold`
 * sure. Never for pictures with people, favourites or ID documents (when it would delete), never outside the places
 * it was trained on, never over your own choices.
 *
 * Format 1 has the columns keep, compress, delete. Format 2 names its three columns on an "actions" line (the dataset
 * model: delete, compress, extra_compress); extra_compress ("keep it, small is enough") counts as compress in a plan,
 * which has no smaller-copy action yet.
 *
 * Format 3 (model 4 on) adds two lines. "owner yes": every picture here is yours, so owner=yes and owner_area=<area>
 * are added to its tags (the trainer adds them to the owner's own training pictures: where your taste differs from the
 * labellers', the model learns it openly). "protect": how sure (P(not delete)) it must be to spare a picture the rules
 * would delete; it never spares copies (exact duplicates, extra burst shots, sent copies), whose original stays.
 *
 * The file is checked when read: its own "check" lines must give the same answers here as in the trainer, else it is
 * refused (a damaged or mismatched file never changes a plan).
 */
public final class TasteModel {
    public static final String[] ACTIONS = {FinalPlan.KEEP, FinalPlan.COMPRESS, FinalPlan.DELETE};
    public static final String EXTRA_COMPRESS = TrainSet.EXTRA_COMPRESS;

    /** The pictures it was trained on, from its "d" lines (label, weight, tags, id or ""): what the phone trains on again (TasteTrainer). */
    public final java.util.List<String[]> data = new java.util.ArrayList<String[]>();
    /** Trained on this phone: how many of your reviewed pictures it learned from (0 = as published), and when. */
    public int phoneRows;
    public String phoneTrained = "";

    /** What each of the model's three columns means (format 1: ACTIONS; format 2: its "actions" line). */
    public String[] labels = ACTIONS.clone();

    public int version, examples;
    public String trained = "";
    /** threshold: least P(delete) to delete, and least P(answer) for other changes; protect: least P(not delete) to spare
     *  a rules' delete (format 1 and 2: the threshold). accuracy, rulesAccuracy: delete-or-keep right on your own
     *  labelled pictures (accuracyOf of them), the model and the rules. */
    public double temperature = 1, threshold = 0.9, protect = -1, accuracy, rulesAccuracy;
    public int accuracyOf;
    /** Add the owner tags (owner=yes, owner_area=<area>) to every picture: format 3's "owner yes". */
    public boolean owner;
    static final String[] COPIES = {"duplicate=yes", "burst_extra=yes", "sent_copy=yes"};
    public final java.util.Set<String> places = new java.util.HashSet<String>();
    final double[] bias = new double[3];
    final Map<String, double[]> weights = new HashMap<String, double[]>();

    /** A decision: the action, how sure (0..1), and the tags that pushed it most, in words. */
    public static final class Says {
        /** action: what it means for the plan (keep / compress / delete); label: the model's own answer (may be extra_compress). */
        public String action, label, why;
        /** p: how sure of its answer; pDelete: P(delete). */
        public double p, pDelete;
        /** Sure and safe enough to change a keep or compress suggestion to its answer (see decides). */
        public boolean decides;
        /** Sure enough to spare a picture the rules would delete: not a delete, P(not delete) >= protect, not a copy (see spares). */
        public boolean spares;
    }

    /** What the model says for each file it knows about, by path (run off the main thread: tags for every picture). */
    public static Map<String, Says> sayAll(TasteModel m, java.util.Collection<FileItem> files, Tags.Context ctx, long now) {
        Map<String, Says> out = new HashMap<String, Says>();
        for (FileItem f : files) {
            if (!m.places.contains(f.area) || !Tags.IMAGE.equals(Tags.kind(f))) continue;
            String[] tags = Learner.features(Tags.of(f, ctx, now));
            Says s = m.says(f, tags);
            if (s == null) continue;
            s.decides = m.decides(s, tags);
            s.spares = m.spares(s, tags);
            out.put(f.rel, s);
        }
        return out;
    }

    /** The tags the model reads: these, plus the owner tags when the file says "owner yes" (and they are not there yet). */
    public String[] withOwner(String[] tags) {
        if (!owner) return tags;
        String area = null;
        for (String t : tags) { if (t.equals("owner=yes")) return tags; if (area == null && t.startsWith("area=")) area = t.substring(5); }
        String[] out = java.util.Arrays.copyOf(tags, tags.length + (area == null ? 1 : 2));
        out[tags.length] = "owner=yes";
        if (area != null) out[tags.length + 1] = "owner_area=" + area;
        return out;
    }

    /** Probabilities of its three columns (labels) for these tags (unknown tags are ignored; owner tags added, see withOwner). */
    public double[] probs(String[] tags) {
        double[] z = bias.clone();
        for (String t : withOwner(tags)) { double[] v = weights.get(t); if (v != null) for (int k = 0; k < 3; k++) z[k] += v[k]; }
        double m = Double.NEGATIVE_INFINITY;
        for (int k = 0; k < 3; k++) { z[k] /= temperature; m = Math.max(m, z[k]); }
        double s = 0;
        for (int k = 0; k < 3; k++) { z[k] = Math.exp(z[k] - m); s += z[k]; }
        for (int k = 0; k < 3; k++) z[k] /= s;
        return z;
    }

    /** What the model says for a file (whatever its confidence); null when the file is not something it was trained on. */
    public Says says(FileItem f, String[] tags) {
        if (!places.contains(f.area) || !Tags.IMAGE.equals(Tags.kind(f))) return null;
        double[] p = probs(tags);
        int b = 0;
        for (int k = 1; k < 3; k++) if (p[k] > p[b]) b = k;
        Says s = new Says();
        s.action = action(b); s.label = labels[b]; s.p = p[b];
        for (int k = 0; k < 3; k++) if (FinalPlan.DELETE.equals(labels[k])) s.pDelete = p[k];
        s.why = String.format(Locale.US, "The trained model (version %d, from %d labelled pictures%s) says %s, %d%% sure", version, examples,
                phoneRows > 0 ? ", " + phoneRows + " of them reviewed by you on this phone" : "",
                word(labels[b]), Math.round(s.p * 100)) + because(withOwner(tags), b) + ".";
        return s;
    }

    /** What column k means for a plan: extra_compress is compress (the plan has no smaller-copy action). */
    public String action(int k) { return EXTRA_COMPRESS.equals(labels[k]) ? FinalPlan.COMPRESS : labels[k]; }

    /** A column's answer in words: "keep", "compress", "extra compress (small is enough)", "delete". */
    public static String word(String label) {
        if (EXTRA_COMPRESS.equals(label)) return "extra compress (small is enough)";
        return FinalPlan.actionLabel(label).toLowerCase(Locale.ROOT);
    }

    /** Whether the model may change a keep or compress suggestion to what it says: sure enough, and safe (a delete
     *  never for pictures with people, favourites or ID documents). A delete suggestion: see spares. */
    public boolean decides(Says s, String[] tags) {
        if (s == null || s.p < threshold) return false;
        if (FinalPlan.DELETE.equals(s.action)) for (String t : tags)
            if (t.equals("favourite=yes") || t.equals("id_document=yes") || (t.startsWith("faces=") && !t.equals("faces=0"))
                    || (t.startsWith("mirage_people=") && !t.equals("mirage_people=0"))) return false;
        return true;
    }

    /** Whether the model may spare a picture the rules would delete: it says keep it (compress or extra compress), is
     *  at least protect sure that it is not a delete, and the picture is not a copy (its original stays anyway). */
    public boolean spares(Says s, String[] tags) {
        if (s == null || FinalPlan.DELETE.equals(s.action) || 1 - s.pDelete < protectAt()) return false;
        for (String t : tags) for (String c : COPIES) if (t.equals(c)) return false;
        return true;
    }

    /** The protect threshold in use (format 1 and 2 have none: the threshold). */
    public double protectAt() { return protect > 0 ? protect : threshold; }

    /** "; mainly because of size_mb=0-1, area=wa_image": the two tags that pushed most toward the answer. */
    String because(String[] tags, int k) {
        String[] best = new String[2]; double[] bv = {0, 0};
        for (String t : tags) {
            double[] v = weights.get(t);
            if (v == null) continue;
            double x = v[k] - (v[0] + v[1] + v[2] - v[k]) / 2;
            if (x > bv[0]) { bv[1] = bv[0]; best[1] = best[0]; bv[0] = x; best[0] = t; }
            else if (x > bv[1]) { bv[1] = x; best[1] = t; }
        }
        if (best[0] == null) return "";
        return "; mainly because of " + best[0] + (best[1] != null ? ", " + best[1] : "");
    }

    /** "area=wa_image (+2.1), size_mb=0-1 (+1.4)": the n tags pushing most toward (or, toward=false, against) action k. */
    public String pushes(String[] tags, int k, boolean toward, int n) {
        java.util.List<Object[]> l = new java.util.ArrayList<Object[]>();
        for (String t : tags) {
            double[] v = weights.get(t);
            if (v == null) continue;
            double x = (v[k] - (v[0] + v[1] + v[2] - v[k]) / 2) / temperature;
            if (toward ? x > 0.01 : x < -0.01) l.add(new Object[] {t, x});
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
        boolean format = false, hasBias = false, named = false;
        String fmt = "";
        java.util.List<String[]> checks = new java.util.ArrayList<String[]>();
        for (String ln : text.split("\n")) {
            String[] p = ln.split("\t");
            if (p.length < 2) continue;
            switch (p[0]) {
                case "format":
                    if (!p[1].equals("1") && !p[1].equals("2") && !p[1].equals("3")) throw new Exception("format " + p[1] + " is newer than this app");
                    format = true; fmt = p[1]; break;
                case "actions": {
                    String[] a = p[1].split(",");
                    if (a.length != 3) throw new Exception("needs three actions");
                    for (String x : a) if (!TrainSet.isLabel(x)) throw new Exception("unknown action " + x);
                    m.labels = a; named = true;
                    break;
                }
                case "version": m.version = Integer.parseInt(p[1]); break;
                case "trained": m.trained = p[1]; break;
                case "examples": m.examples = Integer.parseInt(p[1]); break;
                case "places": for (String s : p[1].split(",")) if (!s.isEmpty()) m.places.add(s); break;
                case "temperature": m.temperature = Double.parseDouble(p[1]); break;
                case "threshold": m.threshold = Double.parseDouble(p[1]); break;
                case "protect": m.protect = Double.parseDouble(p[1]); break;
                case "owner": m.owner = "yes".equals(p[1]); break;
                case "accuracy":
                    m.accuracy = Double.parseDouble(p[1]);
                    if (p.length > 2) m.rulesAccuracy = Double.parseDouble(p[2]);
                    if (p.length > 3) m.accuracyOf = Integer.parseInt(p[3]);
                    break;
                case "bias": for (int k = 0; k < 3; k++) m.bias[k] = Double.parseDouble(p[1 + k]); hasBias = true; break;
                case "w":
                    if (p.length < 5) throw new Exception("bad weight line");
                    m.weights.put(p[1], new double[] {Double.parseDouble(p[2]), Double.parseDouble(p[3]), Double.parseDouble(p[4])});
                    break;
                case "check": if (p.length >= 5) checks.add(p); break;
                case "d": if (p.length >= 4 && TrainSet.isLabel(p[1])) m.data.add(new String[] {p[1], p[2], p[3], p.length > 4 ? p[4] : ""}); break;
                case "phone": m.phoneRows = Integer.parseInt(p[1]); if (p.length > 2) m.phoneTrained = p[2]; break;
                default: break;                                  // lines a later trainer adds are ignored
            }
        }
        if (!format || !hasBias || m.version <= 0) throw new Exception("not a model file");
        if (!fmt.equals("1") && !named) throw new Exception("format " + fmt + " without its actions");
        if (fmt.equals("1")) m.labels = ACTIONS.clone();
        if (!fmt.equals("3")) { m.owner = false; m.protect = -1; }
        if (m.protect > 1) throw new Exception("bad settings");
        if (!(m.temperature > 0) || !(m.threshold > 0.34 && m.threshold <= 1)) throw new Exception("bad settings");
        if (checks.isEmpty()) throw new Exception("no check lines");
        for (String[] c : checks) {
            double[] p = m.probs(c[4].split(" "));
            for (int k = 0; k < 3; k++)
                if (Math.abs(p[k] - Double.parseDouble(c[1 + k])) > 0.002) throw new Exception("its check answers do not match");
        }
        return m;
    }

    public int size() { return weights.size(); }
}
