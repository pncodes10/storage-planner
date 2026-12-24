package com.storageplanner.core;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the plan says for an installed app (its units: the app itself and its cache). The suggestion is the option with
 * the lowest risk (archive before uninstall), the largest saving first at equal risk. Your keep wins, then your approval
 * while the option it names still exists, else the suggestion. Pure Java; the choices are kept by unit id, as every
 * version so far has kept them.
 */
public final class AppPlan {
    private AppPlan() {}

    /** What is suggested for one unit; null when it has no options. */
    public static Option suggestion(Unit u) {
        Option best = null;
        for (Option o : u.options)
            if (best == null || o.risk < best.risk || (o.risk == best.risk && o.saved > best.saved)) best = o;
        return best;
    }

    /** What the plan does with one unit: null when you keep it (or nothing is suggested). */
    public static Option option(Unit u, Set<String> kept, Map<String, String> approved) {
        if (kept.contains(u.id)) return null;
        Option o = Review.optionFor(u, approved.get(u.id));
        return o != null ? o : suggestion(u);
    }

    /** You approved this unit's action, and the option it names still exists. */
    public static boolean approved(Unit u, Set<String> kept, Map<String, String> approved) {
        return !kept.contains(u.id) && Review.optionFor(u, approved.get(u.id)) != null;
    }

    /** {count, bytes} of the installed apps the plan uninstalls or archives (not their caches); kept apps are left out. */
    public static long[] unused(List<Unit> units, Set<String> kept, Map<String, String> approved) {
        long n = 0, b = 0;
        for (Unit u : units) {
            if (!"app".equals(u.kind)) continue;
            Option o = option(u, kept, approved);
            if (o != null && o.saved > 0) { n++; b += o.saved; }
        }
        return new long[]{n, b};
    }
}
