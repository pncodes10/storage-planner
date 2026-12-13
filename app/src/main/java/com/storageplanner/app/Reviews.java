package com.storageplanner.app;

import android.content.Context;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.ReviewPlan;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Reviewed" in the review flow: a file counts as reviewed when you looked at it (it stayed on screen about a second in a
 * grid, or its card was shown: PlanStore.saw) or decided on it yourself (a choice). Marking also feeds the clean-up's
 * own marks (ReviewStore), which decide what it acts on. Kept until the next analysis starts (clear).
 */
final class Reviews {
    private Reviews() {}

    /** Whether this file is reviewed. */
    static boolean is(Context c, FinalPlan.Entry e) {
        return e.chosen || PlanStore.seen(c, e.file.rel) || ReviewStore.reviewed(c, e);
    }

    /** The paths of the reviewed files among the planned ones (what ReviewPlan counts with). */
    static Set<String> set(Context c, List<FinalPlan.Entry> all) {
        Set<String> s = new HashSet<String>();
        for (FinalPlan.Entry e : all) if (ReviewPlan.planned(e) && is(c, e)) s.add(e.file.rel);
        return s;
    }

    /** You looked at these files: they count as reviewed, and teach as before (PlanStore.saw). */
    static void mark(Context c, Collection<FinalPlan.Entry> l) {
        if (l.isEmpty()) return;
        PlanStore.saw(c, l);
        ReviewStore.mark(c, l);
    }

    /** A new analysis starts: nothing is reviewed any more. */
    static void clear(Context c) {
        PlanStore.clearSeen(c);
        ReviewStore.clear(c);
    }

    /** Copies of one photo or moment belong together: the path of the copy the plan keeps (null: a file on its own). */
    static ReviewPlan.Keyer keyer() {
        return new ReviewPlan.Keyer() { public String of(FinalPlan.Entry e) { return PlanStore.groupKey(e.file); } };
    }
}
