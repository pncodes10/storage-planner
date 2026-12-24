package com.storageplanner.core;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.storageplanner.core.Rule.Condition;
import com.storageplanner.core.Rule.Op;

/**
 * Advice on your rules: which rule's suggestions you changed most, and a number for it that would have left those files
 * out. It reads your choices (Dataset) and the rules and changes neither: you decide, in the rule's editor.
 *
 * What counts: a choice you made in the plan or in a notification that is another one than the rule's, kept as a row after
 * a clean-up. "Make smaller" changed to keep counts like the rest: the trained model doesn't learn that. Not: a Train the
 * model label, a picture you only looked at, a row from before 4.6 (it doesn't say which rule), a row older than the
 * rule's present form (since), and one the rule, with the numbers it has now, would not match any more.
 *
 * What you agreed with is not all kept, so there is no "7 of 20" here, only "you changed 7".
 */
public final class RuleAdvice {
    private RuleAdvice() {}

    /** So many changes before a rule is pointed out, and so many more after you left it as it is. */
    public static final int MIN = 5;
    /** Values are saved with two decimals: the file may lie half a hundredth further. */
    private static final double MARGIN = 0.005;

    /** Your changes of one rule's suggestions. */
    public static final class Changes {
        public final Rule rule;
        /** Kept instead; made smaller instead (of deleted); deleted instead (of made smaller). */
        public int kept, smaller, deleted;
        final List<Dataset.Row> milder = new ArrayList<Dataset.Row>();

        Changes(Rule r) { rule = r; }
        public int total() { return kept + smaller + deleted; }
        /** Changes to something milder than the rule's: a stricter number would have left those files out. */
        public int milder() { return milder.size(); }
        /** "5 kept, 2 made smaller". */
        public String kinds() {
            StringBuilder b = new StringBuilder();
            if (kept > 0) b.append(kept).append(" kept");
            if (smaller > 0) b.append(b.length() > 0 ? ", " : "").append(smaller).append(" made smaller");
            if (deleted > 0) b.append(b.length() > 0 ? ", " : "").append(deleted).append(" deleted");
            return b.toString();
        }
    }

    /** Another number for one condition of the rule. */
    public static final class Value {
        public final int condition;              // its place in Rule.when
        public final String tag, was, value;
        /** How many of the changes it would have left out, of how many. */
        public final int covers, of;
        final double step;                       // against the number it is now

        Value(int condition, Condition c, String value, int covers, int of) {
            this.condition = condition; this.tag = c.tag; this.was = c.value; this.value = value; this.covers = covers; this.of = of;
            double a = num(c.value), b = num(value);
            step = Math.abs(b - a) / Math.max(Math.abs(a), 1e-9);
        }

        /** Today's number; without its unit, which follows from the new one ("100 days instead of 90"). */
        public String wasWords() { return Tags.SIZE_BYTES.equals(tag) ? amount(tag, was) : RuleText.number(was); }
        public String words() { return amount(tag, value); }
    }

    // ------------------------------------------------------------------ counting

    /** By rule id, the open changes of every rule that is on; since: when a rule got its present form, by id (none: always had it). */
    public static Map<String, Changes> count(Collection<Dataset.Row> rows, RuleSet rules, Map<String, Long> since) {
        Map<String, Rule> live = new java.util.HashMap<String, Rule>();
        for (Rule r : rules.rules)
            if (r.enabled && !r.fixed && r.problem() == null && (r.action == Rule.Action.DELETE || r.action.compress())) live.put(r.id, r);
        Map<String, Changes> out = new LinkedHashMap<String, Changes>();
        for (Dataset.Row x : rows) {
            if (x.rule.isEmpty() || !Dataset.YOU.equals(x.source) || x.label.equals(x.rules) || !TrainSet.isAction(x.label)) continue;
            Rule r = live.get(x.rule);
            if (r == null || !x.rules.equals(r.action == Rule.Action.DELETE ? FinalPlan.DELETE : FinalPlan.COMPRESS)) continue;
            Long from = since == null ? null : since.get(r.id);
            if (from != null && x.when < from) continue;
            if (values(r, x) == null) continue;
            Changes c = out.get(r.id);
            if (c == null) out.put(r.id, c = new Changes(r));
            if (FinalPlan.DELETE.equals(x.label)) c.deleted++;
            else { if (FinalPlan.KEEP.equals(x.label)) c.kept++; else c.smaller++; c.milder.add(x); }
        }
        return out;
    }

    /** The rule with the most changes, from MIN on, and MIN more than when you left it (by id); null when there is none. */
    public static Changes most(Map<String, Changes> all, Map<String, Integer> left) {
        Changes best = null;
        for (Changes c : all.values()) {
            Integer l = left == null ? null : left.get(c.rule.id);
            if (c.total() < (l == null ? 0 : l) + MIN) continue;
            if (best == null || c.total() > best.total()) best = c;
        }
        return best;
    }

    /**
     * What the file had for each number in the rule's conditions (NaN for other conditions), when the rule as it is now still
     * matches all of them; null when it doesn't, or when the row says nothing about one of them: then it was another rule.
     */
    private static double[] values(Rule r, Dataset.Row x) {
        List<Object[]> saw = null;
        double[] out = new double[r.when.size()];
        for (int i = 0; i < out.length; i++) {
            Condition c = r.when.get(i);
            out[i] = Double.NaN;
            if (Tags.typeOf(c.tag) != Tags.Type.NUMBER) continue;
            if (saw == null) saw = saw(x.saw);
            for (Object[] s : saw) {
                Condition o = (Condition) s[0];
                if (o.tag.equals(c.tag) && o.op == c.op && o.not == c.not) { out[i] = (Double) s[1]; break; }
            }
            if (Double.isNaN(out[i]) || !holds(c, out[i])) return null;
        }
        return out;
    }

    /** Rule.saw read back: {condition, what the file had}. */
    private static List<Object[]> saw(String text) {
        List<Object[]> l = new ArrayList<Object[]>();
        for (String s : text.split("; ")) {
            boolean not = s.startsWith("not ");
            String[] p = (not ? s.substring(4) : s).split(" ", 3);
            if (p.length < 3) continue;
            Condition c = Condition.parse((not ? "NOT " : "") + p[0] + " " + p[2]);
            double v = num(p[1]);
            if (c != null && !Double.isNaN(v)) l.add(new Object[] {c, v});
        }
        return l;
    }

    /** As Condition.matches for a number that is known. */
    private static boolean holds(Condition c, double v) {
        if (c.op == Op.KNOWN) return !c.not;
        double n = num(c.value);
        boolean r;
        switch (c.op) {
            case EQ: r = v == n; break;
            case NE: r = v != n; break;
            case GT: r = v > n; break;
            case GE: r = v >= n; break;
            case LT: r = v < n; break;
            case LE: r = v <= n; break;
            default: return false;
        }
        return r != c.not;
    }

    /**
     * Whether b is still the same rule as a, apart from its name, its switch, its group and the numbers in it. When it is not, what
     * you changed before says nothing about it any more.
     */
    public static boolean sameForm(Rule a, Rule b) {
        if (a == null || b == null || a.action != b.action || a.when.size() != b.when.size() || !fileType(a).equals(fileType(b))) return false;
        for (int i = 0; i < a.when.size(); i++) {
            Condition x = a.when.get(i), y = b.when.get(i);
            if (!x.tag.equals(y.tag) || x.op != y.op || x.not != y.not) return false;
            if (Tags.typeOf(x.tag) != Tags.Type.NUMBER && !x.value.equals(y.value)) return false;
        }
        return true;
    }

    private static String fileType(Rule r) { return r.fileType == null ? Rule.ANY_FILE : r.fileType; }

    /** The rules of now that are not the same as before (new ones too): their changes count from now on. */
    public static List<String> newForms(RuleSet before, RuleSet now) {
        List<String> l = new ArrayList<String>();
        for (Rule r : now.rules) if (!r.builtIn && !sameForm(before.find(r.id), r)) l.add(r.id);
        return l;
    }

    // ------------------------------------------------------------------ a better number

    /**
     * For each number of the rule that can be made stricter: the nearest round one at which the rule would not have matched the
     * files you treated more mildly. When at most one in five of them asks for more than twice the step the others need, those are
     * left out of it. Empty when most of your changes went the other way, or the rule has no such number.
     */
    public static List<Value> values(Changes c) {
        List<Value> out = new ArrayList<Value>();
        int n = c.milder.size();
        if (n == 0 || n <= c.deleted) return out;
        for (int i = 0; i < c.rule.when.size(); i++) {
            Condition q = c.rule.when.get(i);
            int way = way(q);
            if (way == 0) continue;
            List<Double> v = new ArrayList<Double>();
            for (Dataset.Row x : c.milder) v.add(values(c.rule, x)[i]);
            Collections.sort(v, way > 0 ? Collections.<Double>reverseOrder() : null);        // the one that needs the most first
            double now = num(q.value);
            BigDecimal all = beyond(q.tag, v.get(0), way), use = all;
            int left = 0;
            for (int k = 1; k <= n / 5; k++) {
                BigDecimal t = beyond(q.tag, v.get(k), way);
                if (t == null || all != null && Math.abs(t.doubleValue() - now) * 2 >= Math.abs(all.doubleValue() - now)) continue;
                use = t; left = k;
                break;
            }
            if (use == null) continue;
            for (; left > 0; left--) if (!holds(q.withValue(use.toPlainString()), v.get(left - 1) + way * MARGIN)) continue; else break;   // rounding may cover one more
            out.add(new Value(i, q, use.toPlainString(), n - left, n));
        }
        return out;
    }

    /** 1: a higher number matches less; -1: a lower one does; 0: neither. */
    private static int way(Condition c) {
        if (Tags.typeOf(c.tag) != Tags.Type.NUMBER || c.op == null || Double.isNaN(num(c.value))) return 0;
        int w = c.op == Op.GT || c.op == Op.GE ? 1 : c.op == Op.LT || c.op == Op.LE ? -1 : 0;
        return c.not ? -w : w;
    }

    /** The first round number past v: two digits, whole for days, bytes and counts. Null when there is none above 0. */
    private static BigDecimal beyond(String tag, double v, int way) {
        RoundingMode m = way > 0 ? RoundingMode.CEILING : RoundingMode.FLOOR;
        double x = v + way * MARGIN;
        if (x <= 0) return null;
        BigDecimal d = new BigDecimal(x);
        if (!FRACTIONS.contains(tag)) d = d.setScale(0, m);
        if (d.signum() <= 0) return null;
        d = d.round(new MathContext(2, m)).stripTrailingZeros();
        return d.signum() <= 0 ? null : d;
    }

    private static final java.util.Set<String> FRACTIONS = new java.util.HashSet<String>(java.util.Arrays.asList(Tags.SIZE_MB, Tags.MEGAPIXELS, Tags.BITS_PER_PIXEL,
            Tags.AESTHETIC, Tags.VIDEO_SECONDS, Tags.MOTION_VIDEO_MB));

    /** The rule with that number. */
    public static Rule with(Rule r, Value v) {
        Rule c = r.copy();
        c.when.set(v.condition, c.when.get(v.condition).withValue(v.value));
        return c;
    }

    /** The rule and its variants, to be counted in one pass (RuleSet.tally): id NOW, then "0", "1"... */
    public static RuleSet variants(Rule r, List<Value> l) {
        RuleSet s = new RuleSet();
        for (int i = -1; i < l.size(); i++) {
            Rule c = i < 0 ? r.copy() : with(r, l.get(i));
            c.id = i < 0 ? NOW : String.valueOf(i);
            s.rules.add(c);
        }
        return s;
    }

    public static final String NOW = "now";

    /**
     * The value that leaves the rule the most files of the present scan (tally of variants; null: no scan), else the smallest
     * step. Null when there is no value, or none that leaves the rule any file.
     */
    public static Value best(List<Value> l, final Map<String, RuleSet.Matches> tally) {
        final boolean scan = tally != null && tally.get(NOW) != null && tally.get(NOW).count > 0;
        Value best = null;
        int files = 0;
        for (int i = 0; i < l.size(); i++) {
            Value v = l.get(i);
            int n = scan ? tally.get(String.valueOf(i)).count : 0;
            if (scan && n == 0) continue;
            if (best == null || n > files || n == files && v.step < best.step) { best = v; files = n; }
        }
        return best;
    }

    // ------------------------------------------------------------------ in words

    /** "100 days", "5.2 MB", "1.4 bits per pixel". */
    public static String amount(String tag, String value) {
        if (Tags.SIZE_BYTES.equals(tag)) return Report.size((long) num(value));
        Tags.Info i = Tags.info(tag);
        String n = RuleText.number(value);
        return i == null ? n : i.unit.length() > 0 ? n + RuleText.unit(i, value) : n + " " + i.phrase;
    }

    /** "You changed 7 of this rule's suggestions". */
    public static String title(Changes c) { return "You changed " + c.total() + " of this rule's suggestions"; }

    /** What you did, and what the number would do; now, then: files the rule matches with today's number and with the new one (-1: not known). */
    public static String words(Changes c, Value v, int now, int then) {
        boolean del = c.rule.action == Rule.Action.DELETE;
        StringBuilder b = new StringBuilder();
        String wanted = del ? " it wanted to delete" : " it wanted to make smaller";
        if (c.kept > 0) b.append("You kept ").append(files(c.kept)).append(wanted);
        if (c.smaller > 0) b.append(b.length() == 0 ? "You made " + files(c.smaller) + " smaller" + (del ? " that" + wanted : "") : ", and made " + c.smaller + " smaller");
        if (c.deleted > 0) b.append(b.length() == 0 ? "You deleted " + files(c.deleted) + wanted : ", and deleted " + c.deleted);
        b.append(". ");
        if (v == null) {
            if (c.milder() <= c.deleted) return b + "No number of this rule would have done that. A rule of your own can delete such files.";
            boolean number = false;
            for (Condition q : c.rule.when) number |= way(q) != 0;
            if (!number) return b + "This rule has no number to change. If you don't want it, you can switch it off.";
            return b + "No other number would have left them out and still found files. If you don't want this rule, you can switch it off.";
        }
        b.append("With ").append(v.words()).append(" instead of ").append(v.wasWords()).append(", this rule would have left out ")
                .append(v.covers == v.of ? (v.of == 1 ? "it" : "all " + v.of) + (c.deleted > 0 ? " you kept" : "") : v.covers + " of those " + v.of).append('.');
        if (now >= 0 && then >= 0) b.append(" It would match ").append(files(then)).append(" instead of ").append(String.format(java.util.Locale.US, "%,d", now)).append('.');
        if (AGES.contains(v.tag) && way(c.rule.when.get(v.condition)) > 0)
            b.append(" Files like these then come after ").append(v.words()).append(" instead of ").append(v.wasWords()).append('.');
        return b.toString();
    }

    private static final java.util.Set<String> AGES = new java.util.HashSet<String>(java.util.Arrays.asList(Tags.AGE_DAYS, Tags.TAKEN_DAYS, Tags.DAYS_SINCE_DATE));

    private static String files(int n) { return String.format(java.util.Locale.US, "%,d", n) + (n == 1 ? " file" : " files"); }

    private static double num(String s) { try { return Double.parseDouble(s); } catch (NumberFormatException e) { return Double.NaN; } }
}
