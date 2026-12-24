package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A file's tags as the trained model reads them: each known tag as "id=value", numbers as ranges. Pure Java. */
public final class Features {
    private Features() {}

    /** Tags that say nothing about what you want (sizes in pixels and bytes are covered by megapixels and MB). */
    private static final Set<String> SKIP = new java.util.HashSet<String>(Arrays.asList(Tags.SIZE_BYTES, Tags.WIDTH, Tags.HEIGHT,
            Tags.MIRAGE_LOOKED, Tags.VIDEO_LOOKED, Tags.HIDDEN_FILE, Tags.BROKEN_PICTURE, Tags.PAYMENT_PROOF, Tags.INSTALLER_EXTRA, Tags.INSTALLER_KEPT));

    /** The features of a file: each known tag as "id=value" (numbers in ranges). */
    public static String[] of(Tags.T t) { return base(t).toArray(new String[0]); }

    /** The tag of a feature: "faces" for "faces=1-2". */
    public static String id(String feature) { int i = feature.indexOf('='); return i < 0 ? feature : feature.substring(0, i); }

    /** A feature for people: "paper-like share 60-80%", "storage area: camera", "blurry: no". */
    public static String words(String feature) {
        String id = id(feature), v = feature.substring(Math.min(feature.length(), id.length() + 1));
        Tags.Info i = Tags.info(id);
        Tags.Type t = Tags.typeOf(id);
        String name = i == null ? id.replace('_', ' ') : i.label;
        if (name.length() > 1 && Character.isLowerCase(name.charAt(1))) name = Character.toLowerCase(name.charAt(0)) + name.substring(1);
        if (t == Tags.Type.NUMBER) return name + " " + v + (i.unit.isEmpty() ? "" : i.unit.equals("%") ? "%" : " " + i.unit);
        for (Tags.Choice c : Tags.choices(id)) if (clean(c.value).equals(v)) return name + ": " + c.label;
        return name + ": " + v.replace('_', ' ').replace(":", " ");
    }

    static List<String> base(Tags.T t) {
        Set<String> out = new LinkedHashSet<String>();
        for (Tags.Entry e : t.all()) {
            if (!e.known || SKIP.contains(e.id)) continue;
            Tags.Type type = Tags.typeOf(e.id);
            if (type == Tags.Type.FLAG) {
                Boolean v = t.flagTag(e.id);
                if (v != null) out.add(e.id + "=" + (v ? "yes" : "no"));
            } else if (type == Tags.Type.NUMBER) {
                double v = t.numTag(e.id);
                if (v >= 0) out.add(e.id + "=" + bin(e.id, v));
            } else {
                String v = t.textTag(e.id);
                if (v == null) continue;
                if (Tags.MIRAGE_SCENE.equals(e.id)) {
                    // one feature per Mirage field, "mirage_scene=time_of_day:day" (old stored scenes are read too, see MirageScene)
                    for (String s : MirageScene.features(v)) out.add(e.id + "=" + clean(s));
                } else if (Tags.MIRAGE_OBJECTS.equals(e.id)) {
                    for (String s : v.split(",")) {
                        if (s.trim().isEmpty()) continue;
                        out.add(e.id + "=" + clean(s));
                        // what the name comes to (see MirageGroups): one concept and one group per picture, however many objects share them
                        if (!"none".equals(s.trim())) {
                            MirageGroups.Result r = MirageGroups.of(s);
                            if (!r.concept.isEmpty()) out.add("mirage_concept=" + clean(r.concept));
                            if (r.group != null) out.add("mirage_group=" + clean(r.group));
                        }
                    }
                } else out.add(e.id + "=" + clean(v));
            }
        }
        return new ArrayList<String>(out);
    }

    private static final Set<String> PERCENT = new java.util.HashSet<String>(Arrays.asList(Tags.BLUR, Tags.BRIGHTNESS, Tags.DARK_SHARE,
            Tags.GLARE_SHARE, Tags.GRAPHIC_SHARE, Tags.PAPER_SHARE, Tags.INK_SHARE, Tags.VIDEO_JUNK));

    /** A number as a range: scores 0..100 in fifths, the aesthetic score by whole points, the rest in doubling steps (1-2, 2-4...). */
    static String bin(String id, double v) {
        if (PERCENT.contains(id)) { int b = (int) Math.min(4, Math.floor(v / 20)); return (b * 20) + "-" + (b * 20 + 20); }
        if (Tags.AESTHETIC.equals(id)) { int b = (int) Math.floor(v); return b + "-" + (b + 1); }
        if (v < 1) return "0";
        int k = (int) Math.floor(Math.log(v) / Math.log(2));
        return (1L << k) + "-" + (1L << (k + 1));
    }

    static String clean(String s) {
        String c = s.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s|=]+", "_");
        return c.length() > 40 ? c.substring(0, 40) : c;
    }
}
