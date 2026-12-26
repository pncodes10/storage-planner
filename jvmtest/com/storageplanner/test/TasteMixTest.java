package com.storageplanner.test;

import com.storageplanner.core.*;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** The two-part method (soft votes and signals) on made-up pictures. usage: models/soft-votes-prior.tsv */
public final class TasteMixTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static Dataset.Row row(int i, String category, String label) {
        Random r = new Random(i);
        String[] t = {"source=camera_photo", "area=camera", "kind=image", "category=" + category, "age_days=" + (r.nextBoolean() ? "32-64" : "64-128"), "megapixels=8-16",
                "faces=" + (category.equals("people") ? "1-2" : "0"), "brightness=" + (r.nextInt(5) * 20) + "-" + (r.nextInt(5) * 20 + 20), "mirage_objects=" + (r.nextBoolean() ? "tree" : "car")};
        return new Dataset.Row("p" + i, "camera", "jpeg", 1000 + r.nextInt(3000), label, Dataset.LABEL, "keep", "", "", "", t, 0);
    }

    public static void main(String[] a) throws Exception {
        String text = new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8");
        SoftVotes prior = SoftVotes.parse(text);
        List<Dataset.Row> rows = new ArrayList<Dataset.Row>(), older = new ArrayList<Dataset.Row>(), none = new ArrayList<Dataset.Row>();
        for (int i = 0; i < 60; i++) rows.add(row(i, i % 2 == 0 ? "people" : "document", i % 2 == 0 ? "keep" : "delete"));
        for (int i = 60; i < 80; i++) older.add(row(i, i % 2 == 0 ? "people" : "document", i % 2 == 0 ? "keep" : "delete"));
        Dataset.Row p = row(900, "people", "delete"), d = row(901, "document", "keep");

        TasteMix m = TasteMix.learn(prior, rows, older);
        check("it learns to keep people: " + m.chance(p), m.chance(p) < .3);
        check("it learns to delete documents: " + m.chance(d), m.chance(d) > .7);
        check("the asked picture's own label isn't looked at", m.chance(row(900, "people", "keep")) == m.chance(p));

        TasteMix again = TasteMix.learn(prior, rows, older);
        check("the same labels, the same answer", again.chance(p) == m.chance(p) && again.chance(d) == m.chance(d));
        boolean same = true;
        for (int k = 0; k < 5; k++) {
            List<Dataset.Row> x = new ArrayList<Dataset.Row>(rows), y = new ArrayList<Dataset.Row>(older);
            Collections.shuffle(x, new Random(k)); Collections.shuffle(y, new Random(k));
            TasteMix s = TasteMix.learn(prior, x, y);
            same &= Math.abs(s.chance(p) - m.chance(p)) < 1e-6 && Math.abs(s.chance(d) - m.chance(d)) < 1e-6;
        }
        check("the same labels in any order, the same answer", same);

        double c = TasteMix.learn(prior, none, none).chance(p);
        check("without a label there is still an answer: " + c, c > 0 && c < 1);
        c = TasteMix.learn(prior, rows.subList(0, 1), none).chance(p);
        check("with one label too: " + c, c > 0 && c < 1);

        TasteSignals s = TasteSignals.train(rows, older), back = TasteSignals.parse(s.toText());
        check("the signals read back from their file answer the same", s.chance(p) == back.chance(p) && s.chance(d) == back.chance(d));
        boolean refused = false;
        try { SoftVotes.parse(text.substring(0, text.length() / 2)); } catch (Exception e) { refused = true; }
        check("half a file is refused", refused);
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
