package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.content.SharedPreferences;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Option;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;
import com.storageplanner.core.Techniques;
import com.storageplanner.core.Unit;
import com.storageplanner.R;

import java.util.List;
import java.util.Locale;

/**
 * "Clean up": the plan at a glance. How much it frees, then plain piles of what is removed (copies, memes, blurry
 * shots, apps you don't use ...) with a strip of their pictures, and what is made smaller. No rules, tags or risk tiers
 * here: each file's reasons are one tap away on its own page. One button at the bottom goes on to the clean-up.
 */
public final class CleanupScreen extends Screen {
    private static final String TIP = "Tip: Keep at least 5–10% free space for better performance.";
    private ScrollView sv;
    private LinearLayout content;
    /** The "Will be removed" heading: the More tile scrolls here. */
    private View pilesAnchor;

    public CleanupScreen(MainActivity a) { super(a); }

    public String title() { return "Clean up"; }

    @Override public String descriptor() { return "cleanup"; }

    protected View build() {
        sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(28));
        sv.addView(content);
        refresh();
        return sv;
    }

    private static String num(long n) { return String.format(Locale.US, "%,d", n); }

    private void gap(int dp) { content.addView(new View(a), new LinearLayout.LayoutParams(1, dp(dp))); }

    private <T extends View> T put(T v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        content.addView(v, lp);
        return v;
    }

    @Override public void refresh() {
        if (content == null) return;
        PlanStore.relearn(a);
        content.removeAllViews();
        pilesAnchor = null;
        AndroidPlatform pf = new AndroidPlatform(a);
        storageHero(pf.totalBytes(), pf.freeBytes());
        if (!Session.hasResults()) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.heading(a, "No analysis yet", 18));
            Ui.add(c, Ui.text(a, "Go back and tap Analyse my storage. Your plan shows up here.", 15, Ui.text2, false), 4);
            LinearLayout b = Ui.pill(a, "Go back", R.drawable.ic_back, true);
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.onBackPressed(); } });
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2); bl.topMargin = dp(12);
            c.addView(b, bl);
            c.setFocusable(true);
            put(c, 14);
            return;
        }
        List<FinalPlan.Entry> all = PlanStore.entries(a);
        final List<Piles.Pile> piles = Piles.build(all);
        FinalPlan.Totals t = FinalPlan.totals(all, null);
        long fin = PlanStore.finalized(a);
        long removed = t.saved(FinalPlan.DELETE), smaller = t.saved(FinalPlan.COMPRESS);
        java.util.Set<String> keys = ReviewStore.keys(a);
        final List<FinalPlan.Entry> readyFiles = Piles.ready(all, keys);
        final FinalPlan.Totals ready = FinalPlan.totals(readyFiles, null);
        String paused = AnalysisScreen.pausedLine(a);
        long[] apps = unusedApps();
        boolean anyRemove = false;
        for (Piles.Pile p : piles) if (!Piles.SMALLER.equals(p.id)) anyRemove = true;
        boolean anything = !piles.isEmpty() || apps[0] > 0;

        cleanCard(piles, keys, ready.freed(), fin, anything, apps);
        planOverview(t, removed, smaller, ready, readyFiles.size());
        planStatus(t, paused, fin);
        tiles(piles);
        if (!tipDismissed()) {
            put(Ui.tip(a, TIP, new Runnable() { public void run() { dismissTip(); refresh(); } }), 14);
        }

        String part = AnalysisRunner.lastSample(a);
        if (part != null) {
            TextView n = Ui.text(a, "This plan covers only part of your pictures (" + part + "). Change it in Settings › Analysis.", 13, Ui.keepInk, false);
            n.setBackground(Ui.round(Ui.keepTint, dp(14)));
            n.setPadding(dp(14), dp(10), dp(14), dp(10));
            put(n, 14);
        }

        if (anyRemove || apps[0] > 0) { section("Will be removed"); }
        for (final Piles.Pile p : piles) {
            if (Piles.SMALLER.equals(p.id)) continue;
            pileRow(p.title(), p.subtitle() + reviewed(p, keys), p.freed(), p.files, null, new View.OnClickListener() {
                public void onClick(View v) { a.push(new PileScreen(a, p.id)); }
            });
        }
        if (apps[0] > 0)
            pileRow("Apps you don't use", Piles.count((int) apps[0], "app") + " · not opened in months", apps[1], null, R.drawable.ic_apps, new View.OnClickListener() {
                public void onClick(View v) { a.push(ListScreen.apps(a)); }
            });
        for (final Piles.Pile p : piles) {
            if (!Piles.SMALLER.equals(p.id)) continue;
            section("Made smaller, look the same");
            pileRow("Videos, photos and music", p.subtitle() + reviewed(p, keys), p.freed(), p.files, null, new View.OnClickListener() {
                public void onClick(View v) { a.push(new PileScreen(a, p.id)); }
            });
        }
        if (piles.isEmpty() && apps[0] == 0)
            Ui.add(content, Ui.text(a, "Nothing to clean up: your phone looks tidy.", 16, Ui.text, false), 16);
        Ui.add(content, Ui.text(a, "Photos with people in them, your favourites and anything you tap to keep are never removed.", 13, Ui.text2, false), 14);

        appSpace();

        // the rest, out of the way
        section("More");
        if (CleanupRun.busy())
            link("A clean-up is under way: see it", R.drawable.ic_trash, new View.OnClickListener() { public void onClick(View v) { a.push(new CleaningScreen(a)); } });
        link("History: what Clean up changed", R.drawable.ic_history, new View.OnClickListener() { public void onClick(View v) { a.push(ChangesScreen.history(a)); } });
        link("See everything by file type", R.drawable.ic_folder, new View.OnClickListener() { public void onClick(View v) { a.push(new PlanScreen(a)); } });
        link("Start over (back to the suggestions)", R.drawable.ic_rules, new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(a).setTitle("Start over?").setMessage("Every file goes back to what the app suggests.")
                        .setPositiveButton("Start over", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { PlanStore.reset(a); refresh(); }
                        }).setNegativeButton("Cancel", null).show();
            }
        });
    }

    /**
     * Space inside other apps that only Android or the app itself can free: every app's cache at once (Android's own
     * screen) and offline downloads in video and music apps.
     */
    private void appSpace() {
        if (Session.result == null || !Session.appStats) return;
        long caches = 0;
        for (com.storageplanner.core.AppItem ap : Session.result.apps) caches += ap.cacheBytes;
        List<com.storageplanner.core.AppItem> streaming = com.storageplanner.core.Streaming.withDownloads(Session.result.apps);
        if (caches <= 0 && streaming.isEmpty()) return;
        section("Inside your apps");
        if (caches > 0) {
            LinearLayout r = Ui.listRow(a, R.drawable.ic_broom, Ui.accent, "Clear all app caches",
                    android.os.Build.VERSION.SDK_INT >= 30 ? "Every app at once · Android asks you to confirm" : "Every app's cache, one by one",
                    Report.size(caches), new View.OnClickListener() { public void onClick(View v) { AppSpace.clearAllCaches(a); } });
            r.setContentDescription("Clear all app caches, " + Report.size(caches) + ". Apps rebuild them; you stay signed in. Double tap to clear.");
            put(r, 8);
        }
        if (!streaming.isEmpty()) {
            long sum = 0;
            for (com.storageplanner.core.AppItem ap : streaming) sum += ap.dataBytes;
            String names = streaming.get(0).label + (streaming.size() > 1 ? " and " + (streaming.size() - 1) + " more" : "");
            LinearLayout r = Ui.listRow(a, R.drawable.ic_video, Ui.accent, "Downloads in video and music apps",
                    names + " · delete them in each app", Report.size(sum), new View.OnClickListener() {
                        public void onClick(View v) { a.push(new StreamingScreen(a)); }
                    });
            r.setContentDescription("Downloads in video and music apps, about " + Report.size(sum) + " in " + names + ". Double tap to see them.");
            put(r, 8);
        }
        Ui.add(content, Ui.text(a, "Not part of the plan: Android lets only these screens and the apps themselves remove this.", 13, Ui.text2, false), 8);
    }

    /** {count, bytes} of the installed apps the rules would uninstall or archive. */
    static long[] unusedApps() {
        long n = 0, b = 0;
        if (Session.ub == null || !Session.appStats) return new long[]{0, 0};
        for (Unit u : Session.ub.units) {
            if (!"app".equals(u.kind)) continue;
            long best = 0;
            for (Option o : u.options)
                if (Techniques.UNINSTALL_APPS.equals(o.technique) || Techniques.UNINSTALL_GAMES.equals(o.technique) || Techniques.ARCHIVE.equals(o.technique))
                    best = Math.max(best, o.saved);
            if (best > 0) { n++; b += best; }
        }
        return new long[]{n, b};
    }

    // ------------------------------------------------------------------ the home cards
    /** The storage hero: ring with the used share, used GB, capacity and free space, and a bar. */
    private void storageHero(long total, long free) {
        long used = Math.max(0, total - free);
        float frac = total <= 0 ? 0f : Math.min(1f, used / (float) total);
        int pct = Math.round(frac * 100);
        LinearLayout hero = Ui.heroCard(a);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(20), dp(20), dp(20), dp(20));
        RingView ring = new RingView(a, 112);
        ring.set(frac, String.valueOf(pct), "%", "Used", pct + " percent of storage used");
        hero.addView(ring, new LinearLayout.LayoutParams(dp(112), dp(112)));
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(Ui.medium(Ui.text(a, "Storage Used", 14, Ui.text2, false)));
        TextView big = Ui.text(a, Report.gb(used), 36, Ui.text, true);
        big.setMaxLines(1);
        big.setAutoSizeTextTypeUniformWithConfiguration(20, 36, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        right.addView(big, new LinearLayout.LayoutParams(-1, -2));
        String fr = Report.gb(free) + " free";
        String line = "of " + Report.gb(total) + "  •  " + fr;
        SpannableString sp = new SpannableString(line);
        sp.setSpan(new ForegroundColorSpan(0xFF7FB6FF), line.length() - fr.length(), line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView of = Ui.text(a, sp, 14, Ui.text2, false);
        right.addView(of);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(12);
        right.addView(Ui.progress(a, frac, Ui.gradBlue), bl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -2, 1); rl.leftMargin = dp(18);
        hero.addView(right, rl);
        right.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        hero.setContentDescription(Report.gb(used) + " used of " + Report.gb(total) + ", " + pct + " percent. " + Report.gb(free) + " free.");
        hero.setFocusable(true);
        ring.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        put(hero, 8);
    }

    /** "Clean up your phone": Clean Now goes on to the clean-up once something is reviewed; until then it opens a pile. */
    private void cleanCard(final List<Piles.Pile> piles, java.util.Set<String> keys, long ready, long fin, boolean anything, long[] apps) {
        if (!anything) return;
        LinearLayout c = Ui.card(a);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        FrameLayout art = new FrameLayout(a);
        art.addView(Ui.icon(a, R.drawable.ic_broom, 0xFF9DB4FF, 44), new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        FrameLayout.LayoutParams s1 = new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.TOP | Gravity.LEFT); s1.leftMargin = dp(2); s1.topMargin = dp(10);
        FrameLayout.LayoutParams s2 = new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.BOTTOM | Gravity.RIGHT);
        art.addView(Ui.icon(a, R.drawable.ic_sparkle, Ui.purple, 12), s1);
        art.addView(Ui.icon(a, R.drawable.ic_sparkle, Ui.accent, 14), s2);
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        c.addView(art, new LinearLayout.LayoutParams(dp(60), dp(56)));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.heading(a, "Clean up your phone", 17));
        mid.addView(Ui.text(a, ready > 0 ? (fin == 0 ? "Free up " + Report.size(ready) + " from what you reviewed." : "Continue where you left off: " + Report.size(ready) + ".")
                : "Review the piles below to choose what gets removed.", 13, Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(8); ml.rightMargin = dp(8);
        c.addView(mid, ml);
        LinearLayout go;
        if (ready > 0) {
            go = Ui.pillArrow(a, fin == 0 ? "Clean Now" : "Continue", true);
            go.setContentDescription(fin == 0 ? "Clean up " + Report.size(ready) + " reviewed" : "Continue clean-up, " + Report.size(ready));
            go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ConfirmScreen(a)); } });
        } else {
            go = Ui.pillArrow(a, "Review", true);
            go.setContentDescription("Review the first pile");
            final Piles.Pile first = firstToReview(piles, keys);
            go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                if (first != null) a.push(new PileScreen(a, first.id));
                else if (apps[0] > 0) a.push(ListScreen.apps(a));
            } });
        }
        c.addView(go, new LinearLayout.LayoutParams(-2, -2));
        put(c, 14);
    }

    private static Piles.Pile firstToReview(List<Piles.Pile> piles, java.util.Set<String> keys) {
        for (Piles.Pile p : piles) if (p.reviewed(keys) < p.files.size()) return p;
        return piles.isEmpty() ? null : piles.get(0);
    }

    /** "Plan Overview": what you can free up, and how many of the plan's files you have reviewed. */
    private void planOverview(FinalPlan.Totals t, long removed, long smaller, FinalPlan.Totals ready, int readyFiles) {
        Ui.addView(content, Ui.sectionHeader(a, R.drawable.ic_chart, "Plan Overview", "View Details",
                new View.OnClickListener() { public void onClick(View v) { a.push(new PlanScreen(a)); } }), 22);
        long total = t.freed(), rdy = ready.freed();
        int files = t.count(FinalPlan.DELETE) + t.count(FinalPlan.COMPRESS);
        float share = total <= 0 ? 1f : Math.min(1f, rdy / (float) total);
        float fshare = files <= 0 ? 1f : Math.min(1f, readyFiles / (float) files);
        LinearLayout c = Ui.card(a);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setPadding(dp(14), dp(16), dp(14), dp(16));
        c.addView(stat(R.drawable.ic_doc, Ui.blue, Report.size(total), "You can free up", share, Ui.gradViolet),
                new LinearLayout.LayoutParams(0, -2, 1));
        View sep = new View(a);
        sep.setBackgroundColor(Ui.divider);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(Math.max(1, dp(1)), -1); sl.leftMargin = dp(10); sl.rightMargin = dp(10);
        c.addView(sep, sl);
        c.addView(stat(R.drawable.ic_check_circle, Ui.green, num(readyFiles) + " / " + num(files), "Files reviewed", fshare, Ui.gradGreen),
                new LinearLayout.LayoutParams(0, -2, 1));
        c.setContentDescription("You can free up " + Report.size(total) + ": " + Report.size(removed) + " removed"
                + (smaller > 0 ? ", " + Report.size(smaller) + " made smaller" : "") + ". Reviewed " + Math.round(share * 100) + " percent: "
                + Report.size(rdy) + " ready to clean up. " + num(readyFiles) + " of " + num(files) + " files reviewed.");
        c.setFocusable(true);
        put(c, 12);
        if (share < 1f)
            Ui.add(content, Ui.text(a, "Only the files you have scrolled past in a pile are cleaned up. Open each pile and scroll to its end to add the rest.",
                    13, Ui.text2, false), 8);
    }

    /** One half of the stat card: icon + big number, caption, gradient bar. */
    private View stat(int iconRes, int tint, String value, String caption, float frac, int[] grad) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = Ui.row(a);
        top.addView(iconRes == R.drawable.ic_check_circle ? Ui.icon(a, iconRes, tint, 36) : Ui.icon(a, iconRes, tint, 34));
        LinearLayout tx = new LinearLayout(a);
        tx.setOrientation(LinearLayout.VERTICAL);
        TextView v = Ui.text(a, value, 22, Ui.text, true);
        v.setMaxLines(1);
        v.setAutoSizeTextTypeUniformWithConfiguration(14, 24, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        tx.addView(v, new LinearLayout.LayoutParams(-1, -2));
        tx.addView(Ui.text(a, caption, 13, Ui.text2, false));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1); tl.leftMargin = dp(10);
        top.addView(tx, tl);
        col.addView(top);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(12);
        col.addView(Ui.progress(a, frac, grad), bl);
        col.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        return col;
    }

    /** "Your Plan · Paused / Analysing / Ready": the analysis state, what the plan does, and Resume / See progress. */
    private void planStatus(FinalPlan.Totals t, String paused, long fin) {
        boolean running = AnalysisState.running;
        int tint; String state; int icon;
        if (running) { tint = Ui.accent; state = "Analysing"; icon = R.drawable.ic_search; }
        else if (paused != null) { tint = Ui.amber; state = "Paused"; icon = R.drawable.ic_pause; }
        else { tint = Ui.green; state = fin != 0 ? "Finished" : "Ready"; icon = R.drawable.ic_check_circle; }
        int del = t.count(FinalPlan.DELETE), comp = t.count(FinalPlan.COMPRESS);
        String what = del == 0 && comp == 0 ? "Nothing to delete or compress."
                : "You have " + Piles.count(del, "file") + " to delete and " + Piles.count(comp, "file") + " to compress.";
        if (!running && paused == null && fin != 0) what = "Finished on " + Ui.date(fin) + ". " + what;
        LinearLayout c = Ui.card(a);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout r = Ui.row(a);
        r.addView(Ui.statusDisc(a, icon, tint, 52));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        SpannableString head = new SpannableString("Your Plan · " + state);
        head.setSpan(new ForegroundColorSpan(tint), 11, head.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView h = Ui.text(a, head, 17, Ui.text, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) h.setAccessibilityHeading(true);
        mid.addView(h);
        mid.addView(Ui.text(a, what, 13, Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12); ml.rightMargin = dp(8);
        r.addView(mid, ml);
        if (running) {
            LinearLayout b = Ui.pill(a, "See progress", 0, R.drawable.ic_arrow_right, true);
            b.setContentDescription("See the analysis progress");
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.showProgress(); } });
            r.addView(b);
        } else if (paused != null) {
            LinearLayout b = Ui.pill(a, "Resume", R.drawable.ic_play, true);
            b.setContentDescription("Carry on analysing the files not done yet");
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.carryOn(); } });
            r.addView(b);
        }
        c.addView(r);
        if (running || paused != null) {
            int waiting = Session.ub == null ? 0 : Session.ub.det.waiting.size();
            String note = running ? (paused != null ? "This is the plan from when you paused (" + paused.substring(paused.indexOf('·') + 2)
                    + ")." : "This is the plan from your last analysis.") + " It is brought up to date when the analysis pauses or finishes."
                    : "This plan covers only those. The rest are left alone until you carry on."
                    + (waiting > 0 ? " " + Piles.count(waiting, "group") + " of similar shots wait for photos not looked at yet." : "");
            Ui.add(c, Ui.text(a, note, 13, Ui.text2, false), 10);
        }
        c.setFocusable(true);
        put(c, 12);
    }

    /** "What gets cleaned?": up to four piles as tiles, plus More (scrolls to the full list). */
    private void tiles(List<Piles.Pile> piles) {
        if (piles.isEmpty()) return;
        Ui.addView(content, Ui.sectionHeader(a, R.drawable.ic_sparkle, Ui.accent, "What gets cleaned?", 20, Ui.lavender, null, null), 22);
        List<Piles.Pile> top = new java.util.ArrayList<Piles.Pile>(piles);
        java.util.Collections.sort(top, new java.util.Comparator<Piles.Pile>() {
            public int compare(Piles.Pile x, Piles.Pile y) { return Long.compare(y.freed(), x.freed()); }
        });
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int n = 0;
        for (final Piles.Pile p : top) {
            if (n == 4) break;
            int[] ic = tileIcon(p.id);
            row.addView(tile(ic[0], ic[1], tileLabel(p.id), p.title() + ", " + Report.size(p.freed()) + ". Double tap to open.",
                    new View.OnClickListener() { public void onClick(View v) { a.push(new PileScreen(a, p.id)); } }), tileLp(n == 0));
            n++;
        }
        row.addView(tile(R.drawable.ic_more_horiz, Ui.lavender, "More", "More piles. Double tap to see the full list.",
                new View.OnClickListener() { public void onClick(View v) {
                    if (pilesAnchor != null) sv.smoothScrollTo(0, pilesAnchor.getTop());
                    else a.push(new PlanScreen(a));
                } }), tileLp(false));
        put(row, 12);
    }

    private LinearLayout.LayoutParams tileLp(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = first ? 0 : dp(6);
        return lp;
    }

    private View tile(int iconRes, int tint, String label, String spoken, View.OnClickListener open) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 18));
        t.setPadding(dp(2), dp(12), dp(2), dp(10));
        t.setMinimumHeight(dp(84));
        ImageView ic = Ui.icon(a, iconRes, tint, 28);
        t.addView(ic);
        TextView l = Ui.text(a, label, 11, Ui.text, false);
        l.setGravity(Gravity.CENTER);
        l.setMaxLines(2);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2); ll.topMargin = dp(8);
        t.addView(l, ll);
        t.setContentDescription(spoken);
        t.setOnClickListener(open);
        return Ui.pressable(t);
    }

    private static String tileLabel(String id) {
        switch (id) {
            case Piles.COPIES: return "Copies";
            case Piles.FORWARDS: return "Memes";
            case Piles.BLURRY: return "Blurry shots";
            case Piles.SCREENSHOTS: return "Old shots";
            case Piles.PAPERS: return "Old bills";
            case Piles.BIG_PDFS: return "Large PDFs";
            case Piles.DOWNLOADS: return "Downloads";
            case Piles.JUNK: return "Junk files";
            case Piles.PICKED: return "Picked files";
            case Piles.SMALLER: return "Made smaller";
            default: return "Other";
        }
    }

    /** {icon, tint} for a pile. */
    private static int[] tileIcon(String id) {
        switch (id) {
            case Piles.COPIES: return new int[]{R.drawable.ic_photo, Ui.purple};
            case Piles.FORWARDS: return new int[]{R.drawable.ic_video, Ui.pink};
            case Piles.BLURRY: return new int[]{R.drawable.ic_photo, Ui.accent};
            case Piles.SCREENSHOTS: return new int[]{R.drawable.ic_doc, Ui.accent};
            case Piles.PAPERS: return new int[]{R.drawable.ic_doc, Ui.accent};
            case Piles.BIG_PDFS: return new int[]{R.drawable.ic_pdf, Ui.pink};
            case Piles.DOWNLOADS: return new int[]{R.drawable.ic_download, Ui.green};
            case Piles.JUNK: return new int[]{R.drawable.ic_database, Ui.amber};
            case Piles.PICKED: return new int[]{R.drawable.ic_star, Ui.amber};
            case Piles.SMALLER: return new int[]{Ui.actionIcon(FinalPlan.COMPRESS), Ui.purple};
            default: return new int[]{R.drawable.ic_folder, Ui.lavender};
        }
    }

    // ------------------------------------------------------------------ tip
    private boolean tipDismissed() {
        try { return a.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).getBoolean("tip_free_space_dismissed", false); }
        catch (Throwable t) { return false; }
    }

    private void dismissTip() {
        try { a.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).edit().putBoolean("tip_free_space_dismissed", true).apply(); }
        catch (Throwable ignored) {}
    }

    /** " · 40% reviewed" / " · ✓ reviewed" for a pile row. */
    private static String reviewed(Piles.Pile p, java.util.Set<String> keys) {
        int n = p.reviewed(keys), t = p.files.size();
        return n >= t ? " · ✓ reviewed" : " · " + (t == 0 ? 0 : 100L * n / t) + "% reviewed";
    }

    private void section(String title) {
        TextView h = Ui.sectionLabel(a, title);
        Ui.add(content, h, 24);
        if (pilesAnchor == null && title.equals("Will be removed")) pilesAnchor = h;
    }

    /** A pile: a 2×2 strip of its pictures (or an icon), its name and count, what it frees. */
    private void pileRow(String title, String sub, long bytes, List<FinalPlan.Entry> files, Integer iconRes, View.OnClickListener open) {
        View lead = mosaic(files, iconRes);
        LinearLayout row = Ui.listRow(a, lead, title, sub, Report.size(bytes), open);
        row.setContentDescription(title + ", " + sub + ", frees " + Report.size(bytes) + ". Double tap to see them.");
        put(row, 8);
    }

    private View mosaic(List<FinalPlan.Entry> files, Integer iconRes) {
        GridLayout g = new GridLayout(a);
        g.setColumnCount(2);
        g.setBackground(Ui.round(Ui.surface2, dp(10)));
        g.setClipToOutline(true);
        int shown = 0, cell = dp(25);
        if (files != null && iconRes == null)
            for (FinalPlan.Entry e : files) {
                if (shown == 4) break;
                if (!PileScreen.picture(e.file)) continue;
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = cell; lp.height = cell;
                lp.setMargins(shown % 2 == 1 ? dp(2) : 0, shown >= 2 ? dp(2) : 0, 0, 0);
                g.addView(iv, lp);
                Thumbs.load(iv, e.file, cell);
                shown++;
            }
        if (shown > 0) { g.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(52))); g.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); return g; }
        return Ui.iconTile(a, iconRes != null ? iconRes : symbolFor(files), Ui.accent, 52);
    }

    /** The icon for a pile without pictures. */
    static int symbolFor(List<FinalPlan.Entry> files) {
        if (files == null || files.isEmpty()) return R.drawable.ic_file;
        FileItem f = files.get(0).file;
        String n = f.name().toLowerCase(java.util.Locale.ROOT);
        if (n.endsWith(".apk") || n.endsWith(".apks") || n.endsWith(".xapk")) return R.drawable.ic_download;
        if (n.endsWith(".pdf")) return R.drawable.ic_pdf;
        return R.drawable.ic_file;
    }

    private void link(String s, int iconRes, View.OnClickListener l) {
        LinearLayout r = Ui.row(a);
        r.addView(Ui.icon(a, iconRes, Ui.accent, 20));
        TextView t = Ui.text(a, s, 15, Ui.accent, true);
        t.setMinHeight(dp(48));
        t.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2); tl.leftMargin = dp(12);
        r.addView(t, tl);
        r.setOnClickListener(l);
        r.setContentDescription(s);
        Ui.pressable(r);
        put(r, 4);
    }
}
