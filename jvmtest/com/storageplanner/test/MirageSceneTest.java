package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Mirage's scene stored as named pairs (core/MirageScene), and what search, the tags panel and the learner read from it. */
public final class MirageSceneTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static final String OWNER_OLD = "setting outdoor; surface grass; lighting daylight; weather clear; time of day day; sky blue";
    static final String OWNER_NEW = "setting=outdoor; surface=grass; lighting=daylight; weather=clear; time_of_day=day; sky=blue";
    static final String NIGHT_OLD = "setting outdoor; surface grass; lighting streetlight; weather clear; time of day night; sky not visible; background dark sky";

    static FileItem pic(String name, String scene) {
        FileItem f = new FileItem("DCIM/Camera/" + name, "/sd/DCIM/Camera/" + name, 3000000, 1795000000000L);
        f.area = "camera"; f.type = "jpeg"; f.width = 4000; f.height = 3000; f.category = PhotoCategory.PHOTO; f.sortVersion = 7; f.faces = 0;
        f.mirageVersion = AlgorithmV3.VERSION; f.mirageObjects = "suv"; f.mirageScores = new float[]{0.78f}; f.mirageScene = scene; f.mirageStyle = "photograph"; f.miragePeople = 0;
        return f;
    }

    static PictureTags.Group g(List<PictureTags.Group> l, String title) { for (PictureTags.Group x : l) if (x.title.equals(title)) return x; return null; }

    static boolean found(PictureIndex ix, String q, FileItem f) { return ix.search(PictureQuery.parse(q)).contains(f); }

    public static void main(String[] args) {
        // parse and format, both forms
        Map<String, String> m = MirageScene.parse(OWNER_OLD);
        check("old form parsed", m.size() == 6 && "day".equals(m.get("time_of_day")) && "blue".equals(m.get("sky")) && "outdoor".equals(m.get("setting")) && "daylight".equals(m.get("lighting")));
        check("old form keeps the order", m.keySet().toString().equals("[setting, surface, lighting, weather, time_of_day, sky]"));
        check("new form parsed alike", MirageScene.parse(OWNER_NEW).equals(m));
        check("format gives the pairs", MirageScene.format(m).equals(OWNER_NEW));
        check("normalize reads the old form", MirageScene.normalize(OWNER_OLD).equals(OWNER_NEW) && MirageScene.normalize(OWNER_NEW).equals(OWNER_NEW));
        check("nothing, null and empty", MirageScene.parse(null).isEmpty() && MirageScene.parse("").isEmpty() && MirageScene.format(MirageScene.parse("")).equals(""));
        Map<String, String> night = MirageScene.parse(NIGHT_OLD);
        check("night photo, old form", "night".equals(night.get("time_of_day")) && "not visible".equals(night.get("sky")) && "dark sky".equals(night.get("background")));
        check("unknown old field: first word is the name", "warm".equals(MirageScene.parse("mood warm").get("mood")) && "warm light".equals(MirageScene.parse("mood warm light").get("mood")));
        check("unknown new field", "warm light".equals(MirageScene.parse("mood=warm light; sky=blue").get("mood")));
        Map<String, String> big = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < 30; i++) big.put("field_" + i, "value number " + i);
        String cut = MirageScene.format(big);
        check("200 characters, whole pairs only", cut.length() <= 200 && cut.length() > 150 && MirageScene.parse(cut).size() == cut.split(";").length && cut.endsWith(MirageScene.parse(cut).values().toArray()[MirageScene.parse(cut).size() - 1].toString()));
        check("a semicolon in a value cannot split a pair", MirageScene.parse(MirageScene.format(MirageScene.parse("sky=blue; grey"))).size() == 2);

        // Mirage's JSON answer is stored as pairs
        Mirage.Answer a = Mirage.read("{\"scene\":{\"setting\":\"outdoor\",\"time_of_day\":\"day\",\"sky\":\"blue\",\"style\":\"product photography\"}}");
        FileItem rec = pic("rec.jpg", null);
        AlgorithmV3.Result rr = new AlgorithmV3.Result(); rr.category = new PhotoCategory.Result(); rr.category.category = PhotoCategory.PHOTO; AlgorithmV3.record(rec, rr, a);
        check("record stores named pairs", "setting=outdoor; time_of_day=day; sky=blue; style=product photography".equals(rec.mirageScene));

        // meaningful values and words
        check("meaningless values", MirageScene.meaningless("not visible") && MirageScene.meaningless("none") && MirageScene.meaningless("N/A") && MirageScene.meaningless("") && MirageScene.meaningless("unknown")
                && MirageScene.meaningless("No sky") && !MirageScene.meaningless("dark sky"));
        Map<String, String> w = MirageScene.words(OWNER_OLD);
        check("words are values, with their field", w.keySet().toString().equals("[outdoor, grass, daylight, clear, day, blue]") && "time_of_day".equals(w.get("day")));
        Map<String, String> nw = MirageScene.words(NIGHT_OLD);
        check("night words: no field names, no 'not visible'", nw.keySet().toString().equals("[outdoor, grass, streetlight, clear, night, dark, sky]") && "background".equals(nw.get("sky")));

        // search
        FileItem day = pic("day.jpg", OWNER_NEW), nightPic = pic("night.jpg", NIGHT_OLD), oldDay = pic("oldday.jpg", OWNER_OLD), plain = pic("plain.jpg", "");
        List<FileItem> all = new ArrayList<FileItem>(); all.add(day); all.add(nightPic); all.add(oldDay); all.add(plain);
        PictureIndex ix = PictureIndex.build(all, null);
        check("day finds the day pictures, not the night one", found(ix, "day", day) && found(ix, "day", oldDay) && !found(ix, "day", nightPic) && !found(ix, "day", plain));
        check("night finds the night picture only", found(ix, "night", nightPic) && !found(ix, "night", day));
        check("grass matches", found(ix, "grass", day) && found(ix, "grass", nightPic) && !found(ix, "grass", plain));
        for (String name : new String[]{"time", "weather", "surface", "background", "setting", "lighting", "not", "visible"})
            check("'" + name + "' matches nothing from the scene", ix.search(PictureQuery.parse(name)).isEmpty());
        check("sky: only where a sky is seen", found(ix, "blue", day) && !found(ix, "blue", nightPic));
        check("dark sky words", found(ix, "dark", nightPic) && !found(ix, "dark", day));

        // tags panel: each word once, no field names as tags
        List<PictureTags.Group> l = PictureTags.of(nightPic, null, null, PictureQuery.parse("night"));
        PictureTags.Group mg = g(l, "Seen by Mirage");
        int scenes = 0; boolean fieldName = false, dup = false; java.util.Set<String> seen = new java.util.HashSet<String>();
        for (PictureTags.Item it : mg.items) if (it.term != null && it.term.startsWith("scene:")) {
            scenes++; if (!seen.add(it.label)) dup = true;
            if (it.label.equals("time") || it.label.equals("weather") || it.label.equals("surface") || it.label.equals("background") || it.label.equals("not") || it.label.equals("visible")) fieldName = true;
        }
        check("tags panel: seven scene words, none twice, no field names", scenes == 7 && !dup && !fieldName);
        PictureTags.Item ni = mg.find("night");
        check("tags panel: night shows its field, matched by the search", ni != null && ni.detail.equals("time of day") && "scene:night".equals(ni.term) && ni.matched);
        check("tags panel: day is not on a night photo", mg.find("day") == null);
        List<PictureTags.Group> ol = PictureTags.of(day, null, null, null);
        check("tags panel: the owner's picture shows day once", g(ol, "Seen by Mirage").find("day") != null && g(ol, "Seen by Mirage").find("time") == null);

        Scanner.Result sr = new Scanner.Result(); sr.files.addAll(all);
        Tags.Context ctx = Tags.context(sr, new UnitBuilder.Detections());
        // learner: one feature per field, from both forms
        List<String> fn = java.util.Arrays.asList(Learner.features(Tags.of(day, ctx, 1795000000000L)));
        List<String> fo = java.util.Arrays.asList(Learner.features(Tags.of(oldDay, ctx, 1795000000000L)));
        check("learner: a feature per field", fn.contains("mirage_scene=time_of_day:day") && fn.contains("mirage_scene=sky:blue") && fn.contains("mirage_scene=surface:grass") && fn.contains("mirage_scene=setting:outdoor"));
        check("learner: the old form gives the same features", fn.equals(fo));
        List<String> fnight = java.util.Arrays.asList(Learner.features(Tags.of(nightPic, ctx, 1795000000000L)));
        check("learner: night and not visible", fnight.contains("mirage_scene=time_of_day:night") && fnight.contains("mirage_scene=sky:not_visible") && fnight.contains("mirage_scene=background:dark_sky") && !fnight.contains("mirage_scene=time_of_day:day"));
        boolean whole = false; for (String s : fn) if (s.startsWith("mirage_scene=setting_")) whole = true;
        check("learner: no whole-scene feature", !whole);

        System.out.println(checks + " checks, " + fails + " failures");
        if (fails > 0) System.exit(1);
    }
}
