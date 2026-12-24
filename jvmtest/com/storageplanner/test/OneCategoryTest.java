package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** One category per picture (4.6): how Mirage's answer and the app's own are settled into it, and what old rules become. */
public final class OneCategoryTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    /** A picture the app itself sorted as v2 (with that date), and, when v3 is not null, Mirage as v3 naming those things. */
    static FileItem pic(String v2, long v2Date, String v3, long v3Date, String objects, int faces) {
        FileItem f = new FileItem("DCIM/Camera/a.jpg", "/sd/DCIM/Camera/a.jpg", 2000000, NOW - 90 * DAY);
        f.area = "camera"; f.type = "jpeg"; f.width = 4000; f.height = 3000; f.sortVersion = 7; f.faces = faces;
        f.category = f.v2Category = v2; f.catDate = f.v2Date = v2Date; f.text = "some words";
        if (v3 != null) {
            f.mirageVersion = AlgorithmV3.VERSION; f.mirageStyle = AlgorithmV3.PHOTOGRAPH; f.miragePeople = 0; f.mirageObjects = objects; f.mirageScene = "";
            f.v3Category = v3; f.v3Date = v3Date;
        }
        PhotoCategory.settle(f);
        return f;
    }

    static String cat(String v2, String v3, String objects, int faces) { return pic(v2, 0, v3, 0, objects, faces).category; }

    static String tags(String t) { return TrainSet.join(OneCategory.of(t.split(" "))); }

    static String whens(Rule r) {
        StringBuilder b = new StringBuilder();
        for (Rule.Condition c : r.when) b.append(b.length() == 0 ? "" : "; ").append(c.toText());
        return b.toString();
    }

    static Rule loaded(String... when) {
        StringBuilder b = new StringBuilder("storage-planner-rules 1\nrule user_7\nname Mine\nenabled yes\naction delete\n");
        for (String w : when) b.append("when ").append(w).append('\n');
        List<Rule> l = RuleSet.fromText(b.append("end\n").toString()).rules;
        return l.get(l.size() - 1);
    }

    public static void main(String[] a) throws Exception {
        // ---- which answer
        check("Mirage has not looked: the app's own", cat("receipt", null, null, 0).equals("receipt"));
        check("Mirage has looked: Mirage's", cat("receipt", "photo", "table", 0).equals("photo"));
        check("People needs a face, or a man, woman or child by name", cat("photo", "people", "person, tree", 0).equals("photo")
                && cat("photo", "people", "person", -1).equals("photo") && cat("photo", "people", "person", 1).equals("people")
                && cat("photo", "people", "tree, young_woman", 0).equals("people") && cat("photo", "people", "Baby", 0).equals("people")
                && cat("photo", "people", "mannequin, snowman statue, human hand", 0).equals("photo"));
        check("a photo with a face is a photo of People", cat("people", "photo", "tree", 2).equals("people"));
        check("the app's own People stands in as it is", cat("people", null, null, 1).equals("people"));

        // ---- "a code" from Mirage does not undo a paper the app read around the code
        for (String paper : new String[] {"receipt", "bill", "payment", "ticket", "document"})
            check("a " + paper + " with a code on it stays one", pic(paper, 5, "qr", 0, "", 0).category.equals(paper) && pic(paper, 5, "qr", 0, "", 0).catDate == 5 && pic("qr", 0, paper, 5, "", 0).category.equals(paper)
                    && tags("category=" + paper + " mirage_category=qr").contains("category=" + paper));
        check("otherwise a code is a code", pic("photo", 0, "qr", 0, "", 0).category.equals("qr") && pic("people", 0, "qr", 0, "", 0).category.equals("qr"));

        // ---- the date goes with the category
        check("the date Mirage read", pic("ticket", 5, "ticket", 9, "", 0).catDate == 9);
        check("same kind, only the app read a date: that one", pic("ticket", 5, "ticket", 0, "", 0).catDate == 5);
        check("another kind: the app's date is not taken over", pic("ticket", 5, "receipt", 0, "", 0).catDate == 0);
        check("not looked at: the app's date", pic("ticket", 5, null, 0, null, 0).catDate == 5);

        // ---- settling again changes nothing, whichever way round things arrive
        FileItem f = pic("receipt", 5, "people", 0, "person", 0);
        PhotoCategory.settle(f);
        check("settled twice is the same", f.category.equals("photo") && f.catDate == 0 && f.v2Category.equals("receipt") && f.v3Category.equals("people"));

        // ---- ID documents: either answer protects
        Tags.Context ctx = Tags.context(new Scanner.Result(), new UnitBuilder.Detections());
        FileItem idOwn = pic("id", 0, "document", 0, "card", 0), idMirage = pic("document", 0, "id", 0, "card", 0), idNone = pic("document", 0, "document", 0, "card", 0);
        check("ID by either answer is an ID document", PhotoCategory.idDocument(idOwn) && PhotoCategory.idDocument(idMirage) && !PhotoCategory.idDocument(idNone)
                && Tags.of(idOwn, ctx, NOW).idDocument && Tags.of(idMirage, ctx, NOW).idDocument && !Tags.of(idNone, ctx, NOW).idDocument);
        check("the words of an ID document are not kept", idOwn.text == null && idMirage.text == null && idNone.text != null);

        // ---- files this does not concern
        FileItem pdf = new FileItem("Download/a.pdf", "/sd/Download/a.pdf", 1000, NOW);
        pdf.area = "download"; pdf.type = "pdf"; pdf.category = PhotoCategory.ID; pdf.catDate = 7; pdf.text = "x";
        PhotoCategory.settle(pdf);
        check("a PDF is left alone", pdf.category.equals("id") && pdf.catDate == 7 && "x".equals(pdf.text) && pdf.v2Category == null);

        // ---- faces that turn out not to be faces
        FileItem tag = pic("people", 0, null, 0, null, 1);
        tag.facesUnsure = 1;
        Faces.dropUnsure(tag, 0);
        PhotoCategory.settle(tag);
        check("an unsure face Mirage does not see: neither answer stays People", tag.category.equals("photo") && tag.v2Category.equals("photo"));

        // ---- results saved by 4.6.1 hold the app's own category; loading settles it
        Scanner.Result r = new Scanner.Result();
        FileItem old = pic("receipt", 5, "people", 0, "woman, menu", 0);
        old.category = old.v2Category; old.catDate = old.v2Date; old.v2Category = null; old.v2Date = 0;      // as 4.6.1 had it in memory
        pdf.pdfVersion = 1;
        r.files.add(old); r.files.add(pdf);
        ResultStore.Saved s = new ResultStore.Saved();
        s.result = r; s.est = new Estimates();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ResultStore.write(o, s);
        Scanner.Result back = ResultStore.read(new ByteArrayInputStream(o.toByteArray())).result;
        FileItem b = back.files.get(0), p = back.files.get(1);
        check("4.6.1's results: Mirage's category from the first start", b.category.equals("people") && b.v2Category.equals("receipt") && b.v2Date == 5 && b.catDate == 0);
        check("4.6.1's results: a PDF keeps its kind", p.category.equals("id") && p.catDate == 7 && p.v2Category == null);

        // ---- your own rules that asked for Mirage's category
        check("a rule on Mirage's category asks for the category, once Mirage has looked", whens(loaded("mirage_category = greeting", "age_days > 5"))
                .equals("category = greeting; age_days > 5; mirage_looked is yes"));
        check("a rule on both keeps one", whens(loaded("category = greeting", "mirage_category = greeting", "mirage_looked is yes")).equals("category = greeting; mirage_looked is yes"));
        check("a rule on two different ones keeps both", whens(loaded("category = photo", "NOT mirage_category in people, id")).equals("category = photo; NOT category in people, id; mirage_looked is yes"));
        Rule plain = loaded("category = greeting", "category = greeting");
        check("a rule that never asked for it is not touched", whens(plain).equals("category = greeting; category = greeting"));
        check("such a rule stays switched on", loaded("mirage_category = greeting").enabled && loaded("mirage_category = greeting").problem() == null);
        String ref = "storage-planner-rules 1\nrule old_reference_photo\nbuiltin yes\nenabled yes\naction delete\nwhen reference_photo is yes\nwhen age_days > ";
        check("the reference photo rule you never changed gets today's conditions", whens(RuleSet.fromText(ref + "60\nend\n").find("old_reference_photo"))
                .equals("reference_photo is yes; category in photo,qr; age_days > 60"));
        check("the one whose number you changed keeps your number", whens(RuleSet.fromText(ref + "30\nend\n").find("old_reference_photo")).equals("reference_photo is yes; category in photo,qr; age_days > 30"));

        // ---- tags saved with two categories (core/OneCategory)
        check("saved tags: Mirage's category, and what follows from it", tags("category=photo mirage_category=receipt date_in_picture=no scene=food id_document=no").equals("category=receipt date_in_picture=no scene=document id_document=no")
                && tags("category=receipt date_in_picture=yes days_since_date_in_picture=4-8 scene=document mirage_category=graphic").equals("category=graphic date_in_picture=no")
                && tags("category=ticket date_in_picture=yes days_since_date_in_picture=4-8 mirage_category=receipt").equals("category=receipt date_in_picture=yes days_since_date_in_picture=4-8 scene=document"));
        check("saved tags: the People check", tags("category=photo faces=0 mirage_objects=person mirage_category=people").equals("category=photo faces=0 mirage_objects=person")
                && tags("category=photo faces=0 mirage_objects=old_man mirage_category=people").startsWith("category=people") && tags("category=people faces=1-2 mirage_category=photo").startsWith("category=people"));
        check("saved tags: ID by either", tags("category=id id_document=yes mirage_category=document").contains("id_document=yes") && tags("category=document id_document=no mirage_category=id").contains("id_document=yes"));
        check("saved tags without a second category stay", tags("category=receipt scene=other days_since_date_in_picture=0").equals("category=receipt scene=other days_since_date_in_picture=0"));
        // the same as tools/learner-lab/one_category.py, on every row of the datasets: usage OneCategoryTest PYTHON_OUTPUT CSV...
        if (a.length > 1) {
            java.util.List<String> py = java.nio.file.Files.readAllLines(new java.io.File(a[0]).toPath(), java.nio.charset.StandardCharsets.UTF_8);
            int n = 0, same = 0;
            for (int i = 1; i < a.length; i++) {
                java.util.List<String> ls = java.nio.file.Files.readAllLines(new java.io.File(a[i]).toPath(), java.nio.charset.StandardCharsets.UTF_8);
                java.util.List<String> head = PhoneTrainingLab.split(ls.get(0));
                for (String ln : ls.subList(1, ls.size())) {
                    java.util.List<String> c = PhoneTrainingLab.split(ln);
                    String mine = c.get(head.indexOf("id")) + "\t" + tags(c.get(head.indexOf("tags")));
                    if (n < py.size() && py.get(n).equals(mine)) same++;
                    n++;
                }
            }
            check("the computer's converter gives the same on all " + n + " rows", n == py.size() && same == n && n > 1000);
        }

        System.out.println("OneCategoryTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
