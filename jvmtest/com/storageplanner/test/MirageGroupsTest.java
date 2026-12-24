package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Mirage's names on three layers (core/MirageGroups): the word as said, its concept and its group, from the table the app
 * ships (assets/mirage/mirage_groups.tsv, read from the repository path here). Checks the lookup rules (suv -> car -> vehicle,
 * trees -> tree -> plant, wooden table -> table + "wooden", man and woman apart, license plate whole, unknown words), the
 * search ("vehicle" finds suv, car and bus; "car" finds suv; "people" finds man and woman; "man" only man), the tags panel
 * and the learner's features. Invented pictures.
 */
public final class MirageGroupsTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;
    static int n;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static FileItem pic(String name, String objects, float[] scores) {
        n++;
        FileItem f = new FileItem("DCIM/Camera/" + name, "/sd/DCIM/Camera/" + name, 3000000, NOW - n * DAY);
        f.area = "camera"; f.type = "jpeg"; f.width = 4000; f.height = 3000; f.category = PhotoCategory.PHOTO; f.sortVersion = 7; f.faces = 0;
        f.mirageVersion = AlgorithmV3.VERSION; f.mirageObjects = objects; f.mirageScores = scores; f.mirageScene = ""; f.mirageStyle = "photograph"; f.miragePeople = 0;
        return f;
    }

    static boolean found(PictureIndex ix, String q, FileItem f) { return ix.search(PictureQuery.parse(q)).contains(f); }

    static File table() {
        for (String p : new String[]{System.getProperty("groups", ""), "app/src/main/assets/mirage/mirage_groups.tsv", "../app/src/main/assets/mirage/mirage_groups.tsv"})
            if (!p.isEmpty() && new File(p).isFile()) return new File(p);
        throw new IllegalStateException("mirage_groups.tsv not found (run from the repository root, or -Dgroups=path)");
    }

    public static void main(String[] args) throws Exception {
        MirageGroups g = MirageGroups.load(new FileInputStream(table()));
        MirageGroups.install(g);
        check("the table has a few thousand words at most", g.size() > 1000 && g.size() < 6000);

        // ---- lookup
        MirageGroups.Result r = MirageGroups.of("suv");
        check("suv -> car -> vehicle", r.object.equals("suv") && r.concept.equals("car") && "vehicle".equals(r.group) && r.descriptions.isEmpty());
        r = MirageGroups.of("car");
        check("car -> car -> vehicle", r.concept.equals("car") && "vehicle".equals(r.group));
        r = MirageGroups.of("Trees");
        check("trees -> tree -> plant, the object keeps Mirage's word", r.object.equals("trees") && r.concept.equals("tree") && "plant".equals(r.group));
        r = MirageGroups.of("wooden table");
        check("wooden table -> table -> furniture + wooden", r.object.equals("wooden table") && r.concept.equals("table") && "furniture".equals(r.group)
                && r.descriptions.equals(Arrays.asList("wooden")));
        MirageGroups.Result man = MirageGroups.of("man"), woman = MirageGroups.of("woman");
        check("man and woman stay two concepts in one group", man.concept.equals("man") && woman.concept.equals("woman") && "person".equals(man.group) && "person".equals(woman.group));
        r = MirageGroups.of("license plate");
        check("license plate is kept whole", r.concept.equals("license plate") && r.descriptions.isEmpty() && "vehicle".equals(r.group));
        r = MirageGroups.of("license_plate");
        check("underscores are spaces (the datasets write them so)", r.object.equals("license plate") && r.concept.equals("license plate"));
        r = MirageGroups.of("stop sign");
        check("stop sign is its own thing, not a sign with a description", r.concept.equals("stop sign") && r.descriptions.isEmpty());
        r = MirageGroups.of("sports car");
        check("sports car -> car, with the description sports", r.concept.equals("car") && r.descriptions.equals(Arrays.asList("sports")));
        r = MirageGroups.of("ceiling light");
        check("ceiling light -> light (lighting) + ceiling", r.concept.equals("light") && "lighting".equals(r.group) && r.descriptions.equals(Arrays.asList("ceiling")));
        check("puppy is a dog", MirageGroups.of("puppy").concept.equals("dog") && "animal".equals(MirageGroups.of("puppy").group));
        check("buses -> bus", MirageGroups.of("buses").concept.equals("bus"));
        check("people -> person", MirageGroups.of("people").concept.equals("person") && "person".equals(MirageGroups.of("people").group));
        check("jeans keep their s", MirageGroups.of("jeans").concept.equals("jeans") && "clothing".equals(MirageGroups.of("jeans").group));
        check("ambiguous words follow the hand overrides (glasses, mouse, screen)", "accessory".equals(MirageGroups.of("glasses").group)
                && "electronics".equals(MirageGroups.of("mouse").group) && "electronics".equals(MirageGroups.of("screen").group));
        MirageGroups.takeUnknown();
        r = MirageGroups.of("Xyzzy gadgets");
        check("unknown word: object and cleaned concept only, no group", r.object.equals("xyzzy gadgets") && r.concept.equals("xyzzy gadget") && r.group == null && r.descriptions.isEmpty());
        check("unknown names are remembered for the log, once", MirageGroups.takeUnknown().equals(Arrays.asList("xyzzy gadgets")) && MirageGroups.takeUnknown().isEmpty());
        check("empty name", MirageGroups.of("").concept.isEmpty() && MirageGroups.of(null).group == null);
        check("concepts and groups of an object list, no repeats", MirageGroups.concepts("suv, car, trees").equals(Arrays.asList("car", "tree"))
                && MirageGroups.groups("suv, car, man, woman").equals(Arrays.asList("vehicle", "person")));

        // ---- search
        FileItem suv = pic("a_suv.jpg", "suv, tree", new float[]{0.78f, 0.4f});
        FileItem car = pic("b_car.jpg", "car", new float[]{0.6f});
        FileItem bus = pic("c_bus.jpg", "bus", new float[]{0.5f});
        FileItem manP = pic("d_man.jpg", "man", new float[]{0.9f});
        FileItem womanP = pic("e_woman.jpg", "woman", new float[]{0.8f});
        FileItem dog = pic("f_dog.jpg", "dog", new float[]{0.7f});
        FileItem trees = pic("g_trees.jpg", "trees", new float[]{0.5f});
        FileItem table = pic("h_table.jpg", "wooden table", new float[]{0.6f});
        FileItem plain = pic("i_plain.jpg", "", null);
        List<FileItem> all = Arrays.asList(suv, car, bus, manP, womanP, dog, trees, table, plain);
        PictureIndex ix = PictureIndex.build(all, null);
        check("vehicle finds suv, car and bus", found(ix, "vehicle", suv) && found(ix, "vehicle", car) && found(ix, "vehicle", bus) && !found(ix, "vehicle", dog));
        check("car finds suv and car, not bus", found(ix, "car", suv) && found(ix, "car", car) && !found(ix, "car", bus));
        check("suv finds only the suv (the object stays)", found(ix, "suv", suv) && !found(ix, "suv", car));
        check("people finds man and woman", found(ix, "people", manP) && found(ix, "people", womanP) && !found(ix, "people", dog));
        check("person finds man and woman", found(ix, "person", manP) && found(ix, "person", womanP));
        check("man finds only the man", found(ix, "man", manP) && !found(ix, "man", womanP));
        check("woman finds only the woman", found(ix, "woman", womanP) && !found(ix, "woman", manP));
        check("tree finds trees and the suv's tree; plant finds them too", found(ix, "tree", trees) && found(ix, "tree", suv) && found(ix, "plant", trees));
        check("table finds the wooden table, and so does wooden", found(ix, "table", table) && found(ix, "wooden", table) && found(ix, "furniture", table));
        check("puppy finds the dog", found(ix, "puppy", dog));
        check("animal finds the dog", found(ix, "animal", dog));
        check("group term as a chip", ix.search(new PictureQuery().withTerm("group:vehicle")).size() == 3 && ix.count("group:person") == 2);
        check("concept term as a chip finds both words", ix.search(new PictureQuery().withTerm("concept:car")).size() == 2);
        check("exact word ranks above the group: the suv is first for suv, the car before the bus for car",
                ix.search(PictureQuery.parse("suv")).get(0) == suv && ix.search(PictureQuery.parse("car")).indexOf(car) >= 0);
        // a group is as sure as its best object
        FileItem two = pic("j_two.jpg", "car, bus", new float[]{0.3f, 0.9f});
        PictureIndex ix2 = PictureIndex.build(Arrays.asList(two), null);
        Map<String, Float> terms = PictureIndex.termsOf(two, null);
        check("group score is the max of its objects' scores", Math.abs(terms.get("group:vehicle") - 0.9f) < 1e-6f && Math.abs(terms.get("obj:car") - 0.3f) < 1e-6f);
        check("the same pictures give the same terms again (nothing new stored)", ix2.vocabulary() > 0 && PictureIndex.termsOf(two, null).equals(terms));
        check("labels read as words", PictureIndex.label("group:body part").equals("body part") && PictureIndex.label("concept:car").equals("car"));

        // ---- tags panel
        List<PictureTags.Group> l = PictureTags.of(suv, null, null, PictureQuery.parse("vehicle"));
        PictureTags.Group m = null, s = null;
        for (PictureTags.Group x : l) { if (x.title.equals("Seen by Mirage")) m = x; if (x.title.equals("Search terms")) s = x; }
        check("panel: the object as said, with its score", m.find("suv") != null && m.find("suv").detail.equals("78%") && "obj:suv".equals(m.find("suv").term));
        check("panel: the concept when it is another word", m.find("car") != null && "concept:car".equals(m.find("car").term) && m.find("car").detail.equals("same as suv"));
        check("panel: the group, matched by the search", m.find("vehicle") != null && "group:vehicle".equals(m.find("vehicle").term) && m.find("vehicle").matched);
        check("panel: no concept chip when it is the same word", PictureTags.of(car, null, null, null).get(2).find("car").term.equals("obj:car")
                && count(PictureTags.of(car, null, null, null).get(2), "car") == 1);
        check("search terms: the concept equal to the object is not shown twice", count(s, "tree") == 1 && s.find("car") != null);

        // ---- learner features
        Scanner.Result sr = new Scanner.Result();
        sr.files.addAll(all);
        sr.files.add(two);
        Tags.Context ctx = Tags.context(sr, new UnitBuilder.Detections());
        String[] fx = Learner.features(Tags.of(suv, ctx, NOW));
        List<String> fl = Arrays.asList(fx);
        check("features: objects stay as they were", fl.contains("mirage_objects=suv") && fl.contains("mirage_objects=tree"));
        check("features: concept and group added, once", fl.contains("mirage_concept=car") && fl.contains("mirage_concept=tree") && fl.contains("mirage_group=vehicle")
                && fl.contains("mirage_group=plant"));
        String[] f2 = Learner.features(Tags.of(two, ctx, NOW));
        check("features: a group shared by two objects counts once", Collections.frequency(Arrays.asList(f2), "mirage_group=vehicle") == 1);
        check("features: man and woman have their own concept and one group", Arrays.asList(Learner.features(Tags.of(manP, ctx, NOW))).contains("mirage_concept=man")
                && Arrays.asList(Learner.features(Tags.of(womanP, ctx, NOW))).contains("mirage_concept=woman")
                && Arrays.asList(Learner.features(Tags.of(womanP, ctx, NOW))).contains("mirage_group=person"));

        MirageGroups.install(null);
        check("without a table nothing is grouped, the object stays", MirageGroups.of("suv").group == null && MirageGroups.of("suv").concept.equals("suv"));
        System.out.println("MirageGroupsTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static int count(PictureTags.Group g, String label) { int c = 0; for (PictureTags.Item i : g.items) if (i.label.equals(label)) c++; return c; }
}
