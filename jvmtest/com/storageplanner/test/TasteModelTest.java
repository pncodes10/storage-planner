package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import com.storageplanner.core.Scanner;

/**
 * The trained model (core/TasteModel): the shipped model file reads and gives the trainer's answers (its check lines),
 * a damaged or newer file is refused, and in the plan a sure answer changes a suggestion (labelled), an unsure one or one
 * that would delete a photo with people does not, your choices win, and files outside its places are left alone.
 * usage: TasteModelTest [models/taste-model.tsv]
 */
public final class TasteModelTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static String model(String extraWeights, String checkTags, double[] z, double temp, double threshold) {
        double m = Math.max(z[0], Math.max(z[1], z[2])), s = 0; double[] p = new double[3];
        for (int k = 0; k < 3; k++) { p[k] = Math.exp(z[k] / temp - m / temp); s += p[k]; }
        return "format\t1\nversion\t3\ntrained\t2026-12-05\nexamples\t339\nplaces\tscreenshot,camera,wa_image\ntemperature\t" + temp
                + "\nthreshold\t" + threshold + "\naccuracy\t0.74\t0.35\nbias\t0\t0\t0\n" + extraWeights
                + String.format(Locale.ROOT, "check\t%.6f\t%.6f\t%.6f\t%s\n", p[0] / s, p[1] / s, p[2] / s, checkTags);
    }

    static FileItem pic(String rel, String area, int faces, long size) {
        FileItem f = new FileItem(rel, "/sd/" + rel, size, NOW - 5 * DAY);
        f.area = area; f.type = "jpeg"; f.width = 1080; f.height = 2400; f.faces = faces;
        return f;
    }

    public static void main(String[] a) throws Exception {
        // ---- the shipped model
        File shipped = new File(a.length > 0 ? a[0] : "models/taste-model.tsv");
        if (shipped.isFile()) {
            TasteModel m = TasteModel.parse(new String(Files.readAllBytes(shipped.toPath()), StandardCharsets.UTF_8));
            check("shipped model reads, its checks match the trainer", m.version >= 1 && m.size() > 0 && m.threshold > 0.34 && !m.places.isEmpty());
        } else System.out.println("(no shipped model at " + shipped + ")");

        // ---- a small model: screenshots -> delete (sure), the camera -> compress (unsure)
        String w = "w\tarea=screenshot\t-2\t-2\t4\nw\tarea=camera\t0\t0.3\t0.1\nw\tfaces=0\t0\t0\t0.5\n";
        String text = model(w, "area=screenshot faces=0", new double[] {-2, -2, 4.5}, 1.0, 0.8);
        TasteModel m = TasteModel.parse(text);
        double[] p = m.probs(new String[] {"area=screenshot", "faces=0", "unknown=tag"});
        check("probabilities: unknown tags ignored, sum to 1", Math.abs(p[0] + p[1] + p[2] - 1) < 1e-9 && p[2] > 0.99);
        String push = m.pushes(new String[] {"area=screenshot", "faces=0", "area=camera"}, 2, true, 3);
        check("the tags that push toward delete, strongest first", push.startsWith("area=screenshot (+") && push.contains("faces=0"));
        check("and against", m.pushes(new String[] {"area=screenshot"}, 0, false, 3).startsWith("area=screenshot (-"));
        boolean refused = false;
        try { TasteModel.parse(text.replace("w\tarea=screenshot\t-2\t-2\t4", "w\tarea=screenshot\t-2\t-2\t1")); } catch (Exception e) { refused = true; }
        check("a file whose checks do not match is refused", refused);
        refused = false;
        try { TasteModel.parse(text.replace("format\t1", "format\t4")); } catch (Exception e) { refused = true; }
        check("a newer format is refused", refused);
        refused = false;
        try { TasteModel.parse(text.replace("format\t1", "format\t2")); } catch (Exception e) { refused = true; }
        check("format 2 without an actions line is refused", refused);

        // ---- format 2 (the dataset model): columns delete, compress, extra_compress
        String w2 = "w\tarea=screenshot\t4\t-2\t-2\nw\tarea=camera\t0.1\t0.3\t0\nw\tpaper_share=60-80\t-2\t-2\t4\n";
        String text2 = model(w2, "area=screenshot", new double[] {4, -2, -2}, 1.0, 0.8).replace("format\t1\n", "format\t2\nactions\tdelete,compress,extra_compress\n");
        TasteModel m2 = TasteModel.parse(text2);
        check("format 2 reads its columns", m2.labels[0].equals(FinalPlan.DELETE) && m2.labels[2].equals(TasteModel.EXTRA_COMPRESS)
                && m2.action(0).equals(FinalPlan.DELETE) && m2.action(2).equals(FinalPlan.COMPRESS));
        FileItem paper = pic("DCIM/Camera/IMG_9.jpg", "camera", 0, 2000000);
        TasteModel.Says sp = m2.says(paper, new String[] {"area=camera", "paper_share=60-80"});
        check("extra compress: compress in a plan, named in the reason", sp != null && sp.action.equals(FinalPlan.COMPRESS)
                && sp.label.equals(TasteModel.EXTRA_COMPRESS) && sp.why.contains("extra compress"));
        TasteModel.Says sd = m2.says(paper, new String[] {"area=screenshot"});
        check("format 2 delete is delete", sd.action.equals(FinalPlan.DELETE) && sd.label.equals(FinalPlan.DELETE));
        check("format 1 columns stay keep, compress, delete", m.labels[0].equals(FinalPlan.KEEP) && m.action(2).equals(FinalPlan.DELETE));
        refused = false;
        try { TasteModel.parse(text2.replace("delete,compress,extra_compress", "delete,shrink,extra_compress")); } catch (Exception e) { refused = true; }
        check("an unknown action is refused", refused);
        refused = false;
        try { TasteModel.parse("hello"); } catch (Exception e) { refused = true; }
        check("not a model: refused", refused);

        // ---- format 3 (model 4 on): owner tags on every picture, a protect threshold, copies never spared
        String w3 = "w\tarea=wa_image\t0\t0\t0\nw\towner=yes\t1\t0\t0\nw\towner_area=wa_image\t2\t0\t0\nw\tscene=pet\t-4\t3\t0\n";
        // its check line gives the tags with the owner tags, as the trainer writes them: P(delete) from 1 + 2
        String text3 = model(w3, "area=wa_image owner=yes owner_area=wa_image", new double[] {3, 0, 0}, 1.0, 0.8)
                .replace("format\t1\n", "format\t3\nactions\tdelete,compress,extra_compress\nprotect\t0.7\nowner\tyes\n")
                + "d\tdelete\t1.00\tarea=wa_image owner=yes owner_area=wa_image\tabc123\nd\tcompress\t0.70\tarea=camera\n";
        TasteModel m3 = TasteModel.parse(text3);
        check("format 3 reads: owner, protect, d lines with and without an id", m3.owner && Math.abs(m3.protect - 0.7) < 1e-9
                && m3.data.size() == 2 && m3.data.get(0)[3].equals("abc123") && m3.data.get(1)[3].isEmpty());
        double[] q = m3.probs(new String[] {"area=wa_image"});
        double[] q2 = m3.probs(new String[] {"area=wa_image", "owner=yes", "owner_area=wa_image"});
        check("owner tags are added once, from the picture's area", Math.abs(q[0] - q2[0]) < 1e-12 && q[0] > 0.9
                && m3.withOwner(new String[] {"area=camera"}).length == 3 && m3.withOwner(new String[] {"owner=yes"}).length == 1);
        FileItem chat = pic("WhatsApp/Media/WhatsApp Images/IMG-1.jpg", "wa_image", 0, 100000);
        TasteModel.Says keepPet = m3.says(chat, new String[] {"area=wa_image", "scene=pet", "scene=pet", "scene=pet"});
        // owner 3 - pet 12 = -9 delete vs 9 compress: sure it is not a delete
        check("sure it is not a delete: spares a rules' delete", keepPet != null && !FinalPlan.DELETE.equals(keepPet.action)
                && m3.spares(keepPet, new String[] {"area=wa_image", "scene=pet"}));
        check("never spares a copy", !m3.spares(keepPet, new String[] {"area=wa_image", "scene=pet", "duplicate=yes"})
                && !m3.spares(keepPet, new String[] {"burst_extra=yes"}) && !m3.spares(keepPet, new String[] {"sent_copy=yes"}));
        TasteModel.Says half = m3.says(chat, new String[] {"area=wa_image", "scene=pet"});   // 3 - 4 = -1 delete, 3 compress
        check("below protect: does not spare", half.pDelete > 0.01 && (1 - half.pDelete >= 0.7) == m3.spares(half, new String[] {"area=wa_image"}));
        TasteModel.Says del = m3.says(chat, new String[] {"area=wa_image"});
        check("a delete never spares", FinalPlan.DELETE.equals(del.action) && !m3.spares(del, new String[] {"area=wa_image"}));
        TasteModel f2 = TasteModel.parse(text2 + "protect\t0.5\nowner\tyes\n");
        check("format 2 ignores owner and protect: protect is its threshold", !f2.owner && Math.abs(f2.protectAt() - f2.threshold) < 1e-9);
        refused = false;
        try { TasteModel.parse(text3.replace("protect\t0.7", "protect\t1.5")); } catch (Exception e) { refused = true; }
        check("a bad protect is refused", refused);

        // ---- in a plan
        FileItem shot = pic("Pictures/Screenshots/Screenshot_1.png", "screenshot", 0, 300000);
        shot.type = "png";
        FileItem shot2 = pic("Pictures/Screenshots/Screenshot_2.png", "screenshot", 0, 310000);
        shot2.type = "png";
        FileItem selfie = pic("Pictures/Screenshots/Screenshot_3.png", "screenshot", 2, 320000);
        selfie.type = "png";
        FileItem cam = pic("DCIM/Camera/IMG_1.jpg", "camera", 0, 3000000);
        cam.width = 4000; cam.height = 3000;
        FileItem doc = pic("Download/a.jpg", "download", 0, 500000);
        Scanner.Result r = new Scanner.Result();
        r.now = NOW;
        r.files.addAll(Arrays.asList(shot, shot2, selfie, cam, doc));
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults());
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        Tags.Context ctx = Tags.context(r, ub.det);
        Map<String, TasteModel.Says> says = TasteModel.sayAll(m, r.files, ctx, NOW);
        check("only the places it was trained on", says.containsKey(shot.rel) && says.containsKey(cam.rel) && !says.containsKey(doc.rel));
        Map<String, String> choices = new HashMap<String, String>();
        choices.put(shot2.rel, FinalPlan.KEEP);
        List<FinalPlan.Entry> l = FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>(), null, null, says);
        FinalPlan.Entry es = find(l, shot), es2 = find(l, shot2), ef = find(l, selfie), ec = find(l, cam);
        check("rules do not delete the screenshot", !FinalPlan.DELETE.equals(es.suggestedAction));
        check("sure: the model deletes it, labelled", FinalPlan.DELETE.equals(es.action) && es.byModel && !es.chosen && es.option != null
                && es.option.why.startsWith("The trained model (version 3") && FinalPlan.group(es, FinalPlan.DELETE).equals(FinalPlan.MODEL_DELETE));
        check("it frees the file's size", es.saved() == shot.size);
        check("your choice wins", FinalPlan.KEEP.equals(es2.action) && !es2.byModel && es2.model != null);
        check("never deletes a picture with faces", ef.action.equals(ef.suggestedAction) && !ef.byModel && FinalPlan.DELETE.equals(ef.model.action));
        check("unsure: shown, changes nothing", ec.model != null && !ec.model.decides && !ec.byModel && ec.action.equals(ec.suggestedAction));
        String ex = "";
        for (Explain.Section s : Explain.of(es, ctx, RuleSet.defaults(), NOW)) for (String[] ln : s.lines) ex += ln[0] + ": " + ln[1] + "\n";
        check("the card says so", ex.contains("(suggested by the trained model)") && ex.contains("Trained model: The trained model") && ex.contains("mainly because of area=screenshot"));
        if (a.length > 1) System.out.println(ex);
        List<FinalPlan.Entry> none = FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>(), null, null, null);
        check("no model: the rules' plan", find(none, shot).action.equals(find(none, shot).suggestedAction) && find(none, shot).model == null);

        System.out.println("TasteModelTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static FinalPlan.Entry find(List<FinalPlan.Entry> l, FileItem f) { for (FinalPlan.Entry e : l) if (e.file == f) return e; return null; }
}
