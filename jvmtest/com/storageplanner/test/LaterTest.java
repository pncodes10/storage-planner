package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.*;

/** Delete later: the days are kept by path, size and date, survive a restart, and a clean-up leaves those files alone. */
public final class LaterTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static FileItem file(String rel, long size) {
        FileItem f = new FileItem(rel, "/sd/" + rel, size, 1700000000000L);
        f.area = "download"; f.type = "zip";
        return f;
    }

    public static void main(String[] a) {
        Later l = new Later();
        FileItem x = file("Download/x.zip", 5000000), y = file("Download/y.zip", 9000000), z = file("Download/z.zip", 7000000);
        check("no day yet", l.day(x) == 0 && l.size() == 0 && l.due(20000, true).isEmpty());
        check("set", l.set(x, 20010) && l.set(y, 20005) && l.set(z, 20005));
        check("the day", l.day(x) == 20010);
        check("the soonest first, then the biggest", names(l.all()).equals("y.zip z.zip x.zip"));
        check("nothing is due before its day", l.due(20004, true).isEmpty());
        check("due on its day", names(l.due(20005, true)).equals("y.zip z.zip"));
        l.due(20005, true).get(0).told = true;
        check("reminded once", names(l.due(20006, true)).equals("z.zip") && names(l.due(20006, false)).equals("y.zip z.zip"));
        check("another day: reminded again", l.set(y, 20020) && names(l.due(20020, true)).equals("z.zip x.zip y.zip"));
        check("a changed file is another file", l.day(new FileItem(x.rel, x.abs, x.size + 1, x.mtime)) == 0 && l.day(new FileItem(x.rel, x.abs, x.size, x.mtime + 60000)) == 0);
        check("a date a second off is the same file", l.day(new FileItem(x.rel, x.abs, x.size, x.mtime + 1000)) == 20010);
        l.due(20005, true).get(0).told = true;
        Later r = Later.fromText(l.toText());
        check("read back", r.size() == 3 && r.day(x) == 20010 && r.day(y) == 20020 && names(r.due(20005, false)).equals("z.zip") && r.due(20005, true).isEmpty());
        check("a path that would break the file is refused", !l.set(file("Download/a\tb.zip", 1), 20010) && !l.set(file("Download/a\nb.zip", 1), 20010));
        check("a strange file is read as nothing", Later.fromText("x").size() == 0 && Later.fromText(null).size() == 0 && Later.fromText("later 1\n1\t0\tq\t2\t/a\ta\n\n1\t0\n").size() == 0);
        check("forgotten", l.remove(x.rel) && !l.remove(x.rel) && l.day(x) == 0);
        // ---- in the plan
        List<FileItem> files = Arrays.asList(x, y, z);
        Map<String, String> choices = new HashMap<String, String>();
        for (FileItem f : files) choices.put(f.rel, FinalPlan.DELETE);
        List<FinalPlan.Entry> plan = FinalPlan.build(files, new HashMap<String, Unit>(), choices, null, null);
        Set<String> reviewed = new HashSet<String>();
        for (FinalPlan.Entry e : plan) reviewed.add(e.file.rel);
        check("without a day all three go", ReviewPlan.finalization(plan, reviewed).acting.size() == 3 && ReviewPlan.plannedTotals(plan, null).freed() == 21000000);
        plan.get(1).later = 20005;
        ReviewPlan.Finalization fz = ReviewPlan.finalization(plan, reviewed);
        check("a clean-up leaves the one with a day alone", fz.acting.size() == 2 && !fz.acting.contains(plan.get(1)) && !fz.unreviewed.contains(plan.get(1)) && fz.planned() == 2);
        check("and the plan does not count what it frees", ReviewPlan.plannedTotals(plan, null).freed() == 12000000 && ReviewPlan.freed(plan, reviewed) == 12000000
                && ReviewPlan.reviewedTotals(plan, null, reviewed).freed() == 12000000);
        ReviewPlan.Progress p = ReviewPlan.progress(plan, null, reviewed);
        check("it counts as reviewed", p.planned == 3 && p.reviewed == 3 && p.done());
        check("its section shows it, without its bytes", ReviewPlan.sections(plan, Tags.OTHER).get(0).files.size() == 3 && ReviewPlan.sections(plan, Tags.OTHER).get(0).saved() == 12000000);
        // ---- a copy of an entry with another action
        FinalPlan.Entry kept = FinalPlan.build(Arrays.asList(x), new HashMap<String, Unit>(), null, null, null).get(0);
        FinalPlan.Entry d = FinalPlan.as(kept, FinalPlan.DELETE);
        check("as if you chose delete, and the plan stays as it is", FinalPlan.DELETE.equals(d.action) && d.chosen && d.saved() == x.size && FinalPlan.KEEP.equals(kept.action) && !kept.chosen);
        System.out.println((checks - fails) + "/" + checks + " delete later checks pass");
        if (fails > 0) System.exit(1);
    }

    static String names(List<Later.Item> l) { StringBuilder b = new StringBuilder(); for (Later.Item i : l) b.append(b.length() == 0 ? "" : " ").append(i.name()); return b.toString(); }
}
