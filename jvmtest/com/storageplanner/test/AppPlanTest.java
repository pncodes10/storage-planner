package com.storageplanner.test;

import com.storageplanner.core.AppItem;
import com.storageplanner.core.AppPlan;
import com.storageplanner.core.Estimates;
import com.storageplanner.core.Scanner;
import com.storageplanner.core.UnitBuilder;
import com.storageplanner.core.Option;
import com.storageplanner.core.ReviewMarks;
import com.storageplanner.core.Techniques;
import com.storageplanner.core.Unit;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** What the plan says for installed apps: the suggestion (lowest risk, then largest), your keep and your approval, and the unused-apps total. */
public final class AppPlanTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static Unit app(String pkg, long archive, long uninstall) {
        Unit u = Unit.forApp(new AppItem(pkg, pkg));
        if (uninstall > 0) u.add(new Option("uninstall_app", Techniques.UNINSTALL_APPS, uninstall, Option.R4, true, "not opened"));
        if (archive > 0) u.add(new Option("archive_app", Techniques.ARCHIVE, archive, Option.R1, true, "not opened"));
        return u;
    }

    public static void main(String[] args) {
        Set<String> kept = new HashSet<String>();
        Map<String, String> ok = new HashMap<String, String>();
        Unit both = app("com.a", 100, 500), one = app("com.b", 0, 300), nothing = app("com.c", 0, 0);
        Unit cache = Unit.forCache(new AppItem("com.a", "com.a"));
        cache.add(new Option("clear_cache", Techniques.CACHE, 40, Option.R0, true, "cache"));

        check("archive before uninstall, though it frees less", AppPlan.suggestion(both).technique.equals(Techniques.ARCHIVE));
        check("uninstall when it is the only option", AppPlan.suggestion(one).technique.equals(Techniques.UNINSTALL_APPS));
        check("no options: nothing suggested", AppPlan.suggestion(nothing) == null && AppPlan.option(nothing, kept, ok) == null);
        Unit equal = Unit.forApp(new AppItem("com.d", "com.d"));
        equal.add(new Option("archive_app", "Small", 10, Option.R1, true, ""));
        equal.add(new Option("archive_app", "Large", 20, Option.R1, true, ""));
        check("the larger saving at equal risk", AppPlan.suggestion(equal).technique.equals("Large"));

        check("nothing decided: the suggestion, not approved", AppPlan.option(both, kept, ok) == AppPlan.suggestion(both) && !AppPlan.approved(both, kept, ok));
        ok.put(both.id, Techniques.UNINSTALL_APPS);
        check("your approval wins over the suggestion", AppPlan.option(both, kept, ok).technique.equals(Techniques.UNINSTALL_APPS) && AppPlan.approved(both, kept, ok));
        ok.put(both.id, "An option of an older version");
        check("an approval whose option is gone is ignored", AppPlan.option(both, kept, ok) == AppPlan.suggestion(both) && !AppPlan.approved(both, kept, ok));
        ok.put(both.id, Techniques.UNINSTALL_APPS);
        kept.add(both.id);
        check("your keep wins over everything", AppPlan.option(both, kept, ok) == null && !AppPlan.approved(both, kept, ok));
        check("the app's cache is decided on its own", AppPlan.option(cache, kept, ok) != null);

        kept.clear(); ok.clear();
        long[] t = AppPlan.unused(Arrays.asList(both, one, nothing, cache), kept, ok);
        check("unused apps: what the plan does with each, without caches", t[0] == 2 && t[1] == 400);
        kept.add(one.id);
        t = AppPlan.unused(Arrays.asList(both, one, nothing, cache), kept, ok);
        check("unused apps: the ones you keep are left out", t[0] == 1 && t[1] == 100);

        // ---- reviewed: what you decided, or what you saw
        kept.clear(); ok.clear();
        ReviewMarks m = new ReviewMarks();
        check("an app nobody looked at is not reviewed, and frees nothing yet", !AppPlan.reviewed(both, kept, ok, m)
                && AppPlan.unused(Arrays.asList(both, one), kept, ok, m)[0] == 0);
        m.mark(one, AppPlan.option(one, kept, ok));
        t = AppPlan.unused(Arrays.asList(both, one, nothing, cache), kept, ok, m);
        check("seen: reviewed, and only it is counted", AppPlan.reviewed(one, kept, ok, m) && t[0] == 1 && t[1] == 300);
        check("the mark holds after saving", AppPlan.reviewed(one, kept, ok, ReviewMarks.fromText(m.toText())));
        one.options.add(0, new Option("archive_app", Techniques.ARCHIVE, 50, Option.R1, true, "not opened"));
        check("another suggestion since: to be looked at again", !AppPlan.reviewed(one, kept, ok, m));
        kept.add(both.id);
        check("a keep counts, also one saved by 4.6.1, with no mark", AppPlan.reviewed(both, kept, ok, m) && AppPlan.unused(Arrays.asList(both), kept, ok, m)[0] == 0);
        kept.clear();
        ok.put(both.id, Techniques.ARCHIVE);
        check("so does an approval", AppPlan.reviewed(both, kept, ok, m) && AppPlan.unused(Arrays.asList(both), kept, ok, m)[1] == 100);
        ok.put(both.id, "An option of an older version");
        check("not one whose option is gone", !AppPlan.reviewed(both, kept, ok, m));
        check("an app with no suggestion has nothing to review", AppPlan.planned(both) && AppPlan.planned(cache) && !AppPlan.planned(nothing));

        // ---- an app nobody ever opened: no made-up number of days
        final long NOW = 1766500000000L, DAY = 86400000L;
        Scanner.Result r = new Scanner.Result();
        r.now = NOW;
        String[] names = {"Preinstalled", "Preinstalled, opened", "Installed", "Date unknown", "Installed, opened"};
        for (int i = 0; i < 5; i++) {
            AppItem p = new AppItem("com.example.a" + i, names[i]);
            p.hasLauncher = true; p.codeBytes = 90000000L;
            p.firstInstall = i < 2 ? 1230768000000L : i == 2 ? NOW - 300 * DAY : i == 4 ? NOW - 400 * DAY : 0;
            if (i == 1 || i == 4) p.lastUsed = NOW - 200 * DAY;
            r.apps.add(p);
        }
        String why = "";
        for (Unit u : new UnitBuilder(r, new Estimates(), 35).units) why += u.options.get(0).why + "\n";
        check("never opened, and no 6,205 days: " + why, why.contains("Preinstalled was never opened, as far as Android knows; archiving") && why.contains("Preinstalled, opened unused 200 days;")
                && why.contains("Installed was installed 300 days ago, and Android has no record of it being opened; archiving") && why.contains("Installed, opened unused 200 days;")
                && !why.contains("Installed unused") && !why.contains("Date unknown") && !why.contains("6205") && r.apps.get(0).idleDays(NOW) > 6000);

        System.out.println((checks - fails) + "/" + checks + " app plan checks pass");
        if (fails > 0) System.exit(1);
    }
}
