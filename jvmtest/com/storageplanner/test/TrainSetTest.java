package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Train the model (core/TrainSet): the same share from each place with what a place lacks going to the others, the
 * newest first and the places in turn, labels, and the CSV holding only pictures both labelled and analysed. Invented data.
 */
public final class TrainSetTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static List<FileItem> place(String area, int n) {
        List<FileItem> l = new ArrayList<FileItem>();
        for (int i = 0; i < n; i++) {
            FileItem f = new FileItem(area + "/IMG_" + i + ".jpg", "/sd/" + area + "/IMG_" + i + ".jpg", 100000 + i, NOW - i * DAY);
            f.area = area; l.add(f);
        }
        return l;
    }

    public static void main(String[] a) {
        Map<String, Integer> av = new LinkedHashMap<String, Integer>();
        av.put("camera", 5000); av.put("screenshot", 300); av.put("download", 40); av.put("wa_image", 900); av.put("wa_sent", 0); av.put("pictures", 120);
        Map<String, Integer> n = TrainSet.split(av, 1000);
        int sum = 0; for (int v : n.values()) sum += v;
        check("1,000 in all", sum == 1000);
        check("small places give all they have", n.get("download") == 40 && n.get("wa_sent") == 0 && n.get("pictures") == 120);
        check("the rest shared between the big places", Math.abs(n.get("camera") - n.get("wa_image")) <= 1 && n.get("screenshot") >= 200);
        Map<String, Integer> few = new LinkedHashMap<String, Integer>(); few.put("camera", 30); few.put("screenshot", 10);
        Map<String, Integer> nf = TrainSet.split(few, 1000);
        check("fewer pictures than wanted: all of them", nf.get("camera") == 30 && nf.get("screenshot") == 10);

        Map<String, List<FileItem>> by = new LinkedHashMap<String, List<FileItem>>();
        by.put("camera", place("camera", 50)); by.put("screenshot", place("screenshot", 3)); by.put("download", place("download", 50));
        TrainSet s = TrainSet.pick(by, 20);
        check("picked 20", s.files.size() == 20);
        check("places in turn, newest first", s.files.get(0).rel.equals("camera/IMG_0.jpg") && s.files.get(1).area.equals("screenshot")
                && s.files.get(2).area.equals("download") && s.files.get(3).rel.equals("camera/IMG_1.jpg"));
        Sample.Limit lim = s.limit();
        check("the analysis limit takes the same pictures", lim.newest && lim.counts.get("camera") + lim.counts.get("screenshot") + lim.counts.get("download") == 20
                && lim.counts.get("screenshot") == 3);
        List<FileItem> all = new ArrayList<FileItem>(); for (List<FileItem> l : by.values()) all.addAll(l);
        check("Sample.restrict with that limit gives exactly the set", new java.util.HashSet<FileItem>(Sample.restrict(all, lim)).equals(new java.util.HashSet<FileItem>(s.files)));

        // labels: 5 labelled, 3 analysed (two of them labelled) -> the CSV has those two
        for (int i = 0; i < 5; i++) s.labels.put(s.files.get(i).rel, i % 2 == 0 ? FinalPlan.KEEP : FinalPlan.DELETE);
        for (int i : new int[] {1, 3, 9}) {
            TrainSet.Row r = new TrainSet.Row(); r.type = "jpeg"; r.rules = FinalPlan.COMPRESS; r.reason = "Re-encode, smaller"; r.tags = new String[] {"area=" + s.files.get(i).area, "faces=0"};
            s.rows.put(s.files.get(i).rel, r);
        }
        check("counts", s.labelled() == 5 && s.analysed() == 3 && s.ready() == 2 && s.nextUnlabelled(0) == 5 && s.nextUnlabelled(2) == 5);
        String csv = s.csv();
        String[] lines = csv.split("\n");
        check("CSV: header and the two pictures labelled and analysed", lines.length == 3 && lines[0].startsWith("n,id,place,file_type,size_kb,label,rules_action"));
        check("CSV row: label, rules' action, quoted reason with a comma, tags", lines[1].startsWith("1,") && lines[1].contains(",delete,compress,\"Re-encode, smaller\",area=screenshot faces=0"));
        check("no file names in the CSV", !csv.contains("IMG_"));
        check("same picture, same id", TrainSet.id("a/b.jpg").equals(TrainSet.id("a/b.jpg")) && TrainSet.id("a/b.jpg").length() == 12);

        TrainSet back = TrainSet.fromText(s.filesText(), s.labelsText() + "junk\nx\tmaybe\n");
        check("round trip", back.files.size() == 20 && back.labels.equals(s.labels) && back.files.get(4).area.equals(s.files.get(4).area)
                && back.files.get(4).mtime == s.files.get(4).mtime);
        // extra compress: a training label, kept and exported; still not a plan action
        s.labels.put(s.files.get(3).rel, TrainSet.EXTRA_COMPRESS);
        check("extra_compress is a label, not a plan action", TrainSet.isLabel(TrainSet.EXTRA_COMPRESS) && !TrainSet.isAction(TrainSet.EXTRA_COMPRESS)
                && TrainSet.isLabel(FinalPlan.KEEP) && TrainSet.isLabel(FinalPlan.DELETE) && !TrainSet.isLabel("maybe"));
        check("extra_compress in the CSV", s.csv().contains(",extra_compress,compress,"));
        TrainSet back2 = TrainSet.fromText(s.filesText(), s.labelsText());
        check("extra_compress survives a restart", TrainSet.EXTRA_COMPRESS.equals(back2.labels.get(s.files.get(3).rel)));
        check("labels saved by an older version still load", TrainSet.fromText(s.filesText(), s.files.get(0).rel + "\tkeep\n").labels.size() == 1);
        check("nothing saved: null", TrainSet.fromText(null, null) == null && TrainSet.fromText("", "") == null);

        // the rows file (3.13): the phone's trainer reads your labels and their tags without the Train screen
        java.util.Map<String, TrainSet.Row> rf = new java.util.LinkedHashMap<String, TrainSet.Row>();
        TrainSet.Row ra = new TrainSet.Row(); ra.type = "jpeg"; ra.rules = "delete"; ra.reason = "Old\tchat"; ra.tags = new String[] {"area=wa_image", "faces=0"};
        TrainSet.Row rb = new TrainSet.Row(); rb.type = "png"; rb.rules = "keep"; rb.reason = ""; rb.tags = new String[] {"area=screenshot"};
        ra.sizeKb = 2345;
        rf.put("WhatsApp/a.jpg", ra); rf.put("Pictures/Screenshots/b.png", rb); rf.put("bad\tpath.jpg", rb);
        java.util.Map<String, TrainSet.Row> rback = TrainSet.rowsFromText(TrainSet.rowsText(rf) + "junk\n");
        check("rows file reads back (tabs in reasons cleaned, bad paths left out)", rback.size() == 2 && rback.get("WhatsApp/a.jpg").rules.equals("delete")
                && rback.get("WhatsApp/a.jpg").tags.length == 2 && rback.get("WhatsApp/a.jpg").reason.equals("Old chat"));
        java.util.Map<String, String> lb = TrainSet.labelsFromText("WhatsApp/a.jpg\tdelete\nPictures/Screenshots/b.png\tkeep\nx\tmaybe\nWhatsApp/a.jpg\textra_compress\n");
        check("the last label of a picture counts, and comes last", lb.size() == 2 && lb.get("WhatsApp/a.jpg").equals(TrainSet.EXTRA_COMPRESS) && lb.keySet().iterator().next().endsWith("b.png"));
        Dataset.Row dr = TrainSet.datasetRow("WhatsApp/a.jpg", "delete", rback.get("WhatsApp/a.jpg"), 5);
        check("a label as a row for the dataset", dr.place.equals("wa_image") && dr.label.equals("delete") && dr.source.equals(Dataset.LABEL) && dr.rules.equals("delete") && dr.when == 5);
        check("with the picture's size", dr.sizeKb == 2345);
        java.util.Map<String, TrainSet.Row> five = TrainSet.rowsFromText("a.jpg\tjpeg\tkeep\t\tarea=camera\n" + "b.jpg\tjpeg\tkeep\t\tarea=camera\t12\n" + "c.jpg\tjpeg\tkeep\t\tarea=camera\tx\n");
        check("rows saved before 4.6, without a size, still load", five.size() == 2 && five.get("a.jpg").sizeKb == 0 && five.get("b.jpg").sizeKb == 12);

        System.out.println("TrainSetTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
