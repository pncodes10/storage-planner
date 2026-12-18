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
 * planned files you have reviewed (with a Continue button that opens the first section not fully reviewed), a card for
 * each file type that leads with the planned figures, and Finalize and clean up at the bottom.
 */
public final class PlanScreen extends Screen {
    private LinearLayout content;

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
        PlanStore.relearn(a);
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
        long fin = PlanStore.finalized(a);
        hero(t, pr, fin, all, reviewed);

        Ui.addView(content, Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_folder, "By file type", null, null), 24);
        for (final String type : FinalPlan.TYPES) {
            FinalPlan.Totals whole = FinalPlan.totals(all, type);
            if (whole.files == 0) continue;
            typeRow(type, whole, ReviewPlan.plannedTotals(all, type), ReviewPlan.progress(all, type, reviewed));
        }
        if (Session.appStats && !Session.result.apps.isEmpty()) {
            LinearLayout c = row(com.storageplanner.R.drawable.ic_apps, Ui.green, "Installed apps", Session.result.apps.size() + " apps · unused apps and caches", null);
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ListScreen.apps(a)); } });
        }

        // the finish line
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(24);
        content.addView(box, bl);
        LinearLayout go;
        if (CleanupRun.busy()) {
            go = Ui.pill(a, "See the clean-up", com.storageplanner.R.drawable.ic_broom, true);
            go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new CleaningScreen(a)); } });
        } else {
            go = Ui.pill(a, "Finalize and clean up · " + Report.size(t.freed()), com.storageplanner.R.drawable.ic_broom, true);
            go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ConfirmScreen(a)); } });
        }
        go.setMinimumHeight(dp(56));
        box.addView(go, new LinearLayout.LayoutParams(-1, -2));
        Ui.add(box, Ui.text(a, "Only files you have reviewed are cleaned up. Nothing is deleted until you confirm the next step.", 13, Ui.text2, false), 10);
        if (fin != 0) {
            LinearLayout edit = Ui.pill(a, "Edit plan (finalized " + Ui.date(fin) + ")", com.storageplanner.R.drawable.ic_rules, false);
            edit.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { PlanStore.setFinalized(a, false); refresh(); a.toast("The plan is a draft again: change anything you like."); }
            });
            Ui.addView(box, edit, 10);
        }
        LinearLayout reset = Ui.pill(a, "Start over (back to the suggestions)", com.storageplanner.R.drawable.ic_history, false);
        reset.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(a).setTitle("Start over?").setMessage("Every file goes back to what the analysis suggests, and the plan becomes a draft.")
                        .setPositiveButton("Start over", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { PlanStore.reset(a); refresh(); }
                        }).setNegativeButton("Cancel", null).show();
            }
        });
        Ui.addView(content, reset, 12);
    }

    /** The hero card: what the plan frees, delete / compress / keep, how far the review is, and Continue reviewing. */
    private void hero(FinalPlan.Totals t, ReviewPlan.Progress pr, long fin, final List<FinalPlan.Entry> all, final java.util.Set<String> reviewed) {
        LinearLayout c = Ui.heroCard(a);
        TextView state = Ui.text(a, fin == 0 ? "DRAFT" : "FINALIZED · " + Ui.date(fin) + (pr.done() || pr.planned == 0 ? "" : " · " + String.format(Locale.US, "%,d", pr.reviewed) + " of " + String.format(Locale.US, "%,d", pr.planned) + " reviewed"), 12, fin == 0 ? Ui.lavender : Ui.green, true);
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
        Ui.add(c, Ui.text(a, "Compressing is an estimate.", 13, Ui.text2, false), 2);

        LinearLayout legend = Ui.row(a);
        legend.setGravity(android.view.Gravity.TOP);
        for (String act : FinalPlan.ACTIONS) legend.addView(chip(act, t.count(act), FinalPlan.KEEP.equals(act) ? t.bytes(act) : t.saved(act)), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2); ll.topMargin = dp(14);
        c.addView(legend, ll);

        LinearLayout rv = Ui.row(a);
        rv.addView(Ui.medium(Ui.text(a, "Reviewed " + String.format(Locale.US, "%,d", pr.reviewed) + " of " + String.format(Locale.US, "%,d", pr.planned), 15, Ui.text, true)),
                new LinearLayout.LayoutParams(0, -2, 1));
        rv.addView(Ui.text(a, pr.percent() + "%", 15, Ui.green, true));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(18);
        c.addView(rv, rl);
        BarView bar = Ui.progress(a, pr.planned == 0 ? 0f : pr.reviewed / (float) pr.planned, Ui.gradGreen);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(8);
        c.addView(bar, bl);

        final String[] first = ReviewPlan.firstOpen(all, reviewed);
        LinearLayout cont = Ui.pill(a, first == null ? (pr.planned == 0 ? "Nothing to review" : "All reviewed") : "Continue reviewing",
                first == null ? com.storageplanner.R.drawable.ic_check_circle : 0, first != null ? com.storageplanner.R.drawable.ic_arrow_right : 0, first != null);
        cont.setMinimumHeight(dp(52));
        if (first != null) cont.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new SectionScreen(a, first[0], first[1])); } });
        else { cont.setEnabled(false); cont.setAlpha(0.7f); }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(14);
        c.addView(cont, cl);
        c.setContentDescription("This plan frees " + Report.size(t.freed()) + ". " + count(t.count(FinalPlan.DELETE), "file") + " to delete, "
                + count(t.count(FinalPlan.COMPRESS), "file") + " to compress, " + count(t.count(FinalPlan.KEEP), "file") + " you keep. Reviewed "
                + pr.reviewed + " of " + pr.planned + ".");
        content.addView(c, new LinearLayout.LayoutParams(-1, -2));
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

    /** A type card: leads with what is planned ("4 to delete · frees 12 MB"), then the type's total, then how far the review is. */
    private void typeRow(final String type, FinalPlan.Totals whole, FinalPlan.Totals planned, ReviewPlan.Progress pr) {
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
                    : String.format(Locale.US, "%,d", n) + " to " + act + " · frees " + (FinalPlan.COMPRESS.equals(act) ? "about " : "") + Report.size(planned.saved(act));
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
