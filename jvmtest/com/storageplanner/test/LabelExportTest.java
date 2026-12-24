package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.*;

/**
 * Labels and tags you mark while reviewing must reach the exported CSV unchanged: mark -> store (text) -> export -> parse back.
 * Covers Train the model (TrainSet) and plan decisions (Decisions). Invented data.
 * usage: LabelExportTest
 */
public final class LabelExportTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static FileItem pic(String rel, String area, String type, long size) {
        FileItem f = new FileItem(rel, "/sd/" + rel, size, 1795000000000L);
        f.area = area; f.type = type;
        return f;
    }

    /** A small CSV reader (quotes, doubled quotes, commas and newlines inside quotes). */
    static List<List<String>> parse(String s) {
        List<List<String>> rows = new ArrayList<List<String>>();
        List<String> row = new ArrayList<String>();
        StringBuilder f = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q) {
                if (c == '"') { if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; } else q = false; }
                else f.append(c);
            } else if (c == '"') q = true;
            else if (c == ',') { row.add(f.toString()); f.setLength(0); }
            else if (c == '\n') { row.add(f.toString()); f.setLength(0); rows.add(row); row = new ArrayList<String>(); }
            else if (c == '\r') { /* a stray CR would be read as the end of a line by many tools */ row.add("\r"); }
            else f.append(c);
        }
        return rows;
    }

    static TrainSet.Row row(String type, String rules, String reason, String... tags) {
        TrainSet.Row r = new TrainSet.Row();
        r.type = type; r.rules = rules; r.reason = reason; r.tags = tags;
        return r;
    }

    public static void main(String[] a) {
        // ---- Train the model
        TrainSet s = new TrainSet();
        String[] rels = {"DCIM/Camera/A.jpg", "DCIM/Camera/B, \"2\".jpg", "Pictures/Screenshots/C.png", "WhatsApp/Media/D.jpg", "Download/E.jpg"};
        String[] labels = {"keep", "delete", "extra_compress", "compress", null};
        for (String r : rels) s.files.add(pic(r, r.startsWith("DCIM") ? "camera" : "other", "jpeg", 2500000));
        for (int i = 0; i < 4; i++) s.labels.put(rels[i], labels[i]);
        s.rows.put(rels[0], row("jpeg", "keep", "Nothing to do", "area=camera", "faces=2"));
        s.rows.put(rels[1], row("jpeg", "delete", "Old, \"blurry\" photo\r\nsecond line", "area=camera", "blur=high"));
        s.rows.put(rels[2], row("png", "compress", "Screenshot", "area=screenshot"));
        // rels[3] labelled but not analysed yet; rels[4] analysed but not labelled
        s.rows.put(rels[4], row("jpeg", "keep", "", "area=download"));

        TrainSet back = TrainSet.fromText(s.filesText(), s.labelsText());
        check("files and labels survive a restart", back != null && back.files.size() == 5 && back.labels.equals(s.labels));
        check("label order survives", new ArrayList<String>(back.labels.keySet()).equals(new ArrayList<String>(s.labels.keySet())));
        check("rows survive a restart", TrainSet.rowsFromText(TrainSet.rowsText(s.rows)).size() == 4
                && Arrays.equals(TrainSet.rowsFromText(TrainSet.rowsText(s.rows)).get(rels[0]).tags, new String[]{"area=camera", "faces=2"}));
        check("ready counts only labelled and analysed", s.labelled() == 4 && s.ready() == 3);

        List<List<String>> csv = parse(s.csv());
        check("header + one line per labelled and analysed picture", csv.size() == 4 && csv.get(0).size() == 9);
        boolean width = true; for (List<String> r : csv) if (r.size() != 9) width = false;
        check("every line has 9 fields (quotes, commas, newlines, CR in reasons do not break it)", width);
        Map<String, List<String>> byId = new HashMap<String, List<String>>();
        for (int i = 1; i < csv.size(); i++) byId.put(csv.get(i).get(1), csv.get(i));
        for (int i = 0; i < 3; i++) {
            List<String> r = byId.get(TrainSet.id(rels[i]));
            check("row " + i + " found by its id", r != null);
            if (r == null) continue;
            check("label " + i + " matches", r.get(5).equals(labels[i]));
            check("tags " + i + " match", r.get(8).equals(TrainSet.join(s.rows.get(rels[i]).tags)));
            check("rules " + i + " match", r.get(6).equals(s.rows.get(rels[i]).rules));
            check("size " + i + " is kB", r.get(4).equals("2500"));
        }
        check("an analysed picture with no label is not exported", !byId.containsKey(TrainSet.id(rels[4])));
        check("a labelled picture not analysed yet is not exported", !byId.containsKey(TrainSet.id(rels[3])));
        check("no file names in the CSV", !s.csv().contains("A.jpg") && !s.csv().contains("Camera"));
        List<TasteTrainer.Row> tr = TrainSet.trainingRows(s.labelsText(), s.rows);
        check("training rows: the labelled and analysed ones, explicit and yours", tr.size() == 3 && tr.get(0).explicit && tr.get(0).mine);
        s.labels.remove(rels[0]); s.labels.put(rels[0], "delete");
        check("a changed label is exported as changed", parse(s.csv()).toString().contains("delete"));
        Map<String, String> m = new HashMap<String, String>();
        for (List<String> r : parse(s.csv())) m.put(r.get(1), r.get(5));
        check("changed label replaces the old", "delete".equals(m.get(TrainSet.id(rels[0]))));
        check("ids are unique", byId.size() == 3);

        // ---- plan decisions
        Decisions d = new Decisions();
        String[] tags = {"area=camera", "faces=0", "kind=image"};
        FileItem p1 = pic("DCIM/Camera/P1.jpg", "camera", "jpeg", 3100000), p2 = pic("DCIM/Camera/P2.jpg", "camera", "jpeg", 900000);
        d.record(p1, FinalPlan.DELETE, Decisions.YOU, FinalPlan.KEEP, "Blurry, \"old\"", tags, 1);
        d.record(p2, FinalPlan.KEEP, Decisions.SEEN, false, FinalPlan.KEEP, "", tags, 2);
        Decisions d2 = Decisions.fromText(d.toText());
        check("decisions survive a restart exactly", d2.csv().equals(d.csv()));
        List<List<String>> dc = parse(d.csv());
        check("decisions CSV: header + 2 rows of 11 fields", dc.size() == 3 && dc.get(1).size() == 11 && dc.get(2).size() == 11);
        check("yours first: label delete, source you, weight 1.0", dc.get(1).get(5).equals("delete") && dc.get(1).get(9).equals("you") && dc.get(1).get(10).equals("1.0"));
        check("seen row is marked seen, not yours", dc.get(2).get(9).equals("seen") && dc.get(2).get(1).equals(TrainSet.id(p2.rel)));
        check("decision tags round trip", dc.get(1).get(8).equals("area=camera faces=0 kind=image") && dc.get(1).get(7).equals("Blurry, \"old\""));
        check("a later yours replaces seen for the same file", d.record(p2, FinalPlan.DELETE, Decisions.YOU, FinalPlan.KEEP, "", tags, 3) && d.size() == 2 && d.yours() == 2);

        // overflow: every kept decision is yours; trimming must drop the oldest, not crash
        Decisions big = new Decisions();
        for (int i = 0; i < Decisions.MAX + 5; i++) big.record(pic("DCIM/Camera/Y" + i + ".jpg", "camera", "jpeg", 1000), FinalPlan.DELETE, Decisions.YOU, FinalPlan.KEEP, "", tags, i);
        check("over MAX with all yours: the oldest go, nothing crashes", big.size() == Decisions.MAX && big.yours() == Decisions.MAX);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Decisions.MAX + 5; i++) text.append("DCIM/Camera/Z").append(i).append(".jpg\tcamera\tjpeg\t1\tdelete\t1.0\tkeep\t\t").append(i).append("\tarea=camera\tyou\n");
        check("loading more than MAX of yours does not crash", Decisions.fromText(text.toString()).size() == Decisions.MAX);

        System.out.println("LabelExportTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
