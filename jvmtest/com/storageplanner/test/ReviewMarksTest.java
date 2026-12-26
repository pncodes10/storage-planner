package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a reviewed mark counts for: the action, pile, size and date it was made with; and which marks of 4.6.1 are taken over. Invented data. */
public final class ReviewMarksTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static FileItem file(String rel, String area, long size, double ageDays) {
        FileItem f = new FileItem(rel, "/sd/" + rel, size, NOW - (long) (ageDays * DAY));
        f.area = area; f.type = "jpeg"; f.width = 4000; f.height = 3000;
        return f;
    }

    static List<FinalPlan.Entry> plan(List<FileItem> files, Map<String, String> choices, Settled settled, Set<String> kept, Map<String, String> approved) {
        Scanner.Result r = new Scanner.Result();
        r.now = NOW;
        r.files.addAll(files);
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults());
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : ub.units) units.put(u.id, u);
        return FinalPlan.build(r.files, units, choices, kept, approved, null, null, settled);
    }

    static List<FinalPlan.Entry> plan(List<FileItem> files, Map<String, String> choices) { return plan(files, choices, null, new HashSet<String>(), new HashMap<String, String>()); }

    static FinalPlan.Entry find(List<FinalPlan.Entry> l, String rel) { for (FinalPlan.Entry e : l) if (e.file.rel.equals(rel)) return e; return null; }

    public static void main(String[] args) {
        FileItem a = file("DCIM/Camera/IMG_1.jpg", "camera", 4000000, 30), b = file("Download/IMG_1.jpg", "download", 4000000, 30);
        a.sha256 = b.sha256 = "same";
        String wa = "WhatsApp/Media/WhatsApp Images/";
        FileItem meme = file(wa + "IMG-1.jpg", "wa_image", 300000, 20), meme2 = file(wa + "IMG-2.jpg", "wa_image", 310000, 20), meme3 = file(wa + "IMG-3.jpg", "wa_image", 320000, 20);
        for (FileItem m : Arrays.asList(meme, meme2, meme3)) { m.category = PhotoCategory.GRAPHIC; m.faces = 0; m.sortVersion = 6; }
        FileItem cam = file("DCIM/Camera/IMG_2.jpg", "camera", 5000000, 10), cam2 = file("DCIM/Camera/IMG_3.jpg", "camera", 5000000, 11);
        List<FileItem> files = Arrays.asList(a, b, meme, meme2, meme3, cam, cam2);
        Map<String, String> none = new HashMap<String, String>();
        List<FinalPlan.Entry> l = plan(files, none);
        FinalPlan.Entry dup = find(l, b.rel), eMeme = find(l, meme.rel), eCam = find(l, cam.rel);
        check("the invented phone: a copy and a meme to delete, a photo to make smaller", FinalPlan.DELETE.equals(dup.action) && FinalPlan.DELETE.equals(eMeme.action) && FinalPlan.COMPRESS.equals(eCam.action));

        // ---- a mark counts only for what was shown
        ReviewMarks m = new ReviewMarks();
        check("nothing marked: nothing reviewed", !m.counts(eMeme) && m.size() == 0);
        check("marking is new once", m.mark(eMeme) && !m.mark(eMeme) && m.counts(eMeme));
        FinalPlan.set(eMeme, FinalPlan.KEEP);
        check("seen as delete does not count for keep", !m.counts(eMeme));
        m.mark(eMeme);
        FinalPlan.set(eMeme, FinalPlan.DELETE);
        check("seen as keep does not count for delete", !m.counts(eMeme));
        FinalPlan.Entry doc = find(l, a.rel);
        FinalPlan.set(doc, FinalPlan.KEEP);
        m.mark(doc);
        FinalPlan.set(doc, FinalPlan.DELETE);
        check("a kept file a rule turns into a delete has to be seen again", !m.counts(doc));
        m.mark(dup);
        check("a copy seen as a copy counts", m.counts(dup));
        FileItem alone = file(b.rel, "wa_image", b.size, 30);
        alone.category = PhotoCategory.GRAPHIC; alone.faces = 0; alone.sortVersion = 6;
        FinalPlan.Entry asMeme = find(plan(Collections.singletonList(alone), none), b.rel);
        check("the same file, now deleted for another reason: seen again", FinalPlan.DELETE.equals(asMeme.action) && asMeme.file.mtime == dup.file.mtime && !m.counts(asMeme));

        m.mark(eCam);
        FileItem other = file(cam.rel, "camera", 5000001, 10), later = file(cam.rel, "camera", 5000000, 9);
        check("another size: another file", !m.counts(find(plan(Collections.singletonList(other), none), cam.rel)));
        check("another date: another file", !m.counts(find(plan(Collections.singletonList(later), none), cam.rel)));
        check("a new analysis of the same file: still reviewed", m.counts(find(plan(files, none), cam.rel)));

        // ---- item 8: choices alone, from before, count for nothing
        Map<String, String> ch = new HashMap<String, String>();
        ch.put(meme.rel, FinalPlan.DELETE); ch.put(cam.rel, FinalPlan.KEEP);
        l = plan(files, ch);
        ReviewMarks fresh = new ReviewMarks();
        fresh.clear();
        Set<String> rev = new HashSet<String>();
        for (FinalPlan.Entry e : l) if (fresh.counts(e)) rev.add(e.file.rel);
        check("choices from before, nothing looked at: Reviewed 0", rev.isEmpty() && ReviewPlan.progress(l, null, rev).reviewed == 0 && find(l, meme.rel).chosen);

        // ---- text
        ReviewMarks back = ReviewMarks.fromText(m.toText());
        check("saved and read: the same", back.size() == m.size() && back.counts(dup) && back.counts(find(plan(files, none), cam.rel)) && !back.oldTaken);
        m.oldTaken = true;
        check("that the old marks were taken over is saved", ReviewMarks.fromText(m.toText()).oldTaken);
        check("no file, or an unreadable one: nothing reviewed, nothing taken over", ReviewMarks.fromText("").size() == 0 && !ReviewMarks.fromText("").oldTaken && ReviewMarks.fromText("junk\nx\ty").size() == 0);

        // ---- undo puts the marks back
        ReviewMarks u = new ReviewMarks();
        l = plan(files, none);
        u.mark(find(l, meme.rel));
        List<String> ids = Arrays.asList(meme.rel, cam.rel);
        ReviewMarks before = u.some(ids);
        for (String id : ids) { FinalPlan.set(find(l, id), FinalPlan.KEEP); u.mark(find(l, id)); }
        u.restore(ids, before);
        l = plan(files, none);
        check("undo: reviewed as before, and not more", u.counts(find(l, meme.rel)) && !u.counts(find(l, cam.rel)) && u.size() == 1);

        // ---- the marks of 4.6.1
        Map<String, String> old = new HashMap<String, String>();
        old.put(meme2.rel, FinalPlan.KEEP); old.put(meme3.rel, FinalPlan.DELETE); old.put(cam2.rel, FinalPlan.DELETE);
        l = plan(files, old);
        Set<String> seen = new HashSet<String>(Arrays.asList(b.rel, meme.rel, meme2.rel, cam.rel, cam2.rel)), reviewed = new HashSet<String>();
        for (String rel : seen) reviewed.add(Piles.reviewKey(find(l, rel)));
        ReviewMarks t = new ReviewMarks();
        int again = t.takeOld(l, seen, reviewed);
        check("no old mark counts for a delete", !t.counts(find(l, b.rel)) && !t.counts(find(l, meme.rel)));
        check("nor one on a file you chose to delete, whatever pile it was in", !t.counts(find(l, meme3.rel)) && !t.counts(find(l, cam2.rel)));
        check("your choices themselves stay", FinalPlan.DELETE.equals(find(l, meme3.rel).action) && FinalPlan.KEEP.equals(find(l, meme2.rel).action));
        check("make smaller counts: the old pile says so", t.counts(find(l, cam.rel)));
        check("a file you chose to keep counts", t.counts(find(l, meme2.rel)));
        check("how many deletes need a new look: 2 seen, 2 chosen", again == 4);
        check("taken over once", t.oldTaken && t.size() == 2);
        ReviewMarks only = new ReviewMarks();
        only.takeOld(l, seen, new HashSet<String>());
        check("a path alone does not say make smaller", !only.counts(find(l, cam.rel)));
        ReviewMarks clear = ReviewMarks.fromText("");
        clear.clear();
        check("start over: the old marks are old too", clear.oldTaken);

        // ---- settled files
        Settled s = new Settled();
        s.add(meme.rel, meme.size, meme.mtime);
        l = plan(files, none, s, new HashSet<String>(), new HashMap<String, String>());
        FinalPlan.Entry e = find(l, meme.rel);
        check("a settled file is kept and not planned", e.settled && FinalPlan.KEEP.equals(e.action) && !ReviewPlan.planned(e) && e.saved() == 0);
        check("it is among everything else, not in a section", ReviewPlan.rest(l, e.type).contains(e) && ReviewPlan.section(l, e.type, "forwards").size() == 2);
        Map<String, String> ok = new HashMap<String, String>();
        ok.put(meme.rel, Techniques.FORWARDS);
        l = plan(files, none, s, new HashSet<String>(), ok);
        check("an approval of an old version does not bring it back", FinalPlan.KEEP.equals(find(l, meme.rel).action) && !ReviewPlan.planned(find(l, meme.rel)));
        Map<String, String> now = new HashMap<String, String>();
        now.put(meme.rel, FinalPlan.DELETE);
        e = find(plan(files, now, s, new HashSet<String>(), new HashMap<String, String>()), meme.rel);
        check("a choice made after it was settled wins", FinalPlan.DELETE.equals(e.action) && e.chosen && !e.settled && ReviewPlan.planned(e));
        FileItem changed = file(meme.rel, "wa_image", 300001, 20);
        changed.category = PhotoCategory.GRAPHIC; changed.faces = 0; changed.sortVersion = 6;
        e = find(plan(Collections.singletonList(changed), none, s, new HashSet<String>(), new HashMap<String, String>()), meme.rel);
        check("a file that changed is suggested again", !e.settled && FinalPlan.DELETE.equals(e.action));
        FileItem twoSeconds = new FileItem(meme.rel, meme.abs, meme.size, meme.mtime + 1500);
        check("a date stored in two-second steps is the same file", s.has(twoSeconds) && !s.has(new FileItem(meme.rel, meme.abs, meme.size, meme.mtime + 5000)));
        Settled sb = Settled.fromText(s.toText());
        check("settled files saved and read", sb.size() == 1 && sb.has(meme) && Settled.fromText("").size() == 0 && Settled.fromText("x\ny\tz\t").size() == 0);
        Settled copy = s.copy();
        // ---- decided on purpose
        FinalPlan.Entry pe = find(plan(Collections.singletonList(meme), none, new Settled(), new HashSet<String>(), new HashMap<String, String>()), meme.rel);
        ReviewMarks op = new ReviewMarks();
        check("scrolled past: reviewed, not on purpose", op.mark(pe) && op.counts(pe) && !op.decided(pe));
        ReviewMarks atFirst = op.some(Collections.singletonList(meme.rel));
        check("then decided: on purpose, once", op.decide(pe) && op.decided(pe) && !op.decide(pe) && !op.mark(pe) && op.decided(pe));
        ReviewMarks saved = ReviewMarks.fromText(op.toText());
        check("saved and read", saved.decided(pe) && saved.toText().equals(op.toText()));
        StringBuilder known = new StringBuilder();                          // what a build before 4.7 takes from it: lines with five fields, the first and the last not empty
        for (String ln : op.toText().split("\n")) { String[] f = ln.split("\t", 5); if (ln.startsWith("marks") || f.length == 5 && !f[0].isEmpty() && !f[4].isEmpty()) known.append(ln).append('\n'); }
        check("a build before it reads the mark all the same", ReviewMarks.fromText(known.toString()).counts(pe) && !ReviewMarks.fromText(known.toString()).decided(pe) && ReviewMarks.fromText(known.toString()).size() == 1);
        op.restore(Collections.singletonList(meme.rel), atFirst);
        check("undone: as it was before", op.counts(pe) && !op.decided(pe));
        op.decide(pe); FinalPlan.Entry pk = FinalPlan.as(pe, FinalPlan.KEEP.equals(pe.action) ? FinalPlan.DELETE : FinalPlan.KEEP);
        check("another action needs its own decision", !op.decided(pk) && op.mark(pk) && !op.decided(pk));

        s.remove(meme.rel);
        check("a copy does not change with it", !s.has(meme) && copy.has(meme));

        System.out.println((checks - fails) + "/" + checks + " reviewed-mark checks pass");
        if (fails > 0) System.exit(1);
    }
}
