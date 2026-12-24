package com.storageplanner.app;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.PhotoCategory;
import com.storageplanner.core.Report;

import java.util.ArrayList;
import java.util.List;

/**
 * A grid of picture tiles shared by the picture lists (a category, a search): thumbnail, date and size, what the plan does
 * with the picture, and a tick while picking. Pinch (or {@link #zoom}) changes the number of columns (4, 3 or 2).
 */
final class PictureGrid {
    /** What the screen around the grid decides. */
    interface Host {
        boolean selecting();
        boolean picked(FileItem f);
        /** Tap on a tile. */
        void tap(FileItem f);
        /** Long-press on a tile (start picking with it, or look at it while picking). */
        void longPress(FileItem f);
        /** TalkBack's "Select" action on a tile. */
        void select(FileItem f);
        /** Smaller or larger tiles by a pinch (+1 larger, -1 smaller). */
        void zoomed(int dir);
        /** What the plan does with it: "deleted", "compressed", "kept", "planned" or null (Session.pictureState). */
        String stateOf(FileItem f);
    }

    static final int[] COLUMNS = {4, 3, 2};
    private static final int ACT_SELECT = 0x7f0f0301;

    private final MainActivity a;
    private final Host host;
    private final GridView grid;
    private final FrameLayout frame;
    private final Adapter adapter = new Adapter();
    private List<FileItem> items = new ArrayList<FileItem>();
    private int zoom;

    PictureGrid(MainActivity a, Host host, int zoom) {
        this.a = a; this.host = host; this.zoom = Math.max(0, Math.min(2, zoom));
        grid = new GridView(a);
        grid.setHorizontalSpacing(dp(6)); grid.setVerticalSpacing(dp(6));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setClipToPadding(false);
        grid.setNumColumns(COLUMNS[this.zoom]);
        grid.setAdapter(adapter);
        frame = new Pinch(a);
        frame.addView(grid, new FrameLayout.LayoutParams(-1, -1));
    }

    /** The view to put on the screen (it takes the pinch). */
    View view() { return frame; }

    GridView grid() { return grid; }

    int zoom() { return zoom; }

    void setZoom(int z) {
        z = Math.max(0, Math.min(2, z));
        if (z == zoom) return;
        zoom = z;
        int first = grid.getFirstVisiblePosition();
        grid.setNumColumns(COLUMNS[zoom]);
        grid.setAdapter(adapter);                       // tiles are another size: build them again
        grid.setSelection(Math.min(first, Math.max(0, items.size() - 1)));
    }

    void setItems(List<FileItem> l) { items = l; adapter.notifyDataSetChanged(); }

    void changed() { adapter.notifyDataSetChanged(); }

    void scrollToTop() { grid.setSelection(0); }

    private int dp(float v) { return Ui.dp(a, v); }

    private int tile() {
        int cols = COLUMNS[zoom];
        return (a.getResources().getDisplayMetrics().widthPixels - dp(32) - dp(6) * (cols - 1)) / cols;
    }

    /** Takes a pinch: spread = bigger tiles, pinch = smaller. */
    private final class Pinch extends FrameLayout {
        private final ScaleGestureDetector sgd;
        private float acc = 1f;
        private boolean scaling;

        Pinch(Context c) {
            super(c);
            sgd = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScaleBegin(ScaleGestureDetector d) { acc = 1f; scaling = true; return true; }
                @Override public boolean onScale(ScaleGestureDetector d) { acc *= d.getScaleFactor(); return true; }
                @Override public void onScaleEnd(ScaleGestureDetector d) {
                    scaling = false;
                    if (acc > 1.2f) host.zoomed(+1); else if (acc < 0.83f) host.zoomed(-1);
                }
            });
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
            sgd.onTouchEvent(ev);
            return ev.getPointerCount() > 1 || scaling;
        }

        @Override public boolean onTouchEvent(MotionEvent ev) { sgd.onTouchEvent(ev); return true; }
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return items.size(); }
        public Object getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            Cell c = v == null ? new Cell() : (Cell) v.getTag();
            c.bind(items.get(i));
            return c.root;
        }
    }

    private final class Cell {
        final FrameLayout root = new FrameLayout(a);
        final ImageView iv = new ImageView(a);
        final TextView caption = Ui.text(a, "", 11, 0xFFFFFFFF, false), state = Ui.text(a, "", 11, 0xFFFFFFFF, true);
        final Tick tick = new Tick(a);
        FileItem f;

        Cell() {
            root.setLayoutParams(new AbsListView.LayoutParams(-1, tile()));
            root.setBackground(Ui.round(Ui.surface2, dp(12)));
            root.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
            root.setClipToOutline(true);
            tick.style(Ui.REMOVE, "ticked", "not ticked");
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            caption.setBackgroundColor(0x99000000);
            caption.setPadding(dp(4), dp(2), dp(4), dp(2));
            Ui.ellipsizeMiddle(caption);
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(caption, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            state.setPadding(dp(6), dp(2), dp(6), dp(2));
            state.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END); sl.setMargins(0, dp(4), dp(4), 0);
            root.addView(state, sl);
            tick.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(tick, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START));
            root.setTag(this);
            root.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { host.tap(f); } });
            root.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) { host.longPress(f); return true; } });
            root.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View h, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(h, info);
                    if (!host.selecting()) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(ACT_SELECT, "Select"));
                    if (host.selecting()) { info.setCheckable(true); info.setChecked(f != null && host.picked(f)); }
                }
                @Override public boolean performAccessibilityAction(View h, int action, Bundle args) {
                    if (action == ACT_SELECT) { host.select(f); return true; }
                    return super.performAccessibilityAction(h, action, args);
                }
            });
        }

        void bind(FileItem file) {
            f = file;
            ViewGroup.LayoutParams lp = root.getLayoutParams();
            int size = tile();
            if (lp == null || lp.height != size) root.setLayoutParams(new AbsListView.LayoutParams(-1, size));
            Thumbs.load(iv, f, dp(140));
            String date = f.catDate > 0 ? Report.day(f.catDate) : Ui.date(f.mtime);
            caption.setText(f.code != null ? f.code : date + " · " + Report.size(f.size));
            caption.setVisibility(zoom == 0 ? View.GONE : View.VISIBLE);
            String st = host.stateOf(f);
            if ("deleted".equals(st)) { Ui.actionBadgeText(a, state, FinalPlan.DELETE, "delete"); state.setVisibility(View.VISIBLE); }
            else if ("compressed".equals(st)) { Ui.actionBadgeText(a, state, FinalPlan.COMPRESS, "compress"); state.setVisibility(View.VISIBLE); }
            else if ("kept".equals(st)) { Ui.actionBadgeText(a, state, FinalPlan.KEEP, "kept"); state.setVisibility(View.VISIBLE); }
            else if ("planned".equals(st)) { state.setCompoundDrawablesRelative(null, null, null, null); state.setText("in plan"); state.setBackground(Ui.round(Ui.alpha(Ui.KEEP, 0xCC), dp(8))); state.setVisibility(View.VISIBLE); }
            else state.setVisibility(View.GONE);
            boolean sel = host.selecting();
            tick.setVisibility(sel ? View.VISIBLE : View.GONE);
            tick.setChecked(host.picked(f));
            String spoken = PhotoCategory.label(f.category) + ", " + f.name() + ", " + date + ", " + Report.size(f.size)
                    + (f.code != null ? ", " + f.code : "")
                    + ("deleted".equals(st) ? ", set to delete" : "compressed".equals(st) ? ", set to compress" : "kept".equals(st) ? ", kept by you" : "planned".equals(st) ? ", in the plan" : "")
                    + (sel ? (host.picked(f) ? ", picked" : ", not picked") : "");
            root.setContentDescription(spoken);
        }
    }
}
