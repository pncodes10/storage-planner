package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Report;
import com.storageplanner.core.ReviewPlan;

import java.util.List;
import java.util.Locale;

/**
 * Review plan: the single way in to reviewing. What the plan frees split into delete / compress / keep, how much of the
 * planned files you have reviewed and what they free (with a Continue button that opens the first section not fully
 * reviewed), a card for each file type, and Finalize and clean up at the bottom. It opens while the analysis runs, too: on a
 * fixed copy of what is found so far, with a button for the newest results; finalizing waits until the analysis has ended.
 */
public final class PlanScreen extends Screen {
    private LinearLayout content;
    private TextView running;                               // the analysis's progress line, while it runs

    public PlanScreen(MainActivity a) { super(a); }

    public String title() { return "Review plan"; }

    @Override public String descriptor() { return "plan"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(content);
        refresh();
        return sv;
    }

    // ---- colours and words shared by the plan screens
    /** DELETE_COLOR: solid fill (white text on it); KEEP_COLOR: bright green; {@link #color} gives the on-dark ink of an action. */
    static final int DELETE_COLOR = Ui.REMOVE, KEEP_COLOR = Ui.keepInk;

    static int color(String action) {
        return FinalPlan.DELETE.equals(action) ? Ui.removeInk : FinalPlan.COMPRESS.equals(action) ? Ui.smallerInk : Ui.keepInk;
    }

    static String icon(String type) {
        switch (type) {
            case "image": return "🖼";
            case "video": return "🎬";
            case "audio": return "🎵";
            case "document": return "📄";
            case "apk": return "📦";
            default: return "🗂";
        }
    }

    /** Solid fill of an action (white text on it): removed orange, smaller purple, kept blue. */
    static int fill(String action) {
        return FinalPlan.DELETE.equals(action) ? Ui.REMOVE : FinalPlan.COMPRESS.equals(action) ? Ui.SMALLER : Ui.KEEP;
    }

    static int iconRes(String type) {
        switch (type) {
            case "image": return com.storageplanner.R.drawable.ic_photo;
            case "video": return com.storageplanner.R.drawable.ic_video;
            case "audio": return com.storageplanner.R.drawable.ic_music;
            case "document": return com.storageplanner.R.drawable.ic_doc;
            case "apk": return com.storageplanner.R.drawable.ic_apps;
            default: return com.storageplanner.R.drawable.ic_folder;
        }
    }

    static int tint(String type) {
        switch (type) {
            case "image": return Ui.purple;
            case "video": return Ui.pink;
            case "audio": return Ui.blue;
            case "document": return Ui.lightBlue;
            case "apk": return Ui.green;
            default: return Ui.amber;
        }
    }

    static String count(int n, String one) { return String.format(Locale.US, "%,d", n) + " " + (n == 1 ? one : one + "s"); }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();
        if (!Session.hasResults()) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.heading(a, "No analysis yet", 18));
            Ui.add(c, Ui.text(a, "Go back and tap Start analysing.", 15, Ui.text2, false), 4);
            c.setFocusable(true);
            Ui.addView(content, c, 8);
            return;
        }
        final List<FinalPlan.Entry> all = PlanStore.entries(a);
        final java.util.Set<String> reviewed = Reviews.set(a, all);
        FinalPlan.Totals t = ReviewPlan.plannedTotals(all, null);
        ReviewPlan.Progress pr = ReviewPlan.progress(all, null, reviewed);
        running = null;
        if (AnalysisState.running) analysing();
        else if (AnalysisRunner.paused(a) != null) paused();
        note();
        FinalPlan.Totals rt = ReviewPlan.reviewedTotals(all, null, reviewed);
        hero(t, rt, pr, all, reviewed);

        Ui.addView(content, Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_folder, "By file type", null, null), 24);
        for (final String type : ReviewPlan.types(all)) {                  // the most to win first
            FinalPlan.Totals whole = FinalPlan.totals(all, type);
            if (whole.files == 0) continue;
            typeRow(type, whole, ReviewPlan.plannedTotals(all, type), ReviewPlan.progress(all, type, reviewed), ReviewPlan.reviewedTotals(all, type, reviewed).freed());
        }
        if (Session.appStats && !Session.result.apps.isEmpty()) {
            int[] ap = Reviews.apps(a);
            LinearLayout c = row(com.storageplanner.R.drawable.ic_apps, Ui.green, "Installed apps", Session.result.apps.size() + " apps · unused apps and caches"
                    + (ap[1] > 0 ? String.format(Locale.US, "\nReviewed %,d of %,d", ap[0], ap[1]) : ""), null);
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ListScreen.apps(a)); } });
        }

        String waiting = LaterScreen.line(a);
        if (waiting != null) {
            LinearLayout c = row(com.storageplanner.R.drawable.ic_history, Ui.lightBlue, "Delete later", waiting, null);
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new LaterScreen(a)); } });
        }

        // the finish line
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(24);
        content.addView(box, bl);
        LinearLayout go;
        if (CleanupRun.open()) {
            go = Ui.pill(a, "See the clean-up", com.storageplanner.R.drawable.ic_broom, true);
            go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { CleanupRun.show(a, false); } });
        } else {
            boolean wait = AnalysisState.running;
            go = Ui.pill(a, wait ? "Finalize when the analysis is done or paused" : "Finalize and clean up · " + Report.size(rt.freed()), com.storageplanner.R.drawable.ic_broom, !wait);
            go.setEnabled(!wait); go.setAlpha(wait ? 0.6f : 1f);
            if (!wait) go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ConfirmScreen(a)); } });
        }
        go.setMinimumHeight(dp(56));
        box.addView(go, new LinearLayout.LayoutParams(-1, -2));
        Ui.add(box, Ui.text(a, "Only files you have reviewed are cleaned up; then they leave this plan. Nothing is deleted until you confirm the next step.", 13, Ui.text2, false), 10);
        LinearLayout reset = Ui.pill(a, "Start over (back to the suggestions)", com.storageplanner.R.drawable.ic_history, false);
        reset.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!CleanupRun.known()) return;                              // read in a moment
                final boolean ends = CleanupRun.open() && !CleanupRun.running();
                new AlertDialog.Builder(a).setTitle("Start over?").setMessage((ends ? CleanupRun.plan.d.ends() + "\n\n" : "") + "Every file goes back to what the analysis suggests, and nothing counts as reviewed. Files you kept in earlier clean-ups are suggested again, and the dates for Delete later are forgotten. No file is changed.")
                        .setPositiveButton("Start over", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) {
                                if (PlanStore.locked()) { a.toast(PlanStore.lockedText()); return; }
                                if (CleanupRun.later(a)) return;
                                CleanupRun.endOpen(a, new Runnable() { public void run() {       // last, so nothing of that clean-up counts as done again
                                    PlanStore.reset(a);
                                    MainActivity.planChanged();
                                } });
                            }
                        }).setNegativeButton("Cancel", null).show();
            }
        });
        Ui.addView(content, reset, 12);
    }

    /** The hero card: what the plan frees, delete / compress / keep, how far the review is, and Continue reviewing. */
    private void hero(FinalPlan.Totals t, FinalPlan.Totals rt, ReviewPlan.Progress pr, final List<FinalPlan.Entry> all, final java.util.Set<String> reviewed) {
        LinearLayout c = Ui.heroCard(a);
        TextView state = Ui.text(a, "YOUR PLAN", 12, Ui.lavender, true);
        state.setLetterSpacing(0.06f);
        LinearLayout top = Ui.row(a);
        top.addView(state, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout find = new LinearLayout(a);
        find.setGravity(android.view.Gravity.CENTER);
        find.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_search, Ui.accent, 22));
        find.setContentDescription("Search your pictures by tag. Double tap to open.");
        find.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new SearchScreen(a)); } });
        Ui.pressable(find);
        top.addView(find, new LinearLayout.LayoutParams(dp(48), dp(40)));
        c.addView(top, new LinearLayout.LayoutParams(-1, -2));
        Ui.add(c, Ui.medium(Ui.text(a, "This plan frees", 14, Ui.text2, false)), 8);
        TextView big = Ui.text(a, Report.size(t.freed()), 40, Ui.text, true);
        big.setMaxLines(1);
        big.setAutoSizeTextTypeUniformWithConfiguration(24, 40, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        c.addView(big, new LinearLayout.LayoutParams(-1, -2));
        Ui.add(c, Ui.text(a, Session.est == null ? "Compressing is an estimate." : Session.est.says(), 13, Ui.text2, false), 2);

        LinearLayout legend = Ui.row(a);
        legend.setGravity(android.view.Gravity.TOP);
        for (String act : FinalPlan.ACTIONS) legend.addView(chip(act, t.count(act), FinalPlan.KEEP.equals(act) ? t.bytes(act) : t.saved(act)), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2); ll.topMargin = dp(14);
        c.addView(legend, ll);

        LinearLayout rv = Ui.row(a);
        rv.addView(Ui.medium(Ui.text(a, "Reviewed " + String.format(Locale.US, "%,d", pr.reviewed) + " of " + String.format(Locale.US, "%,d", pr.planned), 15, Ui.text, true)),
                new LinearLayout.LayoutParams(0, -2, 1));
        rv.addView(Ui.text(a, pr.percent() + "%", 15, Ui.green, true));
        String freesNow = reviewedFrees(rt);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(18);
        c.addView(rv, rl);
        if (freesNow != null) Ui.add(c, Ui.text(a, freesNow, 13, Ui.text2, false), 2);
        BarView bar = Ui.progress(a, pr.planned == 0 ? 0f : pr.reviewed / (float) pr.planned, Ui.gradGreen);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(8);
        c.addView(bar, bl);

        final String[] first = ReviewPlan.firstOpen(all, reviewed, Reviews.keyer());
        LinearLayout cont = Ui.pill(a, first == null ? (pr.planned == 0 ? "Nothing to review" : "All reviewed") : "Continue reviewing",
                first == null ? com.storageplanner.R.drawable.ic_check_circle : 0, first != null ? com.storageplanner.R.drawable.ic_arrow_right : 0, first != null);
        cont.setMinimumHeight(dp(52));
        if (first != null) cont.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new SectionScreen(a, first[0], first[1])); } });
        else { cont.setEnabled(false); cont.setAlpha(0.7f); }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(14);
        c.addView(cont, cl);
        c.setContentDescription("This plan frees " + Report.size(t.freed()) + ". " + count(t.count(FinalPlan.DELETE), "file") + " to delete, "
                + count(t.count(FinalPlan.COMPRESS), "file") + " to compress, " + count(t.count(FinalPlan.KEEP), "file") + " you keep. Reviewed "
                + pr.reviewed + " of " + pr.planned + "." + (freesNow == null ? "" : " " + freesNow + "."));
        Ui.addView(content, c, content.getChildCount() == 0 ? 0 : 12);
    }

    /** "Reviewed so far frees 2.1 GB: 1.8 GB deleted, about 0.3 GB made smaller"; null when it frees nothing. */
    static String reviewedFrees(FinalPlan.Totals rt) {
        long del = rt.saved(FinalPlan.DELETE), small = rt.saved(FinalPlan.COMPRESS);
        if (del + small <= 0) return null;
        return "Reviewed so far frees " + Report.size(del + small) + (small <= 0 ? ", deleted" : del <= 0 ? ", made smaller (estimate)"
                : ": " + Report.size(del) + " deleted, about " + Report.size(small) + " made smaller");
    }

    /** While the analysis runs: which results this plan is made from, how far it is, the newest results, and Pause. */
    private void analysing() {
        LinearLayout c = Ui.card(a);
        c.addView(Ui.text(a, AnalysisState.planAt > 0 ? "The analysis goes on while you review" : "This is your last plan; a new analysis is running", 15, Ui.text, true));
        running = Ui.add(c, Ui.text(a, "", 13, Ui.text2, false), 2);
        progress();
        LinearLayout r = Ui.row(a);
        LinearLayout newest = Ui.pill(a, AnalysisState.wantPlan ? "Getting them…" : "Show newest results", com.storageplanner.R.drawable.ic_history, true);
        newest.setEnabled(!AnalysisState.wantPlan && !AnalysisState.cancelled); newest.setAlpha(newest.isEnabled() ? 1f : 0.6f);
        newest.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.askSoFar(false); refresh(); } });
        LinearLayout pause = pauseButton(a, new Runnable() { public void run() { refresh(); } });
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1); l1.rightMargin = dp(10);
        r.addView(newest, l1);
        r.addView(pause, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.addView(c, r, 12);
        content.addView(c, new LinearLayout.LayoutParams(-1, -2));
    }

    /** From MainActivity while the analysis runs: only the line changes, so a tap in progress is not dropped. */
    void progress() {
        if (running == null || !AnalysisState.running) return;
        int d = AnalysisState.filesDone, n = AnalysisState.filesTotal;
        running.setText((AnalysisState.cancelled ? "Pausing…" : n > 0 ? String.format(Locale.US, "%,d of %,d files analysed", d, n) : "Listing your files")
                + (AnalysisState.planAt > 0 ? " · this plan holds what was found by " + android.text.format.DateFormat.getTimeFormat(a).format(new java.util.Date(AnalysisState.planAt)) : ""));
    }

    private void paused() {
        LinearLayout c = Ui.card(a);
        c.addView(Ui.text(a, AnalysisRunner.pausedLine(a), 15, Ui.text, true));
        Ui.addView(c, resumeButton(a), 12);
        content.addView(c, new LinearLayout.LayoutParams(-1, -2));
    }

    static LinearLayout pauseButton(final MainActivity a, final Runnable after) {
        LinearLayout b = Ui.pill(a, AnalysisState.cancelled ? "Pausing…" : "Pause", com.storageplanner.R.drawable.ic_pause, false);
        b.setEnabled(!AnalysisState.cancelled); b.setAlpha(AnalysisState.cancelled ? 0.5f : 1f);
        b.setContentDescription("Pause the analysis");
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            AnalysisState.cancelled = true;
            v.announceForAccessibility("Pausing");
            after.run();
        } });
        return b;
    }

    static LinearLayout resumeButton(final MainActivity a) {
        LinearLayout b = Ui.pill(a, "Resume analysing", com.storageplanner.R.drawable.ic_play, true);
        b.setMinimumHeight(Ui.dp(a, 52));
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.carryOn(); } });
        return b;
    }

    /** Once after the update from 4.6.1: why fewer files count as reviewed. */
    private void note() {
        String n = Reviews.note(a);
        if (n != null) Ui.addView(content, Ui.tip(a, n, new Runnable() { public void run() { Reviews.dismissNote(a); refresh(); } }), content.getChildCount() == 0 ? 0 : 12);
    }

    /** "● Delete / 1,203 / 4.1 GB". */
    private LinearLayout chip(String action, int n, long bytes) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = Ui.row(a);
        head.addView(Ui.actionIconView(a, action, 16));
        TextView w = Ui.text(a, FinalPlan.KEEP.equals(action) ? "you keep" : FinalPlan.actionLabel(action).toLowerCase(Locale.ROOT), 13, Ui.text2, false);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2); wl.leftMargin = dp(6);
        head.addView(w, wl);
        l.addView(head);
        l.addView(Ui.text(a, String.format(Locale.US, "%,d", n), 18, Ui.text, true));
        l.addView(Ui.text(a, Report.size(bytes), 12, Ui.actionInk(action), false));
        return l;
    }

    static String noun(String type) {
        switch (type) {
            case "image": return "photos and images";
            case "video": return "videos";
            case "audio": return "music";
            case "document": return "documents";
            case "apk": return "app installers";
            default: return "other files";
        }
    }

    /** A type card: what is planned ("4 to delete · 12 MB"), then the type's total, then how far the review is and what that frees. */
    private void typeRow(final String type, FinalPlan.Totals whole, FinalPlan.Totals planned, ReviewPlan.Progress pr, long frees) {
        LinearLayout c = Ui.card(a);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout top = Ui.row(a);
        top.addView(Ui.iconTile(a, iconRes(type), tint(type), 48));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, FinalPlan.typeLabel(type), 16, Ui.text, true));
        StringBuilder spoken = new StringBuilder(FinalPlan.typeLabel(type));
        for (String act : FinalPlan.ACTIONS) {
            int n = planned.count(act);
            if (n == 0) continue;
            String s = FinalPlan.KEEP.equals(act) ? String.format(Locale.US, "%,d", n) + " you keep"
                    : String.format(Locale.US, "%,d", n) + " to " + act + " · " + Report.size(planned.bytes(act));
            LinearLayout line = Ui.row(a);
            line.addView(Ui.actionIconView(a, act, 14));
            TextView tv = Ui.text(a, s, 13, Ui.actionInk(act), true);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2); tl.leftMargin = dp(6);
            line.addView(tv, tl);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2); ll.topMargin = dp(3);
            mid.addView(line, ll);
            spoken.append(", ").append(s);
        }
        if (planned.files == 0) { mid.addView(Ui.text(a, "Nothing planned", 13, Ui.text2, false)); spoken.append(", nothing planned"); }
        String all = Report.size(whole.size) + " of " + noun(type) + " in all";
        mid.addView(Ui.text(a, all, 12, Ui.text2, false));
        spoken.append(", ").append(all);
        if (pr.planned > 0) {
            String r = pr.done() ? "All reviewed" : String.format(Locale.US, "%,d of %,d reviewed · %d%%", pr.reviewed, pr.planned, pr.percent());
            if (frees > 0) r += " · frees " + Report.size(frees);
            mid.addView(Ui.text(a, r, 12, pr.done() ? Ui.green : Ui.text2, pr.done()));
            spoken.append(", ").append(r);
        }
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(14);
        top.addView(mid, ml);
        if (pr.done()) top.addView(Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 30));
        top.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_chevron_right, Ui.text2, 22));
        c.addView(top);
        c.setContentDescription(spoken + ". Double tap to open.");
        c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new TypeScreen(a, type)); } });
        Ui.pressable(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(12);
        content.addView(c, lp);
    }

    /** A tappable card: icon tile, title, subtitle, chevron. */
    private LinearLayout row(int iconRes, int tint, String title, String sub, FinalPlan.Totals tt) {
        LinearLayout c = Ui.card(a);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout top = Ui.row(a);
        top.addView(Ui.iconTile(a, iconRes, tint, 48));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, title, 16, Ui.text, true));
        mid.addView(Ui.text(a, sub, 13, Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(14);
        top.addView(mid, ml);
        top.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_chevron_right, Ui.text2, 22));
        c.addView(top);
        c.setContentDescription(title + ", " + sub + ". Double tap to open.");
        Ui.pressable(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(12);
        content.addView(c, lp);
        return c;
    }
}
