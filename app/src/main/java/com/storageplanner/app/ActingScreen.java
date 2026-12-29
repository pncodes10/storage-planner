package com.storageplanner.app;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.storageplanner.R;
import com.storageplanner.core.ActingFile;
import com.storageplanner.core.Cleanup;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;
import com.storageplanner.core.ReviewMarks;
import com.storageplanner.core.ReviewPlan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which files: what a clean-up deletes or makes smaller, opened from the numbers on "Clean up" (the plan) or from the
 * question before the Recycle bin (a clean-up that waits). Photos and videos are tiles, other files rows, by type and the
 * biggest saving first. A tap opens the file. Looking marks and starts nothing; only "Keep" changes something: the same
 * choice as everywhere, with Undo while the list is open. All numbers are read from the plan, or the question, again after it.
 */
public final class ActingScreen extends Screen {
    /** Lists of a clean-up that waits: files it removes, originals with a smaller copy, those that stay, a notification's files. */
    static final int REMOVE = 1, ORIGINALS = 2, STAY = 3, NOTICE = 4;
    private static final int COLS = 3;

    /** What Undo puts back: the choice and the mark the file had. */
    private static final class Kept {
        final ActingFile file;
        final String choice;
        final ReviewMarks mark;
        Kept(ActingFile file, String choice, ReviewMarks mark) { this.file = file; this.choice = choice; this.mark = mark; }
    }

    private final String action;                                   // of the plan's files; null: of a clean-up
    private final CleanupRun run;
    private final int which;
    private List<ActingFile> now = new ArrayList<ActingFile>();    // in the clean-up as things stand
    private final Map<String, Kept> kept = new HashMap<String, Kept>();       // by path (rel), taken out here
    private final List<Object> rows = new ArrayList<Object>();     // a type (String), a line of tiles (ActingFile[]) or a file (ActingFile)
    private LinearLayout head;
    private Adapter adapter;

    private ActingScreen(MainActivity a, String action, CleanupRun run, int which) { super(a); this.action = action; this.run = run; this.which = which; }

    static ActingScreen ofPlan(MainActivity a, String action) { return new ActingScreen(a, action, null, 0); }
    static ActingScreen ofRun(MainActivity a, CleanupRun run, int which) { return new ActingScreen(a, null, run, which); }

    public String title() {
        return FinalPlan.COMPRESS.equals(action) || which == ORIGINALS ? "To make smaller" : which == STAY ? "Files that stay" : "To the Recycle bin";
    }

    @Override public String descriptor() { return action == null ? null : "acting:" + action; }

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
        head.setPadding(0, dp(8), 0, dp(4));
        list.addHeaderView(head, null, false);
        adapter = new Adapter();
        list.setAdapter(adapter);
        refresh();
        return list;
    }

    // ------------------------------------------------------------------ the files
    /** null: not known just now (the question is being made again): what is shown stays. */
    private List<ActingFile> read() {
        List<ActingFile> l = new ArrayList<ActingFile>();
        if (action != null) {
            List<FinalPlan.Entry> all = PlanStore.entries(a);
            for (FinalPlan.Entry e : ReviewPlan.finalization(all, Reviews.set(a, all)).acting(action)) l.add(ActingFile.of(e));
            return l;
        }
        if (which == NOTICE) { for (Cleanup.Item it : run.d.items) l.add(ActingFile.of(it, null)); return l; }
        if (!run.waiting()) return l;
        run.prepareAsk(a);
        if (run.question() == null) return null;
        for (Cleanup.Item it : run.asked(which != STAY, which == ORIGINALS)) l.add(ActingFile.of(it, which == STAY ? run.heldBack(it) : null));
        return l;
    }

    @Override public void refresh() {
        if (head == null) return;
        List<ActingFile> l = read();
        if (l != null) now = l;
        // the ones taken out here keep their place, grey, until the list is left
        Map<String, ActingFile> all = new HashMap<String, ActingFile>();
        for (Kept k : kept.values()) all.put(k.file.file.rel, k.file);
        for (ActingFile f : now) {
            all.put(f.file.rel, f);
            if (l != null) kept.remove(f.file.rel);                 // it is back (Undo, or a choice elsewhere)
        }
        rows.clear();
        String type = null;
        ActingFile[] line = null;
        int n = 0;
        for (ActingFile f : ActingFile.listed(all.values())) {
            if (!f.type.equals(type)) { rows.add(type = f.type); line = null; }
            int kind = FileKind.of(f.file);
            if (which == STAY || kind != FileKind.IMAGE && kind != FileKind.VIDEO) { rows.add(f); line = null; continue; }
            if (line == null || n == COLS) { rows.add(line = new ActingFile[COLS]); n = 0; }
            line[n++] = f;
        }
        fillHead();
        adapter.notifyDataSetChanged();
    }

    private boolean out(ActingFile f) { return kept.containsKey(f.file.rel); }

    private boolean canKeep() { return action != null || run.waiting() && (which == REMOVE || which == ORIGINALS); }

    // ------------------------------------------------------------------ the head: the words and numbers of the line you tapped
    private void fillHead() {
        head.removeAllViews();
        boolean smaller = FinalPlan.COMPRESS.equals(action);
        if (rows.isEmpty()) { Ui.add(head, Ui.text(a, "Nothing here any more.", 15, Ui.text2, false), 8); return; }
        int n = now.size();
        String files = Piles.count(n, "file"), size = Report.size(ActingFile.frees(now));
        String t = n == 0 ? "No file any more" : smaller ? files + " to make smaller" : which == ORIGINALS ? Piles.count(n, "original") + " with a smaller copy ready"
                : which == STAY ? files + (n == 1 ? " stays" : " stay") : files + (n == 1 ? " goes" : " go") + " to the Recycle bin";
        TextView h = Ui.heading(a, t, 20);
        h.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        head.addView(h);
        if (n > 0 && which != STAY) Ui.add(head, Ui.text(a, smaller ? "saves about " + size : which == ORIGINALS ? "saves " + size : size, 15, Ui.lightBlue, true), 2);
        String more = smaller ? "The smaller copy is checked first. Then the original goes to the Recycle bin."
                : which == STAY ? "They are left as they are." : which == NOTICE ? "Nothing moves until you answer the question." : "Each file is checked once more before it moves.";
        Ui.add(head, Ui.text(a, more + (canKeep() ? " Tap a file to look at it. Keep leaves it as it is and out of the plan." : " Tap a file to look at it."), 14, Ui.text2, false), 8);
    }

    // ------------------------------------------------------------------ Keep and Undo
    private void keep(ActingFile f) {
        if (PlanStore.locked()) { a.toast(PlanStore.lockedText()); return; }
        String rel = f.file.rel;
        FinalPlan.Entry e = PlanStore.entry(a, rel);
        if (e == null) { a.toast("This file is not in your plan any more."); refresh(); return; }
        kept.put(rel, new Kept(f, PlanStore.choices(a).get(rel), Reviews.some(a, Collections.singleton(rel))));
        PlanStore.set(a, Collections.singletonList(e), FinalPlan.KEEP);
        for (int i = now.size() - 1; i >= 0; i--) if (now.get(i).file.rel.equals(rel)) now.remove(i);       // the question is made again; until then only this one is known
        refresh();
    }

    private void undo(ActingFile f) {
        if (PlanStore.locked()) { a.toast(PlanStore.lockedText()); return; }
        String rel = f.file.rel;
        Kept k = kept.remove(rel);
        if (k == null) return;
        PlanStore.restoreChoices(a, Collections.singletonMap(rel, k.choice));
        Reviews.restore(a, Collections.singleton(rel), k.mark);
        if (action == null) now.add(k.file);
        refresh();
    }

    // ------------------------------------------------------------------ rows
    private final class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int i) { Object r = rows.get(i); return r instanceof String ? 0 : r instanceof ActingFile ? 1 : 2; }

        public View getView(int i, View v, ViewGroup parent) {
            Object r = rows.get(i);
            if (r instanceof String) {
                Type t = v == null ? new Type() : (Type) v.getTag();
                t.bind((String) r);
                return t.root;
            }
            if (r instanceof ActingFile) {
                RowView w = v == null ? new RowView() : (RowView) v.getTag();
                w.bind((ActingFile) r);
                return w.root;
            }
            Line l = v == null ? new Line() : (Line) v.getTag();
            for (int k = 0; k < COLS; k++) l.tiles[k].bind(((ActingFile[]) r)[k]);
            return l.root;
        }
    }

    /** "Photos & images · 120 · 640 MB". */
    private final class Type {
        final LinearLayout root = Ui.row(a);
        final TextView name = Ui.heading(a, "", 17), sum = Ui.text(a, "", 13, Ui.text2, false);
        Type() {
            root.setPadding(0, dp(18), 0, dp(8));
            root.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            root.addView(sum);
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            root.setTag(this);
        }
        void bind(String type) {
            List<ActingFile> l = new ArrayList<ActingFile>();
            for (ActingFile f : now) if (f.type.equals(type)) l.add(f);
            name.setText(FinalPlan.typeLabel(type));
            sum.setText(String.format(Locale.US, "%,d", l.size()) + (which == STAY ? "" : " · " + Report.size(ActingFile.frees(l))));
        }
    }

    private void open(ActingFile f) { a.push(new ViewerScreen(a, f.file)); }

    /** Under a tile and in a row: what it frees, or what became of it. */
    private String line(ActingFile f, boolean tile) {
        if (out(f)) return "You keep it" + (f.copy > 0 ? ". The smaller copy, " + Report.size(f.copy) + ", stays too." : "");
        String s = Report.size(f.file.size);
        if (f.copy > 0) return s + (tile ? "\n" : ", ") + "copy: " + Report.size(f.copy);
        return f.smaller() ? s + (tile ? "\n" : ", ") + "saves about " + Report.size(f.frees) : s;
    }

    /** For a screen reader; what is said about a kept file ends with its own full stop. */
    private static String spoken(ActingFile f, String line) { return f.file.name() + ", " + line + (line.endsWith(".") ? "" : ".") + " Double tap to look at it."; }

    private void button(TextView b, final ActingFile f) {
        final boolean out = out(f);
        b.setVisibility(canKeep() ? View.VISIBLE : View.GONE);
        b.setText(out ? "Undo" : "Keep");
        b.setContentDescription(out ? "Undo: " + f.file.name() + " is cleaned up again" : "Keep " + f.file.name());
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (out) undo(f); else keep(f); } });
    }

    private TextView keepButton() {
        TextView b = Ui.chip(a, "Keep", false);
        b.setTextSize(14);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        return b;
    }

    private final class Line {
        final LinearLayout root = new LinearLayout(a);
        final Tile[] tiles = new Tile[COLS];
        Line() {
            root.setPadding(0, 0, 0, dp(10));
            for (int k = 0; k < COLS; k++) {
                tiles[k] = new Tile();
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                if (k > 0) lp.leftMargin = dp(8);
                root.addView(tiles[k].root, lp);
            }
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            root.setTag(this);
        }
    }

    private final class Tile {
        final LinearLayout root = new LinearLayout(a);
        final ImageView pic = new ImageView(a);
        final FrameLayout box = new FrameLayout(a);
        final TextView what = Ui.text(a, "", 12, Ui.text2, false), b = keepButton();
        final int side = (a.getResources().getDisplayMetrics().widthPixels - dp(32) - (COLS - 1) * dp(8)) / COLS;

        Tile() {
            root.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(Ui.round(Ui.track, dp(12)));
            box.setClipToOutline(true);
            pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            box.addView(pic, new FrameLayout.LayoutParams(-1, -1));
            root.addView(box, new LinearLayout.LayoutParams(-1, side));
            Ui.add(root, what, 4);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(4);
            root.addView(b, bl);
        }

        void bind(final ActingFile f) {
            root.setVisibility(f == null ? View.INVISIBLE : View.VISIBLE);
            if (f == null) { pic.setTag(null); return; }
            Thumbs.load(pic, f.file, Math.max(1, side));
            pic.setAlpha(out(f) ? 0.35f : 1f);
            what.setText(line(f, true));
            box.setContentDescription(spoken(f, line(f, false)));
            box.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { open(f); } });
            button(b, f);
        }
    }

    private final class RowView {
        final LinearLayout root = new LinearLayout(a), row = Ui.row(a);
        final ImageView pic = new ImageView(a);
        final TextView name = Ui.text(a, "", 15, Ui.text, true), what = Ui.text(a, "", 13, Ui.text2, false), b = keepButton();

        RowView() {
            row.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 18));
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            row.setMinimumHeight(dp(76));
            Ui.pressable(row);
            pic.setBackground(Ui.round(Ui.track, dp(12)));
            pic.setClipToOutline(true);
            row.addView(pic, new LinearLayout.LayoutParams(dp(56), dp(56)));
            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(LinearLayout.VERTICAL);
            Ui.ellipsizeMiddle(name);
            mid.addView(name); mid.addView(what);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12); ml.rightMargin = dp(8);
            row.addView(mid, ml);
            row.addView(b, new LinearLayout.LayoutParams(-2, -2));
            root.setPadding(0, dp(5), 0, dp(5));
            root.addView(row, new LinearLayout.LayoutParams(-1, -2));
            root.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
            root.setTag(this);
        }

        void bind(final ActingFile f) {
            int k = FileKind.of(f.file);
            if (k == FileKind.IMAGE || k == FileKind.VIDEO) { pic.setScaleType(ImageView.ScaleType.CENTER_CROP); pic.setImageTintList(null); Thumbs.load(pic, f.file, dp(56)); }
            else { pic.setTag(null); pic.setScaleType(ImageView.ScaleType.CENTER); pic.setImageResource(R.drawable.ic_file); pic.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.accent)); }
            pic.setAlpha(out(f) ? 0.35f : 1f);
            name.setText(f.file.name());
            what.setText(line(f, false) + (out(f) || f.why.isEmpty() ? "" : " · " + f.why));
            row.setContentDescription(spoken(f, what.getText().toString()));
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { open(f); } });
            button(b, f);
        }
    }
}
