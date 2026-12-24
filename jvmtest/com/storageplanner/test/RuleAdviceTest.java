package com.storageplanner.test;

import com.storageplanner.core.*;
import com.storageplanner.core.Rule.Condition;
import com.storageplanner.core.Rule.Op;

import java.util.*;

/** Advice on your rules (core/RuleAdvice): which changes count, which rule is pointed out, and the number suggested. Invented data. */
public final class RuleAdviceTest {
    static int checks, fails;
    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static int n;
    static Dataset.Row row(String rule, String saw, String rules, String label, String source, long when) {
        return new Dataset.Row("Download/f" + n++, "download", "zip", 2000, label, source, rules, "", rule, saw, new String[] {"kind=other"}, when);
    }
    static Dataset.Row changed(String rule, String saw, String rules, String label) { return row(rule, saw, rules, label, Dataset.YOU, 1000); }

    static List<Dataset.Row> ages(String rule, String after, double... days) {
        List<Dataset.Row> l = new ArrayList<Dataset.Row>();
        for (double d : days) l.add(changed(rule, "age_days " + d + " > 90" + after, "delete", "keep"));
        return l;
    }

    static RuleAdvice.Changes of(List<Dataset.Row> l, RuleSet rs, String id) { return RuleAdvice.count(l, rs, null).get(id); }
    static RuleAdvice.Value only(List<Dataset.Row> l, RuleSet rs, String id) { List<RuleAdvice.Value> v = RuleAdvice.values(of(l, rs, id)); return v.size() == 1 ? v.get(0) : null; }

    static Rule own(RuleSet rs, Rule.Action a, Condition... c) { Rule r = rs.addUser("Mine " + rs.rules.size(), a); r.when(c); return r; }

    public static void main(String[] a) {
        RuleSet rs = RuleSet.defaults();
        String before = rs.toText();

        // ---- what counts
        List<Dataset.Row> l = ages("old_payment", "", 95.2, 91, 99.31);
        l.add(changed("old_payment", "age_days 120 > 90", "delete", "compress"));
        RuleAdvice.Changes c = of(l, rs, "old_payment");
        check("kept and made smaller count, apart", c.total() == 4 && c.kept == 3 && c.smaller == 1 && c.deleted == 0 && c.kinds().equals("3 kept, 1 made smaller"));
        l.add(row("old_payment", "age_days 95 > 90", "delete", "keep", Dataset.LABEL, 1000));
        l.add(row("old_payment", "age_days 95 > 90", "delete", "keep", Dataset.SEEN, 1000));
        l.add(changed("old_payment", "age_days 95 > 90", "delete", "delete"));
        l.add(changed("", "", "delete", "keep"));
        l.add(changed("", "", "keep", "delete"));
        l.add(changed("no_such_rule", "age_days 95 > 90", "delete", "keep"));
        l.add(changed("old_payment", "", "delete", "keep"));
        l.add(changed("old_payment", "age_days 95 >= 90", "delete", "keep"));
        l.add(changed("old_payment", "age_days 95 > 90", "compress", "keep"));
        l.add(changed("old_payment", "age_days oops > 90", "delete", "keep"));
        check("not: labels, looked at, agreed, no rule, a rule that is gone, a row without its number, another comparison, another action, nonsense", of(l, rs, "old_payment").total() == 4 && RuleAdvice.count(l, rs, null).size() == 1);
        check("make smaller changed to keep counts like the rest", of(Arrays.asList(changed("reencode_chat_image", "bits_per_pixel 0.8 >= 0.5", "compress", "keep")), rs, "reencode_chat_image").kept == 1);
        check("a rule without numbers counts too", of(Arrays.asList(changed("exact_duplicate", "", "delete", "keep")), rs, "exact_duplicate").kept == 1);
        Map<String, Long> since = new HashMap<String, Long>();
        since.put("old_payment", 1001L);
        check("older than the rule's present form: not", RuleAdvice.count(l, rs, since).isEmpty());
        since.put("old_payment", 1000L);
        check("from then on: yes", RuleAdvice.count(l, rs, since).get("old_payment").total() == 4);

        RuleSet off = rs.copy();
        off.find("old_payment").enabled = false;
        check("a rule that is off: nothing", RuleAdvice.count(l, off, null).isEmpty());
        RuleSet moved = rs.copy();
        Rule p = moved.find("old_payment");
        for (int i = 0; i < p.when.size(); i++) if (p.when.get(i).tag.equals(Tags.AGE_DAYS)) p.when.set(i, p.when.get(i).withValue("100"));
        check("a number changed since: only what it would still match", of(l, moved, "old_payment").total() == 1 && of(l, moved, "old_payment").smaller == 1);

        // ---- a rule's form
        RuleSet mine = rs.copy();
        Rule u = own(mine, Rule.Action.DELETE, new Condition(Tags.AREA, Op.EQ, "download", false), new Condition(Tags.AGE_DAYS, Op.GT, "30", false));
        check("a new rule of yours: from now on", RuleAdvice.newForms(rs, mine).equals(Arrays.asList(u.id)));
        RuleSet m2 = mine.copy();
        Rule u2 = m2.find(u.id);
        u2.name = "Other"; u2.enabled = false; u2.group = Sureness.SURE; u2.when.set(1, u2.when.get(1).withValue("60"));
        check("name, switch, group and a number: the same rule", RuleAdvice.newForms(mine, m2).isEmpty());
        for (int k = 0; k < 5; k++) {
            RuleSet m3 = mine.copy();
            Rule x = m3.find(u.id);
            if (k == 0) x.when.set(0, x.when.get(0).withValue("pictures"));
            if (k == 1) x.when.set(1, new Condition(Tags.AGE_DAYS, Op.GE, "30", false));
            if (k == 2) x.action = Rule.Action.REENCODE_PHOTO;
            if (k == 3) x.fileType = "pdf";
            if (k == 4) x.when.remove(1);
            check("another rule now, " + k, RuleAdvice.newForms(mine, m3).equals(Arrays.asList(u.id)));
        }
        RuleSet gone = mine.copy();
        gone.remove(u.id);
        RuleSet again = gone.copy();
        Rule v2 = own(again, Rule.Action.DELETE, new Condition(Tags.AGE_DAYS, Op.GT, "30", false));
        check("a deleted rule's id used again: from now on", v2.id.equals(u.id) && RuleAdvice.newForms(gone, again).equals(Arrays.asList(u.id)));

        // ---- which rule
        List<Dataset.Row> two = ages("old_payment", "", 95, 96, 97, 98);
        for (int i = 0; i < 6; i++) two.add(changed("exact_duplicate", "", "delete", "keep"));
        Map<String, Integer> left = new HashMap<String, Integer>();
        check("the one with the most", RuleAdvice.most(RuleAdvice.count(two, rs, null), left).rule.id.equals("exact_duplicate"));
        left.put("exact_duplicate", 6);
        check("left as it is, and the other has only 4: none", RuleAdvice.most(RuleAdvice.count(two, rs, null), left) == null);
        two.add(changed("old_payment", "age_days 99 > 90", "delete", "keep"));
        check("5 are enough", RuleAdvice.most(RuleAdvice.count(two, rs, null), left).rule.id.equals("old_payment"));
        for (int i = 0; i < 5; i++) two.add(changed("exact_duplicate", "", "delete", "keep"));
        check("5 more than when you left it", RuleAdvice.most(RuleAdvice.count(two, rs, null), left).rule.id.equals("exact_duplicate"));

        // ---- which number
        RuleAdvice.Value v = only(ages("old_payment", "", 95.2, 91, 92, 93, 94), rs, "old_payment");
        check("past all of them, to the next whole day: " + v.words(), v.value.equals("96") && v.covers == 5 && v.of == 5 && v.words().equals("96 days") && v.wasWords().equals("90"));
        check("two digits from 100 on", only(ages("old_payment", "", 131, 120, 101, 111, 125), rs, "old_payment").value.equals("140"));
        check("exactly 100 as saved may be a little more", only(ages("old_payment", "", 100, 100, 100, 100, 100), rs, "old_payment").value.equals("110"));
        v = only(ages("old_payment", "", 95, 96, 97, 98, 900), rs, "old_payment");
        check("one stray file in five doesn't ruin it: " + v.value, v.value.equals("99") && v.covers == 4 && v.of == 5);
        v = only(ages("old_payment", "", 95, 96, 97, 900), rs, "old_payment");
        check("one in four is too many to leave out", v.value.equals("910") && v.covers == 4);
        v = only(ages("old_payment", "", 110, 120, 130, 140, 150), rs, "old_payment");
        check("no stray when leaving one out doesn't halve the step", v.value.equals("160") && v.covers == 5);

        List<Dataset.Row> dl = new ArrayList<Dataset.Row>();
        for (int i = 0; i < 6; i++) dl.add(changed("old_download", "age_days " + (200 + i) + " > 180; size_bytes " + (i == 0 ? "5.24288E7" : "1200000.0") + " >= 1000000", "delete", "keep"));
        List<RuleAdvice.Value> vs = RuleAdvice.values(of(dl, rs, "old_download"));
        check("two numbers, a value for each", vs.size() == 2 && vs.get(0).value.equals("210") && vs.get(1).value.equals("1300000") && vs.get(1).covers == 5 && vs.get(1).words().equals("1.3 MB") && vs.get(1).wasWords().equals("1.0 MB"));
        check("without a scan the smallest step", RuleAdvice.best(vs, null) == vs.get(0));
        Map<String, RuleSet.Matches> t = new HashMap<String, RuleSet.Matches>();
        int[] files = {50, 10, 40};
        for (int i = 0; i < 3; i++) { RuleSet.Matches m = new RuleSet.Matches(); m.count = files[i]; t.put(i == 0 ? RuleAdvice.NOW : String.valueOf(i - 1), m); }
        check("with one, the value that leaves the rule the most", RuleAdvice.best(vs, t) == vs.get(1));
        t.get("0").count = t.get("1").count = 0;
        check("none that leaves it a file: no value", RuleAdvice.best(vs, t) == null);
        t.get(RuleAdvice.NOW).count = 0;
        check("a rule that matches nothing just now says nothing: the smallest step", RuleAdvice.best(vs, t) == vs.get(0));
        RuleSet var = RuleAdvice.variants(rs.find("old_download"), vs);
        check("the variants to count", var.rules.size() == 3 && RuleAdvice.sameForm(var.rules.get(0), var.rules.get(2)) && var.find("1").when.get(2).value.equals("1300000") && var.find("0").when.get(2).value.equals("1000000"));

        List<Dataset.Row> small = new ArrayList<Dataset.Row>();
        for (int i = 0; i < 5; i++) small.add(changed("reencode_chat_image", "bits_per_pixel " + (0.9 + i / 10.0) + " >= 0.5", "compress", "keep"));
        v = only(small, rs, "reencode_chat_image");
        check("make smaller changed to keep: " + v.words(), v.value.equals("1.4") && v.words().equals("1.4 bits per pixel"));
        for (int i = 0; i < 5; i++) small.add(changed("reencode_chat_image", "bits_per_pixel 2 >= 0.5", "compress", "delete"));
        check("mostly deleted instead: counted, no value", of(small, rs, "reencode_chat_image").deleted == 5 && RuleAdvice.values(of(small, rs, "reencode_chat_image")).isEmpty());
        List<Dataset.Row> dup = new ArrayList<Dataset.Row>();
        for (int i = 0; i < 5; i++) dup.add(changed("exact_duplicate", "", "delete", "keep"));
        check("no number, no value", RuleAdvice.values(of(dup, rs, "exact_duplicate")).isEmpty());

        // ---- random: no file that is said to be left out still matches, for every comparison and values with many decimals
        Random rnd = new Random(4);
        Op[] ops = {Op.GT, Op.GE, Op.LT, Op.LE};
        String[] tags = {Tags.AGE_DAYS, Tags.SIZE_MB, Tags.BITS_PER_PIXEL, Tags.SIZE_BYTES};
        int tried = 0, wrong = 0, none = 0;
        for (int k = 0; k < 20000; k++) {
            RuleSet one = new RuleSet();
            String tag = tags[rnd.nextInt(tags.length)];
            Op op = ops[rnd.nextInt(4)];
            boolean not = rnd.nextBoolean();
            double limit = Math.round(Math.exp(rnd.nextDouble() * 9) * 10) / 10.0;
            Rule r = own(one, Rule.Action.DELETE, new Condition(tag, op, String.valueOf(limit), not));
            List<Dataset.Row> rows = new ArrayList<Dataset.Row>();
            List<Tags.T> was = new ArrayList<Tags.T>();
            for (int i = 0; i < 5 + rnd.nextInt(10); i++) {
                Tags.T x = new Tags.T();
                double d = limit * Math.exp((rnd.nextDouble() - 0.5) * (rnd.nextInt(6) == 0 ? 6 : 1));
                x.ageDays = d; x.sizeMb = d; x.bitsPerPixel = d; x.sizeBytes = (long) d;
                if (!r.matches(x)) continue;
                was.add(x);
                rows.add(changed(r.id, r.saw(x), "delete", "keep"));
            }
            RuleAdvice.Changes ch = of(rows, one, r.id);
            if (ch == null) continue;
            for (RuleAdvice.Value w : RuleAdvice.values(ch)) {
                tried++;
                Rule s = RuleAdvice.with(r, w);
                int still = 0;
                for (Tags.T x : was) if (s.matches(x)) still++;
                if (still > was.size() - w.covers || w.covers * 5 < w.of * 4 - 0) wrong++;
            }
            if (RuleAdvice.values(ch).isEmpty()) none++;
        }
        check("random: " + wrong + " of " + tried + " wrong, " + none + " without a value", wrong == 0 && tried > 15000);

        // ---- in words
        c = of(ages("old_payment", "", 95, 96, 97, 98, 99), rs, "old_payment");
        v = RuleAdvice.values(c).get(0);
        check("title", RuleAdvice.title(c).equals("You changed 5 of this rule's suggestions"));
        String w = RuleAdvice.words(c, v, 53, 41);
        check(w, w.equals("You kept 5 files it wanted to delete. With 100 days instead of 90, this rule would have left out all 5. It would match 41 files instead of 53. Files like these then come after 100 days instead of 90."));
        check("a number that helps nobody", RuleAdvice.words(c, null, -1, -1).equals("You kept 5 files it wanted to delete. No other number would have left them out and still found files. If you don't want this rule, you can switch it off."));
        w = RuleAdvice.words(of(dup, rs, "exact_duplicate"), null, -1, -1);
        check(w, w.equals("You kept 5 files it wanted to delete. This rule has no number to change. If you don't want it, you can switch it off."));
        w = RuleAdvice.words(of(small, rs, "reencode_chat_image"), null, -1, -1);
        check(w, w.equals("You kept 5 files it wanted to make smaller, and deleted 5. No number of this rule would have done that. A rule of your own can delete such files."));

        // ---- the numbers of a rule in one short line
        check("old_download: " + RuleText.numbers(rs.find("old_download")), RuleText.numbers(rs.find("old_download")).equals("older than 180 days, 1.0 MB or more"));
        check("1 day, not 1 days", RuleText.conditions(rs.find("expired_status")).endsWith("age more than 1 day") && RuleText.numbers(rs.find("expired_status")).equals("older than 1 day"));
        check("every condition on its own line: " + RuleText.list(rs.find("old_download")).replace("\n", " / "), RuleText.list(rs.find("old_download")).split("\n").length == rs.find("old_download").when.size()
                && RuleText.list(rs.find("old_download")).contains("\u2022 Age more than 180 days"));
        check("exact_duplicate has none", RuleText.numbers(rs.find("exact_duplicate")).isEmpty());

        // ---- the size in the page's messages ("Your plan now frees ...")
        check("small amounts are not 0.0 GB", com.storageplanner.core.Report.size(65000000L).equals("65.0 MB") && com.storageplanner.core.Report.size(24140000000L).equals("24.14 GB"));

        // ---- saved and loaded, nothing changed, quick
        Dataset d = new Dataset();
        for (Dataset.Row x : dl) d.put(x, Dataset.State.ASIDE);
        Dataset e = Dataset.fromText(d.toText());
        check("the same after saving and loading", RuleAdvice.values(RuleAdvice.count(e.rows(), rs, null).get("old_download")).get(1).value.equals("1300000"));
        check("the rules are as they were", rs.toText().equals(before));
        List<Dataset.Row> big = new ArrayList<Dataset.Row>();
        for (int i = 0; i < 20000; i++) big.add(changed(i % 2 == 0 ? "old_download" : "old_payment", i % 2 == 0 ? "age_days 200.5 > 180; size_bytes 1200000.0 >= 1000000" : "age_days 95 > 90", "delete", "keep"));
        long t0 = System.nanoTime();
        Map<String, RuleAdvice.Changes> all = RuleAdvice.count(big, rs, null);
        RuleAdvice.values(RuleAdvice.most(all, null));
        long ms = (System.nanoTime() - t0) / 1000000;
        check("20,000 rows in " + ms + " ms", ms < 1500);

        System.out.println(checks + " checks, " + fails + " failed (20,000 rows: " + ms + " ms)");
        if (fails > 0) System.exit(1);
    }
}
