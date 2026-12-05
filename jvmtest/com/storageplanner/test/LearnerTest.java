package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * Learning from your changes (core/Learner): you keep big chat memes the rules want to delete and leave the small ones;
 * after enough of those changes the next plan keeps new big memes (labelled as learned) and still deletes the small
 * ones. Also: nothing changes before enough changes, it never adds a delete, your choices win, saving round-trips.
 * Invented data.
 */
public final class LearnerTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static int n;

    static FileItem meme(long size) {
        n++;
        FileItem f = new FileItem("WhatsApp/Media/WhatsApp Images/IMG-20261101-WA" + (1000 + n) + ".jpg", "/sd/x" + n, size, NOW - 200 * DAY);
        f.area = "wa_image"; f.type = "jpeg"; f.width = 1080; f.height = 1080;
        f.category = PhotoCategory.GRAPHIC; f.faces = 0; f.sortVersion = 6;
        return f;
    }

    static FileItem camera(long size) {
        n++;
        FileItem f = new FileItem("DCIM/Camera/IMG_" + n + ".jpg", "/sd/c" + n, size, NOW - 10 * DAY);
        f.area = "camera"; f.type = "jpeg"; f.width = 4000; f.height = 3000;
        return f;
    }

    static FinalPlan.Entry find(List<FinalPlan.Entry> l, FileItem f) { for (FinalPlan.Entry e : l) if (e.file == f) return e; return null; }

    public static void main(String[] a) {
        List<FileItem> big = new ArrayList<FileItem>(), small = new ArrayList<FileItem>();
        for (int i = 0; i < 4; i++) big.add(meme(1600000 + i * 50000));
        for (int i = 0; i < 6; i++) small.add(meme(90000 + i * 3000));
        FileItem newBig = meme(1700000), newSmall = meme(95000), cam = camera(30000), doc = camera(4000000);
        doc.area = "document"; doc.type = null;
        Scanner.Result r = new Scanner.Result();
        r.now = NOW;
        r.files.addAll(big); r.files.addAll(small); r.files.add(newBig); r.files.add(newSmall); r.files.add(cam); r.files.add(doc);
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults());
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        final Tags.Context ctx = Tags.context(r, ub.det);
        Learner.Features fx = new Learner.Features() { public String[] of(FinalPlan.Entry e) { return Learner.features(e, Tags.of(e.file, ctx, NOW)); } };

        Learner learner = new Learner();
        List<FinalPlan.Entry> l = FinalPlan.build(r.files, units, new HashMap<String, String>(), new HashSet<String>(), new HashMap<String, String>(), learner, fx);
        check("memes are suggested for delete", FinalPlan.DELETE.equals(find(l, newBig).suggestedAction) && FinalPlan.DELETE.equals(find(l, big.get(0)).action));
        check("features: tags crossed with the suggestion and the reason", contains(fx.of(find(l, newBig)), "D|area=wa_image")
                && contains(fx.of(find(l, newBig)), "T:" + Techniques.FORWARDS.toLowerCase().replace(' ', '_') + "|size_mb=1-2"));

        // you keep three big memes, and leave the small ones (finalize: agreements)
        Map<String, String> choices = new HashMap<String, String>();
        for (int i = 0; i < 2; i++) teach(learner, find(l, big.get(i)), FinalPlan.KEEP, Learner.EXPLICIT, fx, choices);
        for (FileItem s : small) teach(learner, find(l, s), FinalPlan.DELETE, Learner.IMPLICIT, fx, choices);
        List<FinalPlan.Entry> l2 = FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>(), learner, fx);
        check("two changes are not enough: nothing learned yet", find(l2, newBig).learned == null && FinalPlan.DELETE.equals(find(l2, newBig).action));
        teach(learner, find(l, big.get(2)), FinalPlan.KEEP, Learner.EXPLICIT, fx, choices);
        check("examples counted", learner.corrections() == 3 && learner.size() == 9);

        List<FinalPlan.Entry> l3 = FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>(), learner, fx);
        FinalPlan.Entry eb = find(l3, newBig), es = find(l3, newSmall), e4 = find(l3, big.get(3));
        check("a new big meme: kept, learned", FinalPlan.KEEP.equals(eb.action) && eb.learned != null && !eb.chosen);
        check("the fourth big meme too", FinalPlan.KEEP.equals(e4.action) && e4.learned != null);
        check("a new small meme: still deleted", FinalPlan.DELETE.equals(es.action) && es.learned == null);
        check("your choices stay choices", find(l3, big.get(0)).chosen && find(l3, big.get(0)).learned == null);
        check("the learned one sits in its own group in Keep, and stays in the Delete tab unticked",
                FinalPlan.group(eb, FinalPlan.KEEP).equals(FinalPlan.LEARNED_KEEP) && FinalPlan.tab(l3, Tags.IMAGE, FinalPlan.DELETE).contains(eb));
        check("why, in words", eb.learned.startsWith("You changed 3 files like this (" + Techniques.FORWARDS + ") to keep") && eb.learned.contains("most alike in"));
        if (a.length > 0) System.out.println(eb.learned);
        String ex = "";
        for (Explain.Section s : Explain.of(eb, ctx, RuleSet.defaults(), NOW)) for (String[] ln : s.lines) ex += ln[0] + ": " + ln[1] + "\n";
        check("the card's analysis says it was learned", ex.contains("Final action: Keep (learned from your choices)") && ex.contains("Learned: You changed 3"));

        // never adds a delete or a compress: a file the rules keep stays kept
        for (FinalPlan.Entry e : l3) if (FinalPlan.KEEP.equals(e.suggestedAction)) check("rules keep -> kept: " + e.file.rel, FinalPlan.KEEP.equals(e.action) && e.learned == null);
        FinalPlan.Entry ed = find(l3, doc);
        learner.record("x/never.jpg", FinalPlan.DELETE, Learner.EXPLICIT, FinalPlan.KEEP, "", new String[]{"K|"});
        check("examples about files the rules keep are not taken", learner.size() == 9 && ed.learned == null);

        // an implicit example never overrides your own choice; a change of mind replaces it
        String p0 = big.get(0).rel;
        learner.record(p0, FinalPlan.DELETE, Learner.IMPLICIT, FinalPlan.DELETE, Techniques.FORWARDS, new String[]{"D|"});
        check("implicit does not replace explicit", learner.corrections() == 3);
        int v = learner.version();
        learner.record(p0, FinalPlan.DELETE, Learner.EXPLICIT, FinalPlan.DELETE, Techniques.FORWARDS, fx.of(find(l, big.get(0))));
        check("changed your mind: replaced, version moves", learner.corrections() == 2 && learner.version() != v);
        List<FinalPlan.Entry> l4 = FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>(), learner, fx);
        check("below the minimum again: no learned changes", find(l4, newBig).learned == null);

        // saved and read back: same predictions
        learner.record(p0, FinalPlan.KEEP, Learner.EXPLICIT, FinalPlan.DELETE, Techniques.FORWARDS, fx.of(find(l, big.get(0))));
        Learner back = Learner.fromText(learner.toText() + "junk\nkeep\tx\n");
        check("round trip", back.size() == learner.size() && back.corrections() == learner.corrections() && back.toText().equals(learner.toText()));
        List<FinalPlan.Entry> l5 = FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>(), back, fx);
        check("read back: learns the same", FinalPlan.KEEP.equals(find(l5, newBig).action) && FinalPlan.DELETE.equals(find(l5, newSmall).action));
        back.clear();
        check("forget", back.size() == 0 && FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>(), back, fx)
                .size() == l.size());

        System.out.println("LearnerTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static void teach(Learner l, FinalPlan.Entry e, String action, double w, Learner.Features fx, Map<String, String> choices) {
        l.record(e.file.rel, action, w, e.suggestedAction, e.reason(), fx.of(e));
        if (w >= Learner.EXPLICIT) choices.put(e.file.rel, action);
    }

    static boolean contains(String[] a, String s) { for (String x : a) if (x.equals(s)) return true; return false; }
}
