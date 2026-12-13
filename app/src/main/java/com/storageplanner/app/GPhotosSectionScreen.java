package com.storageplanner.app;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Report;
import com.storageplanner.core.Takeout;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One section of a Google Photos check (copies, similar, blurry, big videos, screenshots): each finding with its small
 * picture, the suggestion (keep, or delete in Google Photos), "Open in Google Photos" and a Done tick. Groups of copies
 * and similar shots stay together, the one to keep first.
 */
public final class GPhotosSectionScreen extends Screen {
    private final String which, section;
    private final List<Object[]> rows = new ArrayList<Object[]>();      // {"h", group number, Group} or {"i", Item, Boolean keeper}
    private TextView summary;
    private Adapter adapter;

    public GPhotosSectionScreen(MainActivity a, String which, String section) { super(a); this.which = which; this.section = section; }

    public String title() { return Takeout.title(section); }

    @Override public String descriptor() { return "gphotos-section:" + which + ":" + section; }

    protected View build() {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(dp(16), dp(8), dp(16), dp(8));
        top.addView(Ui.text(a, Takeout.explain(section), 14, Ui.text2, false));
        summary = Ui.add(top, Ui.text(a, "", 15, Ui.text, true), 6);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(top);
        ListView lv = new ListView(a);
        lv.setDivider(null);
        lv.setPadding(dp(12), 0, dp(12), dp(24));
        lv.setClipToPadding(false);
        adapter = new Adapter();
        lv.setAdapter(adapter);
        root.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1));
        load();
        return root;
    }

    private void load() {
        rows.clear();
        Takeout.Result r = GooglePhotos.result(a, which);
        if (r == null) return;
        Takeout.Section s = r.section(section);
        int n = 0;
        for (Takeout.Group g : s.groups) {
            n++;
            if (g.keeper != null) {
                rows.add(new Object[]{"h", n, g});
                rows.add(new Object[]{"i", g.keeper, true});
            }
            for (Takeout.Item i : g.suggested()) rows.add(new Object[]{"i", i, false});
        }
        updateSummary();
        adapter.notifyDataSetChanged();
    }

    @Override public void refresh() { if (adapter != null) { updateSummary(); adapter.notifyDataSetChanged(); } }

    private void updateSummary() {
        Takeout.Result r = GooglePhotos.result(a, which);
        if (r == null || summary == null) return;
        Set<String> done = GooglePhotos.done(a, which);
        int n = 0, d = 0; long left = 0;
        for (Takeout.Item i : r.section(section).suggested()) { n++; if (done.contains(i.id())) d++; else left += i.size; }
        summary.setText(n - d == 0 ? "All " + n + " done" : (n - d) + " to delete in Google Photos · " + Report.size(left) + (d > 0 ? " · " + d + " done" : ""));
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int p) { return rows.get(p); }
        public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int p) { return "h".equals(rows.get(p)[0]) ? 0 : 1; }

        public View getView(int p, View v, ViewGroup parent) {
            Object[] row = rows.get(p);
            if ("h".equals(row[0])) {
                TextView t = v instanceof TextView ? (TextView) v : Ui.sectionLabel(a, "");
                Takeout.Group g = (Takeout.Group) row[2];
                t.setText((Takeout.COPIES.equals(section) ? "SAME FILE · " : "SAME MOMENT · ") + g.items.size() + " ITEMS · KEEP 1");
                t.setPadding(dp(4), dp(18), dp(4), dp(6));
                return t;
            }
            Line l = v != null && v.getTag() instanceof Line ? (Line) v.getTag() : new Line();
            l.bind((Takeout.Item) row[1], (Boolean) row[2]);
            return l.root;
        }
    }

    /** One finding: small picture | name, details, suggestion | Open in Google Photos, Done. */
    private final class Line {
        final LinearLayout root, card;
        final FrameLayout pic;
        final ImageView iv;
        final TextView name, detail, badge;
        final LinearLayout open;
        final CheckBox doneBox;
        Takeout.Item item;

        Line() {
            root = new LinearLayout(a);
            root.setPadding(0, dp(4), 0, dp(4));
            card = Ui.row(a);
            card.setGravity(Gravity.TOP);
            card.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 16));
            card.setPadding(dp(10), dp(10), dp(10), dp(10));
            root.addView(card, new LinearLayout.LayoutParams(-1, -2));
            pic = new FrameLayout(a);
            pic.setBackground(Ui.round(Ui.surface2, dp(12)));
            pic.setClipToOutline(true);
            iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pic.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            card.addView(pic, new LinearLayout.LayoutParams(dp(84), dp(84)));
            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(LinearLayout.VERTICAL);
            name = Ui.text(a, "", 15, Ui.text, true);
            Ui.ellipsizeMiddle(name);
            mid.addView(name);
            detail = Ui.text(a, "", 12, Ui.text2, false);
            mid.addView(detail);
            badge = new TextView(a);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2); bl.topMargin = dp(6);
            mid.addView(badge, bl);
            LinearLayout acts = Ui.row(a);
            open = Ui.pill(a, "Open in Google Photos", com.storageplanner.R.drawable.ic_arrow_right, false);
            open.setMinimumHeight(dp(40));
            acts.addView(open, new LinearLayout.LayoutParams(0, -2, 1));
            doneBox = new CheckBox(a);
            doneBox.setText("Done");
            doneBox.setTextColor(Ui.text);
            doneBox.setButtonTintList(ColorStateList.valueOf(Ui.green));
            doneBox.setMinHeight(dp(44));
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2); dl.leftMargin = dp(8);
            acts.addView(doneBox, dl);
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2); al.topMargin = dp(8);
            mid.addView(acts, al);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
            card.addView(mid, ml);
            root.setTag(this);
            open.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (item != null) GooglePhotos.open(a, item); } });
            pic.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (item != null) GooglePhotos.open(a, item); } });
            doneBox.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                    if (item == null || binding) return;
                    GooglePhotos.setDone(a, which, item, on);
                    updateSummary();
                    card.setAlpha(on ? 0.6f : 1f);
                }
            });
        }

        boolean binding;

        void bind(Takeout.Item it, boolean keeper) {
            item = it;
            binding = true;
            name.setText(it.name);
            StringBuilder d = new StringBuilder();
            d.append(it.taken > 0 ? Ui.date(it.taken) : "date unknown").append(" · ").append(Report.size(it.size));
            if (it.width > 0) d.append(" · ").append(it.width).append("×").append(it.height);
            if (!it.folder.isEmpty()) d.append("\n").append(it.folder);
            if (it.aliases > 0) d.append(" (also in ").append(it.aliases == 1 ? "an album" : it.aliases + " albums").append(")");
            detail.setText(d);
            String act = keeper ? FinalPlan.KEEP : FinalPlan.DELETE;
            Ui.actionBadgeText(a, badge, act, keeper ? "Keep" : "Delete in Google Photos");
            boolean done = GooglePhotos.done(a, which).contains(it.id());
            doneBox.setVisibility(keeper ? View.GONE : View.VISIBLE);
            doneBox.setChecked(done);
            card.setAlpha(done && !keeper ? 0.6f : 1f);
            open.setContentDescription("Open " + it.name + " in Google Photos");
            card.setContentDescription(it.name + ", " + d.toString().replace('\n', ' ') + ", " + (keeper ? "keep" : "delete in Google Photos") + (done ? ", done" : ""));
            loadThumb(iv, pic, it);
            binding = false;
        }
    }

    // ------------------------------------------------------------------ small pictures (made while the export was read)
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(
            (int) Math.min(24L * 1024, Runtime.getRuntime().maxMemory() / 1024 / 16)) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount() / 1024; }
    };

    private void loadThumb(final ImageView iv, FrameLayout pic, Takeout.Item it) {
        final String key = it.thumbKey();
        iv.setTag(key);
        iv.setImageDrawable(null);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap hit = CACHE.get(key);
        if (hit != null) { iv.setImageBitmap(hit); return; }
        final File f = GooglePhotos.thumb(a, it);
        if (f == null) { placeholder(iv, it); return; }
        final boolean video = it.video();
        POOL.execute(new Runnable() {
            public void run() {
                if (!key.equals(iv.getTag())) return;
                final Bitmap b = BitmapFactory.decodeFile(f.getPath());
                if (b == null) return;
                CACHE.put(key, b);
                GPhotosRun.UI.post(new Runnable() { public void run() { if (key.equals(iv.getTag())) iv.setImageBitmap(b); } });
            }
        });
    }

    private void placeholder(ImageView iv, Takeout.Item it) {
        iv.setScaleType(ImageView.ScaleType.CENTER);
        android.graphics.drawable.Drawable d = a.getDrawable(it.video() ? com.storageplanner.R.drawable.ic_video : com.storageplanner.R.drawable.ic_photo).mutate();
        d.setTint(it.video() ? Ui.pink : Ui.purple);
        iv.setImageDrawable(d);
    }
}
