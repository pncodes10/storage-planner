package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.*;

/**
 * Your choices as the trained model's dataset (core/Dataset): what becomes a row, one row per picture, the working set of
 * 200 and 400, a training's states, saving; and 4.6.1's three stores moved over (core/OldChoices). Invented data.
 */
public final class DatasetTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static final String[] TAGS = {"kind=image", "area=camera", "faces=0"};

    static Dataset.Row row(String path, String label, String source) { return new Dataset.Row(path, "camera", "jpeg", 100, label, source, "keep", "", "", "", TAGS, 1); }

    static TasteModel.Says says(double pDelete) {
        TasteModel.Says s = new TasteModel.Says();
        s.pDelete = pDelete; s.action = pDelete > 0.5 ? "delete" : "compress";
        return s;
    }

    static Dataset filled(int n) { Dataset d = new Dataset(); for (int i = 0; i < n; i++) d.put(row("p" + i, "keep", Dataset.YOU), Dataset.State.NEW); return d; }

    public static void main(String[] a) {
        final Dataset.State NEW = Dataset.State.NEW, LEARNED = Dataset.State.LEARNED, HELD = Dataset.State.HELD, ASIDE = Dataset.State.ASIDE;

        // ---- what a choice becomes
        check("as shipped: what the model wasn't sure of or got wrong", Dataset.learns == Dataset.Learns.UNSURE);
        for (boolean open : new boolean[]{true, false}) {
            check("no answer of the model: learned from, changed or not", Dataset.stateFor(null, "keep", "keep", true, open, false) == NEW && Dataset.stateFor(null, "delete", "keep", true, open, true) == NEW);
            check("up to 90% sure: learned from, also when it was right", Dataset.stateFor(says(0.90), "delete", "delete", true, open, false) == NEW && Dataset.stateFor(says(0.5), "keep", "keep", true, open, false) == NEW);
            check("sure and wrong: learned from, also when nobody changed anything", Dataset.stateFor(says(0.95), "compress", "compress", true, open, false) == NEW && Dataset.stateFor(says(0.03), "delete", "delete", true, open, false) == NEW);
            check("sure and right: recorded, nothing new to learn", Dataset.stateFor(says(0.95), "delete", "delete", true, open, false) == ASIDE && Dataset.stateFor(says(0.05), "keep", "keep", true, open, true) == ASIDE);
        }
        try {
            Dataset.learns = Dataset.Learns.PURPOSE;
            check("only on purpose: sure and right or not, changed or not", Dataset.stateFor(says(0.95), "delete", "delete", true, true, false) == NEW && Dataset.stateFor(null, "keep", "delete", true, true, true) == NEW);
            check("scrolled past: recorded, not learned from, also when the model was wrong", Dataset.stateFor(says(0.95), "keep", "keep", true, false, false) == ASIDE && Dataset.stateFor(null, "delete", "delete", true, false, false) == ASIDE);
            Dataset.learns = Dataset.Learns.ALL;
            check("everything reviewed", Dataset.stateFor(says(0.95), "delete", "delete", true, false, false) == NEW && Dataset.stateFor(says(0.05), "keep", "keep", true, true, false) == NEW);
            Dataset.learns = Dataset.Learns.MISSED;
            check("to try: not sure and wrong, both", Dataset.stateFor(says(0.6), "keep", "delete", true, false, false) == NEW && Dataset.stateFor(says(0.6), "delete", "delete", true, true, false) == ASIDE && Dataset.stateFor(says(0.95), "keep", "delete", true, true, true) == ASIDE && Dataset.stateFor(null, "keep", "keep", true, false, false) == NEW);
            Dataset.learns = Dataset.Learns.MISSED_PURPOSE;
            check("... and on purpose", Dataset.stateFor(says(0.6), "keep", "delete", true, true, true) == NEW && Dataset.stateFor(says(0.6), "keep", "delete", true, false, false) == ASIDE && Dataset.stateFor(null, "keep", "keep", true, false, false) == ASIDE);
            Dataset.learns = Dataset.Learns.UNSURE_PURPOSE;
            check("... not sure or wrong, on purpose", Dataset.stateFor(says(0.6), "delete", "delete", true, true, false) == NEW && Dataset.stateFor(says(0.95), "keep", "delete", true, true, true) == NEW && Dataset.stateFor(says(0.95), "delete", "delete", true, true, true) == ASIDE && Dataset.stateFor(says(0.6), "keep", "delete", true, false, false) == ASIDE);
            for (Dataset.Learns l : Dataset.Learns.values()) {
                Dataset.learns = l;
                check("not a picture: never learned from, kept aside when you changed it", Dataset.stateFor(null, "keep", "delete", false, true, true) == ASIDE && Dataset.stateFor(null, "delete", "delete", false, true, true) == null
                        && Dataset.stateFor(null, "delete", "keep", false, true, true) == null && Dataset.stateFor(null, "delete", "delete", false, false, false) == null);
            }
        } finally { Dataset.learns = Dataset.Learns.UNSURE; }

        // ---- one row per picture; the working set
        Dataset d = new Dataset();
        d.put(row("a", "keep", Dataset.YOU), NEW); d.put(row("b", "keep", Dataset.SEEN), NEW); d.put(row("a", "delete", Dataset.YOU), NEW);
        check("a later choice replaces the earlier one", d.size() == 2 && d.get("a").label.equals("delete") && d.rows().iterator().next().path.equals("b"));
        check("bad rows are refused", !d.put(row("x\ty", "keep", Dataset.YOU), NEW) && !d.put(row("x", "maybe", Dataset.YOU), NEW) && !d.put(row("x", "keep", "someone"), NEW) && !d.put(null, NEW) && d.size() == 2);
        check("a label: not over your own choice, not twice the same, but a changed one counts", !d.label(row("a", "keep", Dataset.LABEL)) && d.label(row("b", "delete", Dataset.LABEL))
                && !d.label(row("b", "delete", Dataset.LABEL)) && d.label(row("b", "extra_compress", Dataset.LABEL)) && d.get("b").label.equals("extra_compress"));
        Dataset w = filled(199);
        check("199 new choices: not yet", !w.due() && w.needed() == 200);
        w.put(row("p199", "keep", Dataset.YOU), NEW);
        check("200: a round", w.due());
        w.notBetter();
        check("not better: nothing is lost, the next round waits for 400", w.count(NEW) == 200 && !w.due() && w.needed() == 400);
        check("and the sentence says the number the line on new choices says", com.storageplanner.core.TasteTrainer.words(false, false, false, w.needed()).endsWith("Next try at 400 new choices."));
        for (int i = 200; i < 400; i++) w.put(row("p" + i, "keep", Dataset.YOU), NEW);
        check("400: the last round", w.due() && w.count(NEW) == 400);
        w.put(row("p400", "keep", Dataset.YOU), NEW);
        check("beyond 400 the oldest counts as learned", w.count(NEW) == 400 && w.get("p0").state() == LEARNED && w.get("p1").state() == NEW && w.get("p400").state() == NEW);

        Dataset early = filled(50);
        early.notBetter();
        check("a try with fewer than 200 (debug builds) is no round", !early.tried() && early.needed() == 200);
        check("so its next try is at 200, not 400", com.storageplanner.core.TasteTrainer.words(false, false, false, early.needed()).equals("It wasn't better, so the earlier one stays. Next try at 200 new choices."));

        // ---- a big clean-up into a full dataset: one pass, not one per row
        Dataset full20 = new Dataset();
        Map<Dataset.Row, Dataset.State> many0 = new LinkedHashMap<Dataset.Row, Dataset.State>();
        for (int i = 0; i < 20000; i++) many0.put(row("old" + i, "keep", i % 2 == 0 ? Dataset.YOU : Dataset.SEEN), LEARNED);
        full20.putAll(many0);
        Map<Dataset.Row, Dataset.State> ownBig = new LinkedHashMap<Dataset.Row, Dataset.State>();
        for (int i = 0; i < 10000; i++) ownBig.put(row((i % 10 == 0 ? "old" : "new") + i, "delete", Dataset.YOU), i % 100 == 99 ? ASIDE : NEW);
        long t0 = System.nanoTime();
        int came = full20.addCleanup(ownBig, new HashMap<Dataset.Row, Dataset.State>(), 10000, new Random(1));
        long ms = (System.nanoTime() - t0) / 1000000;
        System.out.println("  10,000 choices into 20,000 rows: " + ms + " ms");
        int real = 0; for (Dataset.Row r : full20.rows()) if (r.state() == NEW) real++;
        check("10,000 choices into 20,000 rows: quick, 400 new, the rest learned, 20,000 kept", ms < 500 && came == 9900 && full20.count(NEW) == 400 && real == 400 && full20.size() == 20000 && full20.count(ASIDE) == 100);
        int ownKept = 0; for (Dataset.Row r : full20.rows()) if (r.own()) ownKept++;
        check("what you only looked at goes first, then the oldest of yours", ownKept == 19000 && full20.get("old1") == null && full20.get("old2") != null);
        check("the running count survives a copy, saving and clearing", full20.copy().count(NEW) == 400 && Dataset.fromText(full20.toText()).count(NEW) == 400);

        // ---- "over 90% sure", counted where every decided picture passes
        SureCount sc = new SureCount();
        sc.add(null, "delete"); sc.add(says(0.90), "delete"); sc.add(says(0.95), "delete"); sc.add(says(0.95), "keep"); sc.add(says(0.05), "keep"); sc.add(says(0.05), "compress"); sc.add(says(0.05), "delete");
        check("only sure answers, right ones among them", sc.deletes == 2 && sc.deletesRight == 1 && sc.others == 3 && sc.othersRight == 2);
        check("in words: " + sc.words(), sc.words().equals("Over 90% sure on 5 pictures you cleaned up, right on 3 (60%): \"delete\" 1 of 2, \"not a delete\" 2 of 3"));
        check("saved and read; junk is an empty count", SureCount.fromText(sc.toText()).words().equals(sc.words()) && SureCount.fromText("1,2,3,4").size() == 0 && SureCount.fromText("").size() == 0 && SureCount.fromText(null).size() == 0 && new SureCount().words().isEmpty());

        // ---- a training's outcome
        List<Dataset.Row> fresh = w.rows(NEW), held = new ArrayList<Dataset.Row>(fresh.subList(0, 80)), rest = new ArrayList<Dataset.Row>(fresh.subList(80, 400));
        Dataset.Row changed = rest.get(5);
        w.put(row(changed.path, "delete", Dataset.YOU), NEW);                          // while it was training
        w.learned(rest, held);
        check("its rows are learned, a fifth is held back, one changed meanwhile stays new", w.count(HELD) == 80 && w.count(LEARNED) == 320 && w.count(NEW) == 1 && w.get(changed.path).state() == NEW && !w.tried());
        w.learned(Collections.<Dataset.Row>emptyList(), Collections.singletonList(w.get("p3")));
        check("the next model has its own held-back rows; the old ones are learned from then on", w.count(HELD) == 1);

        // ---- after a clean-up
        Dataset c = new Dataset();
        Map<Dataset.Row, Dataset.State> own = new LinkedHashMap<Dataset.Row, Dataset.State>(), seen = new LinkedHashMap<Dataset.Row, Dataset.State>();
        for (int i = 0; i < 20; i++) own.put(row("own" + i, "delete", Dataset.YOU), i < 15 ? NEW : ASIDE);
        for (int i = 0; i < 500; i++) seen.put(row("seen" + i, "keep", Dataset.SEEN), NEW);
        int n = c.addCleanup(own, seen, 20, new Random(1));
        int s = 0; for (Dataset.Row r : c.rows()) if (!r.own()) s++;
        int sNew = 0; for (Dataset.Row r : c.rows()) if (!r.own() && r.state() == NEW) sNew++;
        check("looked at and left: all recorded, new at most as many as the clean-up's own", n == 35 && s == 500 && sNew == 20 && c.size() == 520 && c.count(ASIDE) == 485);
        List<String> order = new ArrayList<String>(); for (Dataset.Row r : c.rows()) if (r.state() == NEW) order.add(r.path);
        int o = 0; for (String x : order.subList(0, 18)) if (x.startsWith("own")) o++;
        check("added in random order", o > 2 && o < 15);

        // ---- the same answer again
        c.learned(c.rows(NEW), Collections.<Dataset.Row>emptyList());
        check("the same answers again: nothing new", c.addCleanup(own, seen, 20, new Random(2)) <= 20 && c.count(NEW) <= 20 && c.get("own1").state() == LEARNED && c.size() == 520);
        check("of the new ones all were aside before", c.rows(NEW).isEmpty() || !c.rows(NEW).get(0).own());
        Map<Dataset.Row, Dataset.State> one = new LinkedHashMap<Dataset.Row, Dataset.State>(), none = new LinkedHashMap<Dataset.Row, Dataset.State>();
        one.put(row("own1", "keep", Dataset.YOU), NEW);
        check("another answer is new", c.addCleanup(one, none, 1, new Random(1)) == 1 && c.get("own1").label.equals("keep") && c.get("own1").state() == NEW);
        Dataset e = new Dataset(); e.put(row("x", "keep", Dataset.SEEN), LEARNED); e.put(row("y", "keep", Dataset.SEEN), ASIDE); e.put(row("z", "keep", Dataset.YOU), LEARNED);
        Map<Dataset.Row, Dataset.State> three = new LinkedHashMap<Dataset.Row, Dataset.State>();
        three.put(row("x", "keep", Dataset.YOU), NEW); three.put(row("y", "keep", Dataset.YOU), NEW); three.put(row("z", "keep", Dataset.SEEN), NEW);
        check("the same, but on purpose now: noted; new only when it didn't count before", e.addCleanup(three, none, 3, new Random(1)) == 1 && e.get("x").own() && e.get("x").state() == LEARNED && e.get("y").own() && e.get("y").state() == NEW && e.get("z").own() && e.get("z").state() == LEARNED);
        check("a label for a picture that was only recorded counts", e.put(row("q", "keep", Dataset.SEEN), ASIDE) && e.label(row("q", "keep", Dataset.LABEL)) && e.get("q").state() == NEW && !e.label(row("q", "keep", Dataset.LABEL)));

        // ---- an answer given on purpose stays when the picture is only scrolled past afterwards
        for (Dataset.Learns set : Dataset.Learns.values()) for (String src : new String[]{Dataset.LABEL, Dataset.YOU}) for (Dataset.State st : new Dataset.State[]{NEW, LEARNED, ASIDE}) try {
            Dataset.learns = set;
            Dataset k = new Dataset(); k.put(row("a", "delete", src), st); k.put(row("b", "delete", src), st); k.put(row("c", "delete", src), st);
            Map<Dataset.Row, Dataset.State> in = new LinkedHashMap<Dataset.Row, Dataset.State>();
            in.put(row("a", "keep", Dataset.SEEN), NEW); in.put(row("b", "keep", Dataset.YOU), NEW);
            Dataset.Row big = row("c", "keep", Dataset.SEEN); in.put(new Dataset.Row(big.path, big.place, big.type, big.sizeKb + 1, big.label, big.source, big.rules, big.reason, big.rule, big.saw, big.tags, big.when), NEW);
            int fresh2 = k.addCleanup(in, Collections.<Dataset.Row, Dataset.State>emptyMap(), 9, new Random(1));
            check(set + ", " + src + ", " + st + ": stays; another answer on purpose or a changed file replaces it", fresh2 == 2 && k.get("a").label.equals("delete") && k.get("a").source.equals(src) && k.get("a").state() == st
                    && k.get("b").label.equals("keep") && k.get("b").state() == NEW && k.get("c").label.equals("keep"));
        } finally { Dataset.learns = Dataset.Learns.UNSURE; }

        // ---- the setting changes later: nothing decided on purpose is aside for good
        Dataset u = new Dataset(); String[] img = {Tags.KIND + "=" + Tags.IMAGE};
        for (int i = 0; i < 3; i++) u.put(new Dataset.Row("knew" + i, "camera", "jpeg", 1, "delete", Dataset.YOU, "delete", "", "", "", img, i), ASIDE);
        u.put(new Dataset.Row("passed", "camera", "jpeg", 1, "delete", Dataset.SEEN, "delete", "", "", "", img, 5), ASIDE);
        u.put(new Dataset.Row("passed new", "camera", "jpeg", 1, "delete", Dataset.SEEN, "delete", "", "", "", img, 5), NEW);
        u.put(new Dataset.Row("zip", "download", "zip", 1, "keep", Dataset.YOU, "delete", "", "", "", new String[]{"kind=other"}, 6), ASIDE);
        check("under the same setting: as it was", Dataset.fromText(u.toText()).toText().equals(u.toText()));
        for (Dataset.Learns set : new Dataset.Learns[]{Dataset.Learns.PURPOSE, Dataset.Learns.ALL}) try {
            Dataset.learns = set; Dataset v = Dataset.fromText(u.toText());
            check(set + ": what the model knew already is new, a zip isn't", v.count(NEW) == (set == Dataset.Learns.ALL ? 4 : 3) && v.get("knew0").state() == NEW && v.get("zip").state() == ASIDE && v.get("passed").state() == ASIDE && v.size() == 6);
            check(set + ": and stays so", Dataset.fromText(v.toText()).toText().equals(v.toText()));
        } finally { Dataset.learns = Dataset.Learns.UNSURE; }
        Dataset lots = new Dataset(); for (int i = 0; i < 700; i++) lots.put(new Dataset.Row("l" + i, "camera", "jpeg", 1, "delete", Dataset.YOU, "delete", "", "", "", img, i), ASIDE);
        try { Dataset.learns = Dataset.Learns.PURPOSE; lots = Dataset.fromText(lots.toText()); check("many at once: 400 new, the older ones in the complete set, none lost", lots.count(NEW) == 400 && lots.count(LEARNED) == 300 && lots.get("l0").state() == LEARNED); }
        finally { Dataset.learns = Dataset.Learns.UNSURE; }

        // ---- a round you start yourself
        Dataset h = filled(49);
        check("49: not yet", !h.byHand() && h.handLeft());
        h.put(row("p49", "keep", Dataset.YOU), NEW);
        check("50: you can, though it isn't due", h.byHand() && !h.due());
        h.notBetterByHand();
        check("not better: the rows stay, no second try by hand, the next is at 200", h.count(NEW) == 50 && !h.byHand() && !h.handLeft() && h.needed() == 200);
        for (int i = 50; i < 199; i++) h.put(row("p" + i, "keep", Dataset.YOU), NEW);
        check("also not at 100 or 199, nor after a restart", !h.byHand() && !Dataset.fromText(h.toText()).byHand() && !h.copy().byHand());
        h.put(row("p199", "keep", Dataset.YOU), NEW);
        check("200 starts by itself", h.due() && !h.byHand());
        h.notBetter();
        check("that one not better either: no button before 400", h.needed() == 400 && !h.byHand() && !h.handLeft() && !Dataset.fromText(h.toText()).handLeft());
        h.learned(h.rows(NEW), Collections.<Dataset.Row>emptyList());
        check("after one that is used it starts again from 0", h.handLeft() && !h.byHand() && h.count(NEW) == 0);
        h.notBetterByHand(); h.matched(5); check("matched with the same model: still tried", !h.handLeft()); h.matched(0); check("another model: not tried", h.handLeft());

        // ---- a dataset of a build before 4.7: four fields in the first line, and no note what was on purpose
        String was = new Dataset().toText().split("\n")[0]; was = was.substring(0, was.lastIndexOf('\t')) + "\n";
        check("the first four fields are where they were", was.equals("storage-planner-dataset\t1\t-\t0\n"));
        Dataset q = new Dataset(); String pic = Tags.KIND + "=" + Tags.IMAGE;
        q.put(new Dataset.Row("agreed", "camera", "jpeg", 1, "delete", Dataset.YOU, "delete", "", "", "", new String[]{pic}, 1), NEW);
        q.put(new Dataset.Row("changed", "camera", "jpeg", 1, "keep", Dataset.YOU, "delete", "", "", "", new String[]{pic}, 1), NEW);
        q.put(new Dataset.Row("learned", "camera", "jpeg", 1, "keep", Dataset.YOU, "keep", "", "", "", new String[]{pic}, 1), LEARNED);
        q.put(new Dataset.Row("label", "camera", "jpeg", 1, "delete", Dataset.LABEL, "delete", "", "", "", new String[]{pic}, 1), LEARNED);
        q.put(new Dataset.Row("zip", "download", "zip", 1, "keep", Dataset.YOU, "delete", "", "", "", new String[]{"kind=other"}, 1), ASIDE);
        String old = was + q.toText().substring(q.toText().indexOf('\n') + 1);
        Dataset then = Dataset.fromText(old);
        check("read: nothing lost, what agrees with the rule isn't called on purpose, all count as before", then.size() == 5 && !then.get("agreed").own() && then.get("changed").own() && !then.get("learned").own()
                && Dataset.LABEL.equals(then.get("label").source) && then.get("zip").own() && then.count(NEW) == 2 && then.count(LEARNED) == 2);
        check("only once: a new one is taken as it is", Dataset.fromText(q.toText()).get("agreed").own());
        try {
            Dataset.learns = Dataset.Learns.PURPOSE;
            then = Dataset.fromText(old);
            check("only on purpose: the changed one stays new, the label learned, the rest is only recorded", then.size() == 5 && then.count(NEW) == 1 && then.get("changed").state() == NEW && then.count(LEARNED) == 1
                    && then.get("agreed").state() == ASIDE && then.get("learned").state() == ASIDE);
            check("and the same after saving", Dataset.fromText(then.toText()).toText().equals(then.toText()));
        } finally { Dataset.learns = Dataset.Learns.UNSURE; }
        check("nothing carried out: nothing looked at counts either", new Dataset().addCleanup(new HashMap<Dataset.Row, Dataset.State>(), seen, 0, new Random(1)) == 0);

        // ---- saving
        Dataset.Row full = new Dataset.Row("DCIM/ä b, \"c\".jpg", "camera", "jpeg", 77, "extra_compress", Dataset.LABEL, "delete", "Old\tthing\n", "old_reference_photo", "age_days 95.2 > 90", TAGS, 1795000000000L);
        for (int i = 0; i < 200; i++) w.put(row("again" + i, "keep", Dataset.YOU), NEW);
        w.put(full, NEW); w.notBetter(); w.matched(5);
        Dataset back = Dataset.fromText(w.toText());
        check("saved and read back exactly", back.toText().equals(w.toText()) && back.tried() && back.base() == 5 && back.count(HELD) == w.count(HELD) && back.count(LEARNED) == w.count(LEARNED));
        Dataset.Row f2 = back.get(full.path);
        check("a row with everything", f2.saw.equals("age_days 95.2 > 90") && f2.rule.equals("old_reference_photo") && f2.reason.equals("Old thing ") && f2.when == 1795000000000L && f2.sizeKb == 77
                && f2.label.equals("extra_compress") && Arrays.equals(f2.tags, TAGS));
        check("a copy is a copy", w.copy().toText().equals(w.toText()));
        check("not a dataset: null; an empty one is one", Dataset.fromText("") == null && Dataset.fromText(null) == null && Dataset.fromText("a\tb\n") == null && Dataset.fromText(new Dataset().toText()).size() == 0);
        check("a damaged line is left out, the rest stays", Dataset.fromText(w.toText() + "half a li").size() == w.size());
        Dataset big = new Dataset();
        for (int i = 0; i < Dataset.MAX + 5; i++) big.put(row("p" + i, "keep", i % 2 == 0 ? Dataset.YOU : Dataset.SEEN), LEARNED);
        check("full: the oldest looked-at ones go", big.size() == Dataset.MAX && big.get("p1") == null && big.get("p0") != null && big.get("p11") != null);

        // ---- 4.6.1's stores, lines as it wrote them
        String two = "area=camera kind=image category=receipt faces=0 mirage_objects=person mirage_category=people";
        String decisions = "A.jpg\tcamera\tjpeg\t3100\tdelete\t1.0\tkeep\t\t10\t" + two + "\tyou\n"
                + "S1.jpg\tcamera\tjpeg\t10\tkeep\t1.0\tkeep\t\t11\tkind=image area=camera\tseen\n" + "S2.jpg\tcamera\tjpeg\t10\tcompress\t0.3\tcompress\tRe-encode\t12\tkind=image area=camera\tseen\n"
                + "S3.jpg\tcamera\tjpeg\t10\tkeep\t1.0\tkeep\t\t13\tkind=image area=camera\tseen\n" + "S4.jpg\tcamera\tjpeg\t10\tkeep\t1.0\tkeep\t\t13\tkind=image area=camera\tseen\n"
                + "S5.jpg\tcamera\tjpeg\t10\tkeep\t1.0\tkeep\t\t13\tkind=image area=camera\tseen\n" + "S6.jpg\tcamera\tjpeg\t10\tkeep\t1.0\tkeep\t\t13\tkind=image area=camera\tseen\n"
                + "OLD.jpg\tcamera\tjpeg\t10\tkeep\t1.0\tkeep\t\t9\tkind=image area=camera\n" + "junk\n";
        String learner = "keep\t1.0\tdelete\tMemes and forwards\tA.jpg\tkind=image area=camera\n"            // decided again later: the later one counts
                + "keep\t1.0\tcompress\tRe-encode\tL.jpg\tkind=image area=wa_image file_type=jpeg\n" + "keep\t1.0\tdelete\tOld video\tV.mp4\tkind=video area=camera\n"
                + "compress\t0.3\tcompress\tRe-encode\tS7.jpg\tkind=image area=camera\n" + "keep\t1.0\tdelete\tMemes\tX.jpg\tD|kind=image T:memes|kind=image D|area=wa_image\n";
        Map<String, TrainSet.Row> lr = new HashMap<String, TrainSet.Row>();
        TrainSet.Row t = new TrainSet.Row(); t.type = "png"; t.rules = "keep"; t.reason = ""; t.tags = "kind=image area=screenshot category=photo faces=0 mirage_category=greeting".split(" ");
        lr.put("T.png", t); lr.put("A.jpg", t); lr.put("S1.jpg", t);
        OldChoices.Moved m = OldChoices.move(decisions, learner, "T.png\tdelete\nA.jpg\tkeep\nS1.jpg\tdelete\nnotags.png\tkeep\n", lr, new Random(3));
        Dataset md = m.data;
        check("your own choice before a label before a looked-at one", md.get("A.jpg").source.equals(Dataset.YOU) && md.get("A.jpg").label.equals("delete") && md.get("S1.jpg").source.equals(Dataset.LABEL) && md.get("S1.jpg").label.equals("delete"));
        check("one category in what is moved", TrainSet.join(md.get("A.jpg").tags).equals("area=camera kind=image category=photo faces=0 mirage_objects=person") && TrainSet.join(md.get("T.png").tags).contains("category=greeting")
                && !TrainSet.join(md.get("T.png").tags).contains("mirage_category"));
        check("the learner's pictures come along, its videos do not", md.get("L.jpg") != null && md.get("L.jpg").place.equals("wa_image") && md.get("L.jpg").type.equals("jpeg") && md.get("V.mp4") == null);
        check("tags crossed by 3.2.0 are read", TrainSet.join(md.get("X.jpg").tags).equals("kind=image area=wa_image"));
        check("no row is new: a round needs new choices", md.count(NEW) == 0 && md.count(HELD) == 0);
        check("what the old model was sure of goes aside", md.get("S2.jpg").state() == ASIDE);
        int learnedSeen = 0, ownRows = 0;
        for (Dataset.Row r : md.rows()) { if (r.own()) ownRows++; else if (r.state() == LEARNED) learnedSeen++; }
        check("before 3.13 a row had no source: weight 1 was yours", md.get("OLD.jpg").source.equals(Dataset.YOU));
        check("looked-at ones: at most as many as yours", ownRows == 6 && learnedSeen <= ownRows && learnedSeen == 5);
        StringBuilder many = new StringBuilder(decisions);
        for (int i = 0; i < 100; i++) many.append("M" + i + ".jpg\tcamera\tjpeg\t10\tkeep\t1.0\tkeep\t\t13\tkind=image area=camera\tseen\n");
        Dataset mm = OldChoices.move(many.toString(), learner, null, null, new Random(3)).data;
        learnedSeen = 0; ownRows = 0;
        for (Dataset.Row r : mm.rows()) { if (r.own()) ownRows++; else if (r.state() == LEARNED) learnedSeen++; }
        check("a hundred looked at, four decided: four of them count", ownRows == 4 && learnedSeen == 4 && mm.count(ASIDE) == 100 + 7 - 4 && mm.size() == 111);
        check("the log says what was read and kept", m.log.startsWith("read 8 plan decisions, 5 changes (1 not pictures), 4 labels (1 without tags); kept 4 you decided, 2 you labelled, 5 of 6 you looked at"));
        check("nothing there: an empty dataset", OldChoices.move(null, null, null, null, new Random(1)).data.size() == 0 && OldChoices.move("", "", "", lr, new Random(1)).data.size() == 0);
        if (a.length > 0) System.out.println(m.log);

        System.out.println("DatasetTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
