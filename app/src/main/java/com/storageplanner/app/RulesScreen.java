package com.storageplanner.app;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.storageplanner.core.Report;
import com.storageplanner.core.Rule;
import com.storageplanner.core.RuleSet;
import com.storageplanner.core.RuleText;
import com.storageplanner.core.Sureness;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The rules: the user's own, then the built-in ones by how sure they are (Sureness), then those that make smaller, keep or
 * never delete. Each row says in words what the rule looks for and does, what risk it
 * carries, how many files of the current scan it matches, and has a switch. Tap a row to change it. Every change is saved
 * and the plan is rebuilt from the scan already in memory (no new scan).
 */
public final class RulesScreen extends Screen {
    private LinearLayout content;
    private TextView status;
    private String confirmDelete;            // id of the rule whose "Delete rule" was tapped once
    /** What just happened, shown at the top (static: the editor sets it before this screen is shown again). */
    private static String note = "";

    // match counts for the current scan, worked out on a thread; valid for exactly this scan and this rule set
    private Map<String, RuleSet.Matches> tally;
    private Object tallyResult, tallyRules;
    private boolean counting;

    // your changes per rule, and the number to try for the one with the most (core/RuleAdvice)
    private Map<String, com.storageplanner.core.RuleAdvice.Changes> changes = new java.util.HashMap<String, com.storageplanner.core.RuleAdvice.Changes>();
    private LinearLayout advice;
    private int adviceGen;

    public RulesScreen(MainActivity a) { super(a); }

    public String title() { return "Your rules"; }

    @Override public String descriptor() { return "rules"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(32));
        sv.addView(content);
        refresh();
        return sv;
    }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();
        RuleSet rs = RulesStore.get(a);
        startCounting(rs);
        changes = Advice.changes(a);

        LinearLayout intro = Ui.heroCard(a);
        LinearLayout ih = Ui.row(a);
        ih.addView(Ui.iconTile(a, com.storageplanner.R.drawable.ic_rules, Ui.lightBlue, 44));
        TextView it = Ui.heading(a, "How rules work", 20);
        LinearLayout.LayoutParams itl = new LinearLayout.LayoutParams(0, -2, 1); itl.leftMargin = dp(12);
        ih.addView(it, itl);
        ih.addView(Ui.info(a, "how rules work", "Rules decide what the app suggests for each file.\n\nA rule matches a file when all its conditions are true. A file the app could not measure never matches.\n\n"
                + "People, favourites and ID documents are never suggested for deletion, whatever the rules say."));
        intro.addView(ih);
        Ui.add(intro, Ui.text(a, "Rules only suggest. Nothing is deleted without your yes.", 15, Ui.text2, false), 8);
        content.addView(intro, new LinearLayout.LayoutParams(-1, -2));

        status = Ui.text(a, "", 15, Ui.lightBlue, true);
        status.setBackground(Ui.bordered(a, Ui.keepTint, Ui.alpha(Ui.keepInk, 0x55), 16));
        status.setPadding(dp(14), dp(10), dp(14), dp(10));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.add(content, status, 12);
        showStatus();
        advice(Advice.of(a, changes));

        if (!rs.warnings.isEmpty()) {
            LinearLayout wc = Ui.card(a);
            wc.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_warning, Ui.amber, "Notes about your saved rules", 17, Ui.text, null, null));
            for (String w : rs.warnings) Ui.add(wc, Ui.text(a, "• " + w, 14, Ui.amber, false), 6);
            Ui.addView(content, wc, 14);
        }
        if (!Session.hasResults())
            Ui.add(content, Ui.text(a, "Analyse your storage to see how many files each rule matches.", 14, Ui.text2, false), 12);

        LinearLayout add = Ui.pill(a, "Add a rule", com.storageplanner.R.drawable.ic_rules, true);
        add.setContentDescription("Add a rule of your own");
        add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { confirmDelete = null; a.push(new RuleEditScreen(a, null)); } });
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2); al.topMargin = dp(14);
        content.addView(add, al);

        LinearLayout yours = Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_star, Ui.pink, "Your rules", 22, Ui.text, null, null);
        yours.addView(Ui.info(a, "your own rules", "A rule of yours can suggest deleting files, suggest making them smaller, or protect them from every suggestion.\n\n"
                + "You choose the kind of file and what must be true, for example \u201colder than 30 days\u201d. Before you save, you see which files it matches."));
        Ui.addView(content, yours, 24);
        int mine = 0;
        for (Rule r : rs.rules) if (!r.builtIn) { row(rs, r); mine++; }
        if (mine == 0)
            Ui.add(content, Ui.text(a, "You have no rules of your own yet.", 14, Ui.text2, false), 10);

        LinearLayout ours = Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_shield, Ui.green, "Built-in rules", 22, Ui.text, null, null);
        ours.addView(Ui.info(a, "built-in rules", "These come with the app. You can switch one off, change its numbers, and choose how sure it is. The rest of it is fixed.\n\n"
                + "\u201cReset to default\u201d puts a changed one back.\n\nThe icon next to a rule shows everything that must be true for it."));
        Ui.addView(content, ours, 28);
        Ui.add(content, Ui.text(a, "Tap a rule to change it.", 14, Ui.text2, false), 2);
        for (String g : Sureness.ALL) {
            List<Rule> l = new ArrayList<Rule>();
            for (Rule r : rs.rules) if (r.builtIn && r.action == Rule.Action.DELETE && g.equals(r.group)) l.add(r);
            group(rs, Sureness.label(g), "Deletes: " + Sureness.hint(g), l);
        }
        List<Rule> smaller = new ArrayList<Rule>(), keep = new ArrayList<Rule>(), never = new ArrayList<Rule>();
        for (Rule r : rs.rules) if (r.builtIn && r.action != null)
            if (r.action.compress()) smaller.add(r); else if (r.action == Rule.Action.KEEP) keep.add(r); else if (r.action == Rule.Action.PROTECT) never.add(r);
        group(rs, "Make smaller", "Nothing is deleted", smaller);
        group(rs, "Keep", "No suggestion at all", keep);
        group(rs, "Never delete", "May still be made smaller", never);
    }

    // ------------------------------------------------------------------ advice
    /** The card on top: the rule whose suggestions you changed most, and a number to try. Trying opens the rule; only you save it. */
    private void advice(final com.storageplanner.core.RuleAdvice.Changes c) {
        final int gen = ++adviceGen;
        advice = null;
        if (c == null) return;
        advice = Ui.card(a);
        Ui.addView(content, advice, 14);
        final List<com.storageplanner.core.RuleAdvice.Value> values = com.storageplanner.core.RuleAdvice.values(c);
        if (values.isEmpty() || !Session.hasResults()) { fillAdvice(c, com.storageplanner.core.RuleAdvice.best(values, null), null, -1); return; }
        fillAdvice(c, null, "Looking for a better number…", -1);
        final com.storageplanner.core.Scanner.Result res = Session.result;
        final com.storageplanner.core.Tags.Context ctx = Session.tags();
        final com.storageplanner.core.Estimates est = Session.est;
        final RuleSet variants = com.storageplanner.core.RuleAdvice.variants(c.rule, values);
        new Thread(new Runnable() { public void run() {
            Map<String, RuleSet.Matches> t = null;
            try { t = variants.tally(res, ctx, est, res.now); } catch (Throwable e) { android.util.Log.w("StoragePlanner", "Advice: could not count", e); }
            final Map<String, RuleSet.Matches> ft = t;
            AnalysisState.UI.post(new Runnable() { public void run() {
                if (gen != adviceGen || advice == null) return;                  // drawn again meanwhile
                com.storageplanner.core.RuleAdvice.Value v = com.storageplanner.core.RuleAdvice.best(values, ft);
                int now = ft == null ? 0 : ft.get(com.storageplanner.core.RuleAdvice.NOW).count;
                fillAdvice(c, v, null, v == null || now == 0 ? -1 : now, now == 0 || v == null ? -1 : ft.get(String.valueOf(values.indexOf(v))).count);
            } });
        } }, "rule-advice").start();
    }

    private void fillAdvice(com.storageplanner.core.RuleAdvice.Changes c, com.storageplanner.core.RuleAdvice.Value v, String wait, int now) { fillAdvice(c, v, wait, now, -1); }

    private void fillAdvice(final com.storageplanner.core.RuleAdvice.Changes c, final com.storageplanner.core.RuleAdvice.Value v, String wait, int now, int then) {
        advice.removeAllViews();
        LinearLayout head = Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_bulb, Ui.amber, com.storageplanner.core.RuleAdvice.title(c), 17, Ui.text, null, null);
        head.addView(Ui.info(a, "advice on your rules", Advice.HOW));
        advice.addView(head);
        Ui.add(advice, Ui.text(a, c.rule.name, 16, Ui.lightBlue, true), 2);
        TextView t = Ui.add(advice, Ui.text(a, wait != null ? wait : com.storageplanner.core.RuleAdvice.words(c, v, now, then), 14, Ui.text, false), 6);
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout tryIt = Ui.pill(a, v == null ? "Look at the rule" : "Try " + v.words(), 0, true), leave = Ui.pill(a, "Leave it as it is", 0, false);
        tryIt.setOnClickListener(new View.OnClickListener() { public void onClick(View b) {
            confirmDelete = null;
            a.push(v == null ? new RuleEditScreen(a, c.rule.id) : new RuleEditScreen(a, c.rule.id, v));
        } });
        leave.setOnClickListener(new View.OnClickListener() { public void onClick(View b) { Advice.leave(a, c); refresh(); } });
        if (wait == null) Ui.addView(advice, tryIt, 12);
        Ui.addView(advice, leave, wait == null ? 8 : 12);
    }

    /** A heading and its rules; nothing without rules. */
    private void group(RuleSet rs, String title, String hint, List<Rule> l) {
        if (l.isEmpty()) return;
        TextView h = Ui.heading(a, title, 18);
        Ui.addView(content, h, 24);
        Ui.add(content, Ui.text(a, hint + " · " + l.size() + (l.size() == 1 ? " rule" : " rules"), 13, Ui.text2, false), 2);
        for (Rule r : l) row(rs, r);
    }

    @Override public void onHide() { note = ""; confirmDelete = null; }

    /** After the editor saved: the note shows on the list, with what the new plan frees once it is built. */
    static void afterEdit(MainActivity a, String what) {
        note = what;
        Session.rebuild(a, planNote);
    }

    private static final Runnable planNote = new Runnable() {
        public void run() {
            MainActivity m = MainActivity.current;
            if (m != null && note.length() > 0 && Session.hasResults()) note += " Your plan now frees " + Report.size(PlanStore.frees(m)) + ".";
        }
    };

    private void showStatus() {
        if (status == null) return;
        status.setText(Session.rebuilding() ? "Updating your plan…" : note);
        status.setVisibility(status.getText().length() == 0 ? View.GONE : View.VISIBLE);
    }

    // ------------------------------------------------------------------ match counts
    private void startCounting(final RuleSet rs) {
        if (!Session.hasResults()) { tally = null; return; }
        final com.storageplanner.core.Scanner.Result res = Session.result;
        if (tallyResult == res && tallyRules == rs && tally != null) return;
        if (counting) return;
        counting = true; tally = null;
        final com.storageplanner.core.Tags.Context ctx = Session.tags();
        final com.storageplanner.core.Estimates est = Session.est;
        new Thread(new Runnable() {
            public void run() {
                Map<String, RuleSet.Matches> t = null;
                try { t = rs.tally(res, ctx, est, res.now); } catch (Throwable ignored) { t = new java.util.HashMap<String, RuleSet.Matches>(); }
                final Map<String, RuleSet.Matches> ft = t;
                AnalysisState.UI.post(new Runnable() {
                    public void run() {
                        counting = false;
                        tally = ft; tallyResult = res; tallyRules = rs;
                        if (RulesStore.get(a) != rs || Session.result != res) { tally = null; }
                        refresh();
                    }
                });
            }
        }, "count-rule-matches").start();
    }

    /** "Matches 143 files, 1.2 GB" (a re-encode adds what it would free, as an estimate). */
    static String matchLine(Rule r, RuleSet.Matches m) {
        if (m.count == 0 && m.little > 0) return "Matches " + com.storageplanner.core.Piles.count(m.little, "file") + ", but suggests nothing: they would get less than "
                + Math.round(100 * com.storageplanner.core.Estimates.MIN_SAVING) + "% smaller, as measured on some of yours";
        if (m.count == 0) return "Matches no files in your scan";
        String s = "Matches " + m.count + (m.count == 1 ? " file, " : " files, ") + Report.size(m.bytes);
        if (r.action != null && r.action.compress()) s += "; would free about " + Report.size(m.saved) + " (estimate)";
        return s;
    }

    // ------------------------------------------------------------------ one rule
    private void row(final RuleSet rs, final Rule r) {
        LinearLayout card = Ui.card(a);
        LinearLayout head = Ui.row(a);
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setMinimumHeight(dp(48));
        final String problem = r.problem();
        final boolean on = r.enabled && problem == null;
        TextView name = Ui.text(a, r.name + (on ? "" : "  ·  Off"), 16, on ? Ui.text : Ui.text2, true);
        text.addView(name);
        String numbers = RuleText.numbers(r);                          // a built-in rule: only what you can change; the rest is behind the icon
        Ui.add(text, Ui.text(a, RuleText.appliesTo(r) + (r.builtIn ? (numbers.isEmpty() ? "" : ", " + numbers) + "." : ". " + RuleText.conditions(r)), 14, Ui.text2, false), 2);
        LinearLayout act = Ui.row(a);
        int risk = r.effectiveRisk();
        if (risk >= 0) { act.addView(Ui.badge(a, risk)); }
        TextView actText = Ui.text(a, (risk >= 0 ? "  " : "") + RuleText.action(r) + (risk == com.storageplanner.core.Option.R4 ? ": needs your confirmation" : risk < 0 ? ": no risk, nothing is touched" : ""), 14, Ui.lavender, true);
        act.addView(actText);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2); alp.topMargin = dp(6);
        text.addView(act, alp);
        if (!r.builtIn && r.action == Rule.Action.DELETE) Ui.add(text, Ui.text(a, "How sure: " + Sureness.label(r.group), 14, Ui.text2, false), 4);
        String matchText = null;
        if (Session.hasResults()) {
            RuleSet.Matches m = tally == null ? null : tally.get(r.id);
            matchText = m == null ? "Counting matches…" : matchLine(r, m);
            Ui.add(text, Ui.text(a, matchText, 14, Ui.lightBlue, false), 4);
        }
        com.storageplanner.core.RuleAdvice.Changes ch = changes.get(r.id);
        String changed = ch == null ? null : "You changed " + ch.total() + " of its suggestions: " + ch.kinds();
        if (changed != null) Ui.add(text, Ui.text(a, changed, 14, Ui.text2, false), 4);
        final boolean favourites = r.builtIn && "keep_favourites".equals(r.id);
        if (favourites) Ui.add(text, Ui.text(a, "Never deleted, also when this is off: the switch only decides whether they may be made smaller.", 14, Ui.text2, false), 4);
        if (r.fixed) Ui.add(text, Ui.text(a, "Always on: this is built into the app and can't be changed.", 14, Ui.text2, false), 4);
        if (problem != null) Ui.add(text, Ui.text(a, "Cannot run: " + problem + ". Tap to fix it.", 14, Ui.pink, true), 4);
        text.setClickable(!r.fixed); text.setFocusable(true);
        text.setContentDescription(r.name + (r.fixed ? ", always on" : on ? ", on" : ", off") + ". " + RuleText.appliesTo(r) + ". " + RuleText.conditions(r) + ". " + RuleText.action(r) + ". "
                + (risk >= 0 ? Ui.TIER_SPOKEN[risk] + ". " : "No risk. ") + (matchText != null ? matchText + ". " : "") + (changed != null ? changed + ". " : "")
                + (problem != null ? "Cannot run: " + problem + ". " : "") + (r.action == Rule.Action.DELETE ? Sureness.label(r.group) + ". " : "") + (r.fixed ? "" : "Double tap to change."));
        if (!r.fixed) text.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { confirmDelete = null; a.push(new RuleEditScreen(a, r.id)); } });
        head.addView(text, new LinearLayout.LayoutParams(0, -2, 1));

        Switch sw = new Switch(a);
        sw.setChecked(on);
        sw.setEnabled(problem == null);
        sw.setMinimumHeight(dp(48)); sw.setMinimumWidth(dp(56));
        tintSwitch(sw);
        sw.setContentDescription(r.name + (problem != null ? ", cannot run" : ""));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                if (checked == on) return;
                RuleSet n = RulesStore.get(a).copy();
                Rule x = n.find(r.id);
                if (x == null) return;
                x.enabled = checked;
                note = "“" + r.name + "” is now " + (checked ? "on." : "off.");
                commit(n);
            }
        });
        LinearLayout side = new LinearLayout(a);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        if (!r.fixed) side.addView(sw, new LinearLayout.LayoutParams(-2, -2));
        if (r.builtIn) side.addView(Ui.info(a, r.name, RuleText.appliesTo(r) + (r.when.size() == 1 ? ". This must be true:\n\n" : ". All of this must be true:\n\n") + RuleText.list(r)));
        LinearLayout.LayoutParams swl = new LinearLayout.LayoutParams(-2, -2); swl.leftMargin = dp(8);
        head.addView(side, swl);
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        if (r.builtIn && RuleSet.changed(r)) {
            LinearLayout reset = Ui.pill(a, "Reset to default", com.storageplanner.R.drawable.ic_history, false);
            reset.setContentDescription("Reset " + r.name + " to the built-in default");
            reset.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    RuleSet n = RulesStore.get(a).copy();
                    n.reset(r.id);
                    note = "“" + r.name + "” is back to its default.";
                    commit(n);
                }
            });
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2); rl.topMargin = dp(8);
            Ui.add(card, Ui.text(a, "Changed from the default", 13, Ui.amber, true), 10);
            card.addView(reset, rl);
        }
        if (!r.builtIn) {
            boolean sure = r.id.equals(confirmDelete);
            LinearLayout del = Ui.pill(a, sure ? "Tap again to delete this rule" : "Delete rule", com.storageplanner.R.drawable.ic_trash, false);
            del.setContentDescription(sure ? "Confirm: delete the rule " + r.name : "Delete the rule " + r.name);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (!r.id.equals(confirmDelete)) { confirmDelete = r.id; refresh(); v.announceForAccessibility("Tap again to delete the rule " + r.name); return; }
                    confirmDelete = null;
                    RuleSet n = RulesStore.get(a).copy();
                    n.remove(r.id);
                    note = "Rule “" + r.name + "” deleted.";
                    commit(n);
                }
            });
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2); dl.topMargin = dp(8);
            card.addView(del, dl);
        }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(12);
        content.addView(card, cl);
    }

    /** Accent-tinted switch (light-blue when on, muted when off). */
    private static void tintSwitch(Switch sw) {
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(st, new int[]{Ui.accent, Ui.text2}));
        sw.setTrackTintList(new android.content.res.ColorStateList(st, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x55)}));
    }

    /** Saves the rules, rebuilds the plan from the scan in memory, and shows the result. */
    private void commit(RuleSet n) {
        if (!RulesStore.save(a, n)) a.toast("Could not save your rules. They stay in use until the app is closed.");
        Session.rebuild(a, planNote);
        refresh();
    }
}
