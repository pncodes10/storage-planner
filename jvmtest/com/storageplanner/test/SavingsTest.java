package com.storageplanner.test;

import com.storageplanner.core.*;
import com.storageplanner.core.Scanner;

import java.io.*;
import java.util.*;

/** How much smaller pictures get: which ones are measured, the sum, the time limit, a stop, and what under 10 % does to a plan. */
public final class SavingsTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static FileItem file(String rel, String area, String type, long size, int year) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear(); c.set(year, 5, 1);
        FileItem f = new FileItem(rel, "/x/" + rel, size, c.getTimeInMillis());
        f.area = area; f.type = type;
        return f;
    }

    /** A phone whose copies are this share smaller, by name; it counts what it opens and has its own clock. */
    static class Phone implements Savings.Look, Scanner.Progress {
        final Map<String, Double> save = new HashMap<String, Double>();
        final Set<String> bad = new HashSet<String>(), tight = new HashSet<String>();
        final List<FileItem> made = new ArrayList<FileItem>();
        final List<String> steps = new ArrayList<String>();
        double all = 0.4; long now, each = 1000; int opened, stopAt = -1;
        public int[] size(FileItem f) { opened++; return tight.contains(f.rel) ? new int[]{40000, 30000} : new int[]{1000, 800}; }
        public long copy(FileItem f, Estimates.Kind k) {
            now += each; made.add(f);
            if (bad.contains(f.rel)) return -1;
            Double s = save.get(f.rel);
            return Math.round(f.size * (1 - (s == null ? all : s)));
        }
        public long millis() { return now; }
        public void update(String stage, int d, int t) { steps.add(stage + " " + d + "/" + t); }
        public boolean cancelled() { return stopAt >= 0 && made.size() >= stopAt; }
    }

    static List<FileItem> photos(int n) {
        List<FileItem> l = new ArrayList<FileItem>();
        for (int i = 0; i < n; i++) l.add(file("DCIM/Camera/p" + i + ".jpg", "camera", "jpeg", 1000000 + (i * 7919L % n) * 5000, 2017 + i * 8 / n));
        return l;
    }

    static boolean near(double a, double b) { return Math.abs(a - b) < 1e-4; }

    public static void main(String[] args) throws Exception {
        which(); sum(); time(); texts(); plan();
        System.out.println((checks - fails) + "/" + checks + " savings checks pass");
        if (fails > 0) System.exit(1);
    }

    static void which() {
        for (int n : new int[]{0, 1, 2, 3, 5, 8, 12, 23, 24}) {
            Phone p = new Phone(); Estimates e = new Estimates();
            List<Savings.Result> r = Savings.measure(photos(n), e, p, p);
            check(n + " photos: each is measured once", p.made.size() == n && new HashSet<FileItem>(p.made).size() == n && e.measured(Estimates.Kind.PHOTO) == n && r.size() == (n == 0 ? 0 : 1));
        }
        List<FileItem> l = photos(4000);
        for (int stop : new int[]{8, 13, 24}) {                          // a time limit after so many
            Phone p = new Phone(); p.each = 60000 / stop;
            Savings.measure(l, new Estimates(), p, p);
            Map<Integer, Integer> years = new TreeMap<Integer, Integer>();
            int small = 0;
            for (FileItem f : p.made) { int y = 2017 + Integer.parseInt(f.rel.replaceAll("[^0-9]", "")) * 8 / 4000; years.put(y, years.containsKey(y) ? years.get(y) + 1 : 1); if (f.size < 11000000) small++; }
            int least = 99, most = 0;
            for (int v : years.values()) { least = Math.min(least, v); most = Math.max(most, v); }
            check("stopped after " + p.made.size() + " of " + stop + ": all years, evenly " + years, Math.abs(p.made.size() - stop) <= 1 && years.size() == 8 && most - least <= 1);
            check("small and large ones alike: " + small + " of " + stop, Math.abs(small - stop / 2.0) <= 2);
        }
        Phone a = new Phone(), b = new Phone();
        List<FileItem> back = new ArrayList<FileItem>(l);
        Collections.reverse(back);
        Savings.measure(l, new Estimates(), a, a); Savings.measure(back, new Estimates(), b, b);
        check("the same ones whatever order the phone lists them in", a.made.equals(b.made));

        List<FileItem> mix = new ArrayList<FileItem>();
        String[][] k = {{"camera", "jpeg", "p"}, {"pictures", "jpeg", "p"}, {"wa_image", "jpeg", "c"}, {"wa_sent", "jpeg", "c"}, {"screenshot", "png", "s"},
                {"camera", "heic", ""}, {"download", "jpeg", ""}, {"screenshot", "jpeg", ""}, {"wa_video", "mp4", ""}, {"camera", null, ""}};
        for (String[] x : k) mix.add(file(x[0] + "/a." + x[1], x[0], x[1], 1000000, 2024));
        Phone p = new Phone(); Estimates e = new Estimates();
        Savings.measure(mix, e, p, p);
        check("the kinds the rules make smaller, no others", p.made.size() == 5 && e.measured(Estimates.Kind.PHOTO) == 2 && e.measured(Estimates.Kind.CHAT) == 2 && e.measured(Estimates.Kind.SCREENSHOT) == 1);
        check("in the user's words: " + p.steps, p.steps.contains("Measuring how much smaller your photos get 1/2") && p.steps.contains("Measuring how much smaller your chat images get 2/2"));

        p = new Phone(); l = photos(480);
        Random rnd = new Random(3);
        for (FileItem f : l) if (rnd.nextInt(4) > 0) p.tight.add(f.rel);
        Savings.measure(l, new Estimates(), p, p);
        boolean fit = true;
        for (FileItem f : p.made) fit &= !p.tight.contains(f.rel);
        check("one the rule leaves alone gives its place to the next: " + p.made.size() + fit, fit && p.made.size() == 24);
        for (FileItem f : l) p.tight.add(f.rel);
        p.made.clear(); p.opened = 0;
        Savings.measure(l, e = new Estimates(), p, p);
        check("none fits: nothing is measured, and it doesn't look for ever", p.made.isEmpty() && e.measured(Estimates.Kind.PHOTO) == 0 && p.opened <= 480);
    }

    static void sum() {
        // the example of the review: 45 % of the photos save 40 %, the rest nothing
        List<FileItem> l = new ArrayList<FileItem>();
        Phone p = new Phone(); p.all = 0;
        for (int i = 0; i < 20; i++) { l.add(file("DCIM/Camera/e" + i + ".jpg", "camera", "jpeg", 5000000, 2020)); if (i < 9) p.save.put(l.get(i).rel, 0.4); }
        Estimates e = new Estimates();
        Savings.measure(l, e, p, p);
        check("the sum, not the middle: " + e.cameraPhoto, near(e.cameraPhoto, 0.18));
        // bytes, not files
        l = Arrays.asList(file("DCIM/Camera/big.jpg", "camera", "jpeg", 9000000, 2020), file("DCIM/Camera/small.jpg", "camera", "jpeg", 1000000, 2020));
        p = new Phone(); p.save.put(l.get(0).rel, 0.0); p.save.put(l.get(1).rel, 0.5);
        Savings.measure(l, e = new Estimates(), p, p);
        check("a large photo counts for more", near(e.cameraPhoto, 0.05));
        // the clean-up keeps a copy from 10 % on
        p = new Phone(); p.save.put(l.get(0).rel, 0.099); p.save.put(l.get(1).rel, 0.1);
        Savings.measure(l, e = new Estimates(), p, p);
        check("9.9 % counts as nothing, 10 % as 10 %", near(e.cameraPhoto, 0.01));
        p = new Phone(); p.save.put(l.get(0).rel, -0.5); p.save.put(l.get(1).rel, 0.5);
        Savings.measure(l, e = new Estimates(), p, p);
        check("a copy that would be larger counts as nothing", near(e.cameraPhoto, 0.05));
        // what can't be measured is left out of both sums
        l = photos(12); p = new Phone(); p.bad.add(l.get(3).rel); p.bad.add(l.get(5).rel);
        Savings.measure(l, e = new Estimates(), p, p);
        check("two of twelve can't be read: ten count", e.measured(Estimates.Kind.PHOTO) == 10 && near(e.cameraPhoto, 0.4));
        for (int i = 0; i < 9; i++) p.bad.add(l.get(i).rel);
        Savings.measure(l, e = new Estimates(), p, p);
        check("nine can't: no number from three", e.measured(Estimates.Kind.PHOTO) == 0 && e.cameraPhoto == 0.45);
    }

    static void time() {
        List<FileItem> l = photos(100);
        for (int i = 0; i < 100; i++) { l.add(file("WhatsApp/c" + i + ".jpg", "wa_image", "jpeg", 300000, 2021)); l.add(file("Shots/s" + i + ".png", "screenshot", "png", 900000, 2022)); }
        Phone p = new Phone(); Estimates e = new Estimates();
        Savings.measure(l, e, p, p);
        check("quick enough: 24, 24 and 12", e.measured(Estimates.Kind.PHOTO) == 24 && e.measured(Estimates.Kind.CHAT) == 24 && e.measured(Estimates.Kind.SCREENSHOT) == 12);
        p = new Phone(); p.each = 3000;
        Savings.measure(l, e = new Estimates(), p, p);
        check("three seconds each: the limits, and at least 8. " + p.now, e.measured(Estimates.Kind.PHOTO) == 20 && e.measured(Estimates.Kind.CHAT) == 8 && e.measured(Estimates.Kind.SCREENSHOT) == 8 && p.now <= 110000);
        p = new Phone(); p.each = 2000;
        Savings.measure(l, e = new Estimates(), p, p);
        check("what photos leave goes to the next: " + e.chatSource, e.measured(Estimates.Kind.PHOTO) == 24 && e.measured(Estimates.Kind.CHAT) > 8 && p.now <= 98000);
        p = new Phone(); p.each = 40000;
        Savings.measure(l, e = new Estimates(), p, p);
        check("a phone that hardly gets anywhere: the fixed values, and an end to it. " + p.now, e.measured(Estimates.Kind.PHOTO) == 0 && e.cameraPhoto == 0.45 && p.now < 700000);

        // stopped
        for (int stop : new int[]{0, 5, 23}) {
            p = new Phone(); p.stopAt = stop;
            Savings.measure(l, e = new Estimates(), p, p);
            check("paused after " + stop + ": photos count as not measured", e.measured(Estimates.Kind.PHOTO) == 0 && e.cameraPhoto == 0.45 && p.made.size() == stop);
        }
        p = new Phone(); p.stopAt = 30; p.all = 0.31;
        Savings.measure(l, e = new Estimates(), p, p);
        check("paused among the chat images: photos keep their number, chat images have none", e.measured(Estimates.Kind.PHOTO) == 24 && near(e.cameraPhoto, 0.31) && e.measured(Estimates.Kind.CHAT) == 0 && e.chatImage == 0.25);
        Phone q = new Phone();
        Savings.measure(l, e, q, q);
        check("carried on: only what is missing", q.made.size() == 27 && near(e.cameraPhoto, 0.31) && e.measured(Estimates.Kind.CHAT) == 15 && e.measured(Estimates.Kind.SCREENSHOT) == 12);
        q = new Phone();
        Savings.measure(l, e, q, q);
        check("and never again", q.made.isEmpty());
    }

    static Estimates again(Estimates e) throws Exception {
        ResultStore.Saved s = new ResultStore.Saved();
        s.result = new Scanner.Result(); s.result.files.add(photos(1).get(0)); s.est = e;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ResultStore.write(o, s);
        return ResultStore.read(new ByteArrayInputStream(o.toByteArray())).est;
    }

    static void texts() throws Exception {
        Estimates e = new Estimates();
        check(e.says(), e.says().equals("Compressing is an estimate, not measured on your photos yet."));
        for (Estimates.Kind k : Estimates.Kind.values()) check("a fixed value is worth it", e.worth(k) && e.measured(k) == 0);
        e.measured(Estimates.Kind.PHOTO, 0.236, 24);
        check(e.photoSource, e.photoSource.equals("measured over 24 of your photos: 23% smaller as WebP"));
        check(e.says(), e.says().equals("How much smaller photos get was measured on 24 of yours. For videos and PDFs it is an estimate."));
        e.measured(Estimates.Kind.CHAT, 0.0999, 20);
        e = again(e);
        check("saved and read: " + e.says(), e.measured(Estimates.Kind.PHOTO) == 24 && e.measured(Estimates.Kind.CHAT) == 20 && e.measured(Estimates.Kind.SCREENSHOT) == 0 && e.cameraPhoto == 0.236);
        check(e.chatSource, !e.worth(Estimates.Kind.CHAT) && e.worth(Estimates.Kind.PHOTO) && e.worth(Estimates.Kind.SCREENSHOT) && e.chatSource.contains(": 9% smaller"));
        check(e.says(), e.says().equals("How much smaller photos get was measured on 24 of yours. For videos and PDFs it is an estimate. "
                + "Your chat images (measured on 20) would get less than 10% smaller, so making them smaller isn't suggested."));
        e.measured(Estimates.Kind.PHOTO, 0.02, 24); e.measured(Estimates.Kind.SCREENSHOT, 0, 12);
        check(e.says(), e.says().equals("How much smaller videos and PDFs get is an estimate. "
                + "Your photos (measured on 24), chat images (measured on 20) and screenshots (measured on 12) would get less than 10% smaller, so making them smaller isn't suggested."));
        e.measured(Estimates.Kind.PHOTO, 0.10, 24);
        check("exactly 10 % is worth it", e.worth(Estimates.Kind.PHOTO));

        Estimates old = new Estimates();                                     // what 4.6.1 saved
        old.cameraPhoto = 0.02; old.photoSource = "measured 2% on 6 of your photos (WebP at visually identical quality; HEIC usually saves more)";
        old.chatImage = 0; old.chatSource = "measured 0% on 6 of your chat images";
        old = again(old);
        check("an older version's number stays, without the limit", old.cameraPhoto == 0.02 && old.worth(Estimates.Kind.PHOTO) && old.worth(Estimates.Kind.CHAT) && old.measured(Estimates.Kind.PHOTO) == 0);
        check(old.says(), old.says().equals("Compressing is an estimate."));
        Estimates now = new Estimates();
        now.take(old);
        check("and isn't taken over by an analysis that carries on", now.cameraPhoto == 0.45 && now.photoSource.equals("default estimate"));
        now.take(e);
        check("a number measured this way is", now.cameraPhoto == 0.10 && now.measured(Estimates.Kind.CHAT) == 20);
        now.take(null);
    }

    static List<FinalPlan.Entry> plan(List<FileItem> l, Estimates e, RuleSet rules, Map<String, String> choices, Map<String, String> approved, Map<String, TasteModel.Says> model) {
        Scanner.Result r = new Scanner.Result();
        r.now = file("x", "camera", "jpeg", 1, 2026).mtime; r.files.addAll(l);
        Map<String, Unit> units = new HashMap<String, Unit>();
        for (Unit u : new UnitBuilder(r, e, 34, rules).units) units.put(u.id, u);
        return FinalPlan.build(l, units, choices, new HashSet<String>(), approved, model, null, null);
    }

    static void plan() {
        List<FileItem> l = photos(4);
        FileItem chat = file("WhatsApp/c.jpg", "wa_image", "jpeg", 900000, 2025), vid = file("DCIM/Camera/v.mp4", "camera", "mp4", 90000000, 2025);
        for (FileItem f : l) { f.width = 1000; f.height = 800; }
        chat.width = 1000; chat.height = 800; vid.width = 1920; vid.height = 1080; vid.vcodec = "video/avc"; vid.bitrate = 17000000; vid.fps = 30; vid.durationMs = 40000;
        l.add(chat); l.add(vid);
        Map<String, String> none = new HashMap<String, String>(), mine = new HashMap<String, String>(), before = new HashMap<String, String>();
        Estimates e = new Estimates();
        RuleSet rules = RuleSet.defaults();
        List<FinalPlan.Entry> p = plan(l, e, rules, none, none, null);
        int n = 0;
        for (FinalPlan.Entry x : p) if (x.action.equals(FinalPlan.COMPRESS)) n++;
        check("fixed values: all six are made smaller, as before", n == 6);
        e.measured(Estimates.Kind.PHOTO, 0.04, 24); e.measured(Estimates.Kind.CHAT, 0.0, 24);
        mine.put(l.get(0).rel, FinalPlan.COMPRESS); mine.put(chat.rel, FinalPlan.COMPRESS); before.put(l.get(1).rel, Techniques.PHOTOS);
        p = plan(l, e, rules, mine, before, null);
        check("your own choice stays make smaller", p.get(0).action.equals(FinalPlan.COMPRESS) && p.get(0).chosen && p.get(0).saved() == (long) (l.get(0).size * 0.04));
        check("also where nothing at all was saved", p.get(4).action.equals(FinalPlan.COMPRESS) && p.get(4).saved() == 0);
        check("and one from the old review screens", p.get(1).action.equals(FinalPlan.COMPRESS) && p.get(1).chosen);
        check("not chosen: kept, and nothing is suggested", p.get(2).action.equals(FinalPlan.KEEP) && p.get(2).suggested == null && !p.get(2).chosen && !ReviewPlan.planned(p.get(2)));
        check("it can be chosen", FinalPlan.possible(p.get(2), FinalPlan.COMPRESS) && FinalPlan.as(p.get(2), FinalPlan.COMPRESS).action.equals(FinalPlan.COMPRESS));
        check("a choice needs its look, and has it", mark(p.get(0)));
        check("videos aren't measured: as before", p.get(5).action.equals(FinalPlan.COMPRESS) && p.get(5).suggested != null);
        FinalPlan.Entry two = p.get(2);
        FinalPlan.set(two, FinalPlan.COMPRESS); FinalPlan.set(two, FinalPlan.KEEP);
        check("and taken back", two.action.equals(FinalPlan.KEEP) && two.option == null);

        // own rules and the numbers on the Rules page
        Scanner.Result r = new Scanner.Result(); r.files.addAll(l); r.now = p.get(0).file.mtime;
        Tags.Context ctx = Tags.context(r, new UnitBuilder(r, e, 34, rules).det);
        Map<String, RuleSet.Matches> t = rules.tally(r, ctx, e, r.now);
        RuleSet.Matches m = t.get("reencode_camera_photo");
        check("Rules counts none of them, and knows why", m.count == 0 && m.saved == 0 && m.little == 4 && t.get("reencode_chat_image").little == 1 && t.get("reencode_video").count == 1);
        check("with the fixed values it counts them", rules.tally(r, ctx, new Estimates(), r.now).get("reencode_camera_photo").count == 4);
        Rule own = Rule.user("Mine", Rule.Action.REENCODE_PHOTO);
        own.when(Tags.FILE_TYPE, Rule.Op.EQ, "jpeg");
        RuleSet with = RuleSet.defaults(); with.rules.add(own);
        m = with.matches(own, r, ctx, e, r.now, 10);
        check("your own rule follows the limit too", m.count == 0 && m.little == 5);
        // the trained model: a delete it is sure is none becomes smaller only where that is worth it
        FileItem dup = photos(1).get(0), best = file("DCIM/Camera/best.jpg", "camera", "jpeg", dup.size, 2017);
        dup = file("Download/p0.jpg", "pictures", "jpeg", best.size, 2017);
        dup.sha256 = best.sha256 = "s"; dup.width = best.width = 1000; dup.height = best.height = 800;
        TasteModel.Says no = new TasteModel.Says();
        no.action = no.label = FinalPlan.KEEP; no.why = ""; no.p = 1; no.pDelete = 0;
        List<FileItem> pair = Arrays.asList(best, dup);
        for (int i = 0; i < 2; i++) {
            FinalPlan.Entry x = plan(pair, i == 0 ? new Estimates() : e, rules, none, none, Collections.singletonMap(dup.rel, no)).get(1);
            check("the model spares a delete: " + x.action, x.suggestedAction.equals(FinalPlan.DELETE) && x.byModel && x.action.equals(i == 0 ? FinalPlan.COMPRESS : FinalPlan.KEEP));
        }
        e.measured(Estimates.Kind.PHOTO, 0.2, 24);
        check("over the limit they are back", plan(l, e, rules, none, none, null).get(2).action.equals(FinalPlan.COMPRESS));
    }

    static boolean mark(FinalPlan.Entry e) {
        ReviewMarks m = new ReviewMarks();
        boolean before = m.counts(e);
        m.mark(e);
        return !before && m.counts(e);
    }
}
