package com.storageplanner.app;

import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.PlanSections;
import com.storageplanner.core.Report;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One section of your plan (one reason: duplicates, similar shots, smaller photos... or the kept files). Gallery view:
 * the files in a grid, ticked when the action stays; tap to tick or untick, long-press to look. Card view ("One by
 * one"): one file at a time; swipe right (or tap the action) to confirm, left to keep. In Kept files, pick files to
 * delete or compress instead. A finalized plan is read-only until you tap Edit plan.
 */
public final class PlanSectionScreen extends Screen {
    private final String type, key;
    private final boolean kept;
    private String action;
    private boolean cards;
    private List<FinalPlan.Entry> tab = new ArrayList<FinalPlan.Entry>();
    private final Set<FinalPlan.Entry> picked = new HashSet<FinalPlan.Entry>();      // Kept files: files picked to act on
    private boolean picking;
    private int cardAt;
    private final ArrayDeque<Object[]> undo = new ArrayDeque<Object[]>();               // {entries, earlier actions}

    private LinearLayout head, tools, banner, tipBox, bottom;
    private TextView summary;
    private FrameLayout body;
    private ListView grid;
    private Adapter adapter;
    private final List<Object[]> rows = new ArrayList<Object[]>();                       // {"h", title, entries}, {"s", group, members, focus} or {"c", entries}

    public PlanSectionScreen(MainActivity a, String type, String key) {
        super(a);
        this.type = type;
        this.key = key;
        this.kept = PlanSections.KEPT.equals(key);
        this.action = kept ? FinalPlan.KEEP : FinalPlan.DELETE;
        PlanStore.markReviewed(a, type, key);
        this.cards = a.getSharedPreferences("finalplan", 0).getBoolean("cards", false);
    }

    public String title() { return PlanSections.title(key); }

    @Override public String descriptor() { return "plansection:" + type + ":" + key; }

    private boolean locked() { return PlanStore.finalized(a) != 0; }

    /** The "The plan is final" banner with Edit plan, or null when the plan is a draft. Shared by the plan screens. */
    static View lockBanner(final MainActivity a, final Runnable onEdit) {
        if (PlanStore.finalized(a) == 0) return null;
        LinearLayout banner = new LinearLayout(a);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 14));
        banner.setPadding(Ui.dp(a, 14), Ui.dp(a, 6), Ui.dp(a, 8), Ui.dp(a, 6));
        banner.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 22));
        TextView bt = Ui.text(a, "The plan is final. Edit it to make changes.", 13, Ui.text, false);
        LinearLayout.LayoutParams btl = new LinearLayout.LayoutParams(0, -2, 1); btl.leftMargin = Ui.dp(a, 10);
        banner.addView(bt, btl);
        Button edit = Ui.button(a, "Edit plan", false);
        edit.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onEdit.run(); } });
        banner.addView(edit, new LinearLayout.LayoutParams(-2, -2));
        return banner;
    }

    protected View build() {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(6), dp(12), dp(8));
        head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));
        summary = Ui.text(a, "", 13, Ui.text2, false);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(6);
        root.addView(summary, sl);
        banner = new LinearLayout(a);
        banner.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bnl = new LinearLayout.LayoutParams(-1, -2); bnl.topMargin = dp(6);
        root.addView(banner, bnl);
        tools = new LinearLayout(a);
        tools.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2); tl.topMargin = dp(8);
        root.addView(tools, tl);
        tipBox = new LinearLayout(a);
        tipBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tpl = new LinearLayout.LayoutParams(-1, -2); tpl.topMargin = dp(8);
        root.addView(tipBox, tpl);
        body = new FrameLayout(a);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, 0, 1); bl.topMargin = dp(8);
        root.addView(body, bl);
        bottom = Ui.row(a);
        LinearLayout.LayoutParams bol = new LinearLayout.LayoutParams(-1, -2); bol.topMargin = dp(6);
        root.addView(bottom, bol);

        grid = new ListView(a);
        grid.setDivider(null);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        adapter = new Adapter();
        grid.setAdapter(adapter);
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int state) { lookLater(); }
            public void onScroll(AbsListView v, int first, int count, int total) { lookLater(); }
        });
        drawHead();
        drawTip();
        load();
        return root;
    }

    @Override public void refresh() { if (body != null) load(); }

    /** The section's one-line explanation, with "More" for the full explanation of the reason. */
    private void drawHead() {
        head.removeAllViews();
        String blurb = PlanSections.blurb(key);
        if (!blurb.isEmpty()) head.addView(Ui.text(a, blurb, 14, Ui.text2, false));
        final com.storageplanner.core.Techniques.Info info = kept ? null : com.storageplanner.core.Techniques.info(key);
        if (info != null && (!info.what.isEmpty() || !info.how.isEmpty())) {
            final TextView more = Ui.text(a, "More ▾", 13, Ui.accent, true);
            more.setGravity(Gravity.END);
            more.setPadding(0, dp(6), 0, dp(6));
            final TextView full = Ui.text(a, info.what + (info.how.isEmpty() ? "" : "\n\nWhat to do: " + info.how), 13, Ui.text, false);
            full.setVisibility(View.GONE);
            more.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    boolean show = full.getVisibility() != View.VISIBLE;
                    full.setVisibility(show ? View.VISIBLE : View.GONE);
                    more.setText(show ? "Less ▴" : "More ▾");
                }
            });
            more.setContentDescription("More about this");
            head.addView(more, new LinearLayout.LayoutParams(-1, -2));
            head.addView(full, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    /** A hint shown the first time any section is opened. */
    private void drawTip() {
        tipBox.removeAllViews();
        if (a.getSharedPreferences("finalplan", 0).getBoolean("plan_tip_seen", false)) return;
        View tip = Ui.tip(a, kept ? "Tap to look. Select to delete or compress some." : "Tap a photo to keep it. Hold to look closer.", new Runnable() {
            public void run() { a.getSharedPreferences("finalplan", 0).edit().putBoolean("plan_tip_seen", true).apply(); tipBox.removeAllViews(); }
        });
        tipBox.addView(tip, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Rebuilds the list (after opening, returning, or moving files out of Kept files). */
    private void load() {
        List<FinalPlan.Entry> all = PlanStore.entries(a);
        List<FinalPlan.Entry> mine = PlanSections.entries(all, type, key);
        if (!kept) action = PlanSections.actionOf(all, type, key);
        tab = kept ? mine : copiesTogether(mine);
        picked.retainAll(tab);
        if (cardAt >= tab.size()) cardAt = 0;
        rows.clear();
        String g = null, lastKey = null;
        List<FinalPlan.Entry> cur = null, group = null;
        for (FinalPlan.Entry e : tab) {
            if (kept) {
                String eg = FinalPlan.group(e, FinalPlan.KEEP);
                if (!eg.equals(g)) {
                    g = eg; group = new ArrayList<FinalPlan.Entry>();
                    rows.add(new Object[]{"h", PlanSections.keepGroupTitle(eg), group});
                    cur = null;
                }
                group.add(e);
            }
            // copies of one photo or moment (a burst, duplicates, WhatsApp copies): their own sub-heading, ★ best shot first
            String ck = !kept && copyReason(e) ? PlanStore.groupKey(e.file) : null;
            if (ck != null && !ck.equals(lastKey)) {
                lastKey = ck;
                Group gr = Group.of(e.file);
                if (gr != null) {
                    List<FinalPlan.Entry> members = new ArrayList<FinalPlan.Entry>();
                    for (FileItem m : gr.members) { FinalPlan.Entry me = PlanStore.entry(a, m.rel); if (me != null) members.add(me); }
                    rows.add(new Object[]{"s", gr, members, e.file});
                    for (int k = 0; k < members.size(); k += 3) rows.add(new Object[]{"c", new ArrayList<FinalPlan.Entry>(members.subList(k, Math.min(members.size(), k + 3)))});
                    cur = null;
                    continue;
                }
            }
            if (ck != null && ck.equals(lastKey)) continue;            // already shown with its group
            lastKey = null;
            if (cur == null || cur.size() == 3) { cur = new ArrayList<FinalPlan.Entry>(); rows.add(new Object[]{"c", cur}); }
            cur.add(e);
        }
        drawTools();
        drawBanner();
        show();
        updateSummary();
    }

    /** Whether an entry is suggested because another copy is kept (exact duplicate, burst shot, WhatsApp copy). */
    private static boolean copyReason(FinalPlan.Entry e) {
        String r = e.reason();
        return com.storageplanner.core.Techniques.DUPLICATES.equals(r) || com.storageplanner.core.Techniques.BURSTS.equals(r)
                || com.storageplanner.core.Techniques.SENT.equals(r);
    }

    /** The tab's list with the copies of one photo or moment next to each other (in the order of their first copy). */
    private static List<FinalPlan.Entry> copiesTogether(List<FinalPlan.Entry> l) {
        java.util.LinkedHashMap<String, List<FinalPlan.Entry>> by = new java.util.LinkedHashMap<String, List<FinalPlan.Entry>>();
        List<FinalPlan.Entry> out = new ArrayList<FinalPlan.Entry>(l.size());
        for (FinalPlan.Entry e : l) {
            String k = copyReason(e) ? PlanStore.groupKey(e.file) : null;
            if (k == null) continue;
            List<FinalPlan.Entry> g = by.get(k);
            if (g == null) { g = new ArrayList<FinalPlan.Entry>(); by.put(k, g); }
            g.add(e);
        }
        Set<String> done = new HashSet<String>();
        for (FinalPlan.Entry e : l) {
            String k = copyReason(e) ? PlanStore.groupKey(e.file) : null;
            if (k == null) { out.add(e); continue; }
            if (done.add(k)) out.addAll(by.get(k));
        }
        return out;
    }

    // ------------------------------------------------------------------ header
    private void drawTools() {
        tools.removeAllViews();
        if (!cards && !kept) {
            int on = 0;
            for (FinalPlan.Entry e : tab) if (action.equals(e.action)) on++;
            LinearLayout r1 = Ui.row(a);
            final Button all = Ui.button(a, FinalPlan.actionLabel(action) + " all " + String.format(Locale.US, "%,d", tab.size()), true);
            all.setBackground(Ui.round(PlanScreen.fill(action), dp(24))); Ui.pressable(all); all.setTextColor(0xFFFFFFFF);
            all.setContentDescription(FinalPlan.actionLabel(action) + " all " + tab.size() + " files in this section");
            all.setEnabled(on < tab.size()); all.setAlpha(all.isEnabled() ? 1f : 0.5f);
            all.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setAll(tab, true); } });
            Button none = Ui.button(a, "Keep all", false);
            none.setContentDescription("Keep all files in this section as they are");
            none.setEnabled(on > 0); none.setAlpha(none.isEnabled() ? 1f : 0.5f);
            none.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setAll(tab, false); } });
            LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1); l1.rightMargin = dp(8);
            r1.addView(all, l1);
            r1.addView(none, new LinearLayout.LayoutParams(0, -2, 1));
            tools.addView(r1, new LinearLayout.LayoutParams(-1, -2));
        }
        LinearLayout r2 = Ui.row(a);
        r2.addView(Ui.segmented(a, new String[]{"Grid", "One by one"}, cards ? 1 : 0, new Ui.OnPick() {
            public void pick(int i) {
                boolean c = i == 1;
                if (c == cards) return;
                cards = c;
                a.getSharedPreferences("finalplan", 0).edit().putBoolean("cards", cards).apply();
                drawTools(); show(); updateSummary();
            }
        }), new LinearLayout.LayoutParams(-2, -2));
        r2.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        if (kept && !cards) {
            Button sel = Ui.button(a, picking ? "Done" : "Select", false);
            sel.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { if (locked()) { lockedToast(); return; } picking = !picking; if (!picking) picked.clear(); drawTools(); adapter.notifyDataSetChanged(); updateSummary(); }
            });
            r2.addView(sel, new LinearLayout.LayoutParams(-2, -2));
        }
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(-1, -2);
        p2.topMargin = tools.getChildCount() > 0 ? dp(8) : 0;
        tools.addView(r2, p2);
    }

    private void drawBanner() {
        banner.removeAllViews();
        View b = lockBanner(a, new Runnable() { public void run() { PlanStore.setFinalized(a, false); load(); } });
        if (b != null) banner.addView(b, new LinearLayout.LayoutParams(-1, -2));
    }

    private void updateSummary() {
        int ticked = 0; long bytes = 0, saved = 0, tickedBytes = 0;
        for (FinalPlan.Entry e : tab) { bytes += e.file.size; if (action.equals(e.action)) { ticked++; tickedBytes += e.file.size; saved += e.saved(); } }
        String noun = PlanSections.noun(type);
        String s;
        if (tab.isEmpty()) s = "Nothing left here.";
        else if (kept) s = String.format(Locale.US, "%,d", tab.size()) + " files kept · " + Report.size(bytes) + (picking ? " · " + picked.size() + " picked" : "");
        else if (FinalPlan.DELETE.equals(action)) s = PlanScreen.count(tab.size(), noun) + " · " + Report.size(bytes) + " · " + ticked + " deleted · frees " + Report.size(saved);
        else s = PlanScreen.count(tab.size(), noun) + " · " + Report.size(bytes) + " · " + ticked + " compressed · frees about " + Report.size(saved);
        summary.setText(s);
        bottom.removeAllViews();
        boolean actions = false;
        if (kept && picking && !picked.isEmpty()) {
            actions = true;
            Button del = Ui.button(a, "Delete " + picked.size(), true);
            del.setBackground(Ui.round(PlanScreen.DELETE_COLOR, dp(24))); Ui.pressable(del); del.setTextColor(0xFFFFFFFF);
            del.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { movePicked(FinalPlan.DELETE); } });
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, -2, 1); dl.rightMargin = dp(8);
            bottom.addView(del, dl);
            boolean any = false; for (FinalPlan.Entry e : picked) if (FinalPlan.possible(e, FinalPlan.COMPRESS)) any = true;
            if (any) {
                Button com = Ui.button(a, "Compress", false);
                com.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { movePicked(FinalPlan.COMPRESS); } });
                bottom.addView(com, new LinearLayout.LayoutParams(0, -2, 1));
            }
        }
        if (!undo.isEmpty() && !cards) {
            Button u = Ui.button(a, "Undo", false);
            u.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { undoLast(); } });
            LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(-2, -2); ul.leftMargin = dp(8);
            bottom.addView(u, ul);
        }
        if (!actions && !cards) {
            Button done = Ui.button(a, "Done", true);
            done.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.onBackPressed(); } });
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, -2, 1); dl.leftMargin = dp(8);
            bottom.addView(done, dl);
        }
    }

    private void lockedToast() { a.toast("The plan is final. Tap Edit plan to change it."); }

    // ------------------------------------------------------------------ changes
    /** Ticks (keeps this tab's action) or unticks (keeps the file) these entries, with undo. */
    private void setAll(List<FinalPlan.Entry> l, boolean on) {
        if (locked()) { lockedToast(); return; }
        List<FinalPlan.Entry> ch = new ArrayList<FinalPlan.Entry>();
        String to = on ? action : FinalPlan.KEEP;
        for (FinalPlan.Entry e : l) if (!to.equals(e.action) && FinalPlan.possible(e, to)) ch.add(e);
        apply(ch, to);
    }

    private void apply(List<FinalPlan.Entry> ch, String to) {
        if (ch.isEmpty()) return;
        String[] before = new String[ch.size()];
        for (int i = 0; i < ch.size(); i++) before[i] = ch.get(i).action;
        undo.push(new Object[]{new ArrayList<FinalPlan.Entry>(ch), before});
        while (undo.size() > 50) undo.removeLast();
        PlanStore.set(a, ch, to);
        drawTools();
        adapter.notifyDataSetChanged();
        updateSummary();
    }

    @SuppressWarnings("unchecked")
    private void undoLast() {
        if (undo.isEmpty()) return;
        Object[] u = undo.pop();
        List<FinalPlan.Entry> l = (List<FinalPlan.Entry>) u[0];
        String[] before = (String[]) u[1];
        // one set per action, not per file (a 200-file undo is three saves, not 200)
        java.util.Map<String, List<FinalPlan.Entry>> byAction = new java.util.LinkedHashMap<String, List<FinalPlan.Entry>>();
        for (int i = 0; i < l.size(); i++) {
            List<FinalPlan.Entry> g = byAction.get(before[i]);
            if (g == null) byAction.put(before[i], g = new ArrayList<FinalPlan.Entry>());
            g.add(l.get(i));
        }
        for (java.util.Map.Entry<String, List<FinalPlan.Entry>> g : byAction.entrySet()) PlanStore.set(a, g.getValue(), g.getKey());
        if (cards && cardAt > 0) cardAt--;
        drawTools();
        if (FinalPlan.KEEP.equals(action)) load(); else { adapter.notifyDataSetChanged(); show(); updateSummary(); }
    }

    private void movePicked(String to) {
        if (locked()) { lockedToast(); return; }
        List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>(picked);
        int n = 0; for (FinalPlan.Entry e : l) if (FinalPlan.possible(e, to)) n++;
        apply(l, to);
        picked.clear(); picking = false;
        a.toast(n + (n == 1 ? " file" : " files") + " moved to " + FinalPlan.actionLabel(to) + ".");
        load();
    }

    private void toggle(FinalPlan.Entry e) {
        if (locked()) { lockedToast(); return; }
        if (FinalPlan.KEEP.equals(action)) {
            if (!picking) { a.push(new ViewerScreen(a, e.file)); return; }
            if (!picked.remove(e)) picked.add(e);
            adapter.notifyDataSetChanged(); updateSummary(); drawTools();
            return;
        }
        apply(Collections.singletonList(e), action.equals(e.action) ? FinalPlan.KEEP : action);
    }

    // ------------------------------------------------------------------ body
    private void show() {
        body.removeAllViews();
        if (tab.isEmpty()) {
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            TextView t = Ui.text(a, "Nothing left here.", 15, Ui.text2, false);
            t.setGravity(Gravity.CENTER);
            box.addView(t);
            Button back = Ui.button(a, "Back to sections", false);
            back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.onBackPressed(); } });
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2); bl.topMargin = dp(12);
            box.addView(back, bl);
            body.addView(box, new FrameLayout.LayoutParams(-1, -1));
            return;
        }
        if (!cards) { body.addView(grid, new FrameLayout.LayoutParams(-1, -1)); adapter.notifyDataSetChanged(); lookLater(); return; }
        showCard();
    }

    // ---- what you looked at: pictures on screen for about a second (the gallery resting), or a card shown
    private final Runnable look = new Runnable() {
        public void run() {
            if (grid == null || grid.getParent() == null || cards) return;
            int first = grid.getFirstVisiblePosition(), h = grid.getHeight();
            List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
            for (int i = 0; i < grid.getChildCount(); i++) {
                View ch = grid.getChildAt(i);
                int shown = Math.min(ch.getBottom(), h) - Math.max(ch.getTop(), 0);
                int pos = first + i;
                if (ch.getHeight() <= 0 || shown * 2 < ch.getHeight() || pos < 0 || pos >= rows.size()) continue;   // at least half on screen
                Object[] r = rows.get(pos);
                if ("c".equals(r[0])) { @SuppressWarnings("unchecked") List<FinalPlan.Entry> es = (List<FinalPlan.Entry>) r[1]; l.addAll(es); }
            }
            if (!l.isEmpty()) PlanStore.saw(a, l);
        }
    };

    /** Looks at what is on screen once the gallery has rested for a second (each scroll starts the second again). */
    private void lookLater() {
        if (grid == null) return;
        grid.removeCallbacks(look);
        grid.postDelayed(look, 1000);
    }

    @Override public void onHide() { if (grid != null) grid.removeCallbacks(look); }

    // ---- gallery
    private int cell() { return (a.getResources().getDisplayMetrics().widthPixels - dp(24) - dp(8)) / 3; }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int i) { Object t = rows.get(i)[0]; return "h".equals(t) ? 0 : "s".equals(t) ? 2 : 1; }

        @SuppressWarnings("unchecked")
        public View getView(int i, View v, ViewGroup parent) {
            Object[] r = rows.get(i);
            if ("h".equals(r[0])) {
                Header h = v == null ? new Header() : (Header) v.getTag();
                h.bind((String) r[1], (List<FinalPlan.Entry>) r[2]);
                return h.root;
            }
            if ("s".equals(r[0])) {
                Sub sb = v == null ? new Sub() : (Sub) v.getTag();
                sb.bind((Group) r[1], (List<FinalPlan.Entry>) r[2], (FileItem) r[3]);
                return sb.root;
            }
            Line ln = v == null ? new Line() : (Line) v.getTag();
            ln.bind((List<FinalPlan.Entry>) r[1]);
            return ln.root;
        }
    }

    private final class Header {
        final LinearLayout root = Ui.row(a);
        final TextView title = Ui.text(a, "", 15, Ui.text, true), sub = Ui.text(a, "", 12, Ui.text2, false);

        Header() {
            root.setPadding(dp(2), dp(14), 0, dp(6));
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(title); col.addView(sub);
            root.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            root.setTag(this);
        }

        void bind(String g, List<FinalPlan.Entry> l) {
            long b = 0;
            for (FinalPlan.Entry e : l) b += e.file.size;
            title.setText(g);
            sub.setText(PlanScreen.count(l.size(), "file") + " · " + Report.size(b));
        }
    }

    /** Sub-heading of one burst / set of copies: what they are and how many are ticked; tap to see them all, or compare. */
    private final class Sub {
        final LinearLayout root = Ui.row(a);
        final TextView title = Ui.text(a, "", 13, Ui.text, true), count = Ui.text(a, "", 12, Ui.text2, false);
        final Button cmp = Ui.button(a, "Compare", false);
        Group g; FileItem focus;

        Sub() {
            root.setPadding(dp(12), dp(8), dp(6), dp(8));
            root.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 14));
            Ui.ellipsizeEnd(title);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(title); col.addView(count);
            root.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            cmp.setMinHeight(dp(36)); cmp.setMinimumHeight(dp(36)); cmp.setTextSize(13);
            cmp.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (g != null) SimilarScreen.compare(a, g, focus); } });
            LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(-2, -2); c1.leftMargin = dp(6);
            root.addView(cmp, c1);
            root.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_chevron_right, Ui.text2, 22));
            root.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (focus != null) a.push(new SimilarScreen(a, focus)); } });
            Ui.pressable(root);
            AbsListView.LayoutParams lp = new AbsListView.LayoutParams(-1, -2);
            root.setLayoutParams(lp);
            root.setTag(this);
        }

        void bind(Group gr, List<FinalPlan.Entry> members, FileItem f) {
            g = gr; focus = f;
            int done = 0; for (FinalPlan.Entry e : members) if (action.equals(e.action)) done++;
            String what = FinalPlan.COMPRESS.equals(action) ? " compressed" : " deleted";
            title.setText(gr.relation());
            count.setText(done + what);
            root.setContentDescription(gr.relation() + ", " + members.size() + " photos, " + done + what + ". The first one is the best shot. Double tap to see all similar.");
        }
    }

    private final class Line {
        final LinearLayout root = Ui.row(a);
        final Cell[] cells = new Cell[3];

        Line() {
            for (int k = 0; k < 3; k++) {
                cells[k] = new Cell();
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell(), cell());
                if (k < 2) lp.rightMargin = dp(4);
                root.addView(cells[k].root, lp);
            }
            root.setPadding(0, 0, 0, dp(4));
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            root.setTag(this);
        }

        void bind(List<FinalPlan.Entry> l) {
            for (int k = 0; k < 3; k++) {
                if (k < l.size()) { cells[k].root.setVisibility(View.VISIBLE); cells[k].bind(l.get(k)); }
                else cells[k].root.setVisibility(View.INVISIBLE);
            }
        }
    }

    private final class Cell {
        final FrameLayout root = new FrameLayout(a);
        final ImageView iv = new ImageView(a);
        final TextView ext = Ui.text(a, "", 13, 0xFFFFFFFF, true), caption = Ui.text(a, "", 11, 0xFFFFFFFF, false);
        final View dim = new View(a);
        final Tick tick = new Tick(a);
        FinalPlan.Entry e;

        Cell() {
            root.setBackground(Ui.round(Ui.surface2, dp(10)));
            root.setClipToOutline(true);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            ext.setGravity(Gravity.CENTER);
            root.addView(ext, new FrameLayout.LayoutParams(-1, -1));
            dim.setBackgroundColor(Ui.alpha(Ui.bg, 0xB3));
            root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
            caption.setBackgroundColor(Ui.alpha(Ui.bg, 0xAA));
            caption.setPadding(dp(5), dp(2), dp(5), dp(2));
            Ui.ellipsizeMiddle(caption);
            root.addView(caption, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            tick.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(tick, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP | Gravity.END));
            root.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (e != null) toggle(e); } });
            root.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { if (e != null) a.push(new ViewerScreen(a, e.file)); return true; }
            });
        }

        void bind(FinalPlan.Entry en) {
            e = en;
            FileItem f = en.file;
            boolean preview = Thumbs.canPreview(f) && FileKind.of(f) == FileKind.IMAGE || FileKind.of(f) == FileKind.VIDEO;
            if (preview) { ext.setText(""); Thumbs.load(iv, f, cell()); }
            else { iv.setImageDrawable(null); iv.setTag(null); String n = f.name(); int dot = n.lastIndexOf('.'); ext.setText(dot > 0 ? n.substring(dot + 1).toUpperCase(Locale.ROOT) : "FILE"); }
            boolean best = copyReason(en) || PlanStore.groupKey(f) != null ? f.rel.equals(PlanStore.groupKey(f)) : false;
            boolean keepTab = kept;
            boolean on = keepTab ? picked.contains(en) : action.equals(en.action);
            String other = !keepTab && !on && !FinalPlan.KEEP.equals(en.action) ? "x" : "";
            String sz = preview ? Report.size(f.size) : f.name() + " · " + Report.size(f.size);
            caption.setText((best ? "★ " : "") + (other.isEmpty() ? sz : "→ " + FinalPlan.actionLabel(en.action)));
            tick.setVisibility(keepTab && !picking ? View.GONE : View.VISIBLE);
            if (keepTab) tick.style(PlanScreen.DELETE_COLOR, "picked", "not picked");
            else if (FinalPlan.DELETE.equals(action)) tick.style(PlanScreen.DELETE_COLOR, "ticked, will be deleted", "not ticked, will be kept");
            else tick.style(Ui.SMALLER, "ticked, will be compressed", "not ticked, will be kept as it is");
            tick.setChecked(on);
            dim.setVisibility(!keepTab && !on ? View.VISIBLE : View.GONE);
            root.setContentDescription(f.name() + ", " + Report.size(f.size) + ", " + Ui.date(f.mtime)
                    + (keepTab ? (picking ? (on ? ", picked" : ", not picked") : ", kept") : on ? ", will be " + (FinalPlan.DELETE.equals(action) ? "deleted" : "compressed")
                    : FinalPlan.KEEP.equals(en.action) ? ", kept" : ", set to " + FinalPlan.actionLabel(en.action).toLowerCase(Locale.ROOT))
                    + ". Double tap to " + (keepTab && !picking ? "look at it" : "change") + ", long press to look at it.");
        }
    }

    // ---- cards
    private View front;
    private TextView stampLeft, stampRight;
    private boolean animating;

    /** What a swipe does here: right = this tab's action (Delete or Compress; Delete on Keep), left = keep. */
    private String rightAction() { return FinalPlan.KEEP.equals(action) ? FinalPlan.DELETE : action; }

    private void showCard() {
        body.removeAllViews();
        front = null;
        if (cardAt >= tab.size()) {
            LinearLayout done = new LinearLayout(a);
            done.setOrientation(LinearLayout.VERTICAL);
            done.setGravity(Gravity.CENTER);
            done.addView(Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 64));
            TextView t = Ui.text(a, "You've gone through all " + tab.size() + " here.", 16, Ui.text, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(12), 0, 0);
            done.addView(t);
            Button again = Ui.button(a, "Start again", false);
            again.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { cardAt = 0; showCard(); } });
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2); al.topMargin = dp(12);
            done.addView(again, al);
            Button backBtn = Ui.button(a, "Back to sections", true);
            backBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.onBackPressed(); } });
            LinearLayout.LayoutParams bkl = new LinearLayout.LayoutParams(-2, -2); bkl.topMargin = dp(8);
            done.addView(backBtn, bkl);
            body.addView(done, new FrameLayout.LayoutParams(-1, -1));
            updateCardBottom();
            return;
        }
        final FinalPlan.Entry e = tab.get(cardAt);
        PlanStore.saw(a, java.util.Collections.singletonList(e));
        int pageH = body.getHeight() > dp(200) ? body.getHeight() : (int) (a.getResources().getDisplayMetrics().heightPixels * 0.6);

        final android.widget.ScrollView scroll = new android.widget.ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 20));
        card.setPadding(dp(12), dp(12), dp(12), dp(16));
        scroll.addView(card, new FrameLayout.LayoutParams(-1, -2));

        // page 1: the picture and the verdict, filling the card
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        card.addView(page, new LinearLayout.LayoutParams(-1, pageH - dp(28)));
        FrameLayout pv = new FrameLayout(a);
        pv.setBackground(Ui.round(Ui.track, dp(14)));
        pv.setClipToOutline(true);
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pv.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        int kind = FileKind.of(e.file);
        if (kind == FileKind.IMAGE || kind == FileKind.VIDEO) Thumbs.load(iv, e.file, Math.min(1080, a.getResources().getDisplayMetrics().widthPixels));
        else {
            String n = e.file.name(); int dot = n.lastIndexOf('.');
            LinearLayout xc = new LinearLayout(a);
            xc.setOrientation(LinearLayout.VERTICAL);
            xc.setGravity(Gravity.CENTER);
            ImageView xi = Ui.icon(a, PlanScreen.iconRes(type), PlanScreen.tint(type), 64);
            xc.addView(xi);
            TextView x = Ui.text(a, dot > 0 ? n.substring(dot + 1).toUpperCase(Locale.ROOT) : "FILE", 22, Ui.text, true);
            x.setGravity(Gravity.CENTER);
            xc.addView(x);
            pv.addView(xc, new FrameLayout.LayoutParams(-1, -1));
        }
        stampLeft = stamp("KEEP", PlanScreen.KEEP_COLOR, -12);
        stampRight = stamp(FinalPlan.actionLabel(rightAction()).toUpperCase(Locale.ROOT), PlanScreen.color(rightAction()), 12);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START); sl.setMargins(dp(14), dp(18), 0, 0);
        pv.addView(stampLeft, sl);
        FrameLayout.LayoutParams sr = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END); sr.setMargins(0, dp(18), dp(14), 0);
        pv.addView(stampRight, sr);
        page.addView(pv, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView name = Ui.text(a, e.file.name(), 15, Ui.text, true);
        Ui.ellipsizeMiddle(name);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2); nl.topMargin = dp(10);
        page.addView(name, nl);
        page.addView(Ui.text(a, Report.size(e.file.size) + " · " + Ui.date(e.file.mtime) + " · " + Tags.sourceOf(e.file), 13, Ui.text2, false));
        String why = e.suggested == null ? "Nothing suggested for this file" : e.suggested.technique + (e.suggested.why == null || e.suggested.why.isEmpty() ? "" : ": " + e.suggested.why);
        TextView w = Ui.text(a, why, 13, Ui.text, false);
        w.setMaxLines(2);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, -2); wl.topMargin = dp(4);
        page.addView(w, wl);
        page.addView(Ui.text(a, "Now: " + FinalPlan.actionLabel(e.action), 13, PlanScreen.color(e.action), true));

        // the copies of this photo or moment: a strip, compare, see them all
        final Group g = Group.of(e.file);
        if (g != null) page.addView(groupStrip(g, e.file), new LinearLayout.LayoutParams(-1, -2));

        TextView hint = Ui.text(a, "Swipe up for the full analysis", 12, Ui.text2, true);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2); hl.topMargin = dp(8);
        page.addView(hint, hl);

        // page 2: the analysis
        analysis(card, e);

        final SwipeFrame holder = new SwipeFrame(a);
        holder.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        holder.setContentDescription(e.file.name() + ", " + Report.size(e.file.size) + ". " + why + ". Now: " + FinalPlan.actionLabel(e.action)
                + (g != null ? ". " + g.relation() : "") + ". Use the buttons below. Scroll down for the full analysis.");
        pv.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ViewerScreen(a, e.file)); } });
        body.addView(holder, new FrameLayout.LayoutParams(-1, -1));
        front = holder;
        updateCardBottom();
    }

    private TextView stamp(String word, int color, float rotation) {
        TextView t = Ui.text(a, word, 22, color, true);
        GradientDrawable g = Ui.round(Ui.alpha(Ui.bg, 0xCC), dp(8));
        g.setStroke(dp(3), color);
        t.setBackground(g);
        t.setPadding(dp(12), dp(4), dp(12), dp(4));
        t.setRotation(rotation);
        t.setAlpha(0f);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return t;
    }

    /** Thumbnails of the copies (★ best first, what each is set to) and buttons to compare them and see them all. */
    private View groupStrip(final Group g, final FileItem focus) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, 0);
        box.addView(Ui.text(a, g.relation(), 13, Ui.text, true));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = Ui.row(a);
        hs.addView(strip);
        int s = dp(64);
        for (final FileItem m : g.members) {
            FinalPlan.Entry me = PlanStore.entry(a, m.rel);
            boolean del = me != null && FinalPlan.DELETE.equals(me.action);
            FrameLayout t = new FrameLayout(a);
            t.setBackground(Ui.round(Ui.surface2, dp(10)));
            t.setClipToOutline(true);
            if (m == focus) t.setForeground(Ui.outlineDrawable(a, Ui.accent, 3));
            ImageView ti = new ImageView(a);
            ti.setScaleType(ImageView.ScaleType.CENTER_CROP);
            t.addView(ti, new FrameLayout.LayoutParams(-1, -1));
            Thumbs.load(ti, m, s);
            TextView b = Ui.text(a, (m == g.best ? "★ " : "") + (del ? "DEL" : "KEEP"), 10, 0xFFFFFFFF, true);
            b.setBackground(Ui.round(del ? Ui.REMOVE : Ui.KEEP, dp(4)));
            b.setPadding(dp(4), dp(1), dp(4), dp(1));
            t.addView(b, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));
            t.setContentDescription((m == g.best ? "Best shot, " : "") + (del ? "to delete" : "to keep") + ". Double tap to look at it.");
            t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ViewerScreen(a, m)); } });
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(s, s); tl.rightMargin = dp(6);
            strip.addView(t, tl);
        }
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2); hl.topMargin = dp(6);
        box.addView(hs, hl);
        LinearLayout btns = Ui.row(a);
        Button cmp = Ui.button(a, "Compare side by side", false);
        cmp.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { SimilarScreen.compare(a, g, focus); } });
        Button all = Ui.button(a, "View similar (" + g.members.size() + ")", false);
        all.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new SimilarScreen(a, focus)); } });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, -2, 1); b1.rightMargin = dp(6);
        btns.addView(cmp, b1);
        btns.addView(all, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(6);
        box.addView(btns, bl);
        return box;
    }

    /** The full analysis under the picture: verdict, options, rules that match, everything the app found, the file. */
    private void analysis(LinearLayout card, FinalPlan.Entry e) {
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2); hl.topMargin = dp(20);
        card.addView(Ui.heading(a, "Analysis", 18), hl);
        Group g = Group.of(e.file);
        if (g != null && g.best != e.file) {
            List<String> why = g.whyBest(e.file);
            if (!why.isEmpty()) section(card, "Why the ★ best shot is kept instead", java.util.Collections.singletonList(new String[]{g.note(g.best), join(why)}));
        }
        List<com.storageplanner.core.Explain.Section> l;
        try { l = com.storageplanner.core.Explain.of(e, Session.tags(), RulesStore.get(a), Session.result.now); }
        catch (Throwable t) { l = new ArrayList<com.storageplanner.core.Explain.Section>(); }
        for (com.storageplanner.core.Explain.Section s : l) section(card, s.title, s.lines);
    }

    private static String join(List<String> l) { StringBuilder b = new StringBuilder(); for (String s : l) b.append(b.length() == 0 ? "" : ", ").append(s); return b.toString(); }

    private void section(LinearLayout card, String title, List<String[]> lines) {
        TextView h = Ui.text(a, title.toUpperCase(Locale.ROOT), 12, Ui.accent, true);
        h.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2); tl.topMargin = dp(14);
        card.addView(h, tl);
        for (String[] ln : lines) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));
            row.addView(Ui.text(a, ln[0], 13, Ui.text2, false));
            row.addView(Ui.text(a, ln[1], 14, Ui.text, false));
            row.setContentDescription(ln[0] + ": " + ln[1]);
            card.addView(row, new LinearLayout.LayoutParams(-1, -2));
            View div = Ui.divider(a);
            card.addView(div, new LinearLayout.LayoutParams(-1, 1));
        }
    }

    private void updateCardBottom() {
        updateSummary();
        bottom.removeAllViews();
        if (!cards) return;
        if (cardAt < tab.size()) {
            final FinalPlan.Entry e = tab.get(cardAt);
            Button left = Ui.button(a, "←  Keep", false);
            left.setTextColor(Ui.keepInk);
            left.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { decide(e, FinalPlan.KEEP, -1); } });
            final String to = rightAction();
            Button right = Ui.button(a, FinalPlan.actionLabel(to) + "  →", true);
            right.setBackground(Ui.round(PlanScreen.fill(to), dp(24))); Ui.pressable(right); right.setTextColor(0xFFFFFFFF);
            right.setEnabled(FinalPlan.possible(e, to)); right.setAlpha(right.isEnabled() ? 1f : 0.5f);
            right.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { decide(e, to, +1); } });
            LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(52), 1); l1.rightMargin = dp(8);
            bottom.addView(left, l1);
            bottom.addView(right, new LinearLayout.LayoutParams(0, dp(52), 1));
        }
        if (!undo.isEmpty()) {
            Button u = Ui.button(a, "↶", false);
            u.setContentDescription("Undo");
            u.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { undoLast(); } });
            LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(dp(56), dp(52)); ul.leftMargin = dp(8);
            bottom.addView(u, ul);
        }
        if (cardAt < tab.size())
            summary.setText((cardAt + 1) + " of " + tab.size() + " · swipe right to " + FinalPlan.actionLabel(rightAction()).toLowerCase(Locale.ROOT)
                    + ", left to keep, up for the analysis");
    }

    private void decide(final FinalPlan.Entry e, final String to, int dir) {
        if (locked()) { lockedToast(); return; }
        if (animating) return;
        Runnable done = new Runnable() {
            public void run() {
                animating = false;
                if (!to.equals(e.action) && FinalPlan.possible(e, to)) {
                    String[] before = {e.action};
                    undo.push(new Object[]{new ArrayList<FinalPlan.Entry>(Collections.singletonList(e)), before});
                    PlanStore.set(a, Collections.singletonList(e), to);
                } else undo.push(new Object[]{new ArrayList<FinalPlan.Entry>(), new String[0]});
                cardAt++;
                drawTools();
                showCard();
            }
        };
        boolean anim = android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
        if (front == null || !anim) { done.run(); return; }
        animating = true;
        if (dir > 0 && stampRight != null) stampRight.setAlpha(1f);
        if (dir < 0 && stampLeft != null) stampLeft.setAlpha(1f);
        float w = Math.max(front.getWidth(), dp(320));
        front.animate().translationX(dir * w * 1.3f).rotation(dir * 14f).alpha(0f).setDuration(220).withEndAction(done).start();
    }

    /**
     * The card's frame: lets the card scroll up and down (to the analysis) and takes a sideways drag as a swipe, showing
     * the KEEP or DELETE stamp as it goes.
     */
    private final class SwipeFrame extends FrameLayout {
        private float x0, y0, dx;
        private boolean dragging;
        private VelocityTracker vt;
        private final int slop = ViewConfiguration.get(a).getScaledTouchSlop();

        SwipeFrame(android.content.Context c) { super(c); }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (animating || cardAt >= tab.size()) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = ev.getRawX(); y0 = ev.getRawY(); dx = 0; dragging = false;
                    if (vt != null) vt.recycle();
                    vt = VelocityTracker.obtain(); vt.addMovement(ev);
                    return false;
                case MotionEvent.ACTION_MOVE: {
                    if (vt != null) vt.addMovement(ev);
                    float mx = ev.getRawX() - x0, my = ev.getRawY() - y0;
                    if (Math.abs(mx) > slop * 1.5f && Math.abs(mx) > Math.abs(my) * 1.4f) { dragging = true; getParent().requestDisallowInterceptTouchEvent(true); return true; }
                    return false;
                }
                default: return false;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            if (!dragging) return ev.getActionMasked() == MotionEvent.ACTION_DOWN;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    if (vt != null) vt.addMovement(ev);
                    dx = ev.getRawX() - x0;
                    setTranslationX(dx);
                    setRotation(dx / Math.max(1, getWidth()) * 10f);
                    float c = Math.min(getWidth() * 0.25f, dp(90));
                    if (stampRight != null) stampRight.setAlpha(Math.max(0f, Math.min(1f, dx / c)));
                    if (stampLeft != null) stampLeft.setAlpha(Math.max(0f, Math.min(1f, -dx / c)));
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    float vx = 0;
                    if (vt != null) { vt.addMovement(ev); vt.computeCurrentVelocity(1000); vx = vt.getXVelocity(); vt.recycle(); vt = null; }
                    float commit = Math.min(getWidth() * 0.25f, dp(90));
                    FinalPlan.Entry e = tab.get(cardAt);
                    dragging = false;
                    if (dx > commit || vx > dp(300) && dx > 0) decide(e, rightAction(), +1);
                    else if (dx < -commit || vx < -dp(300) && dx < 0) decide(e, FinalPlan.KEEP, -1);
                    else snapBack();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    if (vt != null) { vt.recycle(); vt = null; }
                    dragging = false;
                    snapBack();
                    return true;
            }
            return true;
        }

        private void snapBack() {
            animate().translationX(0).rotation(0).setDuration(150).start();
            if (stampRight != null) stampRight.setAlpha(0f);
            if (stampLeft != null) stampLeft.setAlpha(0f);
        }
    }

    /** Where a file comes from, for the card ("camera photo", "chat image (received)"). */
    private static final class Tags {
        static String sourceOf(FileItem f) { return com.storageplanner.core.Tags.source(f); }
    }
}
