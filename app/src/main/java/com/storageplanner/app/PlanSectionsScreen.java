package com.storageplanner.app;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.PlanSections;
import com.storageplanner.core.Report;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * One file type of your plan, as a short list of cards: one card per reason (duplicates, similar shots, smaller
 * photos...), with a few thumbnails and what is decided. Tap a card to review only that reason's files
 * ({@link PlanSectionScreen}). The files you keep are the last card.
 */
public final class PlanSectionsScreen extends Screen {
    private final String type;
    private LinearLayout content;

    public PlanSectionsScreen(MainActivity a, String type) {
        super(a);
        this.type = type;
    }

    public String title() { return FinalPlan.typeLabel(type); }

    @Override public String descriptor() { return "plansections:" + type; }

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
        List<FinalPlan.Entry> all = PlanStore.entries(a);
        FinalPlan.Totals t = FinalPlan.totals(all, type);
        List<PlanSections.Section> secs = PlanSections.sections(all, type);
        int reviewed = 0;
        PlanSections.Section next = null;
        for (PlanSections.Section s : secs) {
            if (PlanStore.reviewed(a, type, s.key)) reviewed++;
            else if (next == null) next = s;
        }
        hero(t, secs, reviewed, next);

        View banner = PlanSectionScreen.lockBanner(a, new Runnable() { public void run() { PlanStore.setFinalized(a, false); refresh(); } });
        if (banner != null) {
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(12);
            content.addView(banner, bl);
        }

        if (secs.isEmpty()) {
            Ui.add(content, Ui.text(a, "Nothing suggested for " + FinalPlan.typeLabel(type).toLowerCase(Locale.ROOT) + ".", 15, Ui.text2, false), 20);
        }
        String band = null;
        for (PlanSections.Section s : secs) {
            if (!s.band.equals(band)) {
                band = s.band;
                Ui.add(content, Ui.sectionLabel(a, PlanSections.bandTitle(band)), 22);
            }
            card(s);
        }
        if (t.count(FinalPlan.KEEP) > 0) {
            Ui.add(content, Ui.sectionLabel(a, "Not changing"), 22);
            keptCard(t);
        }
    }

    private void hero(FinalPlan.Totals t, List<PlanSections.Section> secs, int reviewed, final PlanSections.Section next) {
        LinearLayout c = Ui.card(a);
        c.addView(Ui.text(a, PlanScreen.count(t.files, "file") + " · " + Report.size(t.size), 13, Ui.text2, false));
        c.addView(Ui.text(a, "You can free " + Report.size(t.freed()) + " here", 20, Ui.text, true));
        String prog = secs.isEmpty() ? "" : reviewed + " of " + secs.size() + " reviewed";
        if (!secs.isEmpty()) {
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2); pl.topMargin = dp(12);
            BarView bar = Ui.progress(a, reviewed / (float) secs.size(), Ui.gradGreen);
            bar.setTrack(Ui.alpha(Ui.text2, 0x55));
            c.addView(bar, pl);
            Ui.add(c, Ui.text(a, prog, 13, Ui.text2, false), 6);
            LinearLayout pill;
            if (next == null) {
                pill = Ui.pill(a, "All reviewed", com.storageplanner.R.drawable.ic_check_circle, false);
            } else {
                pill = Ui.pill(a, "Review next: " + PlanSections.title(next.key), 0, com.storageplanner.R.drawable.ic_arrow_right, true);
                pill.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { open(next.key); } });
            }
            Ui.addView(c, pill, 12);
        }
        c.setContentDescription("You can free " + Report.size(t.freed()) + " here. " + prog);
        c.setFocusable(true);
        content.addView(c, new LinearLayout.LayoutParams(-1, -2));
    }

    private void open(String key) { a.push(new PlanSectionScreen(a, type, key)); }

    private void card(final PlanSections.Section s) {
        boolean reviewed = PlanStore.reviewed(a, type, s.key);
        LinearLayout c = Ui.card(a);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout top = Ui.row(a);
        TextView title = Ui.text(a, PlanSections.title(s.key), 16, Ui.text, true);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (reviewed) {
            ImageView ck = Ui.icon(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 20);
            ((LinearLayout.LayoutParams) ck.getLayoutParams()).rightMargin = dp(6);
            top.addView(ck);
        }
        top.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_chevron_right, Ui.text2, 22));
        c.addView(top);
        String blurb = PlanSections.blurb(s.key);
        if (!blurb.isEmpty()) {
            TextView b = Ui.text(a, blurb, 13, Ui.text2, false);
            b.setMaxLines(2);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            Ui.add(c, b, 2);
        }
        // the four biggest files
        Collections.sort(s.entries, new Comparator<FinalPlan.Entry>() {
            public int compare(FinalPlan.Entry x, FinalPlan.Entry y) { return Long.compare(y.file.size, x.file.size); }
        });
        c.addView(strip(s.entries), stripParams());
        int n = s.entries.size();
        boolean delete = FinalPlan.DELETE.equals(s.action);
        String decision;
        int color;
        if (s.done == n) { decision = delete ? "all deleted" : "all compressed"; color = PlanScreen.color(s.action); }
        else if (s.done == 0) { decision = "all kept"; color = Ui.keepInk; }
        else { decision = s.done + " of " + n + (delete ? " deleted" : " compressed"); color = Ui.amber; }
        String noun = PlanSections.noun(type);
        String line = PlanScreen.count(n, noun) + " · " + Report.size(s.bytes) + " · ";
        TextView sum = Ui.text(a, line + decision, 13, Ui.text2, false);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(10);
        // colour only the decision
        android.text.SpannableString sp = new android.text.SpannableString(line + decision);
        sp.setSpan(new android.text.style.ForegroundColorSpan(color), line.length(), sp.length(), 0);
        sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), line.length(), sp.length(), 0);
        sum.setText(sp);
        c.addView(sum, sl);
        c.setContentDescription(PlanSections.title(s.key) + ", " + PlanScreen.count(n, noun) + ", " + Report.size(s.bytes) + ", " + decision
                + (reviewed ? ", reviewed" : "") + ". Double tap to open.");
        Ui.pressable(c);
        c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { open(s.key); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10);
        content.addView(c, lp);
    }

    private LinearLayout.LayoutParams stripParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        return lp;
    }

    /** Up to four small previews (an icon tile for files that have no picture). */
    private View strip(List<FinalPlan.Entry> l) {
        LinearLayout row = Ui.row(a);
        int s = dp(56);
        for (int i = 0; i < Math.min(4, l.size()); i++) {
            FileItem f = l.get(i).file;
            int kind = FileKind.of(f);
            View v;
            if ((kind == FileKind.IMAGE || kind == FileKind.VIDEO) && Thumbs.canPreview(f)) {
                FrameLayout fl = new FrameLayout(a);
                fl.setBackground(Ui.round(Ui.surface2, dp(10)));
                fl.setClipToOutline(true);
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                fl.addView(iv, new FrameLayout.LayoutParams(-1, -1));
                Thumbs.load(iv, f, s);
                v = fl;
            } else {
                v = Ui.iconTile(a, PlanScreen.iconRes(type), PlanScreen.tint(type), 56);
            }
            v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
            lp.rightMargin = dp(6);
            row.addView(v, lp);
        }
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        return row;
    }

    private void keptCard(FinalPlan.Totals t) {
        LinearLayout c = Ui.card(a);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout top = Ui.row(a);
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, "Kept files", 16, Ui.text, true));
        String sub = PlanScreen.count(t.count(FinalPlan.KEEP), "file") + " · " + Report.size(t.bytes(FinalPlan.KEEP)) + " · nothing changes";
        mid.addView(Ui.text(a, sub, 13, Ui.text2, false));
        top.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_chevron_right, Ui.text2, 22));
        c.addView(top);
        c.setContentDescription("Kept files, " + sub + ". Double tap to open.");
        Ui.pressable(c);
        c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { open(PlanSections.KEPT); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10);
        content.addView(c, lp);
    }
}
