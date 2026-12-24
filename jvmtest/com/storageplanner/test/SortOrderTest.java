package com.storageplanner.test;

import com.storageplanner.core.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** The orders of a section, of the sections and types, of the installed apps, and Home's biggest wins. */
public final class SortOrderTest {
    static int checks, fails;
    static final long NOW = 1792000000000L, DAY = 86400000L;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static List<FinalPlan.Entry> sorted(List<FinalPlan.Entry> l, String order) {
        final Comparator<SortOrder.Key> by = SortOrder.by(order);
        List<FinalPlan.Entry> out = new ArrayList<FinalPlan.Entry>(l);
        Collections.sort(out, new Comparator<FinalPlan.Entry>() {
            public int compare(FinalPlan.Entry x, FinalPlan.Entry y) { return by.compare(SortOrder.key(Collections.singletonList(x)), SortOrder.key(Collections.singletonList(y))); }
        });
        return out;
    }

    static List<String> names(List<FinalPlan.Entry> l) { List<String> s = new ArrayList<String>(); for (FinalPlan.Entry e : l) s.add(e.file.rel); return s; }

    public static void main(String[] args) {
        // ---------------------------------------------------------------- one section, by each order
        FileItem tmp = RulesTest.file("Download/a.tmp", "temp", null, 5000, 50), log = RulesTest.file("x/logs/b.log", "logs", "other", 90000, 5), lost = RulesTest.file("LOST.DIR/1", "lost_dir", "other", 8000000, 1),
                none = RulesTest.file("Documents/empty.txt", "document", "other", 0, 9);
        List<FinalPlan.Entry> l = SurenessTest.plan(RulesTest.scan(tmp, log, lost, none), RuleSet.defaults(), null);
        check("biggest saving first", names(sorted(l, SortOrder.SAVING)).equals(Arrays.asList(lost.rel, log.rel, tmp.rel, none.rel)));
        check("newest and oldest first", names(sorted(l, SortOrder.NEWEST)).equals(Arrays.asList(lost.rel, log.rel, none.rel, tmp.rel)) && names(sorted(l, SortOrder.OLDEST)).equals(Arrays.asList(tmp.rel, none.rel, log.rel, lost.rel)));
        check("most sure first, then the biggest: the recovered fragment is for your judgement", names(sorted(l, SortOrder.SURE)).equals(Arrays.asList(log.rel, tmp.rel, none.rel, lost.rel)));

        // ---------------------------------------------------------------- what you choose moves nothing; every order is the same each time
        boolean still = true, total = true;
        for (int seed = 0; seed < 60; seed++) {
            Random g = new Random(seed);
            Scanner.Result r = RulesEquivalenceTest.scan(g);
            List<FinalPlan.Entry> before = new ArrayList<FinalPlan.Entry>(), all = SurenessTest.plan(r, RuleSet.defaults(), null);
            for (FinalPlan.Entry e : all) if (ReviewPlan.planned(e)) before.add(e);
            Map<String, String> ch = new HashMap<String, String>();
            for (FinalPlan.Entry e : before) if (g.nextInt(3) == 0) ch.put(e.file.rel, FinalPlan.ACTIONS[g.nextInt(3)]);
            Set<String> in = new HashSet<String>(names(before));
            List<FinalPlan.Entry> after = new ArrayList<FinalPlan.Entry>();
            for (FinalPlan.Entry e : SurenessTest.plan(r, RuleSet.defaults(), ch)) if (in.contains(e.file.rel)) after.add(e);
            Collections.shuffle(after, g);
            for (String o : SortOrder.FILES) still &= names(sorted(before, o)).equals(names(sorted(after, o)));
            for (String type : FinalPlan.TYPES) {
                List<ReviewPlan.Section> s = ReviewPlan.sections(all, type);
                for (int i = 1; i < s.size(); i++) total &= s.get(i - 1).worth() >= s.get(i).worth();
            }
            List<String> types = ReviewPlan.types(all);
            total &= types.size() == FinalPlan.TYPES.length && new HashSet<String>(types).size() == types.size();
            String[] open = ReviewPlan.firstOpen(all, new HashSet<String>());
            total &= open == null || open[0].equals(types.get(0)) && open[1].equals(ReviewPlan.sections(all, types.get(0)).get(0).id);
        }
        check("60 random plans: your choices move no file in any order", still);
        check("sections and types: biggest saving first, and Continue reviewing starts there", total);

        // ---------------------------------------------------------------- a day to delete a file on
        List<String> order = names(sorted(l, SortOrder.SAVING));
        long whole = 0, now = 0;
        for (FinalPlan.Entry e : l) whole += SortOrder.worth(e);
        FinalPlan.Entry top = sorted(l, SortOrder.SAVING).get(0);
        top.later = 20005;
        for (FinalPlan.Entry e : l) now += SortOrder.worth(e);
        check("a file with a day frees nothing now, and stays where it is in its list", now == whole - top.suggested.saved && names(sorted(l, SortOrder.SAVING)).equals(order));
        top.later = 0;

        // ---------------------------------------------------------------- groups of copies
        FileItem a = RulesTest.file("DCIM/Camera/a.jpg", "camera", "jpeg", 3000000, 30), b = RulesTest.file("Download/a.jpg", "download", "jpeg", 3000000, 2), c = RulesTest.file("Pictures/a.jpg", "pictures", "jpeg", 3000000, 9);
        a.sha256 = b.sha256 = c.sha256 = "a";
        l = SurenessTest.plan(RulesTest.scan(a, b, c), RuleSet.defaults(), null);
        List<FinalPlan.Entry> copies = new ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : l) if (e.file != a) copies.add(e);
        SortOrder.Key two = SortOrder.key(copies), one = SortOrder.key(copies.subList(0, 1));
        check("a group counts all its savings, and is as sure as its least sure file", SortOrder.by(SortOrder.SAVING).compare(two, one) < 0 && Sureness.SURE.equals(two.group));
        check("a group has the date of its newest file", SortOrder.by(SortOrder.NEWEST).compare(two, SortOrder.key(Collections.singletonList(SurenessTest.entry(l, c.rel)))) < 0);

        // ---------------------------------------------------------------- which orders a section has
        check("how sure is no order for files made smaller, picked or kept", !Arrays.asList(SortOrder.forSection("smaller")).contains(SortOrder.SURE) && !Arrays.asList(SortOrder.forSection(ReviewPlan.REST)).contains(SortOrder.SURE)
                && Arrays.asList(SortOrder.forSection("copies")).contains(SortOrder.SURE) && SortOrder.of(SortOrder.SURE, SortOrder.forSection("smaller")).equals(SortOrder.SAVING)
                && SortOrder.of(SortOrder.NEWEST, SortOrder.forSection("smaller")).equals(SortOrder.NEWEST) && SortOrder.of("nonsense", SortOrder.FILES).equals(SortOrder.SAVING));
        Set<String> words = new HashSet<String>();
        for (String o : new String[] {SortOrder.SAVING, SortOrder.NEWEST, SortOrder.OLDEST, SortOrder.SURE, SortOrder.UNUSED, SortOrder.USED}) words.add(SortOrder.label(o));
        check("each has a name", words.size() == 6);

        // ---------------------------------------------------------------- installed apps
        AppItem big = app("Big", 9000, 0, 3), idle = app("Idle", 500, 0, 200), cache = app("Cache", 100, 5000000, 1), never = app("Never", 700, 0, -1);
        Scanner.Result r = RulesTest.scan();
        r.apps.addAll(Arrays.asList(never, cache, idle, big));
        UnitBuilder ub = new UnitBuilder(r, new Estimates(), 34);
        check("apps: the biggest saving first, then the size", apps(r.apps, ub, SortOrder.SAVING).equals("Cache Idle Big Never") && apps(r.apps, ub, SortOrder.UNUSED).equals("Idle Big Cache Never")
                && apps(r.apps, ub, SortOrder.USED).equals("Cache Big Idle Never"));

        // ---------------------------------------------------------------- Home's biggest wins: a sure one counts in full, one to look at for half
        FileItem junk = RulesTest.file("x/logs/sure.log", "logs", "other", 6000000, 5), old = RulesTest.file("Download/old.zip", "download", "zip", 10000000, 400), older = RulesTest.file("Download/huge.zip", "download", "zip", 11000000, 400);
        List<SortOrder.Win> w = SortOrder.wins(SurenessTest.plan(RulesTest.scan(junk, old), RuleSet.defaults(), null), null, 3);
        check("6 MB of logs come before one old 10 MB download", w.size() == 2 && w.get(0).section.id.equals("junk") && w.get(1).section.id.equals("downloads"));
        check("each says its group when it has one", Sureness.SURE.equals(w.get(0).section.group()) && Sureness.JUDGE.equals(w.get(1).section.group()));
        w = SortOrder.wins(SurenessTest.plan(RulesTest.scan(junk, old, older), RuleSet.defaults(), null), null, 1);
        check("but not before two of them; and no more than asked for", w.size() == 1 && w.get(0).section.id.equals("downloads"));
        check("nothing to win", SortOrder.wins(SurenessTest.plan(RulesTest.scan(none), RuleSet.defaults(), null), null, 3).isEmpty());
        ReviewPlan.Section mixed = ReviewPlan.sections(SurenessTest.plan(RulesTest.scan(tmp, log, lost), RuleSet.defaults(), null), Tags.OTHER).get(0);
        check("a section with files of several groups has none", mixed.files.size() == 3 && mixed.group() == null);
        System.out.println("SortOrderTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }

    static AppItem app(String name, long code, long cache, double usedDaysAgo) {
        AppItem a = new AppItem("com." + name.toLowerCase(), name);
        a.codeBytes = code; a.cacheBytes = cache; a.hasLauncher = true;
        a.lastUsed = usedDaysAgo < 0 ? -1 : NOW - (long) (usedDaysAgo * DAY);
        return a;
    }

    static String apps(List<AppItem> l, UnitBuilder ub, String order) {
        final Map<AppItem, SortOrder.AppKey> k = new HashMap<AppItem, SortOrder.AppKey>();
        for (AppItem a : l) {
            List<Unit> units = new ArrayList<Unit>();
            for (Unit u : ub.units) if (u.app == a) units.add(u);
            k.put(a, new SortOrder.AppKey(a, units));
        }
        final Comparator<SortOrder.AppKey> by = SortOrder.appsBy(order);
        List<AppItem> s = new ArrayList<AppItem>(l);
        Collections.sort(s, new Comparator<AppItem>() { public int compare(AppItem x, AppItem y) { return by.compare(k.get(x), k.get(y)); } });
        StringBuilder b = new StringBuilder();
        for (AppItem a : s) b.append(b.length() == 0 ? "" : " ").append(a.label);
        return b.toString();
    }
}
