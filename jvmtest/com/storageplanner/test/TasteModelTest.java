package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import com.storageplanner.core.Scanner;

/**
 * The trained model (core/TasteModel): the shipped model file reads and gives the trainer's answers (its check lines), a
 * damaged, older or newer file is refused, it answers only in its places, and in the plan a sure answer changes a
 * suggestion within the limits of a release build. (FinalPlanTest has the limits one by one.)
 * usage: TasteModelTest [models/taste-model.tsv]
 */
public final class TasteModelTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    /** A small model; its check line is for one picture with these tags and these sums. */
    static String model(String weights, String checkTags, double... z) {
        double s = 0; StringBuilder c = new StringBuilder("check");
        for (double x : z) s += Math.exp(x);
        for (double x : z) c.append(String.format(Locale.ROOT, "\t%.6f", Math.exp(x) / s));
        return "format\t4\nactions\tdelete,compress,extra_compress\nversion\t7\ntrained\t2026-12-24\nexamples\t1454\nplaces\tscreenshot,camera,wa_image\naccuracy\t0.730\t0.450\t333\n"
                + "bias\t0\t0\t0\n" + weights + c + "\t" + checkTags + "\n";
    }

    static FileItem pic(String rel, String area, int faces, long size) {
        FileItem f = new FileItem(rel, "/sd/" + rel, size, NOW - 5 * DAY);
        f.area = area; f.type = "jpeg"; f.width = 1080; f.height = 2400; f.faces = faces;
        return f;
    }

    static String refused(String text) { try { TasteModel.parse(text); return null; } catch (Exception e) { return String.valueOf(e.getMessage()); } }

    public static void main(String[] a) throws Exception {
        // ---- the shipped model
        File shipped = new File(a.length > 0 ? a[0] : "models/taste-model.tsv");
        if (shipped.isFile()) {
            TasteModel m = TasteModel.parse(new String(Files.readAllBytes(shipped.toPath()), StandardCharsets.UTF_8));
            check("shipped model reads, its checks match the trainer", m.version >= 5 && m.size() > 0 && !m.places.isEmpty() && m.accuracyOf > 0);
        } else System.out.println("(no shipped model at " + shipped + ")");

        // ---- reading
        String w = "w\tarea=screenshot\t4\t-2\t-2\nw\tarea=camera\t0.1\t0.3\t0\nw\tfaces=0\t0.5\t0\t0\nw\tpaper_share=60-80\t-2\t-2\t4\n";
        String text = model(w, "area=screenshot faces=0", 4.5, -2, -2);
        TasteModel m = TasteModel.parse(text);
        double[] p = m.probs(new String[] {"area=screenshot", "faces=0", "unknown=tag"});
        check("probabilities: unknown tags ignored, sum to 1", Math.abs(p[0] + p[1] + p[2] - 1) < 1e-9 && p[0] > 0.99);
        check("written and read again: the same model", TasteModel.parse(m.toText(Collections.singletonList(new String[] {"area=camera", "faces=0"}))).toText(new ArrayList<String[]>()).equals(m.toText(new ArrayList<String[]>())));
        check("the tags that push toward delete, strongest first", m.pushes(new String[] {"area=screenshot", "faces=0", "area=camera"}, true, 3).matches("area=screenshot \\(\\+6.00\\), faces=0 .*"));
        check("and away from it", m.pushes(new String[] {"area=screenshot", "area=camera"}, false, 3).startsWith("area=camera (-"));
        for (int v = 1; v <= 3; v++) check("format " + v + " is refused", refused(text.replace("format\t4", "format\t" + v)).contains("older app"));
        check("a newer format is refused", refused(text.replace("format\t4", "format\t5")).contains("newer than this app"));
        check("a file whose checks do not match is refused", refused(text.replace("area=screenshot\t4\t", "area=screenshot\t1\t")).contains("check answers"));
        check("without its actions, with one unknown, twice, or without a delete: refused", refused(text.replaceAll("actions.*\n", "")) != null && refused(text.replace("delete,compress,extra", "delete,shrink,extra")) != null
                && refused(text.replace("delete,compress,extra_compress", "delete,delete,compress")) != null && refused(text.replace("delete,compress,extra_compress", "keep,compress,extra_compress")) != null);
        check("a missing number, a short line, no check lines, not a model: refused", refused(text.replace("bias\t0\t0\t0", "bias\tNaN\t0\t0")) != null && refused(text.replace("bias\t0\t0\t0", "bias\t0\t0")) != null
                && refused(text.replaceAll("check.*\n", "")) != null && refused("hello") != null && refused("") != null && refused(null) != null);
        String four = "format\t4\nactions\tdelete,compress,extra_compress,keep\nversion\t9\nplaces\tcamera\nbias\t0\t0\t0\t2\ncheck\t0.096\t0.096\t0.096\t0.711\tarea=camera\n";
        TasteModel mk = TasteModel.parse(four);
        check("a model with a keep column would work too", mk.says(pic("DCIM/Camera/k.jpg", "camera", 0, 1000), new String[0]).action.equals(FinalPlan.KEEP));

        // ---- answers
        FileItem paper = pic("DCIM/Camera/IMG_9.jpg", "camera", 0, 2000000);
        TasteModel.Says sp = m.says(paper, new String[] {"area=camera", "paper_share=60-80"});
        check("extra compress: compress in a plan", sp.action.equals(FinalPlan.COMPRESS) && sp.label.equals(TasteModel.EXTRA_COMPRESS) && !sp.delete() && sp.sure());
        check("in words", sp.why.startsWith("The trained model (version 7) is 9") && sp.why.contains("you would not delete it; mainly because of paper_share=60-80"));
        if (a.length > 1) System.out.println(sp.why);
        TasteModel.Says sd = m.says(paper, new String[] {"area=screenshot"}), su = m.says(paper, new String[] {"area=camera"});
        TasteModel three = TasteModel.parse("format\t4\nactions\tdelete,compress,extra_compress\nversion\t1\nplaces\tcamera\nbias\t" + Math.log(0.45) + "\t" + Math.log(0.40) + "\t" + Math.log(0.15) + "\nw\tx=y\t0\t0\t0\ncheck\t0.45\t0.4\t0.15\ta=b\n");
        TasteModel.Says close = three.says(paper, new String[0]);
        check("45% delete, 40% compress, 15% extra: not a delete, everywhere", !close.delete() && close.action.equals(FinalPlan.COMPRESS) && close.label.equals("compress") && !three.deletes(new String[0]) && close.why.contains("would not delete") && close.from == three);
        check("sure of a delete, and not sure", sd.delete() && sd.sure() && !su.sure());
        check("copies and pictures that are never deleted are known from their tags", m.says(paper, new String[] {"sent_copy=yes"}).copy && m.says(paper, new String[] {"category=people"}).guarded
                && m.says(paper, new String[] {"mirage_people=1-2"}).guarded && m.says(paper, new String[] {"id_document=yes"}).guarded && m.says(paper, new String[] {"favourite=yes"}).guarded
                && !m.says(paper, new String[] {"faces=0", "mirage_people=0", "id_document=no"}).guarded && !sd.copy);

        // ---- in a plan
        FileItem shot = pic("Pictures/Screenshots/Screenshot_1.png", "screenshot", 0, 300000);
        shot.type = "png";
        FileItem meme = pic("WhatsApp/Media/WhatsApp Images/IMG-20261101-WA0001.jpg", "wa_image", 0, 300000), cam = pic("DCIM/Camera/IMG_1.jpg", "camera", 0, 3000000);
        meme.category = PhotoCategory.GRAPHIC; meme.sortVersion = 7;
        FileItem old = new FileItem(meme.rel, meme.abs, meme.size, NOW - 20 * DAY);
        old.area = meme.area; old.type = "jpeg"; old.width = 1080; old.height = 2400; old.faces = 0; old.category = PhotoCategory.GRAPHIC; old.sortVersion = 7;
        FileItem doc = pic("Download/a.jpg", "download", 0, 500000);
        Scanner.Result r = new Scanner.Result();
        r.now = NOW;
        r.files.addAll(Arrays.asList(shot, old, cam, doc));
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults());
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        Tags.Context ctx = Tags.context(r, ub.det);
        TasteModel keeps = TasteModel.parse(model(w + "w\tarea=wa_image\t-4\t2\t0\n", "area=wa_image", -4, 2, 0));
        Map<String, TasteModel.Says> says = TasteModel.sayAll(keeps, r.files, ctx, NOW);
        check("only the places it was trained on", says.containsKey(shot.rel) && says.containsKey(cam.rel) && !says.containsKey(doc.rel));
        List<FinalPlan.Entry> l = FinalPlan.build(r.files, units, new HashMap<String, String>(), new HashSet<String>(), new HashMap<String, String>(), says, null, null);
        FinalPlan.Entry es = find(l, shot), em = find(l, old);
        check("sure of a delete the rules do not suggest: left alone", es.model.delete() && es.model.sure() && !es.byModel && !FinalPlan.DELETE.equals(es.action));
        check("sure that an old forward stays: not deleted", FinalPlan.DELETE.equals(em.suggestedAction) && em.byModel && !FinalPlan.DELETE.equals(em.action));
        String ex = "", ex2 = "";
        for (Explain.Section s : Explain.of(em, ctx, RuleSet.defaults(), NOW)) for (String[] ln : s.lines) ex += ln[0] + ": " + ln[1] + "\n";
        for (Explain.Section s : Explain.of(es, ctx, RuleSet.defaults(), NOW)) for (String[] ln : s.lines) ex2 += ln[0] + ": " + ln[1] + "\n";
        check("the card says so", ex.contains("(suggested by the trained model)") && ex.contains("Trained model: The trained model") && ex.contains("It changed the suggestion"));
        check("and where it was not allowed to", ex2.contains("It left the suggestion"));
        if (a.length > 1) System.out.println(ex);

        System.out.println("TasteModelTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static FinalPlan.Entry find(List<FinalPlan.Entry> l, FileItem f) { for (FinalPlan.Entry e : l) if (e.file == f) return e; return null; }
}
