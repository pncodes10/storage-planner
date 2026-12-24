package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * Training on the phone (core/TasteTrainer) from the shipped model: a user whose taste is a clear rule is learned within
 * one round, a round whose model is no better changes nothing, the last one is taken whatever it scores, a new base starts
 * again from its own weights, a place joins at 30 rows, and the model used is the one compared and the one saved.
 * usage: TasteTrainerTest [models/taste-model.tsv] [dataset/train/phone.csv]
 */
public final class TasteTrainerTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    /** Pictures of a user who deletes graphics and keeps everything else (delete: when to delete). */
    static List<Dataset.Row> user(int n, int seed, String place, int kind) {
        Random r = new Random(seed);
        List<Dataset.Row> l = new ArrayList<Dataset.Row>();
        String[] cats = {"photo", "people", "graphic", "document", "greeting"}, sizes = {"0", "1-2", "2-4", "4-8"};
        for (int i = 0; i < n; i++) {
            String c = cats[r.nextInt(cats.length)], z = sizes[r.nextInt(sizes.length)];
            boolean del = kind == 0 ? c.equals("photo") : kind == 1 ? r.nextBoolean() : c.equals("greeting");
            l.add(new Dataset.Row(place + "/" + seed + "-" + i, place, "jpeg", 10, del ? "delete" : r.nextInt(3) == 0 ? "extra_compress" : r.nextBoolean() ? "keep" : "compress", Dataset.YOU, "keep", "", "", "",
                    new String[] {"kind=image", "area=" + place, "category=" + c, "size_mb=" + z, "faces=" + (c.equals("people") ? "1-2" : "0"), "age_days=8-16", "taste=mine", "mirage_objects=thing" + i}, i));
        }
        return l;
    }

    static int right(TasteModel m, List<Dataset.Row> l) { int n = 0; for (Dataset.Row r : l) if (m.deletes(r.tags) == r.delete()) n++; return n; }

    public static void main(String[] a) throws Exception {
        File mf = new File(a.length > 0 ? a[0] : "models/taste-model.tsv"), pf = new File(a.length > 1 ? a[1] : "dataset/train/phone.csv");
        String baseText = new String(Files.readAllBytes(mf.toPath()), StandardCharsets.UTF_8);
        TasteModel base = TasteModel.parse(baseText);
        List<Dataset.Row> none = new ArrayList<Dataset.Row>();

        // ---- a round
        List<Dataset.Row> fresh = user(200, 1, "camera", 0), later = user(400, 2, "camera", 0);
        long t0 = System.currentTimeMillis();
        TasteTrainer.Result r = TasteTrainer.round(base, base, none, fresh, false, "2026-12-24", new Random(5));
        long ms = System.currentTimeMillis() - t0;
        check("200 choices: 160 to learn from, 40 held back, none in both", r.learned.size() == 160 && r.held.size() == 40 && r.of == 40 && Collections.disjoint(r.learned, r.held));
        check("a clear taste is learned: better, so used", r.model != null && r.right > r.before && !r.last);
        check("the numbers are the comparison's", r.right == right(r.model, r.held) && r.before == right(base, r.held));
        check("and it holds for pictures it never saw", right(r.model, later) > right(base, later) + 40);
        check("in words, without a count of sure answers (SureCount does that)", r.numbers().contains("held-back") && !r.numbers().contains("sure"));
        check("the file is the model that was compared", TasteModel.parse(r.text).toText(new ArrayList<String[]>()).equals(r.model.toText(new ArrayList<String[]>())) && r.text.startsWith("format\t4\n"));
        check("it says where it comes from", r.model.phoneRows == 160 && r.model.version == base.version && r.model.phoneTrained.equals("2026-12-24") && r.model.right == r.right && r.model.rightBefore == r.before && r.model.comparedOf == 40);
        check("the base is not touched", base.toText(new ArrayList<String[]>()).equals(TasteModel.parse(baseText).toText(new ArrayList<String[]>())));
        check("a tag the base does not know is learned; single words and dates are not", !r.text.contains("mirage_objects=") && !r.text.contains("age_days=") && r.text.contains("w\ttaste=mine"));

        // ---- not better: nothing changes; the last round is taken all the same
        List<Dataset.Row> noise = user(200, 3, "camera", 1);
        TasteTrainer.Result again = TasteTrainer.round(base, r.model, r.learned, user(200, 4, "camera", 0), false, "d", new Random(5));
        int kept = 0, same = 0;
        for (int seed = 0; seed < 6; seed++) {
            TasteTrainer.Result x = TasteTrainer.round(base, r.model, none, noise, false, "d", new Random(seed));
            if (x.right <= x.before) { kept++; if (x.model == null && x.text == null) same++; }
        }
        check("as good or worse: the model in use stays", kept > 0 && kept == same && (again.model == null) == (again.right <= again.before));
        TasteTrainer.Result last = TasteTrainer.round(base, r.model, none, user(400, 6, "camera", 1), true, "d", new Random(5));
        check("the last round is taken whatever it scores", last.model != null && last.last && last.held.size() == 80 && last.learned.size() == 320);

        // ---- one way to look at it: the same rows and the same shuffle give the same model
        check("the same rows give the same model", TasteTrainer.round(base, base, none, fresh, false, "2026-12-24", new Random(5)).text.equals(r.text));

        // ---- a new base
        check("a first base, fewer than 200 learned rows: used bare", TasteTrainer.newBase(base, null, user(199, 7, "camera", 0), none, "d", new Random(1)) == null);
        TasteTrainer.Result first = TasteTrainer.newBase(base, null, user(300, 7, "camera", 0), none, "d", new Random(1));
        check("a first base with 300 learned rows: trained at once, a fifth held back", first.model != null && first.held.size() == 60 && first.learned.size() == 240);
        TasteModel newer = TasteModel.parse(baseText.replace("\nversion\t5\n", "\nversion\t6\n"));
        TasteTrainer.Result over = TasteTrainer.newBase(newer, r.model, r.learned, r.held, "d", new Random(1));
        check("a newer base with a model trained here: trained from the new base, as good is enough", over.model != null && over.right >= over.before && over.model.version == 6);
        TasteModel stubborn = TasteModel.parse("format\t4\nactions\tdelete,compress,extra_compress\nversion\t6\nplaces\tcamera\nbias\t-60\t0\t0\ncheck\t0\t0.5\t0.5\tx=y\n");
        TasteTrainer.Result worse = TasteTrainer.newBase(stubborn, r.model, r.learned, r.held, "d", new Random(1));
        check("worse than the one in use: that one stays", worse.model == null && worse.right < worse.before);

        // ---- places
        TasteTrainer.Result few = TasteTrainer.round(base, base, user(29, 8, "download", 0), fresh, true, "d", new Random(5)), many = TasteTrainer.round(base, base, user(30, 8, "download", 0), fresh, true, "d", new Random(5));
        check("a place it was not trained on joins at 30 rows", !base.places.contains("download") && !few.model.places.contains("download") && many.model.places.contains("download") && many.model.places.containsAll(base.places));

        // ---- the owner's labels, on the model that already learned from them: it must not get worse on them
        if (pf.isFile()) {
            List<Dataset.Row> mine = PhoneTrainingLab.rows(pf);
            TasteModel m = TasteTrainer.train(base, mine, "d");
            System.out.println("the owner's " + mine.size() + " labels: the base right on " + right(base, mine) + ", trained on them " + right(m, mine) + "; one round takes " + ms + " ms here");
            check("the owner's labels are learned", mine.size() == 172 && right(m, mine) >= right(base, mine));
        } else System.out.println("(no labels at " + pf + ")");

        System.out.println("TasteTrainerTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
