package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import com.storageplanner.core.Disagree;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.ModelLimits;
import com.storageplanner.core.PhotoCategory;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Protection;
import com.storageplanner.core.Report;
import com.storageplanner.core.TasteModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Debug builds, Settings > Developer: where the trained model and the rules disagree about deleting (core/Disagree), which
 * pictures its suggestions would delete, and how strong those are. Looking marks and chooses nothing. The strength changes
 * the plan only while the model may add deletes ("Never add a delete" off).
 */
final class ModelRulesScreen extends Screen {
    private static final int COLS = 3;
    private static final String[] VIEWS = {"Would be deleted", "Model deletes, rules don't", "Rules delete, model doesn't"};

    private int view;
    private Disagree d = new Disagree();
    private Map<String, TasteModel.Says> says;
    private final List<Object> rows = new ArrayList<Object>();      // {title, hint} or a line of tiles (Entry[])
    private LinearLayout head;
    private Adapter adapter;

    ModelRulesScreen(MainActivity a) { super(a); }

    public String title() { return "Model and rules"; }

    @Override public String descriptor() { return "modelrules"; }

    protected View build() {
        ListView list = new ListView(a);
        list.setDividerHeight(0);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        list.setClipToPadding(false);
        list.setPadding(dp(16), 0, dp(16), dp(28));
        list.setItemsCanFocus(true);
        list.setVerticalScrollBarEnabled(false);
        head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(0, dp(8), 0, dp(12));
        list.addHeaderView(head, null, false);
        adapter = new Adapter();
        list.setAdapter(adapter);
        refresh();
        return list;
    }

    @Override public void refresh() {
        if (head == null) return;
        List<FinalPlan.Entry> plan = PlanStore.entries(a);
        says = PlanStore.modelSays(a);
        ModelLimits limits = Dev.limits(a);
        d = Disagree.of(plan, says, limits);
        rows.clear();
        if (view == 0) group(null, null, d.now);
        else if (view == 1) {
            group("Sure enough at this strength", "Over " + pct(limits.addOver) + " sure.", d.now);
            group("Only at a stronger setting", "Over " + pct(ModelLimits.ADD_OVER[2]) + " sure.", d.stronger);
            group("Not sure enough at any strength", "50 to " + pct(ModelLimits.ADD_OVER[2]) + " sure.", d.unsure);
            group("Never: people, favourites and ID documents", "No strength reaches them.", d.kept);
        } else {
            group("Taken out of delete", "Over " + pct(TasteModel.SURE) + " sure that you'd not delete it. They are made smaller or kept.", d.spared);
            group("Extra copies: they still go", "As sure, but the original stays.", d.copies);
            group("Not sure enough: they still go", "50 to " + pct(TasteModel.SURE) + " sure.", d.goes);
        }
        fillHead(plan.isEmpty());
        adapter.notifyDataSetChanged();
    }

    private static String pct(double p) { return Math.round(100 * p) + "%"; }

    private void group(String title, String hint, List<FinalPlan.Entry> l) {
        if (l.isEmpty()) return;
        if (title != null) rows.add(new String[]{title, Piles.count(l.size(), "picture") + " · " + Report.size(Disagree.bytes(l)) + " · " + hint});
        for (int i = 0; i < l.size(); i += COLS) rows.add(l.subList(i, Math.min(l.size(), i + COLS)).toArray(new FinalPlan.Entry[0]));
    }

    // ------------------------------------------------------------------ the head
    private void fillHead(boolean empty) {
        head.removeAllViews();
        Ui.add(head, Ui.text(a, "Suggestions of the trained model to delete", 16, Ui.text, true), 0);
        LinearLayout chips = Ui.row(a);
        final boolean tall = a.getResources().getConfiguration().fontScale > 1.3f;       // large letters: one under the other
        if (tall) chips.setOrientation(LinearLayout.VERTICAL);
        final int now = Dev.strength(a);
        for (int i = 0; i < 3; i++) {
            final int s = i;
            TextView t = chip(ModelLimits.STRENGTHS[i] + (tall ? ", " : "\n") + "over " + pct(ModelLimits.ADD_OVER[i]), i == now);
            t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (Dev.strength(a) != s) { Dev.setStrength(a, s); refresh(); } } });
            LinearLayout.LayoutParams l = tall ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) { if (tall) l.topMargin = dp(8); else l.leftMargin = dp(8); }
            chips.addView(t, l);
        }
        Ui.addView(head, chips, 10);
        boolean adds = !Dev.limit(a, Dev.LIMITS[0]);
        String line;
        if (empty) line = "No analysis yet.";
        else if (TrainedModel.get(a) == null) line = "There is no trained model on this phone yet, so there is nothing to compare. You can load one under Settings > Developer > Model file.";
        else if (!TrainedModel.use(a)) line = "The trained model isn't used in your plan now (Settings > Trained model), so there is nothing to compare.";
        else if (says == null) line = "Working out what the model says…";
        else line = "At " + ModelLimits.STRENGTHS[now] + " it would delete " + (d.now.isEmpty() ? "no picture" : Piles.count(d.now.size(), "picture") + ", " + Report.size(Disagree.bytes(d.now)) + ",")
                    + " that the rules leave. " + (d.now.isEmpty() ? "" : adds ? (d.now.size() == 1 ? "It is" : "They are") + " in your plan now, not reviewed: nothing goes before you reviewed it and said yes." : (d.now.size() == 1 ? "It is" : "They are") + " not in your plan.");
        TextView t = Ui.add(head, Ui.text(a, line, 15, Ui.text, false), 12);
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if (now == 0 && says != null && !empty) Ui.add(head, Ui.text(a, "Over " + pct(ModelLimits.ADD_OVER[0]) + " the model adds almost nothing, so an empty list is no fault.", 13, Ui.text2, false), 4);
        never(!adds);
        if (says == null || empty) return;
        LinearLayout views = new LinearLayout(a);
        views.setOrientation(LinearLayout.VERTICAL);
        int[] n = {d.now.size(), d.modelDeletes(), d.rulesDelete()};
        for (int i = 0; i < 3; i++) {
            final int v = i;
            TextView c = chip(VIEWS[i] + " · " + String.format(Locale.US, "%,d", n[i]), i == view);
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { view = v; refresh(); } });
            Ui.addView(views, c, i == 0 ? 0 : 8);
        }
        Ui.addView(head, views, 18);
        if (n[view] == 0) Ui.add(head, Ui.text(a, view != 0 ? "None." : "No picture at this strength." + (d.modelDeletes() == 0 ? "" : " “" + VIEWS[1] + "” has the ones it is less sure of, or may never delete."), 15, Ui.text2, false), 14);
        Ui.add(head, Ui.text(a, "Tap a picture to see what each side says. Looking changes nothing." + (d.yours == 0 ? "" : " " + Piles.count(d.yours, "picture") + " you chose for yourself " + (d.yours == 1 ? "is" : "are") + " left out.")
                + " The model has an answer for " + Piles.count(d.looked, "picture") + ".", 13, Ui.text2, false), 12);
    }

    private TextView chip(String label, boolean on) {
        TextView t = Ui.chip(a, label, on);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setContentDescription(label.replace('\n', ',') + (on ? ", selected" : ""));
        return t;
    }

    /** The same switch as in Settings > Developer. */
    private void never(boolean on) {
        LinearLayout row = Ui.row(a), col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(a, "Never add a delete", 15, Ui.text, true));
        col.addView(Ui.text(a, on ? "On: the strength changes only this page. Switched off, these deletes go into " + (TestMode.on() ? "the test plan" : "your real plan") + ", not reviewed." : "Off: the strength changes " + (TestMode.on() ? "the test plan." : "your real plan."), 13, Ui.text2, false));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(a);
        sw.setChecked(on);
        sw.setContentDescription("Never add a delete");
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(st, new int[]{Ui.accent, Ui.text2}));
        sw.setTrackTintList(new android.content.res.ColorStateList(st, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x44)}));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() { public void onCheckedChanged(CompoundButton b, boolean now) { Dev.setLimit(a, Dev.LIMITS[0], now); } });      // draws this page again
        row.addView(sw);
        Ui.addView(head, row, 14);
    }

    // ------------------------------------------------------------------ one picture
    private String rulesSay(FinalPlan.Entry e) {
        return FinalPlan.actionLabel(e.suggestedAction) + (e.suggested == null ? ": no rule has anything for it" : ": " + e.suggested.technique);
    }

    private void both(final FinalPlan.Entry e) {
        TasteModel.Says s = says == null ? null : says.get(e.file.rel);
        if (s == null) return;
        int guard = Protection.of(e.file);
        String m = Report.size(e.file.size) + " · " + Ui.date(e.file.mtime) + "\n\nRules\n" + rulesSay(e) + "\n\nModel\n" + s.why + "\n\nIn your plan now\n" + FinalPlan.actionLabel(e.action)
                + (e.byModel ? ", suggested by the model" : "") + (guard == Protection.NONE ? "" : "\n\nProtected\n" + (guard == Protection.NEVER ? "A favourite" : PhotoCategory.idDocument(e.file) ? "An ID document" : "People"));
        new AlertDialog.Builder(a).setTitle(e.file.name()).setMessage(m).setNegativeButton("Close", null)
                .setPositiveButton("Look closer", new DialogInterface.OnClickListener() { public void onClick(DialogInterface x, int w) { a.push(new ViewerScreen(a, e.file)); } }).show();
    }

    // ------------------------------------------------------------------ rows
    private final class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof String[] ? 0 : 1; }

        public View getView(int i, View v, ViewGroup parent) {
            Object r = rows.get(i);
            if (r instanceof String[]) {
                LinearLayout l = v == null ? new LinearLayout(a) : (LinearLayout) v;
                l.removeAllViews();
                l.setOrientation(LinearLayout.VERTICAL);
                l.setPadding(0, dp(18), 0, dp(8));
                l.addView(Ui.heading(a, ((String[]) r)[0], 17));
                Ui.add(l, Ui.text(a, ((String[]) r)[1], 13, Ui.text2, false), 2);
                l.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
                return l;
            }
            Line l = v == null ? new Line() : (Line) v.getTag();
            FinalPlan.Entry[] es = (FinalPlan.Entry[]) r;
            for (int k = 0; k < COLS; k++) l.bind(k, k < es.length ? es[k] : null);
            return l.root;
        }
    }

    private final class Line {
        final LinearLayout root = new LinearLayout(a);
        final FrameLayout[] box = new FrameLayout[COLS];
        final ImageView[] pic = new ImageView[COLS];
        final TextView[] what = new TextView[COLS];
        final int side = (a.getResources().getDisplayMetrics().widthPixels - dp(32) - (COLS - 1) * dp(6)) / COLS;

        Line() {
            root.setPadding(0, 0, 0, dp(6));
            for (int k = 0; k < COLS; k++) {
                box[k] = new FrameLayout(a);
                box[k].setBackground(Ui.round(Ui.track, dp(10)));
                box[k].setClipToOutline(true);
                pic[k] = new ImageView(a);
                pic[k].setScaleType(ImageView.ScaleType.CENTER_CROP);
                pic[k].setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                box[k].addView(pic[k], new FrameLayout.LayoutParams(-1, -1));
                what[k] = Ui.text(a, "", 12, 0xFFFFFFFF, true);
                what[k].setBackgroundColor(Ui.alpha(Ui.bg, 0xB0));
                what[k].setPadding(dp(6), dp(3), dp(6), dp(3));
                box[k].addView(what[k], new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(side, side);
                if (k > 0) lp.leftMargin = dp(6);
                root.addView(box[k], lp);
            }
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            root.setTag(this);
        }

        void bind(int k, final FinalPlan.Entry e) {
            box[k].setVisibility(e == null ? View.INVISIBLE : View.VISIBLE);
            if (e == null) { pic[k].setTag(null); return; }
            Thumbs.load(pic[k], e.file, Math.max(1, side));
            TasteModel.Says s = says.get(e.file.rel);
            int p = (int) Math.min(99, Math.round(100 * Disagree.sure(s)));
            what[k].setText(p + "% " + (s.delete() ? "delete" : "not"));
            box[k].setContentDescription(e.file.name() + ". Model: " + p + " percent sure " + (s.delete() ? "of a delete" : "it is no delete") + ". Rules: " + FinalPlan.actionLabel(e.suggestedAction) + ". Double tap for both.");
            box[k].setOnClickListener(new View.OnClickListener() { public void onClick(View v) { both(e); } });
        }
    }
}
