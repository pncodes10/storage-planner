package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.*;

/**
 * Your plan decisions on pictures as training data (core/Decisions): only pictures, yours win over ones you left as
 * suggested, the CSV has Train the model's columns plus source and weight and no file names, and it survives saving.
 * usage: DecisionsTest
 */
public final class DecisionsTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static FileItem pic(String rel, String area, String type) {
        FileItem f = new FileItem(rel, "/sd/" + rel, 250000, 1795000000000L);
        f.area = area; f.type = type;
        return f;
    }

    public static void main(String[] a) {
        Decisions d = new Decisions();
        String[] tags = {"area=wa_image", "faces=0", "kind=image"};
        FileItem p1 = pic("WhatsApp/Media/WhatsApp Images/IMG-1.jpg", "wa_image", "jpeg");
        FileItem p2 = pic("DCIM/Camera/IMG_2.jpg", "camera", "jpeg");
        FileItem v = pic("DCIM/Camera/VID_3.mp4", "camera", "mp4");
        check("a picture you set is kept", d.record(p1, FinalPlan.DELETE, Decisions.YOU, FinalPlan.COMPRESS, "Re-encode chat images", tags, 1));
        check("a video is not", !d.record(v, FinalPlan.DELETE, Decisions.YOU, FinalPlan.KEEP, "", tags, 1) && d.size() == 1);
        check("not an action: not kept", !d.record(p2, "share", Decisions.YOU, FinalPlan.KEEP, "", tags, 1));
        check("left as suggested at finalize: kept", d.record(p2, FinalPlan.KEEP, Decisions.ACCEPTED, FinalPlan.KEEP, "", tags, 2) && d.size() == 2 && d.yours() == 1);
        check("left as suggested never replaces yours", !d.record(p1, FinalPlan.COMPRESS, Decisions.ACCEPTED, FinalPlan.COMPRESS, "", tags, 3));
        check("you changing your mind does", d.record(p1, FinalPlan.KEEP, Decisions.YOU, FinalPlan.COMPRESS, "", tags, 4));
        check("yours replaces left as suggested", d.record(p2, FinalPlan.DELETE, Decisions.YOU, FinalPlan.KEEP, "Old photo, with \"quotes\", and commas", tags, 5) && d.yours() == 2);
        d.record(pic("Pictures/Screenshots/S_4.png", "screenshot", "png"), FinalPlan.DELETE, Decisions.ACCEPTED, FinalPlan.DELETE, "Old screenshots", tags, 6);

        String csv = d.csv();
        String[] lines = csv.split("\n");
        check("header: Train the model's columns, then source and weight",
                lines[0].equals("n,id,place,file_type,size_kb,label,rules_action,rules_reason,tags,source,weight"));
        check("one row per picture, yours first", lines.length == 4 && lines[1].contains(",you,1.0") && lines[2].contains(",you,1.0") && lines[3].contains(",seen,0.3"));
        check("no file names, the path's id instead", !csv.contains("IMG-1") && !csv.contains("IMG_2") && csv.contains(TrainSet.id(p1.rel)));
        check("a reason with commas and quotes is quoted", csv.contains("\"Old photo, with \"\"quotes\"\", and commas\""));
        check("the label is your last one", lines[1].contains(",keep,compress,") || lines[2].contains(",keep,compress,"));

        Decisions back = Decisions.fromText(d.toText());
        check("saved and read back the same", back.csv().equals(csv) && back.yours() == 2);
        check("bad lines are skipped", Decisions.fromText("hello\nx\ty\n" + d.toText()).size() == 3);

        // seen pictures (3.13): weight 1 where the model was unsure, still never over yours; their source is kept
        FileItem p5 = pic("DCIM/Camera/S5.jpg", "camera", "jpeg");
        check("seen with weight 1 is not yours", d.record(p5, FinalPlan.DELETE, Decisions.SEEN, false, FinalPlan.DELETE, "", tags, 7) && d.yours() == 2);
        check("seen never replaces yours, whatever its weight", !d.record(p1, FinalPlan.DELETE, Decisions.SEEN, false, FinalPlan.DELETE, "", tags, 8));
        check("a later seen replaces a seen", d.record(p5, FinalPlan.KEEP, Decisions.SEEN_SURE, false, FinalPlan.KEEP, "", tags, 9));
        Decisions back2 = Decisions.fromText(d.toText());
        check("the source is saved", back2.yours() == 2 && back2.size() == 4 && back2.csv().equals(d.csv()));
        java.util.List<TasteTrainer.Row> rows = back2.rows();
        int ex = 0; for (TasteTrainer.Row r : rows) if (r.explicit && r.mine && !r.id.isEmpty()) ex++;
        check("training rows: yours explicit, seen not, with ids", rows.size() == 4 && ex == 2);
        String old = "DCIM/Camera/O.jpg\tcamera\tjpeg\t100\tdelete\t1.0\tkeep\t\t1\tarea=camera\nDCIM/Camera/Q.jpg\tcamera\tjpeg\t100\tkeep\t0.3\tkeep\t\t1\tarea=camera\n";
        check("lines from before 3.13 (no source): weight 1 was yours", Decisions.fromText(old).size() == 2 && Decisions.fromText(old).yours() == 1);
        check("a copy is the same", d.copy().csv().equals(d.csv()));

        Decisions big = new Decisions();
        for (int i = 0; i < Decisions.MAX + 10; i++)
            big.record(pic("DCIM/Camera/P" + i + ".jpg", "camera", "jpeg"), FinalPlan.KEEP, i < 5 ? Decisions.YOU : Decisions.ACCEPTED, FinalPlan.KEEP, "", tags, i);
        check("at most MAX, the oldest left-as-suggested go first", big.size() == Decisions.MAX && big.yours() == 5);

        System.out.println("DecisionsTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (a.length > 0) { try { java.nio.file.Files.write(new java.io.File(a[0]).toPath(), csv.getBytes("UTF-8")); } catch (Exception e) { throw new RuntimeException(e); } }
        if (fails > 0) System.exit(1);
    }
}
