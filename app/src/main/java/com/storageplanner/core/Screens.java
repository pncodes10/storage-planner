package com.storageplanner.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Screens that no longer exist (up to 4.6.1: the old plan's own screens), for the screens saved when Android closed the
 * app: what opens instead after an update. Pure Java.
 */
public final class Screens {
    private Screens() {}

    /** The Review plan screen's descriptor. */
    public static final String PLAN = "plan";

    private static final String[] TO_PLAN = {"overview", "cleanup", "pile:", "item:", "why:", "similar:", "deck:", "pics:",
            "list:TECH:", "list:CAT:", "list:KEPT", "list:ACCEPTED"};

    /** What to open for a saved screen: itself, Review plan in place of an old plan screen, or null for nothing. */
    public static String replacement(String d) {
        if (d == null || d.equals("versus")) return null;
        for (String old : TO_PLAN) if (old.endsWith(":") ? d.startsWith(old) : d.equals(old)) return PLAN;
        return d;
    }

    /** The saved screens as they open now, in order; Review plan only once, however many old screens it stands for. */
    public static List<String> restore(List<String> saved) {
        List<String> out = new ArrayList<String>();
        for (String d : saved) {
            String r = replacement(d);
            if (r != null && !(r.equals(PLAN) && out.contains(PLAN))) out.add(r);
        }
        return out;
    }
}
