package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The review flow's counts: planned files (delete + compress + moved to keep), progress, sections, groups, "delete the others". Invented data. */
public final class ReviewPlanTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static FileItem file(String rel, String area, String type, long size, double ageDays) {
        FileItem f = new FileItem(rel, "/sd/" + rel, size, NOW - (long) (ageDays * DAY));
        f.area = area; f.type = type; f.width = 4000; f.height = 3000;
        return f;
    }

    static FinalPlan.Entry find(List<FinalPlan.Entry> l, FileItem f) { for (FinalPlan.Entry e : l) if (e.file == f) return e; return null; }

    static List<FinalPlan.Entry> plan(List<FileItem> files, Map<String, String> choices) {
        Scanner.Result r = new Scanner.Result();
        r.now = NOW;
        r.files.addAll(files);
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults());
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        return FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>());
    }

    public static void main(String[] args) {
        FileItem p1 = file("DCIM/Camera/IMG_1.jpg", "camera", "jpeg", 4000000, 30);
        FileItem p1b = file("DCIM/Camera/IMG_1 (1).jpg", "camera", "jpeg", 4000000, 30);
        p1.sha256 = p1b.sha256 = "same";
        FileItem meme = file("WhatsApp/Media/WhatsApp Images/IMG-20261101-WA0001.jpg", "wa_image", "jpeg", 300000, 20);
        meme.category = PhotoCategory.GRAPHIC; meme.faces = 0; meme.sortVersion = 6;
        FileItem cam = file("DCIM/Camera/IMG_2.jpg", "camera", "jpeg", 5000000, 10);
        FileItem apk = file("Download/old.apk", "download", "zip", 30000000, 400);
        FileItem doc = file("Documents/notes.txt", "document", null, 2000, 5);
        List<FileItem> files = Arrays.asList(p1, p1b, meme, cam, apk, doc);
        List<FinalPlan.Entry> l = plan(files, new HashMap<String, String>());
        FinalPlan.Entry eDoc = find(l, doc), eMeme = find(l, meme), eCam = find(l, cam);

        check("a file with nothing suggested is not planned", !ReviewPlan.planned(eDoc));
        check("a suggested delete is planned", ReviewPlan.planned(eMeme));
        check("a suggested compress is planned", ReviewPlan.planned(eCam));

        int planned = 0;
        for (FinalPlan.Entry e : l) if (ReviewPlan.planned(e)) planned++;
        Set<String> reviewed = new HashSet<String>();
        ReviewPlan.Progress p = ReviewPlan.progress(l, null, reviewed);
        check("progress counts planned files only", p.planned == planned && p.reviewed == 0 && !p.done());
        reviewed.add(eMeme.file.rel);
        reviewed.add(eDoc.file.rel);          // not planned: does not count
        p = ReviewPlan.progress(l, null, reviewed);
        check("reviewed counts planned files that were looked at", p.reviewed == 1 && p.percent() == 100 * 1 / planned);

        // a planned file moved to keep still counts as planned
        Map<String, String> ch = new HashMap<String, String>();
        ch.put(meme.rel, FinalPlan.KEEP);
        List<FinalPlan.Entry> l2 = plan(files, ch);
        FinalPlan.Entry eMeme2 = find(l2, meme);
        check("moved to keep: action keep", FinalPlan.KEEP.equals(eMeme2.action));
        check("moved to keep: still planned", ReviewPlan.planned(eMeme2));
        check("moved to keep: same planned count", ReviewPlan.progress(l2, null, new HashSet<String>()).planned == planned);
        FinalPlan.Totals pt = ReviewPlan.plannedTotals(l2, null);
        check("planned totals: kept ones are in the keep column", pt.count(FinalPlan.KEEP) == 1 && pt.files == planned);

        // sections
        List<ReviewPlan.Section> imgs = ReviewPlan.sections(l, Tags.IMAGE);
        boolean copies = false, forwards = false, smaller = false;
        for (ReviewPlan.Section s : imgs) {
            if (s.id.equals("copies")) copies = true;
            if (s.id.equals("forwards")) forwards = s.files.contains(eMeme);
            if (s.id.equals("smaller")) smaller = s.files.contains(eCam);
        }
        check("exact copies section", copies);
        check("memes section holds the meme", forwards);
        check("make-smaller section holds the camera photo", smaller);
        for (int i = 1; i < imgs.size(); i++) check("sections biggest saving first", imgs.get(i - 1).worth() >= imgs.get(i).worth());
        check("rest holds the untouched text file", ReviewPlan.rest(l, eDoc.type).contains(eDoc));
        check("rest is not planned", ReviewPlan.section(l, eDoc.type, ReviewPlan.REST).contains(eDoc));
        check("section by id", ReviewPlan.section(l, Tags.IMAGE, "forwards").contains(eMeme));
        check("copy sections", ReviewPlan.copySection("copies") && ReviewPlan.copySection("bursts") && !ReviewPlan.copySection("blurry"));

        // first open
        String[] first = ReviewPlan.firstOpen(l, new HashSet<String>());
        check("first open is the type with most to win", first != null && first[0].equals(ReviewPlan.types(l).get(0)));
        Set<String> all = new HashSet<String>();
        for (FinalPlan.Entry e : l) all.add(e.file.rel);
        check("nothing open when everything is reviewed", ReviewPlan.firstOpen(l, all) == null);
        Set<String> most = new HashSet<String>(all);
        most.remove(find(l, apk).file.rel);
        String[] f2 = ReviewPlan.firstOpen(l, most);
        check("first open skips fully reviewed sections", f2 == null || !ReviewPlan.planned(find(l, apk)) || f2[0].equals(find(l, apk).type));

        // groups
        final Map<String, String> key = new HashMap<String, String>();
        key.put(p1.rel, "k"); key.put(p1b.rel, "k");
        List<List<FinalPlan.Entry>> gs = ReviewPlan.groups(l, new ReviewPlan.Keyer() { public String of(FinalPlan.Entry e) { return key.get(e.file.rel); } });
        int pair = 0;
        for (List<FinalPlan.Entry> g : gs) if (g.size() == 2) pair++;
        check("two copies form one group", pair == 1 && gs.size() == l.size() - 1);
        check("all reviewed needs every entry", ReviewPlan.allReviewed(gs.get(0), all) && !ReviewPlan.allReviewed(l, new HashSet<String>()));

        // delete the others never deletes the keeper
        List<FinalPlan.Entry> grp = Arrays.asList(find(l, p1), find(l, p1b));
        List<FinalPlan.Entry> o = ReviewPlan.others(grp, p1.rel);
        check("others leaves the keeper", o.size() == 1 && o.get(0).file == p1b);
        o = ReviewPlan.others(grp, "nothing");
        check("others keeps one copy even with no keeper", o.size() == 1);
        check("others of one copy is empty", ReviewPlan.others(Arrays.asList(find(l, p1)), p1.rel).isEmpty());

        // finalizing covers only the reviewed files
        List<FinalPlan.Entry> plannedL = new java.util.ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : l) if (ReviewPlan.planned(e)) plannedL.add(e);
        check("the sample has several planned files", plannedL.size() >= 2);
        Set<String> half = new HashSet<String>();
        for (int i = 0; i < plannedL.size(); i += 2) half.add(plannedL.get(i).file.rel);
        String[] actionsBefore = new String[l.size()];
        for (int i = 0; i < l.size(); i++) actionsBefore[i] = l.get(i).action;
        ReviewPlan.Finalization fz = ReviewPlan.finalization(l, half);
        check("mixed: reviewed + unreviewed = planned", fz.reviewed.size() == half.size() && fz.planned() == plannedL.size());
        boolean onlyReviewed = true, noneUnreviewedActing = true;
        for (FinalPlan.Entry e : fz.acting) { if (!half.contains(e.file.rel)) noneUnreviewedActing = false; }
        for (FinalPlan.Entry e : fz.reviewed) if (!half.contains(e.file.rel)) onlyReviewed = false;
        check("mixed: only reviewed files are finalized", onlyReviewed && noneUnreviewedActing);
        boolean unrevOk = true;
        for (FinalPlan.Entry e : fz.unreviewed) if (half.contains(e.file.rel) || fz.acting.contains(e)) unrevOk = false;
        check("mixed: unreviewed files are not acted on", unrevOk && !fz.unreviewed.isEmpty());
        boolean untouched = true;
        for (int i = 0; i < l.size(); i++) if (!l.get(i).action.equals(actionsBefore[i])) untouched = false;
        check("finalizing does not change any file's action or choice", untouched);
        check("summary counts reviewed of planned", fz.summary().equals("Finalize " + half.size() + " reviewed of " + plannedL.size()));
        check("mixed can be finalized", fz.canFinalize());
        long frees = 0;
        for (FinalPlan.Entry e : fz.acting) frees += e.saved();
        FinalPlan.Totals rt = ReviewPlan.reviewedTotals(l, null, half);
        check("what a clean-up does now: the reviewed ones only", rt.files == fz.acting.size() && rt.freed() == frees && frees > 0 && frees < ReviewPlan.plannedTotals(l, null).freed());
        long bySection = 0;
        for (String type : FinalPlan.TYPES) for (ReviewPlan.Section s : ReviewPlan.sections(l, type)) {
            long b = s.freed(half);
            check("a section frees no more than its files: " + s.id, b <= s.saved() && (b > 0 || s.progress(half).reviewed == 0));
            bySection += b;
        }
        check("the sections' frees add up to it", bySection == frees);
        // a suggested file you keep is reviewed work too: nothing is done to it, and it leaves the plan
        Set<String> keptOnly = new HashSet<String>(Arrays.asList(meme.rel, doc.rel));
        ReviewPlan.Finalization kf = ReviewPlan.finalization(l2, keptOnly);
        check("a reviewed keep: finalized, not acted on; a file with nothing planned is not part of it",
                kf.kept.size() == 1 && kf.kept.get(0) == eMeme2 && kf.acting.isEmpty() && kf.canFinalize() && ReviewPlan.freed(kf.reviewed, keptOnly) == 0);
        eMeme2.settled = true;
        check("settled: out of the plan, its counts and its sections", !ReviewPlan.planned(eMeme2) && ReviewPlan.progress(l2, null, all).planned == planned - 1
                && !ReviewPlan.section(l2, Tags.IMAGE, "forwards").contains(eMeme2) && ReviewPlan.rest(l2, eMeme2.type).contains(eMeme2));

        // the best copy, set to delete, is counted with its group and nowhere else
        final ReviewPlan.Keyer pairKey = new ReviewPlan.Keyer() { public String of(FinalPlan.Entry e) { return key.get(e.file.rel); } };
        Map<String, String> swap = new HashMap<String, String>();
        swap.put(p1.rel, FinalPlan.DELETE); swap.put(p1b.rel, FinalPlan.KEEP);
        List<FinalPlan.Entry> l3 = plan(files, swap);
        FinalPlan.Entry best = find(l3, p1), extra = find(l3, p1b);
        List<FinalPlan.Entry> in = ReviewPlan.section(l3, Tags.IMAGE, "copies", pairKey);
        int times = 0;
        for (ReviewPlan.Section s : ReviewPlan.sections(l3, Tags.IMAGE, pairKey)) if (s.files.contains(best)) times++;
        check("the best copy you delete instead is in its group's section, once", in.contains(best) && in.contains(extra) && times == 1);
        check("without its group it is a file like any other", !ReviewPlan.section(l3, Tags.IMAGE, "copies").contains(best));
        // after reviewing the rest, they are finalized later
        Set<String> rest = new HashSet<String>();
        for (FinalPlan.Entry e : plannedL) rest.add(e.file.rel);
        check("everything reviewed leaves nothing untouched", ReviewPlan.finalization(l, rest).unreviewed.isEmpty());
        ReviewPlan.Finalization none = ReviewPlan.finalization(l, new HashSet<String>());
        check("zero reviewed: nothing to finalize", !none.canFinalize() && none.acting.isEmpty() && none.reviewed.isEmpty() && none.unreviewed.size() == plannedL.size());
        check("zero reviewed summary", none.summary().equals("Finalize 0 reviewed of " + plannedL.size()));

        // the lists behind the page's numbers: the same files, counted per action and type
        Set<String> each = new HashSet<String>();
        for (FinalPlan.Entry e : plannedL) if (e != plannedL.get(0)) each.add(e.file.rel);
        ReviewPlan.Finalization some = ReviewPlan.finalization(l, each);
        FinalPlan.Totals onPage = FinalPlan.totals(some.acting, null);
        int listed = 0;
        for (String act : new String[]{FinalPlan.DELETE, FinalPlan.COMPRESS}) {
            java.util.List<ActingFile> files2 = new java.util.ArrayList<ActingFile>();
            for (FinalPlan.Entry e : some.acting(act)) files2.add(ActingFile.of(e));
            listed += files2.size();
            check(act + ": the list has the page's count and bytes", files2.size() == onPage.count(act) && ActingFile.frees(files2) == onPage.saved(act));
            for (String type : FinalPlan.TYPES) {
                int n = 0;
                long b = 0;
                for (ActingFile f : files2) if (f.type.equals(type)) { n++; b += f.frees; }
                FinalPlan.Totals t = FinalPlan.totals(some.acting, type);
                check(act + ", " + type + ": as counted", n == t.count(act) && b == t.saved(act));
            }
            java.util.List<ActingFile> inOrder = ActingFile.listed(files2), again = new java.util.ArrayList<ActingFile>(inOrder);
            java.util.Collections.reverse(again);
            check(act + ": the same order whatever order the files come in", ActingFile.listed(again).equals(inOrder) && inOrder.size() == files2.size());
        }
        check("the two lists are all that is acted on", listed == some.acting.size() && listed > 2 && some.acting(FinalPlan.KEEP).isEmpty());
        String files1 = some.files();
        check("the same plan gives the same text", ReviewPlan.finalization(l, each).files().equals(files1));
        each.remove(some.reviewed.get(0).file.rel);
        check("one mark less, or another action, gives another", !ReviewPlan.finalization(l, each).files().equals(files1));
        each.add(some.reviewed.get(0).file.rel);
        FinalPlan.set(some.acting.get(0), FinalPlan.KEEP);
        check("another action too", !ReviewPlan.finalization(l, each).files().equals(files1));

        System.out.println(checks + " checks, " + fails + " failures");
        if (fails > 0) System.exit(1);
    }
}
