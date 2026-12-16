package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The scene Mirage describes a picture with: a few named fields ("setting", "time_of_day", "sky"...), each with a word or
 * two. It is stored in {@code FileItem.mirageScene} as named pairs, "setting=outdoor; time_of_day=day; sky=blue", so the
 * name of a field is never mistaken for something seen in the picture (search, the tags panel and the learner all read
 * the values and keep the names apart).
 *
 * Results saved before this kept the pairs flattened as words ("setting outdoor; time of day day"): {@link #parse} reads
 * that form too, by recognising the known field names, so nothing has to be analysed again.
 */
public final class MirageScene {
    private MirageScene() {}

    /** The longest the stored scene gets; whole pairs are dropped from the end, never cut in the middle. */
    public static final int MAX_CHARS = 200;

    /** The field names Mirage uses, longest first so that "time of day" is read before "time". */
    static final String[] KNOWN = {"time of day", "setting", "surface", "lighting", "weather", "background", "style", "sky"};

    private static final Set<String> NOTHING = new HashSet<String>(Arrays.asList(
            "none", "not visible", "unknown", "n/a", "na", "no", "unspecified", "not specified", "not applicable", "unclear",
            "null", "nothing", "not sure", "undefined", "indeterminate", "-"));

    private static final Set<String> STOP = new HashSet<String>(Arrays.asList(
            "the", "and", "with", "not", "for", "from", "that", "this", "are", "its", "has", "have", "was", "were", "visible"));

    /** Mirage's fields in the order it gave them: name (lower case, underscores) to value. Reads both stored forms. */
    public static Map<String, String> parse(String s) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        if (s == null) return m;
        for (String seg : s.split(";")) {
            String p = seg.trim();
            if (p.isEmpty()) continue;
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).trim().matches("[A-Za-z_]+")) {
                put(m, p.substring(0, eq).trim().toLowerCase(Locale.ROOT), p.substring(eq + 1));
                continue;
            }
            // the old form: "time of day day" (the field name's underscores became spaces)
            String low = p.toLowerCase(Locale.ROOT);
            String key = null;
            for (String k : KNOWN) if (low.startsWith(k + " ") || low.equals(k)) { key = k; break; }
            if (key != null) put(m, key.replace(' ', '_'), p.substring(key.length()));
            else {
                int sp = low.indexOf(' ');
                put(m, sp < 0 ? low : low.substring(0, sp), sp < 0 ? "" : p.substring(sp + 1));
            }
        }
        return m;
    }

    private static void put(Map<String, String> m, String key, String value) {
        String k = key.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (k.isEmpty()) return;
        m.put(k, value.trim().replace(';', ','));
    }

    /** The stored form: "key=value; key=value", whole pairs only and at most {@link #MAX_CHARS} characters. */
    public static String format(Map<String, String> fields) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            String pair = e.getKey() + "=" + (e.getValue() == null ? "" : e.getValue().trim().replace(';', ','));
            int add = (b.length() == 0 ? 0 : 2) + pair.length();
            if (b.length() + add > MAX_CHARS) break;
            if (b.length() > 0) b.append("; ");
            b.append(pair);
        }
        return b.toString();
    }

    /** Any stored form, as the current one. */
    public static String normalize(String s) { return format(parse(s)); }

    /** "time_of_day" as "time of day". */
    public static String readable(String key) { return key.replace('_', ' '); }

    /** True when a value says nothing ("none", "not visible", "unknown", empty...). */
    public static boolean meaningless(String value) {
        if (value == null) return true;
        String v = value.trim().toLowerCase(Locale.ROOT);
        return v.isEmpty() || NOTHING.contains(v) || v.startsWith("no ") || v.startsWith("not ");
    }

    /**
     * The words worth searching for: each distinct word of each meaningful value (never a field name), with the field it
     * first came from. "time_of_day=night; sky=not visible; background=dark sky" gives night (time_of_day), dark and sky (background).
     */
    public static Map<String, String> words(String stored) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : parse(stored).entrySet()) {
            if (meaningless(e.getValue())) continue;
            for (String w : TagLexicon.words(e.getValue()))
                if (w.length() > 2 && !STOP.contains(w) && !out.containsKey(w)) out.put(w, e.getKey());
        }
        return out;
    }

    /** One learner feature value per meaningful or not field: "time_of_day:day" (empty values left out). */
    public static List<String> features(String stored) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> e : parse(stored).entrySet())
            if (!e.getValue().trim().isEmpty()) out.add(e.getKey() + ":" + e.getValue().trim());
        return out;
    }
}
