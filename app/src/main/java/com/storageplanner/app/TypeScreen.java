package com.storageplanner.app;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Report;
import com.storageplanner.core.ReviewPlan;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One file type of the review: its planned counts (delete / compress / keep) and how far you are, then one card for each
 * section (exact copies, shots of the same moment, blurry...) with a tick once every planned file in it is reviewed.
 * "Everything else, kept" at the bottom lists the files nothing is planned for.
 */
public final class TypeScreen extends Screen {
    private final String type;
    private LinearLayout content;

    public TypeScreen(MainActivity a, String type) { super(a); this.type = type; }

    public String title() { return FinalPlan.typeLabel(type); }

    @Override public String descriptor() { return "plantype:" + type + ":"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(content);
        refresh();
        return sv;
    }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();
        if (!Session.hasResults()) { content.addView(Ui.text(a, "No analysis yet.", 15, Ui.text2, false)); return; }
        final List<FinalPlan.Entry> all = PlanStore.entries(a);
        final Set<String> reviewed = Reviews.set(a, all);
        FinalPlan.Totals t = ReviewPlan.plannedTotals(all, type);
        ReviewPlan.Progress pr = ReviewPlan.progress(all, type, reviewed);

        LinearLayout hero = Ui.card(a);
        LinearLayout counts = Ui.row(a);
        for (String act : FinalPlan.ACTIONS) {
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout h = Ui.row(a);
            h.addView(Ui.actionIconView(a, act, 16));
            TextView w = Ui.text(a, FinalPlan.KEEP.equals(act) ? "keep" : act, 13, Ui.text2, false);
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2); wl.leftMargin = dp(6);
            h.addView(w, wl);
            col.addView(h);
            col.addView(Ui.text(a, String.format(Locale.US, "%,d", t.count(act)), 20, Ui.text, true));
            col.addView(Ui.text(a, Report.size(t.bytes(act)), 12, Ui.actionInk(act), false));
            counts.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        }
        hero.addView(counts);
        LinearLayout rv = Ui.row(a);
        rv.addView(Ui.text(a, "Reviewed " + String.format(Locale.US, "%,d of %,d", pr.reviewed, pr.planned), 15, Ui.text, true), new LinearLayout.LayoutParams(0, -2, 1));
        rv.addView(Ui.text(a, pr.percent() + "%", 15, Ui.green, true));
        Ui.addView(hero, rv, 16);
        String freesNow = PlanScreen.reviewedFrees(ReviewPlan.reviewedTotals(all, type, reviewed));
        if (freesNow != null) Ui.add(hero, Ui.text(a, freesNow, 13, Ui.text2, false), 2);
        Ui.addView(hero, Ui.progress(a, pr.planned == 0 ? 0f : pr.reviewed / (float) pr.planned, Ui.gradGreen), 8);
        final String open = ReviewPlan.firstOpenSection(all, type, reviewed, Reviews.keyer());
        if (open != null) {
            LinearLayout cont = Ui.pill(a, "Continue reviewing", 0, com.storageplanner.R.drawable.ic_arrow_right, true);
            cont.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new SectionScreen(a, type, open)); } });
            Ui.addView(hero, cont, 14);
        }
        hero.setContentDescription(FinalPlan.typeLabel(type) + ": " + t.count(FinalPlan.DELETE) + " to delete, " + t.count(FinalPlan.COMPRESS)
                + " to compress, " + t.count(FinalPlan.KEEP) + " you keep. Reviewed " + pr.reviewed + " of " + pr.planned + ".");
        content.addView(hero, new LinearLayout.LayoutParams(-1, -2));

        Ui.addView(content, Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_folder, "Sections", null, null), 22);
        List<ReviewPlan.Section> secs = ReviewPlan.sections(all, type, Reviews.keyer());
        if (secs.isEmpty()) Ui.add(content, Ui.text(a, "The analysis suggests nothing for " + FinalPlan.typeLabel(type).toLowerCase(Locale.ROOT) + ".", 14, Ui.text2, false), 8);
        for (final ReviewPlan.Section s : secs) sectionCard(s, s.progress(reviewed), s.freed(reviewed));
        List<FinalPlan.Entry> rest = ReviewPlan.rest(all, type);
        if (!rest.isEmpty()) {
            long b = 0; for (FinalPlan.Entry e : rest) b += e.file.size;
            String sub = com.storageplanner.core.Piles.count(rest.size(), "file") + " · " + Report.size(b) + " · " + ReviewPlan.sectionHint(ReviewPlan.REST);
            LinearLayout c = Ui.listRow(a, Ui.actionIcon(FinalPlan.KEEP), Ui.actionInk(FinalPlan.KEEP), ReviewPlan.sectionTitle(ReviewPlan.REST), sub, null,
                    new View.OnClickListener() { public void onClick(View v) { a.push(new SectionScreen(a, type, ReviewPlan.REST)); } });
            Ui.addView(content, c, 12);
        }
    }

    private void sectionCard(final ReviewPlan.Section s, ReviewPlan.Progress pr, long frees) {
        String act = s.action();
        int n = s.files.size();
        String what;
        if (ReviewPlan.copySection(s.id)) {
            int groups = ReviewPlan.groups(s.files, Reviews.keyer()).size();
            what = String.format(Locale.US, "%,d in %,d %s", n, groups, groups == 1 ? "group" : "groups");
        } else what = String.format(Locale.US, "%,d", n);
        String sub = what + " · " + act + " · " + Report.size(s.bytes);
        String done = (pr.done() ? "All reviewed" : pr.percent() + "% reviewed") + " · frees " + Report.size(frees);      // only what you reviewed frees anything
        LinearLayout c = Ui.card(a);
        c.setPadding(dp(12), dp(12), dp(14), dp(12));
        LinearLayout top = Ui.row(a);
        top.addView(Ui.iconTile(a, Ui.actionIcon(act), Ui.actionInk(act), 44));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, s.title, 16, Ui.text, true));
        mid.addView(Ui.text(a, sub, 13, Ui.text2, false));
        mid.addView(Ui.text(a, done, 12, pr.done() ? Ui.green : Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
        top.addView(mid, ml);
        if (pr.done()) top.addView(Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 30));
        top.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_chevron_right, Ui.text2, 22));
        c.addView(top);
        c.setContentDescription(s.title + ", " + sub + ", " + done.replace(" · ", ", ") + ". Double tap to open.");
        c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new SectionScreen(a, type, s.id)); } });
        Ui.pressable(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10);
        content.addView(c, lp);
    }
}
