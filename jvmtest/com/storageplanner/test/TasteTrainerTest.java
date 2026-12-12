package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The phone's trainer (core/TasteTrainer) on the shipped model's own data (its "d" lines), with the owner's phone labels
 * (dataset/train/test.csv) standing in for the pictures they reviewed: it trains, the file it writes reads back with
 * matching check answers and keeps the starting data, too few reviewed pictures are refused, and a gate that the new
 * model cannot pass leaves no file. Prints the time it takes.
 * usage: TasteTrainerTest [models/taste-model.tsv] [dataset/train/test.csv]
 */
public final class TasteTrainerTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    public static void main(String[] a) throws Exception {
        File mf = new File(a.length > 0 ? a[0] : "models/taste-model.tsv"), tf = new File(a.length > 1 ? a[1] : "dataset/train/test.csv");
        if (!mf.isFile() || !tf.isFile()) { System.out.println("(no model or test file: skipped)"); return; }
        TasteModel pub = TasteModel.parse(new String(Files.readAllBytes(mf.toPath()), StandardCharsets.UTF_8));
        check("the shipped model carries its training data", pub.data.size() > 1000);
        List<TasteTrainer.Row> base = TasteTrainer.base(pub);
        List<TasteTrainer.Row> mine = new ArrayList<TasteTrainer.Row>();
        List<String> lines = Files.readAllLines(tf.toPath(), StandardCharsets.UTF_8);
        for (String ln : lines.subList(1, lines.size())) {
            String[] p = csv(ln);
            mine.add(new TasteTrainer.Row(p[5], 1.0, p[8].split(" "), true));
        }

        List<TasteTrainer.Row> few = new ArrayList<TasteTrainer.Row>(base); few.addAll(mine.subList(0, 5));
        TasteTrainer.Result r0 = TasteTrainer.train(few, pub, pub.version, "2026-12-12", null);
        check("too few reviewed pictures: no training", r0.text == null && r0.why.contains("at least"));

        List<TasteTrainer.Row> all = new ArrayList<TasteTrainer.Row>(base); all.addAll(mine);
        long t0 = System.currentTimeMillis();
        TasteTrainer.Result r = TasteTrainer.train(all, pub, pub.version, "2026-12-12", null);
        long ms = System.currentTimeMillis() - t0;
        System.out.printf("trained on %d pictures (%d yours) in %d ms: L2 %s, temperature %.1f, threshold %.2f, cross-validated %.1f%%;%n"
                + "  on your pictures: new %.1f%%, published %.1f%%; deletes %d, right %d -> %s%n",
                r.rows, r.mine, ms, r.l2, r.temperature, r.threshold, 100 * r.cvAccuracy, 100 * r.mineNew, 100 * r.mineOld,
                r.mineDeletes, r.mineDeletesRight, r.better ? "better: replaces it" : "kept the published model (" + r.why + ")");
        check("counts", r.rows == base.size() + mine.size() && r.mine == mine.size());
        check("learns something", r.cvAccuracy > 0.6 && r.mineNew > 0.6);
        if (r.better) {
            TasteModel m = TasteModel.parse(r.text);
            check("its file reads back, check answers match", m.version == pub.version && m.phoneRows == mine.size() && m.labels[2].equals(TrainSet.EXTRA_COMPRESS));
            check("it keeps the starting data, not your pictures", m.data.size() == pub.data.size());
            check("its reason says it was trained on this phone", m.says(pic(), new String[] {"area=camera"}) == null || m.says(pic(), new String[] {"area=camera"}).why.contains("reviewed by you"));
        } else check("not better: no file", r.text == null && r.why != null);
        // a gate it cannot pass: your pictures all say the opposite of what it learns
        List<TasteTrainer.Row> odd = new ArrayList<TasteTrainer.Row>(base);
        for (TasteTrainer.Row x : mine) odd.add(new TasteTrainer.Row(FinalPlan.DELETE.equals(x.label) ? FinalPlan.COMPRESS : FinalPlan.DELETE, 0.05, x.tags, true));
        TasteTrainer.Result ro = TasteTrainer.train(odd, pub, pub.version, "2026-12-12", null);
        check("worse on your pictures: the published model stays", !ro.better && ro.text == null);

        System.out.println("TasteTrainerTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static FileItem pic() { FileItem f = new FileItem("DCIM/Camera/IMG_1.jpg", "/sd/DCIM/Camera/IMG_1.jpg", 1000000, 0); f.area = "camera"; f.type = "jpeg"; return f; }

    /** One CSV line (quoted fields with commas). */
    static String[] csv(String ln) {
        List<String> out = new ArrayList<String>(); StringBuilder b = new StringBuilder(); boolean q = false;
        for (int i = 0; i < ln.length(); i++) {
            char c = ln.charAt(i);
            if (c == '"') { if (q && i + 1 < ln.length() && ln.charAt(i + 1) == '"') { b.append('"'); i++; } else q = !q; }
            else if (c == ',' && !q) { out.add(b.toString()); b.setLength(0); }
            else b.append(c);
        }
        out.add(b.toString());
        return out.toArray(new String[0]);
    }
}
