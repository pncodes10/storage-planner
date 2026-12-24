package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.Context;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Report;
import com.storageplanner.core.Piles;
import com.storageplanner.core.ReviewPlan;
import com.storageplanner.core.SortOrder;
import com.storageplanner.core.Sureness;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One section of a file type (exact copies, shots of the same moment, blurry...): its planned files as a grid or as cards.
 * Grid: pinch (or the - and + buttons) to zoom between small, medium and large tiles; copies stay together in a group, the
 * best copy (star) first, with a tick once the group is reviewed; tap switches a file between the suggestion and keep,
 * long-press opens keep / compress / delete. Cards: one group (copies) or one file at a time. A file counts as reviewed when
 * its tile was on screen for a quarter of a second (at least half visible, not while the list flies past), or its card was
 * shown, or you decided on it. Its size strip turns green then. A group's heading marks nothing: only tiles do.
 * "Sort" puts both in another order (core/SortOrder), which is remembered; by how sure, each group has a heading.
 */
public final class SectionScreen extends Screen {
    private static final int GOLD = 0xFFFFC83D;
    private static final int[] COLS = {5, 3, 1};

    private final String type, id;
    private boolean cards;
    private int zoom;                                              // 0 small, 1 medium, 2 large
    private int cardAt;
    private FinalPlan.Entry focus;                                 // the copy shown large on a group card

    /** A group of copies (g != null) or one file on its own. members: the ★ best copy first; planned: those the plan acts on. */
    private static final class Unit {
        Group g; FileItem best; String title;
        SortOrder.Key key;
        final List<FinalPlan.Entry> members = new ArrayList<FinalPlan.Entry>(), planned = new ArrayList<FinalPlan.Entry>();
    }

    private final List<Unit> units = new ArrayList<Unit>();
    private final Map<String, Unit> unitOf = new HashMap<String, Unit>();
    private String order;                                          // SortOrder, as this section has it
    private final List<Object[]> rows = new ArrayList<Object[]>();       // {"h", Unit}, {"c", List<Entry>, Unit} or {"s", heading}
    private Set<String> reviewed = new java.util.HashSet<String>();
    private boolean copySection;

    private LinearLayout root, toolbar;
    private TextView summary;
    private FrameLayout body;
    private LinearLayout bottom;
    private ListView grid;
    private DwellWatch watch;
    private Adapter adapter;
    private TextView gridBtn, cardsBtn, sortBtn;

    public SectionScreen(MainActivity a, String type, String id) {
        super(a);
        this.type = type; this.id = id;
        android.content.SharedPreferences p = a.getSharedPreferences("review", 0);
        cards = p.getBoolean("cards", false);
        zoom = Math.max(0, Math.min(2, p.getInt("zoom", 1)));
        order = SortOrder.of(p.getString("sort", SortOrder.SAVING), SortOrder.forSection(id));
    }

    public String title() { return ReviewPlan.sectionTitle(id); }

    @Override public String descriptor() { return "section:" + type + ":" + id; }

    private boolean locked() { return PlanStore.locked(); }

    private void lockedToast() { a.toast(PlanStore.lockedText()); }

    protected View build() {
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(6), dp(12), dp(8));
        toolbar = Ui.row(a);
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        summary = Ui.text(a, "", 13, Ui.text2, false);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout line = Ui.row(a);
        line.addView(summary, new LinearLayout.LayoutParams(0, -2, 1));
        sortBtn = Ui.chip(a, "Sort", false);
        sortBtn.setMinHeight(dp(40));
        sortBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { chooseOrder(); } });
        LinearLayout.LayoutParams so = new LinearLayout.LayoutParams(-2, -2); so.leftMargin = dp(8);
        line.addView(sortBtn, so);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(8);
        root.addView(line, sl);
        body = new FrameLayout(a);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, 0, 1); bl.topMargin = dp(6);
        root.addView(body, bl);
        bottom = Ui.row(a);
        LinearLayout.LayoutParams bol = new LinearLayout.LayoutParams(-1, -2); bol.topMargin = dp(6);
        root.addView(bottom, bol);

        grid = new ListView(a);
        grid.setDivider(null);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        watch = new DwellWatch(grid) {
            boolean counts(int row) {
                if (row >= rows.size() || !"c".equals(rows.get(row)[0])) return false;
                for (FinalPlan.Entry e : tiles(row)) if (!Reviews.is(a, e)) return true;
                return false;
            }
            void seen(List<Integer> up) {
                List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
                for (int row : up) if (row < rows.size()) l.addAll(tiles(row));
                Reviews.mark(a, l);
                reviewed = Reviews.set(a, PlanStore.entries(a));
                adapter.notifyDataSetChanged();
                updateSummary();
            }
        };
        load();
        return root;
    }

    @Override public void refresh() { if (root != null) load(); }

    // ------------------------------------------------------------------ data
    private void load() {
        // where you are, by file: the plan may have been made again since (more files, another order)
        String at = null, card = cards && cardAt < units.size() ? units.get(cardAt).members.get(0).file.rel : null;
        int top = 0;
        boolean end = cards && !units.isEmpty() && cardAt >= units.size();
        for (int i = 0, first = grid.getFirstVisiblePosition(); at == null && !cards && i < grid.getChildCount(); i++)
            if (first + i < rows.size() && "c".equals(rows.get(first + i)[0])) { at = tiles(first + i).get(0).file.rel; top = grid.getChildAt(i).getTop(); }
        List<FinalPlan.Entry> all = PlanStore.entries(a);
        List<FinalPlan.Entry> files = ReviewPlan.section(all, type, id, Reviews.keyer());
        copySection = ReviewPlan.copySection(id);
        reviewed = Reviews.set(a, all);
        units.clear(); unitOf.clear();
        if (copySection) {
            for (List<FinalPlan.Entry> gl : ReviewPlan.groups(files, Reviews.keyer())) {
                Unit u = new Unit();
                Group g = Group.of(gl.get(0).file);
                if (g != null) {
                    u.g = g; u.best = g.best;
                    for (FileItem m : g.members) { FinalPlan.Entry me = PlanStore.entry(a, m.rel); if (me != null) u.members.add(me); }
                    for (FinalPlan.Entry e : gl) if (!u.members.contains(e)) u.members.add(e);
                    u.title = stripExt(g.best.name()) + ", " + u.members.size() + " copies";
                } else u.members.addAll(gl);
                u.planned.addAll(gl);
                units.add(u);
            }
        } else {
            for (FinalPlan.Entry e : files) { Unit u = new Unit(); u.members.add(e); u.planned.add(e); units.add(u); }
        }
        for (Unit u : units) { u.key = SortOrder.key(u.planned); for (FinalPlan.Entry e : u.members) unitOf.put(e.file.rel, u); }
        sortUnits();
        if (focus != null && !unitOf.containsKey(focus.file.rel)) focus = null;
        if (end) cardAt = units.size();
        else if (cardAt >= units.size()) cardAt = 0;
        if (card != null && unitOf.containsKey(card)) cardAt = units.indexOf(unitOf.get(card));
        buildRows();
        drawToolbar();
        show();
        if (at != null) for (int i = 0; i < rows.size(); i++) {
            if (!"c".equals(rows.get(i)[0])) continue;
            boolean here = false;
            for (FinalPlan.Entry e : tiles(i)) here |= e.file.rel.equals(at);
            if (here) { grid.setSelectionFromTop(i, top); break; }
        }
        updateSummary();
    }

    private void sortUnits() {
        final java.util.Comparator<SortOrder.Key> by = SortOrder.by(order);
        Collections.sort(units, new java.util.Comparator<Unit>() { public int compare(Unit x, Unit y) { return by.compare(x.key, y.key); } });
    }

    private void chooseOrder() {
        final String[] have = SortOrder.forSection(id), labels = new String[have.length];
        int now = 0;
        for (int i = 0; i < have.length; i++) { labels[i] = SortOrder.label(have[i]); if (have[i].equals(order)) now = i; }
        new AlertDialog.Builder(a).setTitle("Sort").setSingleChoiceItems(labels, now, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int i) { d.dismiss(); if (!have[i].equals(order)) setOrder(have[i]); }
        }).setNegativeButton("Cancel", null).show();
    }

    /** Another order: the list starts at its top again, the cards at the first one not reviewed. */
    private void setOrder(String to) {
        order = to;
        a.getSharedPreferences("review", 0).edit().putString("sort", order).apply();
        sortUnits();
        openAtFirst();
        buildRows();
        show();
        updateSummary();
    }

    /** The cards open on the first group or file not reviewed yet. */
    private void openAtFirst() {
        cardAt = 0; focus = null;
        for (int i = 0; i < units.size(); i++) if (!unitReviewed(units.get(i))) { cardAt = i; break; }
    }

    @SuppressWarnings("unchecked") private List<FinalPlan.Entry> tiles(int row) { return (List<FinalPlan.Entry>) rows.get(row)[1]; }

    private static String stripExt(String n) { int d = n.lastIndexOf('.'); return d > 0 ? n.substring(0, d) : n; }

    private int cols() { return COLS[zoom]; }

    private void buildRows() {
        rows.clear();
        int cols = cols();
        List<FinalPlan.Entry> cur = null;
        String under = null;
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            if (SortOrder.SURE.equals(order) && (i == 0 || !same(under, u.key.group))) {
                under = u.key.group;
                int n = 0;
                for (Unit x : units) if (same(under, x.key.group)) n++;
                rows.add(new Object[]{"s", Sureness.label(under), Piles.count(n, copySection ? "group" : "file") + " · " + Sureness.hint(under)});
                cur = null;
            }
            if (u.g != null) {
                rows.add(new Object[]{"h", u});
                for (int k = 0; k < u.members.size(); k += cols)
                    rows.add(new Object[]{"c", new ArrayList<FinalPlan.Entry>(u.members.subList(k, Math.min(u.members.size(), k + cols))), u});
                cur = null;
            } else {
                if (cur == null || cur.size() == cols) { cur = new ArrayList<FinalPlan.Entry>(); rows.add(new Object[]{"c", cur, null}); }
                cur.add(u.members.get(0));
            }
        }
    }

    private static boolean same(String x, String y) { return x == null ? y == null : x.equals(y); }

    private boolean unitReviewed(Unit u) { return ReviewPlan.allReviewed(u.planned, reviewed); }

    private void updateSummary() {
        int planned = 0, rev = 0;
        long frees = 0;                                        // what you reviewed frees
        for (Unit u : units) for (FinalPlan.Entry e : u.planned) { planned++; if (reviewed.contains(e.file.rel)) { rev++; frees += e.saved(); } }
        String s;
        if (ReviewPlan.REST.equals(id)) s = Piles.count(units.size(), "file") + " kept as " + (units.size() == 1 ? "it is" : "they are") + ". Tap to look; long-press to change one.";
        else {
            s = String.format(Locale.US, "Reviewed %,d of %,d · frees %s", rev, planned, Report.size(frees));
            if (copySection) {
                int g = 0, gr = 0;
                for (Unit u : units) { g++; if (unitReviewed(u)) gr++; }
                s += String.format(Locale.US, " · %,d of %,d groups", gr, g);
            }
        }
        summary.setText(s);
        sortBtn.setVisibility(units.size() > 1 ? View.VISIBLE : View.GONE);
        sortBtn.setContentDescription("Sort. Now: " + SortOrder.label(order) + ". Double tap to change.");
        bottom.removeAllViews();
        if (!ReviewPlan.REST.equals(id) && planned > rev) {
            Button b = Ui.button(a, "Mark the rest of this section reviewed", false);
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { markRest(); } });
            bottom.addView(b, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void markRest() {
        List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
        for (Unit u : units) l.addAll(u.members);
        Reviews.mark(a, l);
        reviewed = Reviews.set(a, PlanStore.entries(a));
        a.toast("The rest of this section is marked reviewed.");
        if (cards) showCard(); else adapter.notifyDataSetChanged();
        updateSummary();
    }

    // ------------------------------------------------------------------ toolbar
    private void drawToolbar() {
        toolbar.removeAllViews();
        gridBtn = seg("Grid", !cards, new View.OnClickListener() { public void onClick(View v) { setCards(false); } });
        cardsBtn = seg("Cards", cards, new View.OnClickListener() { public void onClick(View v) { setCards(true); } });
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1); l1.rightMargin = dp(6);
        toolbar.addView(gridBtn, l1);
        toolbar.addView(cardsBtn, new LinearLayout.LayoutParams(0, -2, 1));
        if (!cards) {
            TextView minus = zoomButton("−", "Smaller tiles, more per row", -1), plus = zoomButton("+", "Bigger tiles, fewer per row", +1);
            LinearLayout.LayoutParams zl = new LinearLayout.LayoutParams(dp(44), dp(40)); zl.leftMargin = dp(8);
            toolbar.addView(minus, zl);
            LinearLayout.LayoutParams zl2 = new LinearLayout.LayoutParams(dp(44), dp(40)); zl2.leftMargin = dp(6);
            toolbar.addView(plus, zl2);
        }
    }

    private TextView seg(String label, boolean on, View.OnClickListener l) {
        TextView t = Ui.chip(a, label, on);
        t.setTextSize(14);
        t.setMinHeight(dp(40));
        t.setContentDescription(label + (on ? ", selected" : ""));
        t.setOnClickListener(l);
        return t;
    }

    private TextView zoomButton(String label, String desc, final int dir) {
        TextView t = Ui.chip(a, label, false);
        t.setTextSize(18);
        t.setContentDescription(desc);
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { zoom(dir); } });
        return t;
    }

    private void setCards(boolean on) {
        if (cards == on) return;
        cards = on;
        a.getSharedPreferences("review", 0).edit().putBoolean("cards", cards).apply();
        if (cards) openAtFirst();
        drawToolbar(); show(); updateSummary();
    }

    /** dir +1 = bigger tiles (fewer per row), -1 = smaller. */
    private void zoom(int dir) {
        int z = Math.max(0, Math.min(2, zoom + dir));
        if (z == zoom || cards) return;
        zoom = z;
        a.getSharedPreferences("review", 0).edit().putInt("zoom", zoom).apply();
        int first = grid.getFirstVisiblePosition();
        buildRows();
        adapter = new Adapter();
        grid.setAdapter(adapter);
        grid.setSelection(Math.min(first, Math.max(0, rows.size() - 1)));
        a.toast(zoom == 0 ? "Small tiles" : zoom == 1 ? "Medium tiles" : "Large tiles");
        watch.again();
    }

    /** Takes a pinch: spread = bigger tiles, pinch = smaller. */
    private final class PinchFrame extends FrameLayout {
        private final ScaleGestureDetector sgd;
        private float acc = 1f;
        private boolean scaling;

        PinchFrame(Context c) {
            super(c);
            sgd = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScaleBegin(ScaleGestureDetector d) { acc = 1f; scaling = true; return true; }
                @Override public boolean onScale(ScaleGestureDetector d) { acc *= d.getScaleFactor(); return true; }
                @Override public void onScaleEnd(ScaleGestureDetector d) {
                    scaling = false;
                    if (acc > 1.2f) zoom(+1); else if (acc < 0.83f) zoom(-1);
                }
            });
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
            sgd.onTouchEvent(ev);
            return ev.getPointerCount() > 1 || scaling;
        }

        @Override public boolean onTouchEvent(MotionEvent ev) { sgd.onTouchEvent(ev); return true; }
    }

    // ------------------------------------------------------------------ body
    private void show() {
        body.removeAllViews();
        if (units.isEmpty()) {
            TextView t = Ui.text(a, "Nothing here.", 15, Ui.text2, false);
            t.setGravity(Gravity.CENTER);
            body.addView(t, new FrameLayout.LayoutParams(-1, -1));
            return;
        }
        if (!cards) {
            PinchFrame pf = new PinchFrame(a);
            if (grid.getParent() instanceof ViewGroup) ((ViewGroup) grid.getParent()).removeView(grid);
            pf.addView(grid, new FrameLayout.LayoutParams(-1, -1));
            body.addView(pf, new FrameLayout.LayoutParams(-1, -1));
            adapter = new Adapter();
            grid.setAdapter(adapter);
            watch.again();
            return;
        }
        showCard();
    }

    @Override public void onHide() { if (watch != null) watch.stop(); }

    // ------------------------------------------------------------------ changes
    private void afterChange() {
        reviewed = Reviews.set(a, PlanStore.entries(a));
        watch.again();
        if (cards) showCard(); else adapter.notifyDataSetChanged();
        updateSummary();
    }

    /** Sets these files' action (your choice). A group always keeps one copy: a delete that would remove the last one is left out. */
    private void setAction(List<FinalPlan.Entry> l, String to) {
        if (locked()) { lockedToast(); return; }
        List<FinalPlan.Entry> ch = new ArrayList<FinalPlan.Entry>();
        for (FinalPlan.Entry e : l) if (!to.equals(e.action) && FinalPlan.possible(e, to)) ch.add(e);
        boolean blocked = false;
        if (FinalPlan.DELETE.equals(to)) {
            for (int i = ch.size() - 1; i >= 0; i--) {
                Unit u = unitOf.get(ch.get(i).file.rel);
                if (u == null || u.g == null) continue;
                int left = 0;
                for (FinalPlan.Entry m : u.members) if (!FinalPlan.DELETE.equals(m.action) && !ch.contains(m)) left++;
                if (left == 0) { ch.remove(i); blocked = true; }
            }
        }
        if (blocked) a.toast("At least one copy stays.");
        if (!ch.isEmpty()) PlanStore.set(a, ch, to);
        Reviews.mark(a, l);
        afterChange();
    }

    /** Tap on a tile: the suggestion <-> keep. */
    private void tap(FinalPlan.Entry e) {
        if (ReviewPlan.REST.equals(id)) { a.push(new ViewerScreen(a, e.file)); return; }
        String to;
        if (FinalPlan.KEEP.equals(e.action)) to = FinalPlan.KEEP.equals(e.suggestedAction) ? FinalPlan.DELETE : e.suggestedAction;
        else to = FinalPlan.KEEP;
        if (!FinalPlan.possible(e, to)) to = FinalPlan.DELETE;
        setAction(Collections.singletonList(e), to);
    }

    /** Long-press: keep / compress / delete for this file, or look closer. */
    private void showActions(final FinalPlan.Entry e) {
        LinearLayout v = new LinearLayout(a);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackgroundColor(Ui.surface);
        v.setPadding(dp(18), dp(16), dp(18), dp(10));
        TextView name = Ui.text(a, e.file.name(), 16, Ui.text, true);
        Ui.ellipsizeMiddle(name);
        v.addView(name);
        v.addView(Ui.text(a, Report.size(e.file.size) + " · " + Ui.date(e.file.mtime), 13, Ui.text2, false));
        final AlertDialog[] dlg = new AlertDialog[1];
        for (final String act : FinalPlan.ACTIONS) {
            boolean ok = FinalPlan.possible(e, act);
            LinearLayout chip = Ui.actionChip(a, act, FinalPlan.actionLabel(act), act.equals(e.action));
            chip.setEnabled(ok); chip.setAlpha(ok ? 1f : 0.4f);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) { dlg[0].dismiss(); setAction(Collections.singletonList(e), act); }
            });
            Ui.addView(v, chip, 10);
        }
        String back = PlanStore.backLabel(e);
        if (back != null) Ui.add(v, Ui.link(a, back, new View.OnClickListener() {
            public void onClick(View x) {
                dlg[0].dismiss();
                if (locked()) { lockedToast(); return; }
                PlanStore.back(a, e);
                FinalPlan.Entry now = PlanStore.entry(a, e.file.rel);
                load();                                                     // it may belong to another section now
                a.toast(now == null || FinalPlan.KEEP.equals(now.action) ? "The plan keeps this file." : "Suggested again: " + FinalPlan.actionLabel(now.action).toLowerCase(Locale.ROOT) + ".");
            }
        }), 6);
        TextView look = Ui.link(a, "Look closer", new View.OnClickListener() {
            public void onClick(View x) { dlg[0].dismiss(); a.push(new ViewerScreen(a, e.file)); }
        });
        Ui.add(v, look, 6);
        dlg[0] = new AlertDialog.Builder(a).setView(v).create();
        dlg[0].show();
    }

    // ------------------------------------------------------------------ grid
    private final class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int i) { return "h".equals(rows.get(i)[0]) ? 0 : "c".equals(rows.get(i)[0]) ? 1 : 2; }

        @SuppressWarnings("unchecked")
        public View getView(int i, View v, ViewGroup parent) {
            Object[] r = rows.get(i);
            if ("h".equals(r[0])) {
                Header h = v == null ? new Header() : (Header) v.getTag();
                h.bind((Unit) r[1]);
                return h.root;
            }
            if ("s".equals(r[0])) return sureHeading((String) r[1], (String) r[2]);
            Line ln = v == null ? new Line() : (Line) v.getTag();
            ln.bind((List<FinalPlan.Entry>) r[1], (Unit) r[2]);
            return ln.root;
        }
    }

    /** The heading of one of the three groups, when sorted by how sure (at most four in a list: never recycled). */
    private View sureHeading(String title, String sub) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(2), dp(14), 0, dp(8));
        l.addView(Ui.heading(a, title, 18));
        l.addView(Ui.text(a, sub, 12, Ui.text2, false));
        l.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
        l.setContentDescription(title + ", " + sub.replace(" · ", ", "));
        return l;
    }

    /** A group's heading: name, copies, what it frees, Compare for pictures, and a tick once reviewed. */
    private final class Header {
        final LinearLayout root = Ui.row(a);
        final TextView title = Ui.text(a, "", 15, Ui.text, true), sub = Ui.text(a, "", 12, Ui.text2, false);
        final FrameLayout tickHolder = new FrameLayout(a);
        final TextView compare = Ui.chip(a, "Compare", false);

        Header() {
            root.setPadding(dp(2), dp(12), 0, dp(6));
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            Ui.ellipsizeMiddle(title);
            col.addView(title); col.addView(sub);
            root.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, dp(40)); cl.rightMargin = dp(8);
            root.addView(compare, cl);
            root.addView(tickHolder, new LinearLayout.LayoutParams(dp(28), dp(28)));
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            root.setTag(this);
        }

        void bind(final Unit u) {
            int pics = 0;
            for (FinalPlan.Entry e : u.members) if (FileKind.of(e.file) == FileKind.IMAGE && Thumbs.canPreview(e.file)) pics++;
            compare.setVisibility(pics >= 2 ? View.VISIBLE : View.GONE);
            compare.setContentDescription("Compare the " + u.members.size() + " copies of " + u.title + " side by side");
            compare.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new CompareScreen(a, u.g, null, null)); } });
            long frees = ReviewPlan.freed(u.planned, reviewed), bytes = 0; int del = 0;       // a copy made smaller is counted in its own section
            for (FinalPlan.Entry e : u.planned) if (FinalPlan.DELETE.equals(e.action)) { del++; bytes += e.file.size; }
            title.setText(u.title);
            String what = del + " to delete" + (del > 0 ? ", " + Report.size(bytes) : "") + (frees > 0 ? " · reviewed frees " + Report.size(frees) : "");
            sub.setText(what);
            tickHolder.removeAllViews();
            boolean done = unitReviewed(u);
            if (done) tickHolder.addView(Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 26), new FrameLayout.LayoutParams(-1, -1));
            root.setContentDescription(u.title + ", " + what.replace(" · ", ", ") + (done ? ", reviewed" : ""));
        }
    }

    private int cellW(int cols) {
        int avail = a.getResources().getDisplayMetrics().widthPixels - dp(24);
        return (avail - dp(4) * (cols - 1)) / cols;
    }

    private final class Line {
        final LinearLayout root = Ui.row(a);
        final Cell[] cells;

        Line() {
            int cols = cols();
            cells = new Cell[cols];
            int w = cellW(cols), h = cols == 1 ? (int) (w * 0.66f) : w;
            for (int k = 0; k < cols; k++) {
                cells[k] = new Cell(w, h, cols);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
                if (k < cols - 1) lp.rightMargin = dp(4);
                root.addView(cells[k].root, lp);
            }
            root.setPadding(0, 0, 0, dp(4));
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            root.setTag(this);
        }

        void bind(List<FinalPlan.Entry> l, Unit u) {
            for (int k = 0; k < cells.length; k++) {
                if (k < l.size()) { cells[k].root.setVisibility(View.VISIBLE); cells[k].bind(l.get(k), u == null ? unitOf.get(l.get(k).file.rel) : u); }
                else cells[k].root.setVisibility(View.INVISIBLE);
            }
        }
    }

    private final class Cell {
        final FrameLayout root = new FrameLayout(a);
        final ImageView iv = new ImageView(a);
        final TextView ext = Ui.text(a, "", 13, 0xFFFFFFFF, true), caption = Ui.text(a, "", 11, 0xFFFFFFFF, false), star = Ui.text(a, "★", 16, GOLD, true);
        final ActionBadge badge;
        final int w, cols;
        FinalPlan.Entry e;

        Cell(int w, int h, int cols) {
            this.w = w; this.cols = cols;
            root.setBackground(Ui.round(Ui.surface2, dp(10)));
            root.setClipToOutline(true);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            ext.setGravity(Gravity.CENTER);
            root.addView(ext, new FrameLayout.LayoutParams(-1, -1));
            caption.setBackgroundColor(Ui.alpha(Ui.bg, 0xB0));
            caption.setPadding(dp(5), dp(2), dp(5), dp(2));
            caption.setMaxLines(cols == 1 ? 3 : 1);
            caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
            root.addView(caption, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            float bs = cols >= 5 ? 20 : cols == 3 ? 26 : 32;
            badge = new ActionBadge(a, bs);
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(bs), dp(bs), Gravity.TOP | Gravity.END);
            bl.setMargins(0, dp(4), dp(4), 0);
            root.addView(badge, bl);
            star.setShadowLayer(4f, 0f, 0f, 0xFF000000);
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            sl.setMargins(dp(5), dp(1), 0, 0);
            root.addView(star, sl);
            root.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (e != null) tap(e); } });
            root.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { if (e != null) showActions(e); return true; }
            });
        }

        void bind(FinalPlan.Entry en, Unit u) {
            e = en;
            FileItem f = en.file;
            boolean preview = Thumbs.canPreview(f) && FileKind.of(f) == FileKind.IMAGE || FileKind.of(f) == FileKind.VIDEO;
            if (preview) { ext.setText(""); Thumbs.load(iv, f, w); }
            else { iv.setImageDrawable(null); iv.setTag(null); String n = f.name(); int dot = n.lastIndexOf('.'); ext.setText(dot > 0 ? n.substring(dot + 1).toUpperCase(Locale.ROOT) : "FILE"); }
            boolean best = u != null && u.g != null && u.best == f;
            star.setVisibility(best ? View.VISIBLE : View.GONE);
            root.setForeground(best ? Ui.outlineDrawable(a, GOLD, 3) : null);
            badge.set(en.action);
            boolean seen = !ReviewPlan.REST.equals(id) && Reviews.is(a, en);
            caption.setBackgroundColor(Ui.alpha(seen ? Ui.reviewed : Ui.bg, 0xB0));
            if (cols >= 5) {                                       // too small for words: a thin green strip once reviewed
                caption.setVisibility(seen ? View.VISIBLE : View.GONE);
                caption.setText("");
                caption.setTextSize(3);
            } else {
                caption.setVisibility(View.VISIBLE);
                caption.setText(cols == 1 ? detail(en, u, best) : (best ? "best · " : "") + Report.size(f.size));
            }
            root.setContentDescription(f.name() + ", " + Report.size(f.size) + ", " + FinalPlan.actionLabel(en.action) + (best ? ", best copy" : "") + (seen ? ", reviewed" : "")
                    + ". Double tap to " + (ReviewPlan.REST.equals(id) ? "look at it" : "switch between keep and the suggestion") + ", long press for keep, compress or delete.");
        }
    }

    /** The large tile's caption: what happens, size, where from, and for a copy how it relates to the best one. */
    private String detail(FinalPlan.Entry e, Unit u, boolean best) {
        StringBuilder b = new StringBuilder();
        if (FinalPlan.KEEP.equals(e.action)) b.append(best ? "Kept: best copy" : "Keep");
        else if (FinalPlan.COMPRESS.equals(e.action)) b.append("Compress");
        else b.append("Delete");
        b.append(" · ").append(Report.size(e.file.size));
        if (FinalPlan.COMPRESS.equals(e.action) && e.saved() > 0) b.append(" → about ").append(Report.size(Math.max(0, e.file.size - e.saved())));
        b.append(" · ").append(com.storageplanner.core.Tags.source(e.file));
        if (u != null && u.g != null && !best) {
            if (u.g.kindOf(e.file) == Group.DUPLICATE) b.append(" · identical to the ★ copy");
            else b.append(" · ").append(u.g.note(e.file));
        } else if (u == null || u.g == null) {
            String why = e.suggested == null ? "" : e.suggested.technique;
            if (!why.isEmpty() && !FinalPlan.KEEP.equals(e.suggestedAction)) b.append(" · ").append(why);
        }
        if (FinalPlan.DELETE.equals(e.suggestedAction)) b.append(" · ").append(Sureness.label(Sureness.of(e)));
        return b.toString();
    }

    // ------------------------------------------------------------------ cards
    private ScrollView cardScroll;

    private void showCard() {
        body.removeAllViews();
        cardScroll = null;
        if (cardAt >= units.size()) {
            LinearLayout done = new LinearLayout(a);
            done.setOrientation(LinearLayout.VERTICAL);
            done.setGravity(Gravity.CENTER);
            done.addView(Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 64));
            TextView t = Ui.text(a, "You've gone through all " + PlanScreen.count(units.size(), copySection ? "group" : "file") + " here.", 16, Ui.text, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(12), 0, 0);
            done.addView(t);
            Button again = Ui.button(a, "Start again", false);
            again.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { cardAt = 0; focus = null; showCard(); } });
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2); al.topMargin = dp(12);
            done.addView(again, al);
            body.addView(done, new FrameLayout.LayoutParams(-1, -1));
            return;
        }
        Unit u = units.get(cardAt);
        if (!ReviewPlan.REST.equals(id)) {
            boolean fresh = false;
            for (FinalPlan.Entry e : u.members) if (!Reviews.is(a, e)) fresh = true;
            if (fresh) { Reviews.mark(a, u.members); reviewed = Reviews.set(a, PlanStore.entries(a)); updateSummary(); }
        }
        cardScroll = new ScrollView(a);
        cardScroll.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, 0, dp(12));
        cardScroll.addView(col, new FrameLayout.LayoutParams(-1, -2));
        if (u.g != null) groupCard(col, u); else singleCard(col, u.members.get(0));
        FlingFrame ff = new FlingFrame(a, u.g == null);
        ff.addView(cardScroll, new FrameLayout.LayoutParams(-1, -1));
        body.addView(ff, new FrameLayout.LayoutParams(-1, -1));
    }

    private int bigHeight() {
        int h = a.getResources().getDisplayMetrics().heightPixels;
        int w = a.getResources().getDisplayMetrics().widthPixels - dp(24);
        return Math.min((int) (w * 0.85f), (int) (h * 0.38f));
    }

    /** The large picture of a card: ★ in the corner for the best copy, the action icon, tap to look closer. */
    private FrameLayout bigWindow(final FinalPlan.Entry e, boolean best) {
        FrameLayout pv = new FrameLayout(a);
        pv.setBackground(Ui.round(Ui.track, dp(14)));
        pv.setClipToOutline(true);
        if (best) pv.setForeground(Ui.outlineDrawable(a, GOLD, 3));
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
            xc.addView(Ui.icon(a, PlanScreen.iconRes(type), PlanScreen.tint(type), 64));
            TextView x = Ui.text(a, dot > 0 ? n.substring(dot + 1).toUpperCase(Locale.ROOT) : "FILE", 22, Ui.text, true);
            x.setGravity(Gravity.CENTER);
            xc.addView(x);
            pv.addView(xc, new FrameLayout.LayoutParams(-1, -1));
        }
        ActionBadge badge = new ActionBadge(a, 34);
        badge.set(e.action);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.TOP | Gravity.END);
        bl.setMargins(0, dp(8), dp(8), 0);
        pv.addView(badge, bl);
        if (best) {
            TextView st = Ui.text(a, "★", 22, GOLD, true);
            st.setShadowLayer(5f, 0f, 0f, 0xFF000000);
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            sl.setMargins(dp(10), dp(4), 0, 0);
            pv.addView(st, sl);
        }
        pv.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ViewerScreen(a, e.file)); } });
        pv.setContentDescription(e.file.name() + ", " + FinalPlan.actionLabel(e.action) + (best ? ", best copy" : "") + ". Double tap to look closer.");
        return pv;
    }

    private String status(FinalPlan.Entry e, boolean best) {
        String s = FinalPlan.KEEP.equals(e.action) ? (best ? "Stays" : "Keep") : FinalPlan.COMPRESS.equals(e.action) ? "Compress" : "Delete";
        s += " · " + Report.size(e.file.size);
        if (FinalPlan.COMPRESS.equals(e.action) && e.saved() > 0) s += " → about " + Report.size(Math.max(0, e.file.size - e.saved()));
        s += " · " + com.storageplanner.core.Tags.source(e.file);
        if (e.file.width > 0 && e.file.height > 0) s += " · " + e.file.width + "×" + e.file.height;
        return s + " · " + Ui.date(e.file.mtime);
    }

    /** Keep / Compress / Delete for one file. */
    private LinearLayout actionRow(final FinalPlan.Entry e) {
        LinearLayout r = Ui.row(a);
        for (final String act : FinalPlan.ACTIONS) {
            boolean ok = FinalPlan.possible(e, act);
            LinearLayout chip = Ui.actionChip(a, act, FinalPlan.actionLabel(act), act.equals(e.action));
            chip.setEnabled(ok); chip.setAlpha(ok ? 1f : 0.4f);
            chip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setAction(Collections.singletonList(e), act); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (!FinalPlan.DELETE.equals(act)) lp.rightMargin = dp(6);
            r.addView(chip, lp);
        }
        return r;
    }

    private void groupCard(LinearLayout col, final Unit u) {
        FinalPlan.Entry bestEntry = null;
        for (FinalPlan.Entry m : u.members) if (m.file == u.best) bestEntry = m;
        if (focus == null || !u.members.contains(focus)) focus = bestEntry != null ? bestEntry : u.members.get(0);
        final FinalPlan.Entry fe = focus;
        final boolean focusBest = fe.file == u.best;
        col.addView(Ui.text(a, String.format(Locale.US, "Group %,d of %,d · %s · %d copies", cardAt + 1, units.size(), stripExt(u.best.name()), u.members.size()), 13, Ui.text2, false));
        FrameLayout pv = bigWindow(fe, focusBest);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, bigHeight()); pl.topMargin = dp(8);
        col.addView(pv, pl);
        TextView st = Ui.text(a, status(fe, focusBest), 13, Ui.text, false);
        st.setPadding(dp(4), dp(8), dp(4), dp(8));
        col.addView(st);
        col.addView(actionRow(fe));
        if (!focusBest) {
            TextView mk = Ui.link(a, "★ Make this the one that stays", new View.OnClickListener() {
                public void onClick(View v) {
                    List<FinalPlan.Entry> others = new ArrayList<FinalPlan.Entry>(u.members);
                    others.remove(fe);
                    setAction(Collections.singletonList(fe), FinalPlan.KEEP);
                    setAction(others, FinalPlan.DELETE);
                }
            });
            mk.setGravity(Gravity.CENTER);
            col.addView(mk, new LinearLayout.LayoutParams(-1, -2));
        }
        // the other copies, smaller; tap one to swap it into the large window
        LinearLayout rowL = null;
        int per = 3, n = 0;
        int tile = (a.getResources().getDisplayMetrics().widthPixels - dp(24) - dp(8)) / per;
        for (final FinalPlan.Entry m : u.members) {
            if (m == fe) continue;
            if (n % per == 0) {
                rowL = Ui.row(a);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(8);
                col.addView(rowL, rl);
            }
            boolean best = m.file == u.best;
            FrameLayout t = new FrameLayout(a);
            t.setBackground(Ui.round(Ui.surface2, dp(10)));
            t.setClipToOutline(true);
            if (best) t.setForeground(Ui.outlineDrawable(a, GOLD, 3));
            ImageView ti = new ImageView(a);
            ti.setScaleType(ImageView.ScaleType.CENTER_CROP);
            t.addView(ti, new FrameLayout.LayoutParams(-1, -1));
            Thumbs.load(ti, m.file, tile);
            ActionBadge bd = new ActionBadge(a, 24);
            bd.set(m.action);
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.END);
            bl.setMargins(0, dp(4), dp(4), 0);
            t.addView(bd, bl);
            if (best) {
                TextView s2 = Ui.text(a, "★", 16, GOLD, true);
                s2.setShadowLayer(4f, 0f, 0f, 0xFF000000);
                FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
                sl.setMargins(dp(5), dp(1), 0, 0);
                t.addView(s2, sl);
            }
            String label = copyLabel(u, m) + (best ? " · best" : "");
            TextView cap = Ui.text(a, label, 11, 0xFFFFFFFF, false);
            cap.setBackgroundColor(Ui.alpha(Ui.bg, 0xB0));
            cap.setPadding(dp(5), dp(2), dp(5), dp(2));
            cap.setSingleLine(true);
            cap.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.addView(cap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            t.setContentDescription(label + ", " + FinalPlan.actionLabel(m.action) + ". Double tap to show it large.");
            t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { focus = m; showCard(); } });
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(tile, tile);
            if (n % per < per - 1) tl.rightMargin = dp(4);
            rowL.addView(t, tl);
            n++;
        }
        // the whole group
        long frees = 0; int del = 0, comp = 0;
        for (FinalPlan.Entry m : u.members) { frees += m.saved(); if (FinalPlan.DELETE.equals(m.action)) del++; else if (FinalPlan.COMPRESS.equals(m.action)) comp++; }
        TextView ws = Ui.text(a, "Whole group · " + (del > 0 ? "deleting " + del : "deleting none") + (comp > 0 ? ", compressing " + comp : "") + " frees " + Report.size(frees), 13, Ui.text2, false);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, -2); wl.topMargin = dp(10);
        col.addView(ws, wl);
        final List<FinalPlan.Entry> others = ReviewPlan.others(u.members, u.best.rel);
        LinearLayout gr = Ui.row(a);
        LinearLayout keepAll = Ui.actionChip(a, FinalPlan.KEEP, "Keep all", false);
        keepAll.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setAction(u.members, FinalPlan.KEEP); } });
        LinearLayout compAll = Ui.actionChip(a, FinalPlan.COMPRESS, "Compress all", false);
        boolean anyCompress = false;
        for (FinalPlan.Entry m : u.members) if (FinalPlan.possible(m, FinalPlan.COMPRESS)) anyCompress = true;
        compAll.setEnabled(anyCompress); compAll.setAlpha(anyCompress ? 1f : 0.4f);
        compAll.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setAction(u.members, FinalPlan.COMPRESS); } });
        LinearLayout delOthers = Ui.actionChip(a, FinalPlan.DELETE, others.isEmpty() ? "Delete" : "Delete the " + others.size() + (others.size() == 1 ? " other" : " others"), true);
        delOthers.setEnabled(!others.isEmpty()); delOthers.setAlpha(others.isEmpty() ? 0.4f : 1f);
        delOthers.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                // the ★ copy stays, whatever it was set to
                FinalPlan.Entry keeper = null;
                for (FinalPlan.Entry m : u.members) if (m.file == u.best) keeper = m;
                if (keeper != null) setAction(Collections.singletonList(keeper), FinalPlan.KEEP);
                setAction(others, FinalPlan.DELETE);
            }
        });
        LinearLayout.LayoutParams g1 = new LinearLayout.LayoutParams(0, -2, 1); g1.rightMargin = dp(6);
        LinearLayout.LayoutParams g2 = new LinearLayout.LayoutParams(0, -2, 1); g2.rightMargin = dp(6);
        gr.addView(keepAll, g1); gr.addView(compAll, g2); gr.addView(delOthers, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams grl = new LinearLayout.LayoutParams(-1, -2); grl.topMargin = dp(6);
        col.addView(gr, grl);
        navRow(col, true);
    }

    private String copyLabel(Unit u, FinalPlan.Entry m) {
        if (u.g != null && u.g.isBurst()) { String n = u.g.note(m.file); int i = n.indexOf(" · "); return (i > 0 ? n.substring(0, i) : n).replace("★ ", ""); }
        String f = Group.folder(m.file);
        int s = f.lastIndexOf('/');
        return s >= 0 ? f.substring(s + 1) : f;
    }

    private void singleCard(LinearLayout col, final FinalPlan.Entry e) {
        col.addView(Ui.text(a, String.format(Locale.US, "%,d of %,d", cardAt + 1, units.size()), 13, Ui.text2, false));
        FrameLayout pv = bigWindow(e, false);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, bigHeight() + dp(60)); pl.topMargin = dp(8);
        col.addView(pv, pl);
        TextView st = Ui.text(a, status(e, false), 13, Ui.text, true);
        st.setPadding(dp(4), dp(8), dp(4), 0);
        col.addView(st);
        String why = com.storageplanner.core.Piles.why(e) + (FinalPlan.DELETE.equals(e.suggestedAction) ? " " + Sureness.label(Sureness.of(e)) + "." : "");
        TextView w = Ui.text(a, why, 13, Ui.text2, false);
        w.setPadding(dp(4), dp(2), dp(4), dp(8));
        col.addView(w);
        if (ReviewPlan.REST.equals(id) || FinalPlan.KEEP.equals(e.suggestedAction)) col.addView(actionRow(e));
        final String to = FinalPlan.KEEP.equals(e.suggestedAction) ? FinalPlan.DELETE : e.suggestedAction;
        LinearLayout r = Ui.row(a);
        LinearLayout left = Ui.actionChip(a, FinalPlan.KEEP, "← Keep", false);
        left.setMinimumHeight(dp(52));
        left.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { decideAndNext(e, FinalPlan.KEEP); } });
        LinearLayout right = Ui.actionChip(a, to, FinalPlan.actionLabel(to) + " →", true);
        right.setMinimumHeight(dp(52));
        boolean ok = FinalPlan.possible(e, to);
        right.setEnabled(ok); right.setAlpha(ok ? 1f : 0.4f);
        right.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { decideAndNext(e, to); } });
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1); l1.rightMargin = dp(8);
        r.addView(left, l1);
        r.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(6);
        col.addView(r, rl);
        navRow(col, false);
    }

    private void decideAndNext(FinalPlan.Entry e, String to) {
        setAction(Collections.singletonList(e), to);
        if (locked()) return;
        cardAt++; focus = null;
        showCard();
    }

    private void navRow(LinearLayout col, boolean next) {
        LinearLayout nav = Ui.row(a);
        Button prev = Ui.button(a, "← Previous", false);
        prev.setEnabled(cardAt > 0); prev.setAlpha(cardAt > 0 ? 1f : 0.4f);
        prev.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (cardAt > 0) { cardAt--; focus = null; showCard(); } } });
        Button nx = Ui.button(a, "Next →", next);
        nx.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { cardAt++; focus = null; showCard(); } });
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, -2, 1); p1.rightMargin = dp(8);
        nav.addView(prev, p1);
        nav.addView(nx, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2); nl.topMargin = dp(12);
        col.addView(nav, nl);
    }

    /** A sideways fling on a single-file card: right = the suggestion, left = keep (as the swipe cards were). */
    private final class FlingFrame extends FrameLayout {
        private final GestureDetector gd;

        FlingFrame(Context c, final boolean single) {
            super(c);
            gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                    if (!single || e1 == null || units.isEmpty() || cardAt >= units.size()) return false;
                    float dx = e2.getX() - e1.getX(), dy = e2.getY() - e1.getY();
                    if (Math.abs(dx) < dp(80) || Math.abs(dx) < Math.abs(dy) * 1.5f || Math.abs(vx) < dp(300)) return false;
                    FinalPlan.Entry e = units.get(cardAt).members.get(0);
                    String to = FinalPlan.KEEP.equals(e.suggestedAction) ? FinalPlan.DELETE : e.suggestedAction;
                    if (dx > 0) { if (FinalPlan.possible(e, to)) decideAndNext(e, to); }
                    else decideAndNext(e, FinalPlan.KEEP);
                    return true;
                }
            });
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) { gd.onTouchEvent(ev); return false; }
    }
}
