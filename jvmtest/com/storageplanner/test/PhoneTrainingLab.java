package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Chooses the settings of the training on the phone (TasteTrainer.PULL, EPOCHS, RATE) on a computer. The base has only
 * the Drive pictures (v1, v2); the owner's 172 labels (dataset/train/phone.csv) are the user. 5-fold cross-validation,
 * 10 times: trained from the base on four fifths of them, judged on the last fifth. Never on the 333 test labels.
 *
 * usage: PhoneTrainingLab BASE.tsv dataset/train/phone.csv
 *   BASE.tsv: train_dataset_model.py BASE.tsv dataset/train/test.csv dataset/train/v1.csv dataset/train/v2.csv
 * Not part of the app.
 */
public final class PhoneTrainingLab {
    static final double[] PULLS = {0, 0.05, 0.1, 0.2, 0.5, 1, 2}, RATES = {0.005, 0.01, 0.02, 0.05};
    static final int[] PASSES = {10, 30, 60};

    /** The rows of a labels CSV (dataset/train), as the app would keep them: one category, your labels. */
    public static List<Dataset.Row> rows(File csv) throws Exception {
        List<Dataset.Row> out = new ArrayList<Dataset.Row>();
        List<String> lines = Files.readAllLines(csv.toPath(), StandardCharsets.UTF_8), head = split(lines.get(0));
        for (String ln : lines.subList(1, lines.size())) {
            List<String> p = split(ln);
            out.add(new Dataset.Row(p.get(head.indexOf("id")), p.get(head.indexOf("place")), p.get(head.indexOf("file_type")), Long.parseLong(p.get(head.indexOf("size_kb"))),
                    p.get(head.indexOf("label")), Dataset.LABEL, p.get(head.indexOf("rules_action")), p.get(head.indexOf("rules_reason")), "", "",
                    OneCategory.of(p.get(head.indexOf("tags")).split(" ")), 0));
        }
        return out;
    }

    static List<String> split(String ln) {
        List<String> out = new ArrayList<String>();
        StringBuilder b = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < ln.length(); i++) {
            char c = ln.charAt(i);
            if (q) { if (c != '"') b.append(c); else if (i + 1 < ln.length() && ln.charAt(i + 1) == '"') { b.append('"'); i++; } else q = false; }
            else if (c == '"') q = true;
            else if (c == ',') { out.add(b.toString()); b.setLength(0); }
            else b.append(c);
        }
        out.add(b.toString());
        return out;
    }

    public static void main(String[] a) throws Exception {
        final TasteModel base = TasteModel.parse(new String(Files.readAllBytes(new File(a[0]).toPath()), StandardCharsets.UTF_8));
        final List<Dataset.Row> all = rows(new File(a[1]));
        System.out.printf("base: %d pictures, %d tags; the user: %d labels%n", base.examples, base.size(), all.size());
        System.out.println("the base alone: " + judge(base, all, -1, 0, 0));
        List<double[]> grid = new ArrayList<double[]>();
        for (int e : PASSES) for (double r : RATES) for (double p : PULLS) grid.add(new double[] {p, e, r});
        List<String> said = Collections.synchronizedList(new ArrayList<String>());
        grid.parallelStream().forEach(g -> { try { said.add(judge(base, all, g[0], (int) g[1], g[2]) + "  pull " + g[0] + ", " + (int) g[1] + " passes, step " + g[2]); } catch (Exception e) { throw new RuntimeException(e); } });
        Collections.sort(said);
        for (String s : said) System.out.println(s);
    }

    /** "log-loss (delete or not), its error over the folds, right, sure and right among those"; pull below 0: the base as it is. */
    static String judge(TasteModel base, List<Dataset.Row> all, double pull, int epochs, double rate) {
        List<Double> loss = new ArrayList<Double>();
        int n = 0, right = 0, sure = 0, sureRight = 0;
        for (int rep = 0; rep < 10; rep++) {
            List<Dataset.Row> l = new ArrayList<Dataset.Row>(all);
            Collections.shuffle(l, new Random(100 + rep));
            for (int f = 0; f < 5; f++) {
                List<Dataset.Row> tr = new ArrayList<Dataset.Row>(), te = new ArrayList<Dataset.Row>();
                for (int i = 0; i < l.size(); i++) (i % 5 == f ? te : tr).add(l.get(i));
                TasteModel m = pull < 0 ? base : TasteTrainer.train(base, tr, "", pull, epochs, rate);
                double s = 0;
                for (Dataset.Row r : te) {
                    double p = m.probs(r.tags)[0];
                    s -= Math.log(Math.max(1e-12, r.delete() ? p : 1 - p));
                    boolean ok = m.deletes(r.tags) == r.delete();
                    n++; if (ok) right++;
                    if (Math.max(p, 1 - p) > TasteModel.SURE) { sure++; if (ok) sureRight++; }
                }
                loss.add(s / te.size());
            }
        }
        double mean = 0, var = 0;
        for (double x : loss) mean += x / loss.size();
        for (double x : loss) var += (x - mean) * (x - mean) / (loss.size() - 1);
        return String.format(java.util.Locale.US, "log-loss %.4f (+-%.4f), right %.1f%%, sure on %.0f%% and right on %.1f%% of those", mean, Math.sqrt(var / loss.size()),
                100.0 * right / n, 100.0 * sure / n, sure == 0 ? 0 : 100.0 * sureRight / sure);
    }
}
