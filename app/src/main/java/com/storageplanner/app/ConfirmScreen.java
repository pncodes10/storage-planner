package com.storageplanner.app;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.R;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;

import java.util.List;

/**
 * The last step: what the clean-up does, in a few lines, that removed files (and the originals of files made smaller) go
 * to the Recycle bin for 30 days, and one button that starts it (CleanupRun). Nothing is changed before this screen. Only
 * reviewed files are counted. A tap on what is deleted or made smaller lists those files (ActingScreen). Apps are listed
 * apart: the app cannot remove them, so they are in no total and stay as they are.
 */
public final class ConfirmScreen extends Screen {
    private LinearLayout content;

    public ConfirmScreen(MainActivity a) { super(a); }

    public String title() { return "Clean up"; }

    @Override public String descriptor() { return "confirm"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(28));
        sv.addView(content);
        refresh();
        return sv;
    }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();
        // only the files you have reviewed (scrolled past on their pile's page) are cleaned up
        List<FinalPlan.Entry> all = PlanStore.entries(a);
        final com.storageplanner.core.ReviewPlan.Finalization fz = com.storageplanner.core.ReviewPlan.finalization(all, Reviews.set(a, all));
        final String shown = fz.files();
        FinalPlan.Totals t = FinalPlan.totals(fz.acting, null), whole = com.storageplanner.core.ReviewPlan.plannedTotals(all, null);
        int unreviewed = whole.count(FinalPlan.DELETE) + whole.count(FinalPlan.COMPRESS) - t.count(FinalPlan.DELETE) - t.count(FinalPlan.COMPRESS);
        long[] apps = Reviews.unusedApps(a);
        long total = t.freed();
        LinearLayout hero = Ui.heroCard(a);
        LinearLayout hr = Ui.row(a);
        hr.addView(Ui.icon(a, R.drawable.ic_broom, Ui.lightBlue, 44));
        LinearLayout ht = new LinearLayout(a);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.addView(Ui.medium(Ui.text(a, "Ready to free up", 14, Ui.text2, false)));
        TextView big = Ui.heading(a, Report.size(total), 36);
        big.setContentDescription("Ready to free up " + Report.size(total));
        ht.addView(big);
        LinearLayout.LayoutParams htl = new LinearLayout.LayoutParams(0, -2, 1); htl.leftMargin = dp(16);
        hr.addView(ht, htl);
        hero.addView(hr);
        hero.setFocusable(true);
        hero.setContentDescription("Ready to free up " + Report.size(total));
        content.addView(hero, new LinearLayout.LayoutParams(-1, -2));

        TextView scope = Ui.medium(Ui.text(a, fz.canFinalize() ? fz.summary() + (fz.unreviewed.isEmpty() ? "" : fz.unreviewed.size() == 1 ? ". The other file stays in the plan as it is." : ". The other " + Piles.count(fz.unreviewed.size(), "file") + " stay in the plan as they are.")
                : "You have not reviewed any file yet, so there is nothing to finalize. Open a section and scroll through its files first.", 14, Ui.text2, false));
        scope.setContentDescription(scope.getText().toString());
        Ui.addView(content, scope, 12);

        LinearLayout box = Ui.card(a);
        int lines = 0;
        if (t.count(FinalPlan.DELETE) > 0) {
            files(line(box, Ui.actionIcon(FinalPlan.DELETE), Ui.actionInk(FinalPlan.DELETE), Piles.count(t.count(FinalPlan.DELETE), "file"),
                    (t.count(FinalPlan.DELETE) == 1 ? "goes" : "go") + " to the Recycle bin", Report.size(t.saved(FinalPlan.DELETE)), lines++ > 0), FinalPlan.DELETE);
        }
        if (t.count(FinalPlan.COMPRESS) > 0)
            files(line(box, Ui.actionIcon(FinalPlan.COMPRESS), Ui.actionInk(FinalPlan.COMPRESS), Piles.count(t.count(FinalPlan.COMPRESS), "file") + " to make smaller",
                    "a checked copy is saved next to each, named …" + CleanupRun.SUFFIX + "; the original goes to the Recycle bin",
                    "about " + Report.size(t.saved(FinalPlan.COMPRESS)), lines++ > 0), FinalPlan.COMPRESS);
        if (!fz.kept.isEmpty())
            line(box, Ui.actionIcon(FinalPlan.KEEP), Ui.actionInk(FinalPlan.KEEP), Piles.count(fz.kept.size(), "file") + " you keep",
                    "stay as they are, leave the plan and are not suggested again", "", lines++ > 0);
        String waiting = LaterScreen.line(a);
        if (waiting != null) {
            View r = line(box, R.drawable.ic_history, Ui.lightBlue, "Delete later: " + waiting, "left alone until their day, not counted above", "", lines++ > 0);
            r.setClickable(true);
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new LaterScreen(a)); } });
        }
        if (unreviewed > 0)
            line(box, R.drawable.ic_history, Ui.text2, Piles.count(unreviewed, "file") + " not reviewed yet",
                    "left as they are: scroll through their section first", Report.size(whole.freed() - t.freed()), lines++ > 0);
        if (apps[0] > 0) {
            View r = line(box, R.drawable.ic_apps, Ui.removeInk, Piles.count((int) apps[0], "app"), "by hand, not counted above: open the Apps list to archive or uninstall them", Report.size(apps[1]), lines++ > 0);
            r.setClickable(true);
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ListScreen.apps(a)); } });
        }
        if (lines == 0) Ui.add(box, Ui.text(a, "Nothing is set to be removed.", 15, Ui.text, false), 0);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(14);
        content.addView(box, bl);

        boolean bin = TrashAction.supported();
        LinearLayout note = Ui.row(a);
        note.setBackground(Ui.bordered(a, Ui.keepTint, Ui.alpha(Ui.keepInk, 0x55), 20));
        note.setPadding(dp(14), dp(12), dp(14), dp(12));
        note.addView(Ui.icon(a, R.drawable.ic_info, Ui.keepInk, 24));
        TextView noteText = Ui.text(a, bin ? "Files go to the Recycle bin first. You can bring them back for 30 days. The app asks you once more before anything moves. "
                + "Afterwards, History tells you what happened to any file."
                : TrashAction.why(), 14, Ui.text, false);
        LinearLayout.LayoutParams ntl = new LinearLayout.LayoutParams(0, -2, 1); ntl.leftMargin = dp(12);
        note.addView(noteText, ntl);
        note.setFocusable(true);
        Ui.addView(content, note, 14);

        final boolean analysing = AnalysisState.running;
        final boolean open = CleanupRun.open();                      // one that runs or waits comes first
        if (open) Ui.add(content, Ui.text(a, "This is your plan as it is now. The clean-up that " + (CleanupRun.running() ? "is running" : "waits") + " has its own list.", 14, Ui.text2, false), 14);
        boolean can = open || !analysing && fz.canFinalize();
        LinearLayout go = Ui.pill(a, open ? "See the clean-up" : analysing ? "Pause the analysis first" : bin && !fz.acting.isEmpty() ? "Clean up now" : "Finish", R.drawable.ic_broom, true);
        go.setMinimumHeight(dp(56));
        go.setBackground(Ui.round(can ? Ui.REMOVE : Ui.surface2, dp(28)));
        Ui.pressable(go);
        for (int i = 0; i < go.getChildCount(); i++) {
            View ch = go.getChildAt(i);
            int ink = can ? 0xFFFFFFFF : Ui.text2;
            if (ch instanceof TextView) ((TextView) ch).setTextColor(ink);
            else if (ch instanceof android.widget.ImageView) ((android.widget.ImageView) ch).setImageTintList(android.content.res.ColorStateList.valueOf(ink));
        }
        go.setEnabled(can);
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (CleanupRun.open()) { CleanupRun.show(a, false); return; }
                if (!fz.canFinalize()) { a.toast("Review some files first: only reviewed files are finalized."); return; }
                // the files again, as they are now: a rule, a notification or a new plan may have come since this page was drawn
                List<FinalPlan.Entry> all = PlanStore.entries(a);
                com.storageplanner.core.ReviewPlan.Finalization now = com.storageplanner.core.ReviewPlan.finalization(all, Reviews.set(a, all));
                if (!now.files().equals(shown)) { refresh(); a.toast("Your plan has changed. Look at the numbers again, then tap Clean up now."); return; }
                CleanupRun.start(a, now);
            }
        });
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2); gl.topMargin = dp(22);
        content.addView(go, gl);
        LinearLayout back = Ui.pill(a, "Look again first", R.drawable.ic_back, false);
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.onBackPressed(); } });
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(-1, -2); kl.topMargin = dp(10);
        content.addView(back, kl);
    }

    /** A tap on the line shows its files. */
    private void files(View line, final String action) {
        LinearLayout r = (LinearLayout) line;
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(20), dp(20)); al.leftMargin = dp(8);
        r.addView(Ui.icon(a, R.drawable.ic_arrow_right, Ui.text2, 20), al);
        r.setContentDescription(r.getContentDescription() + ". Double tap to see which.");
        r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ActingScreen.ofPlan(a, action)); } });
        Ui.pressable(r);
    }

    private View line(LinearLayout box, int icon, int color, String what, String how, String size, boolean divider) {
        if (divider) box.addView(Ui.divider(a));
        LinearLayout r = Ui.row(a);
        r.setPadding(0, dp(10), 0, dp(10));
        r.setMinimumHeight(dp(60));
        r.addView(Ui.iconTile(a, icon, color, 44));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, what, 15, Ui.text, true));
        mid.addView(Ui.text(a, how, 13, Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12); ml.rightMargin = dp(8);
        r.addView(mid, ml);
        r.addView(Ui.text(a, size, 15, Ui.lightBlue, true));
        r.setContentDescription(what + ", " + how + ", " + size);
        r.setFocusable(true);
        box.addView(r);
        return r;
    }
}
