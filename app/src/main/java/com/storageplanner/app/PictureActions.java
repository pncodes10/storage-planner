package com.storageplanner.app;

import android.content.Context;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.PhotoCategory;
import com.storageplanner.core.ReviewMarks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keep, compress or delete pictures picked in a list (a category, a search): always through PlanStore.set, so the choice
 * is saved in the final plan, counts as reviewed and teaches the learner exactly as it does in the Review plan sections.
 * Nothing is deleted here either.
 */
final class PictureActions {
    private PictureActions() {}

    /** What an action did: how many pictures changed, how many were left out and why, and what Undo needs. */
    static final class Result {
        int changed, noCompress, lastCopy;
        /** rel -> the choice before (null = none): PlanStore.restoreChoices puts it back. */
        final Map<String, String> before = new LinkedHashMap<String, String>();
        long bytes;
        /** Which of them counted as reviewed before, and for what. */
        ReviewMarks marks;
    }

    /** Whether any of them is an ID document (asks for a second tap before deleting). */
    static boolean hasId(List<FileItem> l) {
        for (FileItem f : l) if (PhotoCategory.ID.equals(f.category)) return true;
        return false;
    }

    /** The picture's plan entry action now, or null when it has no entry. */
    static String actionOf(Context c, FileItem f) {
        FinalPlan.Entry e = PlanStore.entry(c, f.rel);
        return e == null ? null : e.action;
    }

    /** Whether compress is possible for this picture. */
    static boolean canCompress(Context c, FileItem f) {
        FinalPlan.Entry e = PlanStore.entry(c, f.rel);
        return e != null && FinalPlan.possible(e, FinalPlan.COMPRESS);
    }

    /** How many of these can be compressed. */
    static int compressible(Context c, List<FileItem> l) {
        int n = 0;
        for (FileItem f : l) if (canCompress(c, f)) n++;
        return n;
    }

    /**
     * Sets the action of these pictures (FinalPlan.KEEP, COMPRESS or DELETE). Compress is left out for pictures that have no
     * way to be made smaller; a delete never takes the last copy of a picture that has copies (duplicates, burst shots,
     * sent copies): one stays.
     */
    static Result apply(Context c, List<FileItem> files, String action) {
        Result r = new Result();
        List<FinalPlan.Entry> ch = new ArrayList<FinalPlan.Entry>();
        for (FileItem f : files) {
            FinalPlan.Entry e = PlanStore.entry(c, f.rel);
            if (e == null) continue;
            if (!FinalPlan.possible(e, action)) { r.noCompress++; continue; }
            ch.add(e);
        }
        if (FinalPlan.DELETE.equals(action)) {
            Set<String> going = new HashSet<String>();
            for (FinalPlan.Entry e : ch) going.add(e.file.rel);
            Map<String, List<FinalPlan.Entry>> groups = new HashMap<String, List<FinalPlan.Entry>>();
            for (FinalPlan.Entry e : ch) {
                String k = PlanStore.groupKey(e.file);
                if (k == null) continue;
                List<FinalPlan.Entry> g = groups.get(k);
                if (g == null) { g = new ArrayList<FinalPlan.Entry>(); groups.put(k, g); }
                g.add(e);
            }
            for (Map.Entry<String, List<FinalPlan.Entry>> g : groups.entrySet()) {
                List<String> members = new ArrayList<String>();
                members.add(g.getKey());
                List<String> copies = Session.copiesOf.get(g.getKey());
                if (copies != null) members.addAll(copies);
                int left = 0;
                for (String m : members) {
                    FinalPlan.Entry me = PlanStore.entry(c, m);
                    if (me != null && !FinalPlan.DELETE.equals(me.action) && !going.contains(m)) left++;
                    else if (me == null) left++;
                }
                if (left == 0) {                                  // all copies would go: the one the plan keeps stays
                    FinalPlan.Entry stay = null;
                    for (FinalPlan.Entry e : g.getValue()) if (e.file.rel.equals(g.getKey())) stay = e;
                    if (stay == null) stay = g.getValue().get(0);
                    ch.remove(stay); r.lastCopy++;
                }
            }
        }
        Map<String, String> m = PlanStore.choices(c);
        for (FinalPlan.Entry e : ch) { r.before.put(e.file.rel, m.get(e.file.rel)); r.bytes += e.file.size; }
        r.marks = Reviews.some(c, r.before.keySet());
        r.changed = ch.size();
        if (!ch.isEmpty()) PlanStore.set(c, ch, action);
        return r;           // a choice counts as reviewed (PlanStore.set); looking at a list of results does not
    }

    /** Takes the last apply() back. */
    static void undo(Context c, Result r) {
        PlanStore.restoreChoices(c, r.before);
        Reviews.restore(c, r.before.keySet(), r.marks);
    }
}
