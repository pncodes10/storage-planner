package com.storageplanner.test;

import com.storageplanner.core.CopyChoice;
import com.storageplanner.core.FinalPlan;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the ticks on the Compare screen change in the plan (core/CopyChoice). */
public final class CopyChoiceTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static final String D = FinalPlan.DELETE, K = FinalPlan.KEEP, C = FinalPlan.COMPRESS;

    static Map<String, String> now(String best, String b, String c) {
        Map<String, String> m = new HashMap<String, String>();
        m.put("best", best); m.put("b", b); m.put("c", c);
        return m;
    }

    static Set<String> ticks(String... s) { return new HashSet<String>(Arrays.asList(s)); }

    public static void main(String[] args) {
        List<String> all = Arrays.asList("best", "b", "c");
        Map<String, String> m = CopyChoice.actions(all, "best", ticks("b", "c"), now(K, D, D));
        check("the suggestion, applied: both copies deleted, the best one not touched", m.size() == 2 && D.equals(m.get("b")) && D.equals(m.get("c")));
        m = CopyChoice.actions(all, "best", ticks("b"), now(K, D, D));
        check("a copy without a tick is kept", D.equals(m.get("b")) && K.equals(m.get("c")) && !m.containsKey("best"));
        m = CopyChoice.actions(all, "best", ticks("best", "b"), now(K, D, D));
        check("another copy may be the one that stays", D.equals(m.get("best")) && D.equals(m.get("b")) && K.equals(m.get("c")));
        m = CopyChoice.actions(all, "best", ticks("b", "c"), now(D, K, K));
        check("the best copy, set to delete before and without a tick now, is kept", K.equals(m.get("best")));
        m = CopyChoice.actions(all, "best", ticks("c"), now(C, C, D));
        check("copies that are made smaller stay so", m.size() == 1 && D.equals(m.get("c")));
        m = CopyChoice.actions(all, "best", ticks(), now(K, D, K));
        check("no ticks: every copy is kept", K.equals(m.get("b")) && K.equals(m.get("c")) && !m.containsKey("best"));
        check("all ticked is not allowed, and changes nothing", !CopyChoice.allowed(all, ticks("best", "b", "c")) && CopyChoice.actions(all, "best", ticks("best", "b", "c"), now(K, D, D)).isEmpty());
        check("one without a tick is enough", CopyChoice.allowed(all, ticks("best", "b")));

        // whatever is ticked, after applying it at least one copy is not deleted
        String[] acts = {D, C, K};
        boolean stays = true, says = true;
        for (int t = 0; t < 8; t++) for (String x : acts) for (String y : acts) for (String z : acts) {
            Set<String> del = new HashSet<String>();
            for (int i = 0; i < 3; i++) if ((t & (1 << i)) != 0) del.add(all.get(i));
            Map<String, String> after = now(x, y, z);
            if (!CopyChoice.allowed(all, del)) continue;
            after.putAll(CopyChoice.actions(all, "best", del, now(x, y, z)));
            int left = 0;
            for (String a : after.values()) if (!D.equals(a)) left++;
            stays &= left == 3 - del.size() && left > 0;
            for (String p : all) says &= after.get(p).equals(CopyChoice.after(p, del, now(x, y, z)));
        }
        check("exactly the ticked copies are deleted, and one always stays", stays);
        check("what the badges say is what the plan does", says);
        check("the summary counts deleted and kept", "Delete 2, keep 1".equals(CopyChoice.summary(all, ticks("b", "c"), now(K, D, D))));
        check("a copy made smaller is not called kept", "Delete 1, make smaller 1, keep 1".equals(CopyChoice.summary(all, ticks("b"), now(K, D, C))));
        check("only made smaller", "Make smaller 1, keep 2".equals(CopyChoice.summary(all, ticks(), now(K, D, C))));
        check("nothing kept as it is", "Delete 1, make smaller 2".equals(CopyChoice.summary(all, ticks("b"), now(C, D, C))));
        check("nothing changes", "Keep all 3".equals(CopyChoice.summary(all, ticks(), now(K, D, K))));

        // ---- another copy stays than the best one: not a "no" to the rule
        List<String> others = Arrays.asList(D, K);
        check("kept in place of the best one", CopyChoice.swapped("burst_extra", K, false, D, null) && CopyChoice.swapped("burst_extra", C, false, D, null) && CopyChoice.swapped("burst_extra", K, false, null, null));
        check("the best one goes, a copy stays", CopyChoice.swapped("burst_extra", D, true, D, others) && CopyChoice.swapped("burst_extra", D, true, D, Arrays.asList(C, D)));
        check("all kept is a no to the rule", !CopyChoice.swapped("burst_extra", K, false, K, null) && !CopyChoice.swapped("burst_extra", K, false, C, null) && !CopyChoice.swapped("burst_extra", K, true, K, Arrays.asList(K, K)));
        check("two old statuses, the copy kept: a no to the rule for statuses", !CopyChoice.swapped("expired_status", K, false, D, null) && !CopyChoice.swapped("old_download", C, false, D, null) && !CopyChoice.swapped(null, K, false, D, null));
        boolean four = true;
        for (String r : new String[] {"exact_duplicate", "burst_extra", "sent_copy", "video_sent_copy"}) four &= CopyChoice.swapped(r, K, false, D, null) && com.storageplanner.core.RuleSet.defaults().find(r) != null;
        check("the four rules for copies are there", four);
        check("deleted as the rule said", !CopyChoice.swapped("burst_extra", D, false, K, null) && !CopyChoice.swapped("burst_extra", D, false, D, null));
        check("all deleted, or no copy left", !CopyChoice.swapped("burst_extra", D, true, D, Arrays.asList(D, D)) && !CopyChoice.swapped("burst_extra", D, true, D, Arrays.asList(null, D)) && !CopyChoice.swapped("burst_extra", D, true, D, new java.util.ArrayList<String>()));

        System.out.println((checks - fails) + "/" + checks + " copy choice checks pass");
        if (fails > 0) System.exit(1);
    }
}
