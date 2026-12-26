package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The last check before a file goes to the bin, on real files in a temporary folder: unchanged, and a copy leaves a copy behind. */
public final class BinCheckTest {
    static int checks, fails;
    static final long NOW = 1795000000000L, DAY = 86400000L;
    static File dir;
    static final BinCheck.Phone DISK = new BinCheck.Phone() {
        public long[] stat(String abs) { File f = new File(abs); return f.isFile() ? new long[]{f.length(), f.lastModified()} : null; }
        public boolean installed(String pkg) { return PHONE_APPS.contains(pkg); }
    };
    static final java.util.Set<String> PHONE_APPS = new HashSet<String>();

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static void write(File f, int size, long when) throws Exception {
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(new byte[size]); } finally { o.close(); }
        f.setLastModified(when);
    }

    static FileItem file(String rel, String area, int size, double ageDays) throws Exception {
        File f = new File(dir, rel);
        write(f, size, NOW - (long) (ageDays * DAY) / 1000 * 1000);
        FileItem i = new FileItem(rel, f.getPath(), size, f.lastModified());
        i.area = area; i.type = "jpeg"; i.width = 4000; i.height = 3000;
        return i;
    }

    /** A phone with these files, planned with the built-in rules and these choices. */
    static final class Plan {
        final Map<String, FinalPlan.Entry> e = new LinkedHashMap<String, FinalPlan.Entry>();
        final Map<String, FileItem> files = new HashMap<String, FileItem>();
        final UnitBuilder ub;
        Plan(Map<String, String> choices, FileItem... l) {
            Scanner.Result r = new Scanner.Result();
            r.now = NOW;
            r.files.addAll(Arrays.asList(l));
            for (String pkg : PHONE_APPS) r.apps.add(new AppItem(pkg, pkg));
            ub = new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults());
            Map<String, Unit> units = new HashMap<String, Unit>();
            for (Unit u : ub.units) units.put(u.id, u);
            for (FileItem f : l) files.put(f.rel, f);
            for (FinalPlan.Entry x : FinalPlan.build(r.files, units, choices, new HashSet<String>(), new HashMap<String, String>())) e.put(x.file.rel, x);
        }
        /** The check for a clean-up that deletes these files. */
        BinCheck going(FileItem... l) {
            BinCheck.Copies c = new BinCheck.Copies(ub.det, files);
            List<BinCheck.Item> items = new ArrayList<BinCheck.Item>();
            for (FileItem f : l) { FinalPlan.Entry x = e.get(f.rel); items.add(BinCheck.Item.of(x, c)); }
            return new BinCheck(items, DISK);
        }
        boolean deletes(FileItem f, String why) { FinalPlan.Entry x = e.get(f.rel); return FinalPlan.DELETE.equals(x.action) && (why == null || why.equals(x.option.technique)); }
    }

    static void meme(FileItem f) { f.category = PhotoCategory.GRAPHIC; f.faces = 0; f.sortVersion = 6; }

    static void shot(FileItem f, long phash, double sharp) { f.hasPhash = true; f.phash = phash; f.sharp = sharp; }

    static void delete(File f) { File[] l = f.listFiles(); if (l != null) for (File x : l) delete(x); f.delete(); }

    public static void main(String[] args) throws Exception {
        dir = File.createTempFile("bincheck", "");
        dir.delete(); dir.mkdirs();
        try { run(); } finally { delete(dir); }
        System.out.println((checks - fails) + "/" + checks + " bin checks pass");
        if (fails > 0) System.exit(1);
    }

    /** The plan of these files, straight away and once more after the app was closed: from what is saved on the phone. */
    static List<Plan> plans(Map<String, String> choices, FileItem... l) throws Exception {
        List<Plan> out = new ArrayList<Plan>();
        out.add(new Plan(choices, l));
        ResultStore.Saved s = new ResultStore.Saved();
        s.result = new Scanner.Result(); s.result.now = NOW; s.result.files.addAll(Arrays.asList(l)); s.est = new Estimates(); s.sdk = 34;
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        ResultStore.write(b, s);
        List<FileItem> r = ResultStore.read(new java.io.ByteArrayInputStream(b.toByteArray())).result.files;
        check("all files are read back", r.size() == l.length);
        out.add(new Plan(choices, r.toArray(new FileItem[0])));
        return out;
    }

    static String says(Plan p, FileItem f) { FinalPlan.Entry e = p.e.get(f.rel); return e.action + (e.option == null ? "" : " " + e.option.technique + " " + e.option.why); }

    static FileItem small(FileItem o, String ext, int size) throws Exception {
        FileItem s = file(o.rel.substring(0, o.rel.lastIndexOf('.')) + com.storageplanner.tools.CopyPaths.SUFFIX + "." + ext, o.area, size, (NOW - o.mtime) / (double) DAY);
        s.type = ext; s.width = o.width; s.height = o.height; s.hasPhash = o.hasPhash; s.phash = o.phash; s.sharp = o.sharp;
        return s;
    }

    /** Item 27: the smaller copies a clean-up made change nothing in the plan while their originals are there. */
    static void ownCopies() throws Exception {
        Map<String, String> none = new HashMap<String, String>();
        check("the suffix is the clean-up's", SmallCopies.SUFFIX.equals(com.storageplanner.tools.CopyPaths.SUFFIX));
        // a photo to make smaller, alone; the copy is the sharper "shot" (as on the phone: "practically the same shot" was enough)
        FileItem o = file("DCIM/Camera/IMG_9.jpg", "camera", 2000000, 90), other = file("DCIM/Camera/IMG_10.jpg", "camera", 2100000, 300);
        o.width = other.width = 1000; o.height = other.height = 800;
        shot(o, 0x33CC33CC33CC33CCL, 900); shot(other, 0x0F0F0F0F0F0F0F0FL, 900);
        String before = says(new Plan(none, o, other), o);
        check("a photo to make smaller: " + before, before.startsWith("compress "));
        for (String ext : new String[]{"webp", "heic"}) {
            FileItem c = small(o, ext, 500000);
            c.phash ^= 1; c.sharp = 950;
            for (FileItem[] l : new FileItem[][]{{o, c, other}, {c, o, other}}) for (Plan p : plans(none, l)) {
                check("its smaller copy (" + ext + ") is there: the same suggestion, " + says(p, l == null ? o : p.files.get(o.rel)), before.equals(says(p, o)));
                check("nothing is suggested for the copy", "keep".equals(says(p, c)) && p.e.get(c.rel).suggested == null);
                check("no group of similar shots", p.ub.det.burstGroups == 0);
                check("the card says why: " + Piles.why(p.e.get(c.rel)), Piles.why(p.e.get(c.rel)).contains("smaller copy of IMG_9.jpg"));
                ReviewMarks m = new ReviewMarks(); m.mark(new Plan(none, o, other).e.get(o.rel));
                check("the mark of the original still counts", m.counts(p.e.get(o.rel)));
            }
            // an analysis that runs or is paused: the copy is listed, not looked at yet
            c.pending = true;
            Plan p = new Plan(none, o, c, other);
            check("not analysed yet: the same suggestion", before.equals(says(p, o)) && p.ub.det.waiting.isEmpty());
            c.pending = false;
            // the original is gone: a photo like any other
            FileItem twin = file("DCIM/Camera/IMG_11.jpg", "camera", 1900000, 90); twin.width = 1000; twin.height = 800; shot(twin, o.phash, 500);
            p = new Plan(none, c, twin);
            check("without its original it is compared again: the worse shot goes", p.deletes(twin, Techniques.BURSTS) && p.ub.det.smallCopyOf.isEmpty());
            // a real worse shot beside both: still found, measured against the original
            for (Plan q : plans(none, o, c, twin)) check("a worse shot goes for the original, not for the copy", q.deletes(twin, Techniques.BURSTS) && o.rel.equals(q.ub.det.burstExtraOf.get(twin.rel)) && before.equals(says(q, o)) && "keep".equals(says(q, c)));
            c.pending = true;
            check("... also while the copy waits for its turn", new Plan(none, o, c, twin).deletes(twin, Techniques.BURSTS));
            c.pending = false;
        }
        // copies are softer: many of them must not move the line for "blurry"
        List<FileItem> cam = new ArrayList<FileItem>(), more = new ArrayList<FileItem>();
        for (int i = 0; i < 12; i++) { FileItem f = file("DCIM/Camera/B_" + i + ".jpg", "camera", 50000, 400 + 10 * i); shot(f, 0x1111111111111111L * i ^ 0x00FF00FF0FF00FF0L >> i, i == 0 ? 200 : 1000); cam.add(f); }
        for (FileItem f : cam) { FileItem c = small(f, "webp", 20000); c.sharp = 300; more.add(c); }
        Plan a = new Plan(none, cam.toArray(new FileItem[0]));
        more.addAll(cam);
        for (Plan b : plans(none, more.toArray(new FileItem[0]))) {
            boolean same = true;
            for (FileItem f : cam) same &= says(a, f).equals(says(b, f));
            check("twelve copies: every photo has the suggestion it had", same && a.ub.det.blurry.equals(b.ub.det.blurry) && b.ub.det.blurry.contains(cam.get(0).rel));
        }
        // the copy a chat got: of the original, and an exact copy of a smaller copy
        FileItem sent = file("WhatsApp/Media/WhatsApp Images/Sent/IMG-5.jpg", "wa_sent", 60000, 89); sent.width = 1000; sent.height = 800; shot(sent, o.phash, 500);
        FileItem c = small(o, "webp", 500000), away = file("Download/kept.webp", "download", 500000, 5), sentSmall = small(sent, "webp", 30000);
        away.type = "webp"; c.sha256 = away.sha256 = "aa";
        for (Plan p : plans(none, c, o, other, sent, sentSmall, away)) {
            check("the sent copy goes for the original", p.deletes(sent, Techniques.SENT) && o.rel.equals(p.ub.det.sentCopyOf.get(sent.rel)));
            check("a smaller copy of a sent photo isn't one more sent copy", "keep".equals(says(p, sentSmall)));
            check("a file equal to a smaller copy isn't its extra, and the other way round", p.ub.det.duplicateOf.isEmpty() && "keep".equals(says(p, c)));
        }
        // videos and PDFs
        FileItem v = file("DCIM/Camera/VID_1.mp4", "camera", 90000, 50), sv = file("WhatsApp/Media/WhatsApp Video/Sent/VID-2.mp4", "wa_sent_video", 30000, 49);
        for (FileItem f : Arrays.asList(v, sv)) { f.type = "mp4"; f.durationMs = 20000; f.videoVersion = VideoCheck.VERSION; f.vHashed = true; f.vHash = 5; }
        FileItem vc = small(v, "mp4", 40000);
        vc.durationMs = 20000; vc.videoVersion = VideoCheck.VERSION; vc.vHashed = true; vc.vHash = 5;
        for (Plan p : plans(none, vc, v, sv)) check("a sent video is a copy of the original, not of the smaller copy", v.rel.equals(p.ub.det.sentCopyOf.get(sv.rel)) && "keep".equals(says(p, vc)));
        // yours to delete
        Map<String, String> del = new HashMap<String, String>();
        del.put(c.rel, FinalPlan.DELETE);
        check("you may delete a smaller copy yourself", new Plan(del, o, c, other).deletes(c, null));
        // the trained model
        TasteModel.Says s = new TasteModel.Says(); s.action = s.label = "delete"; s.p = s.pDelete = 0.99;
        check("the trained model adds no delete for it, whatever it may do", new ModelLimits(false, false, false).action(new Plan(none, o, c).e.get(c.rel), s) == null);
        for (boolean add : new boolean[]{false, true}) {
            ModelLimits lim = new ModelLimits(!add, false, false, 0.85);
            Plan p = new Plan(none, o, c);
            FinalPlan.Entry e = p.e.get(c.rel);
            Map<String, TasteModel.Says> all = new HashMap<String, TasteModel.Says>(); all.put(c.rel, s);
            Disagree d = Disagree.of(new ArrayList<FinalPlan.Entry>(p.e.values()), all, lim);
            check("nor at any strength, and it isn't on the page of model against rules", !lim.adds(e, s) && lim.action(e, s) == null && d.looked == 0 && d.modelDeletes() == 0);
        }
        // what only looks like one
        FileItem big = file("DCIM/Camera/IMG_9_sp.jpg", "camera", 2000001, 90), far = file("Pictures/IMG_9_sp.jpg", "pictures", 10, 90), kind = file("DCIM/Camera/IMG_9_sp.pdf", "camera", 10, 90), bare = file("DCIM/Camera/_sp.jpg", "camera", 10, 90), empty = file("DCIM/Camera/IMG_9_sp.png", "camera", 0, 90);
        kind.type = "pdf";
        check("bigger, in another folder, another kind of file, only the suffix, empty: not ours", SmallCopies.of(Arrays.asList(o, big, far, kind, bare, empty)).isEmpty());
        check("a copy of a copy", SmallCopies.of(Arrays.asList(o, c, file("DCIM/Camera/IMG_9_sp_sp.webp", "camera", 10, 90))).size() == 2);
    }

    static void run() throws Exception {
        ownCopies();
        Map<String, String> none = new HashMap<String, String>();
        String wa = "WhatsApp/Media/WhatsApp Images/";

        // ---- a file on its own
        FileItem m = file(wa + "IMG-1.jpg", "wa_image", 3000, 20);
        meme(m);
        Plan p = new Plan(none, m);
        check("an old meme is deleted for its own reason, and needs no copy", p.deletes(m, Techniques.FORWARDS) && new BinCheck.Copies(p.ub.det, p.files).stayers(p.e.get(m.rel)) == null);
        BinCheck c = p.going(m);
        check("unchanged: it may go", c.refuse(m.abs) == null);
        check("a file that is not part of the clean-up never goes", c.refuse(m.abs + "x") != null);
        write(new File(m.abs), 3001, m.mtime);
        check("one byte more since the analysis: it stays", BinCheck.CHANGED.equals(c.refuse(m.abs)));
        write(new File(m.abs), 3000, m.mtime + 60000);
        check("same size, another date: it stays", BinCheck.CHANGED.equals(c.refuse(m.abs)));
        write(new File(m.abs), 3000, m.mtime + 1000);
        check("a date a second off is the same date", c.refuse(m.abs) == null);
        new File(m.abs).delete();
        check("gone meanwhile", BinCheck.GONE.equals(c.refuse(m.abs)));

        // ---- exact copies
        FileItem a = file("DCIM/Camera/A.jpg", "camera", 4000, 30), b = file("Download/A.jpg", "download", 4000, 30), b2 = file("Download/sub/A.jpg", "download", 4000, 30);
        a.sha256 = b.sha256 = b2.sha256 = "same";
        p = new Plan(none, a, b, b2);
        check("the invented copies: one stays, two go", p.deletes(b, Techniques.DUPLICATES) && p.deletes(b2, Techniques.DUPLICATES) && !p.deletes(a, null));
        c = p.going(b, b2);
        check("the best copy stays: both others may go", c.refuse(b.abs) == null && c.refuse(b2.abs) == null);
        new File(a.abs).delete();
        check("the best copy is gone before the move: neither goes, asked again right before it", BinCheck.NO_COPY.equals(c.refuse(b.abs)) && BinCheck.NO_COPY.equals(c.refuse(b2.abs)));
        c = p.going(b, b2);
        check("two copies with the best one gone from the start: exactly one stays", (c.refuse(b.abs) == null) != (c.refuse(b2.abs) == null));
        c = p.going(b2, b);
        BinCheck c2 = p.going(b, b2);
        check("whichever order they come in", (c.refuse(b.abs) == null) == (c2.refuse(b.abs) == null));
        write(new File(a.abs), 4001, a.mtime);
        check("a best copy that changed is no copy any more, but the third one is", p.going(b).refuse(b.abs) == null);
        c = p.going(b, b2);
        check("with it changed, one of the two stays", (c.refuse(b.abs) == null) != (c.refuse(b2.abs) == null));
        write(new File(a.abs), 4000, a.mtime);

        // ---- the best copy goes for a reason of its own, together with its copy
        FileItem ma = file(wa + "IMG-5.jpg", "wa_image", 5000, 20), mb = file(wa + "Sent/IMG-5 (1).jpg", "wa_other", 5000, 20);
        meme(ma); ma.sha256 = mb.sha256 = "meme";
        p = new Plan(none, ma, mb);
        check("the best copy is an old meme, the other one a copy", p.deletes(ma, Techniques.FORWARDS) && p.deletes(mb, Techniques.DUPLICATES));
        c = p.going(ma, mb);
        check("the meme goes, its copy is held back", c.refuse(ma.abs) == null && BinCheck.NO_COPY.equals(c.refuse(mb.abs)));
        c = p.going(mb, ma);
        check("in either order", c.refuse(ma.abs) == null && BinCheck.NO_COPY.equals(c.refuse(mb.abs)));
        check("alone, the copy may go: the best one is still there", p.going(mb).refuse(mb.abs) == null);

        // ---- a chain: B is a worse shot of A, B' an exact copy of B
        FileItem s1 = file("DCIM/Camera/S1.jpg", "camera", 6000, 200), s2 = file("DCIM/Camera/S2.jpg", "camera", 6100, 200), s2b = file("Download/S2.jpg", "download", 6100, 200);
        shot(s1, 0x0F0F0F0F0F0F0F0FL, 900); shot(s2, 0x0F0F0F0F0F0F0F0EL, 500);
        s2.sha256 = s2b.sha256 = "s2";
        p = new Plan(none, s1, s2, s2b);
        check("the chain: the worse shot and its copy go", p.deletes(s2, Techniques.BURSTS) && p.deletes(s2b, Techniques.DUPLICATES) && !p.deletes(s1, null));
        c = p.going(s2, s2b);
        check("the exact copy is held back, the shot goes: an identical file is what it was a copy of",
                c.refuse(s2.abs) == null && BinCheck.NO_COPY.equals(c.refuse(s2b.abs)));
        new File(s1.abs).delete();
        c = p.going(s2, s2b);
        check("with the best shot gone too, a shot of the moment stays", c.refuse(s2b.abs) != null || c.refuse(s2.abs) != null);
        write(new File(s1.abs), 6000, s1.mtime);

        // ---- copies you set to delete yourself
        Map<String, String> mine = new HashMap<String, String>();
        mine.put(a.rel, FinalPlan.DELETE); mine.put(b.rel, FinalPlan.KEEP);
        p = new Plan(mine, a, b, b2);
        c = p.going(a, b2);
        check("you keep another copy instead: the others go", p.deletes(a, null) && c.refuse(a.abs) == null && c.refuse(b2.abs) == null);
        new File(b.abs).delete();
        c = p.going(a, b2);
        check("the one you kept is gone: one of the others stays", (c.refuse(a.abs) == null) != (c.refuse(b2.abs) == null));
        write(new File(b.abs), 4000, b.mtime);
        FileItem solo = file("Documents/n.jpg", "document", 700, 5);
        mine.put(solo.rel, FinalPlan.DELETE);
        p = new Plan(mine, solo);
        check("a file of yours with no copies goes when you say so", p.going(solo).refuse(solo.abs) == null);

        // ---- made smaller: the original goes when the new copy is there, whole
        FileItem big = file("DCIM/Camera/B.jpg", "camera", 9000, 10);
        File sp = new File(dir, "DCIM/Camera/B_sp.heic");
        c = new BinCheck(Collections.singletonList(new BinCheck.Item(big, sp.getPath(), 2000)), DISK);
        check("no smaller copy: the original stays", BinCheck.NO_SMALLER.equals(c.refuse(big.abs)));
        write(sp, 1000, big.mtime);
        check("half a copy: the original stays", BinCheck.NO_SMALLER.equals(c.refuse(big.abs)));
        write(sp, 2000, big.mtime);
        check("the copy is whole: the original may go", c.refuse(big.abs) == null);
        FileItem bigCopy = file("Download/B.jpg", "download", 9000, 10);
        big.sha256 = bigCopy.sha256 = "big";
        p = new Plan(none, big, bigCopy);
        BinCheck.Copies cs = new BinCheck.Copies(p.ub.det, p.files);
        List<BinCheck.Item> both = Arrays.asList(new BinCheck.Item(big, sp.getPath(), 2000), new BinCheck.Item(bigCopy, cs.stayers(p.e.get(bigCopy.rel))));
        check("its exact copy may go: the smaller one takes its place", new BinCheck(both, DISK).refuse(bigCopy.abs) == null);
        sp.delete();
        check("unless the smaller one is missing", BinCheck.NO_COPY.equals(new BinCheck(both, DISK).refuse(bigCopy.abs)));

        // ---- a photo and its smaller copy from an earlier clean-up, in one clean-up
        FileItem img = file("DCIM/Camera/IMG_1.jpg", "camera", 9500, 40), small = file("DCIM/Camera/IMG_1_sp.webp", "camera", 3000, 40);
        shot(img, 0x33CC33CC33CC33CCL, 900); shot(small, 0x33CC33CC33CC33CDL, 700); small.type = "webp";
        for (int turn = 0; turn < 2; turn++) {                 // as the plan has it, then with the copy set to delete by the person
            Map<String, String> del = new HashMap<String, String>();
            if (turn == 1) del.put(small.rel, FinalPlan.DELETE);
            p = new Plan(del, img, small);
            String what = turn == 0 ? "" : ", also when you set the copy to delete";
            check("the plan deletes the smaller copy only when you said so" + what, p.deletes(small, null) == (turn == 1) && !p.deletes(img, null));
            cs = new BinCheck.Copies(p.ub.det, p.files);
            BinCheck.Item o = new BinCheck.Item(img, small.abs, 3000), k = turn == 0 ? new BinCheck.Item(small, Collections.singletonList(img)) : BinCheck.Item.of(p.e.get(small.rel), cs);
            for (List<BinCheck.Item> order : Arrays.asList(Arrays.asList(o, k), Arrays.asList(k, o))) {
                c = new BinCheck(order, DISK);
                check("the original goes, its smaller copy stays" + what, c.refuse(img.abs) == null && BinCheck.IS_SMALLER.equals(c.refuse(small.abs)));
                write(new File(img.abs), 9501, img.mtime);
                check("the original changed: both stay" + what, BinCheck.CHANGED.equals(c.refuse(img.abs)) && BinCheck.IS_SMALLER.equals(c.refuse(small.abs)));
                write(new File(img.abs), 9500, img.mtime);
                write(new File(small.abs), 2999, small.mtime);
                c = new BinCheck(order, DISK);
                check("the copy is not whole: both stay" + what, BinCheck.NO_SMALLER.equals(c.refuse(img.abs)) && c.refuse(small.abs) != null);
                write(new File(small.abs), 3000, small.mtime);
            }
            check("in a clean-up without the original the copy may go" + what, new BinCheck(Collections.singletonList(k), DISK).refuse(small.abs) == null);
        }
        FileItem third = file("DCIM/Camera/IMG_2.jpg", "camera", 5000, 40);
        c = new BinCheck(Arrays.asList(new BinCheck.Item(third, Collections.singletonList(small)), new BinCheck.Item(img, small.abs, 3000), new BinCheck.Item(small, Collections.singletonList(img))), DISK);
        check("another shot may go: the smaller copy is there afterwards", c.refuse(third.abs) == null && c.refuse(img.abs) == null && c.refuse(small.abs) != null);

        // ---- installers of an app that is on the phone: all go, as long as it still is
        PHONE_APPS.add("com.here");
        FileItem h1 = apk("Download/h1.apk", "com.here", 1), h2 = apk("Download/h2.apk", "com.here", 9), h3 = apk("Documents/h2.apk", "com.here", 9);
        h2.sha256 = h3.sha256 = "h";
        p = new Plan(none, h1, h2, h3);
        c = p.going(h1, h2, h3);
        check("the app is installed: every loose installer may go, no copy has to stay", p.deletes(h2, Techniques.INSTALLED_APK) && p.deletes(h3, Techniques.INSTALLED_APK)
                && c.refuse(h1.abs) == null && c.refuse(h2.abs) == null && c.refuse(h3.abs) == null);
        Map<String, String> say = new HashMap<String, String>();
        for (FileItem h : new FileItem[] {h1, h2, h3}) say.put(h.rel, FinalPlan.DELETE);
        Plan chosen = new Plan(say, h1, h2, h3);
        check("the same when you chose it yourself", chosen.going(h1, h2, h3).refuse(h2.abs) == null);
        PHONE_APPS.clear();
        check("the app was uninstalled since the analysis: they all stay", BinCheck.NO_APP.equals(c.refuse(h1.abs)) && BinCheck.NO_APP.equals(c.refuse(h2.abs)) && BinCheck.NO_APP.equals(chosen.going(h1).refuse(h1.abs)));

        // ---- installers of an app that is not: one stays
        FileItem g1 = apk("Download/g1.apk", "com.gone", 1), g2 = apk("Download/g2.apk", "com.gone", 2), g3 = apk("Download/g3.apk", "com.gone", 3), g1c = apk("Documents/g1 (1).apk", "com.gone", 1);
        g1.sha256 = g1c.sha256 = "g1";
        p = new Plan(none, g1, g2, g3, g1c);
        FileItem copy = p.deletes(g1, Techniques.DUPLICATES) ? g1 : g1c, extra = copy == g1 ? g1c : g1;
        check("the newest stays, the older ones are extras, a copy is a copy", !p.deletes(g3, null) && p.deletes(g2, Techniques.INSTALLER_EXTRAS) && p.deletes(extra, Techniques.INSTALLER_EXTRAS) && p.deletes(copy, Techniques.DUPLICATES));
        c = p.going(g1, g2, g1c);
        check("all three may go: the newest one covers them, also the copy of an extra", c.refuse(g1.abs) == null && c.refuse(g2.abs) == null && c.refuse(g1c.abs) == null);
        new File(g3.abs).delete();
        c = p.going(g1, g2, g1c);
        int go = 0;
        for (FileItem g : new FileItem[] {g1, g2, g1c}) if (c.refuse(g.abs) == null) go++;
        check("the newest is gone meanwhile: one of the others stays", go == 2);
        write(new File(g3.abs), 6000, g3.mtime);
        say.clear(); say.put(g3.rel, FinalPlan.DELETE);
        Plan last = new Plan(say, g2, g3);
        c = last.going(g2, g3);
        check("you delete the one that stays: the extra is held back", c.refuse(g3.abs) == null && BinCheck.NO_COPY.equals(c.refuse(g2.abs)));
        say.put(g2.rel, FinalPlan.DELETE);
        last = new Plan(say, g2, g3);
        c = last.going(g2, g3);
        check("you set both to delete: both go, they are not copies of each other", c.refuse(g2.abs) == null && c.refuse(g3.abs) == null);
    }

    static FileItem apk(String rel, String pkg, long version) throws Exception {
        FileItem f = file(rel, rel.startsWith("Download") ? "download" : "document", 6000, 20);
        f.type = "zip"; f.width = f.height = 0; f.apkPackage = pkg; f.apkVersion = version;
        return f;
    }
}
