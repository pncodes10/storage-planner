package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.storageplanner.core.RuleAdvice;
import com.storageplanner.core.RuleSet;

import java.util.HashMap;
import java.util.Map;

/**
 * What the advice on your rules (core/RuleAdvice) needs besides your choices (DatasetStore) and the rules: since when a rule
 * has its present form, and how many changes it had when you left it as it is. Preferences "rule_advice"; test mode has its own.
 */
final class Advice {
    private Advice() {}

    private static final String SINCE = "since:", LEFT = "left:";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("rule_advice", Context.MODE_PRIVATE); }

    /** From RulesStore.save: a new rule, or one that is another rule now, starts with no changes. An id may be one used before. */
    static void rulesSaved(Context c, RuleSet before, RuleSet now) {
        SharedPreferences.Editor e = null;
        for (String id : RuleAdvice.newForms(before, now)) {
            if (e == null) e = prefs(c).edit();
            e.putLong(SINCE + id, System.currentTimeMillis()).remove(LEFT + id);
        }
        if (e != null) e.apply();
    }

    /** Your changes of each rule's suggestions, by rule id. Main thread. */
    static Map<String, RuleAdvice.Changes> changes(Context c) {
        Map<String, Long> since = new HashMap<String, Long>();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet())
            if (e.getKey().startsWith(SINCE) && e.getValue() instanceof Long) since.put(e.getKey().substring(SINCE.length()), (Long) e.getValue());
        return RuleAdvice.count(DatasetStore.get(c).rows(), RulesStore.get(c), since);
    }

    /** The rule to point out, or null. */
    static RuleAdvice.Changes of(Context c, Map<String, RuleAdvice.Changes> all) {
        Map<String, Integer> left = new HashMap<String, Integer>();
        SharedPreferences.Editor e = null;
        for (Map.Entry<String, ?> x : prefs(c).getAll().entrySet()) {
            if (!x.getKey().startsWith(LEFT) || !(x.getValue() instanceof Integer)) continue;
            String id = x.getKey().substring(LEFT.length());
            RuleAdvice.Changes now = all.get(id);
            int n = now == null ? 0 : now.total(), was = (Integer) x.getValue();
            com.storageplanner.core.Rule r = RulesStore.get(c).find(id);
            if (n < was && r != null && r.enabled) {                          // its number was changed since: from there on (switched off, it only rests)
                if (e == null) e = prefs(c).edit();
                e.putInt(x.getKey(), n);
            }
            left.put(id, Math.min(n, was));
        }
        if (e != null) e.apply();
        return RuleAdvice.most(all, left);
    }

    /** "Leave it as it is": quiet about this rule until there are RuleAdvice.MIN more. */
    static void leave(Context c, RuleAdvice.Changes x) { prefs(c).edit().putInt(LEFT + x.rule.id, x.total()).apply(); }

    /** What it counted is forgotten (Settings, Forget what it learned). */
    static void forget(Context c) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (String k : prefs(c).getAll().keySet()) if (k.startsWith(LEFT)) e.remove(k);
        e.apply();
    }

    /** What the info icon says. */
    static final String HOW = "The app counts how often you chose something else than a rule suggested: kept a file it wanted to delete, or one it wanted to make smaller. "
            + "It counts after a clean-up, for the files that were in it, and for what you answer in a notification. Changing files in the plan alone doesn't count yet.\n\n"
            + "The number is the nearest round one that would have left those files out. If one file in five or fewer would need a far bigger step, it is not included.\n\n"
            + "Nothing changes by itself: you try the number in the rule, see what it matches, and save it or not.\n\n"
            + "The app doesn't keep every suggestion you agreed with, so it can't say how large a part you changed. Choices from before the app counted this don't say which rule they were about, so they don't count.";
}
