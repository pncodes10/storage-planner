package com.storageplanner.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Copies of one photo, decided together on the Compare screen: what your ticks change in the plan. A ticked copy is
 * deleted; one without a tick is kept (a copy that is made smaller stays so: it is not deleted either way). The best
 * copy, without a tick, changes only when it was set to delete. At least one copy always stays. Pure Java.
 */
public final class CopyChoice {
    private CopyChoice() {}

    /** Whether these ticks leave at least one of the copies. */
    public static boolean allowed(List<String> members, Set<String> delete) {
        for (String m : members) if (!delete.contains(m)) return true;
        return false;
    }

    /**
     * path -> the action to set, only for the copies that need one; empty when the ticks are not allowed.
     * members: all copies; best: the suggested one; delete: the ticked ones; now: what the plan does with each today.
     */
    public static Map<String, String> actions(List<String> members, String best, Set<String> delete, Map<String, String> now) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (!allowed(members, delete)) return out;
        for (String m : members) {
            String n = now.get(m);
            if (delete.contains(m)) out.put(m, FinalPlan.DELETE);
            else if (FinalPlan.DELETE.equals(n) || (!m.equals(best) && !FinalPlan.COMPRESS.equals(n))) out.put(m, FinalPlan.KEEP);
        }
        return out;
    }

    /** The rules that delete a copy because another one stays. */
    private static final java.util.Set<String> COPY_RULES = new java.util.HashSet<String>(java.util.Arrays.asList("exact_duplicate", "burst_extra", "sent_copy", "video_sent_copy"));

    /**
     * Whether another copy than the best one stays, and this file's action only follows from that: a copy that stays because the
     * best one goes, or the best one that goes because a copy stays. That is a choice between copies, not a "no" to the rule
     * that found them (core/RuleAdvice). Keeping them all, or deleting them all, is not a swap. A copy that another rule wanted
     * to delete (an old status) and that you keep is a "no" to that rule, whatever happens to the best one.
     * rule: the rule's id behind this file's suggestion (null: none).
     * action: this file's; isBest: whether it is the best copy; best: the best copy's action (null: it is gone already);
     * copies: the actions of the other copies (null: gone).
     */
    public static boolean swapped(String rule, String action, boolean isBest, String best, java.util.Collection<String> copies) {
        if (!isBest) return COPY_RULES.contains(rule) && !FinalPlan.DELETE.equals(action) && (best == null || FinalPlan.DELETE.equals(best));
        if (!FinalPlan.DELETE.equals(action)) return false;
        for (String c : copies) if (c != null && !FinalPlan.DELETE.equals(c)) return true;
        return false;
    }

    /** What happens to one copy with these ticks: deleted, made smaller (the plan does that and it has no tick) or kept. */
    public static String after(String m, Set<String> delete, Map<String, String> now) {
        if (delete.contains(m)) return FinalPlan.DELETE;
        return FinalPlan.COMPRESS.equals(now.get(m)) ? FinalPlan.COMPRESS : FinalPlan.KEEP;
    }

    /** The ticks in a few words: "Delete 2, keep 1", "Delete 1, make smaller 1, keep 1", "Keep all 3". */
    public static String summary(List<String> members, Set<String> delete, Map<String, String> now) {
        int del = 0, small = 0;
        for (String m : members) {
            String a = after(m, delete, now);
            if (FinalPlan.DELETE.equals(a)) del++;
            else if (FinalPlan.COMPRESS.equals(a)) small++;
        }
        int keep = members.size() - del - small;
        if (keep == members.size()) return "Keep all " + keep;
        StringBuilder b = new StringBuilder();
        if (del > 0) b.append("Delete ").append(del);
        if (small > 0) b.append(b.length() == 0 ? "Make smaller " : ", make smaller ").append(small);
        if (keep > 0) b.append(", keep ").append(keep);
        return b.toString();
    }
}
