package com.storageplanner.test;

import com.storageplanner.core.*;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * What may come in a notification. On real pictures in a temporary phone (looked at the way the app looks at new shots):
 * a blank screenshot and a dark photo may; the same ones with a check missing, a favourite, people, an ID document may
 * not. Then the biggest file, the week after a No, and what is remembered.
 */
public final class NoticesTest {
    static int checks, fails;
    static final long DAY = 86400000L, NOW = 1795000000000L;
    static File dir;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    /** The phone: Mirage says what mirage holds (null: it cannot run), the text reader finds no words and the face finder no faces, or they cannot run. */
    static final class Phone extends JvmPlatform {
        String mirage = "{\"scene\":{\"style\":\"photograph\"},\"objects\":[],\"text\":[]}";
        boolean reader = true, gallery = true, finder = true;
        final Set<String> fav = new HashSet<String>();
        Phone() { super(dir.getPath()); }
        @Override public long now() { return NOW; }
        @Override public Set<String> favourites() { return gallery ? fav : null; }
        @Override public TextRules.Words readText(String path, int[] argb, int w, int h) { return reader ? new TextRules.Words() : null; }
        @Override public float[] faces(String path, int[] argb, int w, int h) { return finder ? new float[0] : null; }
        @Override public String mirage(int[] argb, int w, int h, String options) { return mirage; }
        @Override public String mirageNote() { return mirage == null ? "no model" : null; }
        @Override public String prepareMirage(Scanner.Progress pr) { return mirageNote(); }
    }

    static final Scanner.Progress QUIET = new Scanner.Progress() { public void update(String s, int d, int t) {} public boolean cancelled() { return false; } };

    static FileItem picture(String rel, String area, Color c, int w, int h, long when) throws Exception {
        File f = new File(dir, "sdcard/" + rel);
        f.getParentFile().mkdirs();
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        if (c != null) { g.setColor(c); g.fillRect(0, 0, w, h); }
        else if (rel.contains("dark")) {                                 // a lens cap: black with some grain
            Random r = new Random(7);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int v = r.nextInt(14); im.setRGB(x, y, v << 16 | v << 8 | v); }
        } else {                                                         // something to see: a landscape with detail
            Random r = new Random(rel.hashCode());
            g.setPaint(new java.awt.GradientPaint(0, 0, new Color(90, 150, 220), 0, h, new Color(40, 120, 50))); g.fillRect(0, 0, w, h);
            for (int i = 0; i < 900; i++) { g.setColor(new Color(r.nextInt(200), r.nextInt(200), r.nextInt(120))); g.fillOval(r.nextInt(w), h / 3 + r.nextInt(h), 6 + r.nextInt(40), 6 + r.nextInt(40)); }
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { Color k = new Color(im.getRGB(x, y)); int v = r.nextInt(24); im.setRGB(x, y, new Color(Math.min(255, k.getRed() + v), Math.min(255, k.getGreen() + v), Math.min(255, k.getBlue() + v)).getRGB()); }
        }
        g.dispose();
        javax.imageio.ImageIO.write(im, rel.endsWith("png") ? "png" : "jpg", f);
        f.setLastModified(when);
        FileItem i = new FileItem(rel, f.getAbsolutePath(), f.length(), f.lastModified());
        i.area = area;
        return i;
    }

    /** The plan for these files, with these choices. */
    static List<FinalPlan.Entry> plan(List<FileItem> files, Map<String, String> choices) {
        Scanner.Result r = new Scanner.Result();
        r.now = NOW; r.files.addAll(files);
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : new UnitBuilder(r, new Estimates(), 34, RuleSet.defaults()).units) units.put(u.id, u);
        return FinalPlan.build(files, units, choices, new HashSet<String>(), new HashMap<String, String>());
    }

    static FinalPlan.Entry of(List<FinalPlan.Entry> l, FileItem f) { for (FinalPlan.Entry e : l) if (e.file.rel.equals(f.rel)) return e; return null; }

    static List<FileItem> looked(Phone p, List<FileItem> saved, FileItem... shots) {
        List<FileItem> fresh = new ArrayList<FileItem>();
        for (FileItem f : shots) { FileItem c = new FileItem(f.rel, f.abs, f.size, f.mtime); c.area = f.area; fresh.add(c); }
        return Scanner.look(p, QUIET, fresh, saved, new Scanner.Options()).files;
    }

    static void delete(File f) { File[] l = f.listFiles(); if (l != null) for (File x : l) delete(x); f.delete(); }

    public static void main(String[] args) throws Exception {
        dir = File.createTempFile("notices", "");
        dir.delete(); new File(dir, "sdcard").mkdirs();
        try { shots(); biggest(); kinds(); remembered(); paused(); } finally { delete(dir); }
        System.out.println((checks - fails) + "/" + checks + " notification checks pass");
        if (fails > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ an analysis that is paused
    static void paused() {
        long h = 3600000L;
        check("files left and paused for an hour: a reminder", Notices.resumeDue(5, false, NOW - h, NOW) && Notices.resumeDue(1, false, NOW - 90 * DAY, NOW));
        check("not in the first hour", !Notices.resumeDue(5, false, NOW - h + 1, NOW) && !Notices.resumeDue(5, false, NOW, NOW));
        check("paused by an older version, or the clock was set back: a reminder", Notices.resumeDue(5, false, 0, NOW) && Notices.resumeDue(5, false, NOW + DAY, NOW));
        check("none while it runs, none when nothing is left", !Notices.resumeDue(5, true, 0, NOW) && !Notices.resumeDue(0, false, 0, NOW));
        String[] w = Notices.resumeWords(18267, 31689), one = Notices.resumeWords(1, 9);
        check("it says how many are left: " + w[0] + " / " + w[1], w[0].equals("Analysis paused: 18,267 files left") && w[1].equals("13,422 of 31,689 are done. It carries on where it stopped.") && one[0].endsWith(": 1 file left"));
        check("the biggest so far says so, the biggest of all doesn't", Notices.soFar(18267).equals("The biggest found so far: 18,267 files are not analysed yet.") && Notices.soFar(1).contains("1 file is not") && Notices.soFar(0).isEmpty());
    }

    // ------------------------------------------------------------------ new shots, looked at for real
    static void shots() throws Exception {
        FileItem blank = picture("DCIM/Screenshots/Screenshot_1.png", "screenshot", Color.WHITE, 1080, 2340, NOW - 3600000);
        FileItem dark = picture("DCIM/Camera/IMG_dark.jpg", "camera", null, 2000, 1500, NOW - 3600000);
        FileItem good = picture("DCIM/Camera/IMG_2.jpg", "camera", null, 2000, 1500, NOW - 5 * 3600000);
        Phone p = new Phone();
        List<FileItem> l = looked(p, new ArrayList<FileItem>(), blank, dark, good);
        List<FinalPlan.Entry> plan = plan(l, null);
        FinalPlan.Entry b = of(plan, blank), d = of(plan, dark), g = of(plan, good);
        check("the plan has no rule for a blank screenshot, so it is no bad shot", !Notices.badShot(b));
        check("the dark photo is a bad shot", Notices.badShot(d));
        check("the good photo is not", !Notices.badShot(g));
        check("the dark photo was sorted as an accidental shot", PhotoCategory.ACCIDENTAL.equals(d.file.category));
        check("no faces are looked for in either, but in the good one they are", b.file.faces < 0 && d.file.faces < 0 && g.file.faces == 0);
        check("the blank screenshot may come: " + Notices.refuse(b.file, false), Notices.refuse(b.file, false) == null);
        check("the dark photo may come: " + Notices.refuse(d.file, false), Notices.refuse(d.file, false) == null);
        // one even colour: the sorter calls it a photo, and looks for no faces in it
        for (Color k : new Color[]{new Color(4, 4, 5), new Color(236, 236, 236)}) {
            FileItem even = picture("DCIM/Camera/IMG_even" + k.getRed() + ".jpg", "camera", k, 1600, 1200, NOW - 3600000);
            FinalPlan.Entry e = of(plan(looked(p, new ArrayList<FileItem>(), even, good), null), even);
            check("an even photo is a bad shot and may come: " + e.file.category + ", " + Notices.refuse(e.file, false), Notices.badShot(e) && e.file.faces < 0 && Notices.refuse(e.file, false) == null);
        }
        // a check that did not run
        for (FileItem f : new FileItem[]{blank, dark, good}) {
            Phone q = new Phone(); q.mirage = null;
            check(f.name() + " without Mirage does not come", Notices.UNCHECKED.equals(Notices.refuse(looked(q, new ArrayList<FileItem>(), f).get(0), false)));
            q = new Phone(); q.gallery = false;
            check(f.name() + " with favourites unknown does not come", Notices.FAVOURITE_UNKNOWN.equals(Notices.refuse(looked(q, new ArrayList<FileItem>(), f).get(0), null)));
            q = new Phone(); q.fav.add(f.abs);
            check(f.name() + " as a favourite does not come", Notices.PROTECTED.equals(Notices.refuse(looked(q, new ArrayList<FileItem>(), f).get(0), true)));
            check(f.name() + ", made a favourite after the look, does not come", Notices.PROTECTED.equals(Notices.refuse(looked(new Phone(), new ArrayList<FileItem>(), f).get(0), true)));
            q = new Phone(); q.mirage = "{\"scene\":{\"style\":\"photograph\"},\"objects\":[{\"name\":\"woman\",\"score\":0.9}],\"text\":[]}";
            check(f.name() + " with someone Mirage sees does not come", Notices.refuse(looked(q, new ArrayList<FileItem>(), f).get(0), false) != null);
        }
        Phone deaf = new Phone(); deaf.reader = false;
        Phone blind = new Phone(); blind.finder = false;
        check("a photo without a face finder does not come", Notices.UNCHECKED.equals(Notices.refuse(looked(blind, new ArrayList<FileItem>(), good).get(0), false)));
        FileItem s = looked(deaf, new ArrayList<FileItem>(), blank).get(0);
        check("a screenshot whose text waits for a reader does not come", !s.textPending || Notices.UNCHECKED.equals(Notices.refuse(s, false)));
        FileItem raw = new FileItem(dark.rel, dark.abs, dark.size, dark.mtime); raw.area = "camera"; raw.type = "jpeg"; raw.favourite = false;
        check("a photo nobody looked at does not come", Notices.UNCHECKED.equals(Notices.refuse(raw, false)));
        raw = of(plan, good).file.copy(); raw.faces = -1;
        check("a photo whose faces were not counted does not come", Notices.UNCHECKED.equals(Notices.refuse(raw, false)));
        raw = b.file.copy(); raw.sortVersion = 1;
        check("sorted by an older app: does not come", Notices.UNCHECKED.equals(Notices.refuse(raw, false)));
        // the look and the saved results
        check("a photo of the same minutes comes along as a copy", withNear(p, dark, good));
        Scanner.Result old = new Scanner.Result();
        FileItem was = new FileItem(dark.rel, dark.abs, dark.size, dark.mtime), other = new FileItem("Download/a.zip", "/a.zip", 5, 5);
        was.area = "camera"; was.pending = true; other.area = "download";
        old.now = NOW; old.files.add(was); old.files.add(other);
        Scanner.Result both = Scanner.with(old, l);
        check("a looked at shot replaces the one still waiting, new ones are added", both.files.size() == 4 && !of(plan(both.files, null), dark).file.pending && both.files.get(1) == other);
        check("the old results stay as they are", old.files.size() == 2 && old.files.get(0) == was && was.pending);
        check("new: after the last look and not in the future", Notices.newShot(dark, NOW - 2 * DAY, NOW) && !Notices.newShot(dark, dark.mtime, NOW) && !Notices.newShot(dark, 0, dark.mtime - 120000));
        FileItem w = new FileItem("Android/media/x.jpg", "/x.jpg", 5, NOW); w.area = "wa_image";
        FileItem sh = new FileItem("DCIM/Screenshots/s.png", "/s.png", 5, NOW); sh.area = "screenshot";
        check("a screenshot is not looked at: no rule could call it blurry or blank", !Notices.newShot(sh, 0, NOW));
        check("a picture from a chat is not a shot", !Notices.newShot(w, 0, NOW));
    }

    static boolean withNear(Phone p, FileItem shot, FileItem saved) throws Exception {
        FileItem near = new FileItem("DCIM/Camera/IMG_9.jpg", saved.abs, saved.size, shot.mtime - 60000), far = new FileItem("DCIM/Camera/IMG_8.jpg", saved.abs, saved.size, shot.mtime - DAY);
        near.area = far.area = "camera"; near.type = far.type = "jpeg";
        List<FileItem> l = looked(p, Arrays.asList(near, far), shot);
        return l.size() == 2 && l.get(1).rel.equals(near.rel) && l.get(1) != near;
    }

    // ------------------------------------------------------------------ the biggest file
    /** A file of the plan with nothing in it to protect. */
    static FileItem file(String rel, String area, String type, long size, double days) {
        FileItem f = new FileItem(rel, "/sd/" + rel, size, NOW - (long) (days * DAY));
        f.area = area; f.type = type;
        return f;
    }

    static void biggest() {
        FileItem big = file("Download/movie-pack.zip", "download", "zip", 900000000, 400), mid = file("Download/old.zip", "download", "zip", 50000000, 400),
                small = file("Download/tiny.zip", "download", "zip", 9999999, 400), edge = file("Download/edge.zip", "download", "zip", 10000000, 400),
                mine = file("Download/new.zip", "download", "zip", 990000000, 2), kept = file("Download/kept.zip", "download", "zip", 800000000, 400);
        Map<String, String> choices = new HashMap<String, String>();
        choices.put(mine.rel, FinalPlan.DELETE); choices.put(kept.rel, FinalPlan.KEEP); choices.put(mid.rel, FinalPlan.DELETE);
        List<FinalPlan.Entry> plan = plan(Arrays.asList(small, mid, big, edge, mine, kept), choices);
        Notices n = new Notices();
        check("biggest first, from 10 MB, only what the app suggests: " + names(n.biggest(plan, 100)), names(n.biggest(plan, 100)).equals("movie-pack.zip old.zip edge.zip"));
        of(plan, big).later = 200;
        check("not a file that waits for its day", names(n.biggest(plan, 100)).equals("old.zip edge.zip"));
        of(plan, big).later = 0;
        n.sayNo(Arrays.asList(Notices.Item.of(of(plan, big))), 100);
        check("not for a week after a No", names(n.biggest(plan, 100)).equals("old.zip edge.zip") && names(n.biggest(plan, 106)).equals("old.zip edge.zip") && n.biggest(plan, 107).size() == 3);
        check("a No from a clock that was ahead does not last", n.biggest(plan, 50).size() == 3);
        FileItem changed = new FileItem(big.rel, big.abs, big.size + 1, big.mtime);
        check("a changed file is another file", n.saidNo(big, 100) && !n.saidNo(changed, 100));
        n = Notices.fromText(n.toText());
        check("the No survives a restart", n.saidNo(big, 100));
        n.sayNo(new ArrayList<Notices.Item>(), 108);
        check("old ones are dropped", !n.toText().contains("no\t"));
        FinalPlan.Entry e = of(plan, big);
        e.settled = true;
        check("not one an earlier clean-up is done with", !Notices.suggested(e));
    }

    static String names(List<FinalPlan.Entry> l) { StringBuilder b = new StringBuilder(); for (FinalPlan.Entry e : l) b.append(b.length() == 0 ? "" : " ").append(e.file.name()); return b.toString(); }

    // ------------------------------------------------------------------ videos, papers and other files
    static void kinds() throws Exception {
        FileItem v = file("Movies/a.mp4", "movies", "mp4", 900000000, 400);
        v.favourite = false;
        check("a video nobody looked at", Notices.UNCHECKED.equals(Notices.refuse(v, false)));
        v.videoVersion = 1; v.vPeople = -1;
        check("a video whose faces could not be checked", Notices.UNCHECKED.equals(Notices.refuse(v, false)));
        v.vPeople = 2;
        check("a video with people in a frame", Notices.PEOPLE.equals(Notices.refuse(v, false)));
        v.vPeople = 0;
        check("a video with nobody in it may come", Notices.refuse(v, false) == null);
        check("not when the gallery cannot say, or says favourite", Notices.FAVOURITE_UNKNOWN.equals(Notices.refuse(v, null)) && Notices.PROTECTED.equals(Notices.refuse(v, true)));
        FileItem p = file("Download/a.pdf", "download", "pdf", 20000000, 400);
        check("a PDF nobody read", Notices.UNCHECKED.equals(Notices.refuse(p, null)));
        p.pdfVersion = 1; p.category = PdfCheck.READING;
        check("a book may come", Notices.refuse(p, null) == null);
        p.category = PdfCheck.IMPORTANT;
        check("an important paper", Notices.PAPER.equals(Notices.refuse(p, null)));
        p.category = PdfCheck.UNREAD;
        check("a PDF that cannot be opened", Notices.UNCHECKED.equals(Notices.refuse(p, null)));
        p.category = PhotoCategory.ID;
        check("an ID document", Notices.PROTECTED.equals(Notices.refuse(p, null)));
        FileItem i = file("DCIM/Camera/id.jpg", "camera", "jpeg", 20000000, 400);
        i.category = PhotoCategory.ID; i.sortVersion = 99; i.mirageVersion = 1; i.miragePeople = 0; i.faces = 0; i.favourite = false;
        check("a photo of an ID document, also when a copy stays", Notices.PROTECTED.equals(Notices.refuse(i, false)));
        i.category = PhotoCategory.PHOTO;
        check("the same photo of something else may come", Notices.refuse(i, false) == null);
        i.pending = true;
        check("a file the analysis has not come to does not come", Notices.UNCHECKED.equals(Notices.refuse(i, false)));
        i.pending = false;
        i.miragePeople = 1; i.mirageStyle = "photograph";
        check("not with people, also when a copy stays", Notices.PROTECTED.equals(Notices.refuse(i, false)));
        check("a zip may come", Notices.refuse(file("Download/a.zip", "download", "zip", 20000000, 400), null) == null);
        check("a zip called passport does not", Notices.PAPER.equals(Notices.refuse(file("Download/passport.zip", "download", "zip", 20000000, 400), null)));
        // in places the analysis does not look inside, a picture is only "other"
        File tg = new File(dir, "sdcard/Telegram/x");
        tg.getParentFile().mkdirs();
        java.nio.file.Files.write(tg.toPath(), new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0});
        FileItem t = new FileItem("Telegram/x", tg.getPath(), tg.length(), tg.lastModified()); t.area = "telegram_media"; t.type = "other";
        check("a Telegram video nobody looked at", Notices.UNCHECKED.equals(Notices.refuse(t, null)));
        FileItem j = file("Telegram/y.jpg", "telegram_media", "other", 20000000, 400);
        check("a Telegram picture nobody looked at", Notices.UNCHECKED.equals(Notices.refuse(j, null)));
    }

    // ------------------------------------------------------------------ what is remembered
    static void remembered() {
        FileItem x = file("Download/a\tb\\n\nc.zip", "download", "zip", 50000000, 400), y = file("Download/y.zip", "download", "zip", 60000000, 400);
        List<FinalPlan.Entry> plan = plan(Arrays.asList(x, y), null);
        Notices n = new Notices();
        Notices.Notice one = new Notices.Notice(Notices.BIG, 1000);
        one.items.add(Notices.Item.of(of(plan, x)));
        Notices.Notice two = new Notices.Notice(Notices.LATER, 2000);
        two.items.add(Notices.Item.of(of(plan, x))); two.items.add(Notices.Item.of(of(plan, y)));
        n.show(one); n.show(two);
        n.owe(two.items);
        n = Notices.fromText(n.toText());
        Notices.Notice b = n.find(Notices.BIG, 1000);
        check("read back, with a strange name", b != null && b.items.size() == 1 && b.items.get(0).rel.equals(x.rel) && b.items.get(0).same(x) && b.items.get(0).same(of(plan, x)));
        check("with its reason", b.items.get(0).why.equals(Piles.why(of(plan, x))) && b.items.get(0).pile.equals(Piles.DOWNLOADS));
        check("two files, and their bytes", n.find(Notices.LATER, 2000).items.size() == 2 && n.find(Notices.LATER, 2000).bytes() == 110000000);
        check("an older notification of the same kind is not found", n.find(Notices.BIG, 999) == null && n.find(Notices.SHOTS, 1000) == null);
        check("what the model has to learn yet", n.owed.size() == 2 && n.owed.get(1).name().equals("y.zip"));
        check("closed", n.close(Notices.BIG) != null && n.open(Notices.BIG) == null && n.find(Notices.BIG, 1000) == null);
        FinalPlan.Entry e = of(plan, y);
        Notices.Item i = Notices.Item.of(e);
        FinalPlan.set(e, FinalPlan.KEEP);
        check("the plan says something else now", !i.same(e) && i.same(e.file));
        check("a changed file is not that file", !i.same(new FileItem(y.rel, y.abs, y.size, y.mtime + 5000)) && !i.same(new FileItem(y.rel, y.abs, y.size - 1, y.mtime)));
        FileItem f = i.file();
        check("the file by itself", f.rel.equals(y.rel) && f.abs.equals(y.abs) && f.size == y.size && f.mtime == y.mtime);
        for (int k = 0; k < 100; k++) n.owe(two.items);
        check("what is owed does not grow for ever", n.owed.size() == 200);
        check("a strange file is read as nothing", Notices.fromText("abc").toText().equals("notices 1\n") && Notices.fromText(null).toText().equals("notices 1\n")
                && Notices.fromText("notices 1\nopen\tbig\nopen\tbig\tx\t1\t1\ta\tb\tc\td\te\nno\t1\n").toText().equals("notices 1\n"));
    }
}
