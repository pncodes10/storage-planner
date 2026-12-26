package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Look-alike pairs with different answers: which are found, which are asked about, and what is kept of the answers. */
public final class PairsTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    /** A picture with 20 tags, `other` of them its own; group: pictures of one group share the rest. */
    static Dataset.Row row(String path, String place, String group, int other, String label, String source, String rules) {
        String[] t = new String[20];
        t[0] = "kind=image";
        for (int i = 1; i < 20; i++) t[i] = i <= other ? "own" + i + "=" + path : "g" + i + "=" + group;
        return new Dataset.Row(path, place, "jpeg", 900, label, source, rules, "", "", "", t, 1);
    }
    static Dataset.Row label(String path, String place, String group, int other, String label) { return row(path, place, group, other, label, Dataset.LABEL, "keep"); }

    static Pairs.Finder all(final Set<String> gone) { return new Pairs.Finder() { public String find(String p) { return gone.contains(p) ? null : "/x/" + p; } }; }
    static String names(Pairs p) { StringBuilder b = new StringBuilder(); for (Pairs.Pair x : p.pairs) b.append(x.kept).append('+').append(x.deleted).append(' '); return b.toString().trim(); }

    public static void main(String[] a) {
        Set<String> none = new HashSet<String>(), gone = new HashSet<String>();
        List<Dataset.Row> l = new ArrayList<Dataset.Row>();
        l.add(label("k1", "wa_sent", "A", 0, "keep")); l.add(label("d1", "wa_sent", "A", 0, "delete"));                 // the same tags
        l.add(label("d1b", "wa_sent", "A", 1, "delete"));                                                                // k1's second best
        l.add(label("k2", "camera", "B", 0, "compress")); l.add(label("d2", "camera", "B", 1, "delete"));                // made smaller is kept
        l.add(label("k3", "camera", "C", 0, "keep")); l.add(label("k3b", "camera", "C", 0, "keep"));                     // the same answer
        l.add(label("k4", "camera", "D", 0, "keep")); l.add(label("d4", "pictures", "D", 0, "delete"));                  // two places
        l.add(label("k5", "camera", "E", 0, "keep")); l.add(label("d5", "camera", "E", 6, "delete"));                    // not alike enough
        l.add(row("k6", "camera", "F", 0, "keep", Dataset.YOU, "delete")); l.add(row("d6", "camera", "F", 0, "delete", Dataset.YOU, "keep"));   // both changed in the plan
        l.add(row("k7", "camera", "G", 0, "keep", Dataset.YOU, "keep")); l.add(row("d7", "camera", "G", 0, "delete", Dataset.YOU, "delete"));   // perhaps only scrolled past
        Pairs p = Pairs.choose(l, all(none));
        check("labels first, then the most alike: " + names(p), names(p).equals("k1+d1 k2+d2 k6+d6"));
        check("all there: " + p.counts(), p.found == 3 && p.there == 3 && p.keptGone == 0 && p.deletedGone == 0);

        List<Dataset.Row> x = new ArrayList<Dataset.Row>(l);
        Collections.shuffle(x, new Random(3));
        check("in any order the same", names(Pairs.choose(x, all(none))).equals(names(p)));

        gone.add("d1"); gone.add("k2");
        p = Pairs.choose(l, all(gone));
        check("a picture that is gone: the next look-alike takes its place: " + names(p), names(p).equals("k1+d1b k6+d6"));
        check("what is gone is counted: " + p.counts(), p.found == 3 && p.there == 2 && p.keptGone == 1 && p.deletedGone == 1);

        l.clear();
        for (int i = 0; i < 30; i++) { l.add(label("k" + i, "wa_sent", "g" + i, 0, "keep")); l.add(label("d" + i, "wa_sent", "g" + i, i < 25 ? 1 : 2, "delete")); }
        p = Pairs.choose(l, all(none));
        boolean alike = true;
        for (Pairs.Pair q : p.pairs) alike &= q.alike >= Pairs.ALIKE;
        check("at most 20, the look-alikes first: " + p.pairs.size() + " of " + p.found, p.pairs.size() == Pairs.MAX && p.found == 25 && alike);
        gone.clear();
        for (int i = 0; i < 15; i++) gone.add("d" + i);
        p = Pairs.choose(l, all(gone));
        check("too few: filled up with the next best, and it says so: " + p.counts(), p.pairs.size() == 15 && p.there == 10 && p.found == 25 && p.deletedGone == 15 && p.counts().contains("5 of the 15"));

        Pairs.Pair q = p.pairs.get(0);
        check("no answer yet", !q.answered() && p.answered() == 0);
        q.tap("people"); q.tap("shot");
        check("reasons go together", q.reasons.size() == 2 && q.answered());
        q.tap("both_keep");
        check("an answer of its own takes them off", q.reasons.size() == 1 && q.reasons.contains("both_keep"));
        q.tap("none");
        check("one of those at a time", q.reasons.size() == 1 && q.reasons.contains("none"));
        q.tap("people");
        check("and a reason takes it off", q.reasons.size() == 1 && q.reasons.contains("people"));
        q.tap("people");
        check("a second tap takes it back", !q.answered());
        q.tap("people"); p.pairs.get(1).note = "My\tdog\nis in it"; p.pairs.get(2).note = "   ";
        check("own words are an answer, spaces are not", p.answered() == 2);
        String s = p.summary();
        check("the result: " + s, s.startsWith("Answered: 2 of 15\nWho is in it: 1 (WhatsApp images (sent) 1)") && s.contains("dog"));
        boolean named = false;
        for (Pairs.Pair r : p.pairs) named |= s.contains(r.kept + " ") || (s + p.counts()).contains(r.deleted + " ");
        check("it names no file", !named);

        Pairs back = Pairs.fromText(p.toText());
        check("its file", back != null && names(back).equals(names(p)) && back.counts().equals(p.counts()) && back.answered() == 2 && back.pairs.get(1).note.equals("My dog is in it") && back.pairs.get(0).reasons.contains("people"));
        check("not its file", Pairs.fromText("") == null && Pairs.fromText(null) == null && Pairs.fromText("storage-planner-pairs\t1\tx") == null && Pairs.fromText("a\tb") == null);
        back = Pairs.fromText(p.toText() + "half a li");
        check("a line cut off", back != null && back.pairs.size() == 15);

        p = Pairs.choose(new ArrayList<Dataset.Row>(), all(none));
        check("no choices, no pairs", p.pairs.isEmpty() && p.found == 0 && p.counts().startsWith("None of the pictures"));
        l.clear();
        for (int i = 0; i < 6000; i++) l.add(label("r" + i, "camera", "g" + i % 701, i % 9, i % 2 == 0 ? "keep" : "delete"));
        long t = System.nanoTime();
        p = Pairs.choose(l, all(none));
        long ms = (System.nanoTime() - t) / 1000000;
        check("6,000 choices in one place: " + ms + " ms", p.pairs.size() == Pairs.MAX && ms < 5000);
        System.out.println(checks + " checks, " + fails + " failed (" + ms + " ms for 6,000 choices)");
        if (fails > 0) System.exit(1);
    }
}
