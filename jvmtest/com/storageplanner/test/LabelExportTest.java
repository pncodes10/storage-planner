package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.*;

/**
 * Labels and tags you mark while reviewing must reach the exported CSV unchanged: mark -> store (text) -> export -> parse back.
 * Covers Train the model (TrainSet) and the dataset of your choices (Dataset). Invented data.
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
        s.rows.put(rels[1], row("jpeg", "delete", "Old, \"blurry\" photo\r\nsecond line", "area=camera", "blur=60-80"));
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
        s.labels.remove(rels[0]); s.labels.put(rels[0], "delete");
        check("a changed label is exported as changed", parse(s.csv()).toString().contains("delete"));
        Map<String, String> m = new HashMap<String, String>();
        for (List<String> r : parse(s.csv())) m.put(r.get(1), r.get(5));
        check("changed label replaces the old", "delete".equals(m.get(TrainSet.id(rels[0]))));
        check("ids are unique", byId.size() == 3);

        // ---- the dataset's own export (debug builds): your choices, in the same columns
        Dataset d = new Dataset();
        String[] tags = {"kind=image", "area=camera", "category=photo", "faces=0", "mirage_objects=aunt_mary", "mirage_scene=setting:home", "mirage_concept=aunt", "screenshot_app=mybank",
                "video_codec=x", "apk_package=com.secret", "size_mb=2-4", "favourite=no", "mirage_style=photograph"};
        d.put(new Dataset.Row("DCIM/Camera/P1.jpg", "camera", "jpeg", 3100, "delete", Dataset.YOU, "keep", "", "", "", tags, 1), Dataset.State.NEW);
        d.put(new Dataset.Row("DCIM/Camera/P2.jpg", "camera", "jpeg", 900, "keep", Dataset.SEEN, "delete", "My rule: photos of Mary", "user_1", "age_days 95.2 > 90", tags, 2), Dataset.State.LEARNED);
        d.put(new Dataset.Row("Download/c.pdf", "download", "pdf", 900, "keep", Dataset.YOU, "delete", "Old PDF", "x", "", new String[] {"kind=document"}, 2), Dataset.State.ASIDE);
        List<List<String>> dc = parse(d.csv());
        check("dataset CSV: header + the 2 pictures, 11 fields each", dc.size() == 3 && dc.get(0).size() == 11 && dc.get(1).size() == 11 && dc.get(2).size() == 11);
        check("label, source and state", dc.get(1).get(5).equals("delete") && dc.get(1).get(9).equals("you") && dc.get(1).get(10).equals("new")
                && dc.get(2).get(5).equals("keep") && dc.get(2).get(9).equals("seen") && dc.get(2).get(10).equals("learned"));
        check("only tags with fixed values leave", dc.get(1).get(8).equals("kind=image area=camera category=photo faces=0 size_mb=2-4 favourite=no mirage_style=photograph"));
        check("the name of a rule of yours does not leave, nor its id or what it saw", dc.get(2).get(7).equals("own rule") && !d.csv().contains("Mary") && !d.csv().contains("user_1") && !d.csv().contains("95.2"));
        check("no file names", !d.csv().contains("P1") && !d.csv().contains("Camera") && dc.get(1).get(1).equals(TrainSet.id("DCIM/Camera/P1.jpg")));
        TrainSet open = new TrainSet();
        open.files.add(pic("DCIM/Camera/Q.jpg", "camera", "jpeg", 1000));
        open.labels.put("DCIM/Camera/Q.jpg", "keep");
        open.rows.put("DCIM/Camera/Q.jpg", row("jpeg", "delete", "My rule: Mary", tags));
        check("Train the model's CSV leaves the same things out", !open.csv().contains("mary") && !open.csv().contains("Mary") && !open.csv().contains("mybank") && open.csv().contains("own rule"));

        System.out.println("LabelExportTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
