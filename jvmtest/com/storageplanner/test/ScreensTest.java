package com.storageplanner.test;

import com.storageplanner.core.Screens;

import java.util.Arrays;

/** Screens saved by 4.6.1 and earlier, opened by a version that no longer has them. */
public final class ScreensTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    public static void main(String[] args) {
        for (String d : new String[]{"overview", "cleanup", "pile:dup", "item:DCIM/a.jpg", "why:DCIM/a.jpg", "similar:DCIM/a.jpg", "deck:*", "deck:Exact duplicate",
                "pics:people", "list:TECH:Exact duplicate", "list:CAT:Photos", "list:KEPT", "list:ACCEPTED"})
            check(d + " opens Review plan", "plan".equals(Screens.replacement(d)));
        check("v2 vs v3 opens nothing", Screens.replacement("versus") == null && Screens.replacement(null) == null);
        for (String d : new String[]{"plan", "confirm", "settings", "rules", "list:APPS", "detail:file:DCIM/a.jpg", "detail:app:com.a", "section:image:dup", "compare:DCIM/a.jpg",
                "viewer:DCIM/a.jpg", "search:dog", "train", "lab", "streaming", "itemised", "overviews"})
            check(d + " stays", d.equals(Screens.replacement(d)));
        check("several old screens become one Review plan", Screens.restore(Arrays.asList("overview", "list:TECH:Blurry", "detail:file:a", "deck:*")).equals(Arrays.asList("plan", "detail:file:a")));
        check("no second Review plan on top of the real one", Screens.restore(Arrays.asList("plan", "section:image:dup", "similar:a", "viewer:a")).equals(Arrays.asList("plan", "section:image:dup", "viewer:a")));
        check("nothing saved, nothing opened", Screens.restore(Arrays.<String>asList()).isEmpty());
        System.out.println((checks - fails) + "/" + checks + " screen checks pass");
        if (fails > 0) System.exit(1);
    }
}
