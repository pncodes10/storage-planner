package com.storageplanner.app;

import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.storageplanner.core.AppItem;
import com.storageplanner.core.AppPlan;
import com.storageplanner.core.Categories;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Option;
import com.storageplanner.core.Place;
import com.storageplanner.core.Report;
import com.storageplanner.core.SortOrder;
import com.storageplanner.core.Unit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Installed apps, the biggest saving first ("Sort" has other orders): what each takes, what the plan suggests for it and why, and a Keep / Include button. An app
 * something is suggested for counts as reviewed once it was on screen for a moment, or you decided on it (Reviews.app).
 */
public final class ListScreen extends Screen {
    private final List<Row> rows = new ArrayList<Row>();
    private LinearLayout header;
    private BaseAdapter adapter;
    private TextView progress;
    private DwellWatch watch;
    private static final Map<String, Drawable> ICONS = new HashMap<String, Drawable>();

    private String order;
    private ListView list;

    private ListScreen(MainActivity a) {
        super(a);
        order = SortOrder.of(a.getSharedPreferences("review", 0).getString("appSort", SortOrder.SAVING), SortOrder.APPS);
        loadRows();
    }

    public static ListScreen apps(MainActivity a) { return new ListScreen(a); }

    public String title() { return Categories.APPS; }

    @Override public String descriptor() { return "list:APPS"; }

    private void loadRows() {
        rows.clear();
        final Map<Row, SortOrder.AppKey> keys = new HashMap<Row, SortOrder.AppKey>();
        for (AppItem ap : Session.result.apps) if (ap.codeBytes + ap.dataBytes + ap.cacheBytes > 0 || !ap.isSystem) {
            Row r = Row.forApp(ap);
            rows.add(r); keys.put(r, new SortOrder.AppKey(ap, r.units));
        }
        final Comparator<SortOrder.AppKey> by = SortOrder.appsBy(order);
        Collections.sort(rows, new Comparator<Row>() { public int compare(Row x, Row y) { return by.compare(keys.get(x), keys.get(y)); } });
    }

    protected View build() {
        ListView lv = new ListView(a);
        list = lv;
        lv.setDivider(null);
        lv.setDividerHeight(0);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        lv.setPadding(0, 0, 0, dp(24)); lv.setClipToPadding(false);
        header = new LinearLayout(a);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(8), dp(16), dp(8));
        lv.addHeaderView(header, null, false);
        adapter = new Adapter();
        lv.setAdapter(adapter);
        fillHeader();
        watch = new DwellWatch(lv) {                       // position 0 is the header
            boolean counts(int row) { return row >= 1 && row <= rows.size() && rows.get(row - 1).flagged() && !Reviews.app(a, rows.get(row - 1)); }
            void seen(List<Integer> up) {
                for (int row : up) if (row >= 1 && row <= rows.size()) Reviews.markApp(a, rows.get(row - 1));
                fillProgress();
                adapter.notifyDataSetChanged();
            }
        };
        watch.start();
        // where you left it: the same app, or the one in its place when it is gone
        Place at = Places.get(a, "apps");
        if (at != null && at.order.equals(order) && !rows.isEmpty()) {
            int k = at.next(rows.size());
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).app.pkg.equals(at.id)) k = i;
            lv.setSelectionFromTop(k + 1, at.top);
        }
        return lv;
    }

    @Override public void refresh() {
        if (Session.result != null) loadRows();            // the plan may have been built again since
        if (header != null) fillHeader();
        if (adapter != null) adapter.notifyDataSetChanged();
        if (watch != null) watch.again();
    }

    @Override public void onHide() {
        if (watch != null) watch.stop();
        if (list == null || rows.isEmpty() || list.getChildCount() == 0) return;
        int first = list.getFirstVisiblePosition(), i = first == 0 ? 1 : 0;       // 0 is the header
        if (first == 0 && list.getChildAt(0).getTop() >= 0) { Places.set(a, "apps", null); return; }
        if (i < list.getChildCount() && first + i <= rows.size())
            Places.set(a, "apps", Place.app(order, rows.get(first + i - 1).app.pkg, list.getChildAt(i).getTop(), first + i - 1));
    }

    // ------------------------------------------------------------------ header
    private void fillHeader() {
        header.removeAllViews();
        LinearLayout hero = Ui.heroCard(a);
        hero.addView(Ui.titled(Ui.heading(a, title(), 22), Ui.info(a, "the sizes and dates", "App size, data and cache come from Android, and so does when you last opened each app.\n\n"
                + "Android doesn't always know that. An app it has no record of says \u201cnever opened, as far as Android knows\u201d. For an app that is part of the phone's system, that can be wrong.")));
        if (!Session.appStats) Ui.add(hero, Ui.text(a, "Usage access is off, so sizes and last-opened dates are not available.", 15, Ui.text2, false), 6);
        progress = Ui.add(hero, Ui.text(a, "", 15, Ui.text, true), 10);
        TextView sort = Ui.chip(a, "Sort: " + SortOrder.label(order).toLowerCase(Locale.ROOT), false);
        sort.setMinHeight(dp(40));
        sort.setContentDescription("Sort. Now: " + SortOrder.label(order) + ". Double tap to change.");
        sort.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { chooseOrder(); } });
        LinearLayout.LayoutParams so = new LinearLayout.LayoutParams(-2, -2); so.topMargin = dp(12);
        hero.addView(sort, so);
        header.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        fillProgress();
    }

    private void chooseOrder() {
        String[] labels = new String[SortOrder.APPS.length];
        int now = 0;
        for (int i = 0; i < labels.length; i++) { labels[i] = SortOrder.label(SortOrder.APPS[i]); if (SortOrder.APPS[i].equals(order)) now = i; }
        new android.app.AlertDialog.Builder(a).setTitle("Sort").setSingleChoiceItems(labels, now, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int i) {
                d.dismiss();
                if (SortOrder.APPS[i].equals(order)) return;
                order = SortOrder.APPS[i];
                a.getSharedPreferences("review", 0).edit().putString("appSort", order).apply();
                refresh();
                list.setSelection(0);
            }
        }).setNegativeButton("Cancel", null).show();
    }

    /** "Reviewed 12 of 54 · 3.1 GB if you remove them": what you looked at, in the apps something is suggested for. */
    private void fillProgress() {
        int[] n = Reviews.apps(a);
        progress.setVisibility(n[1] == 0 ? View.GONE : View.VISIBLE);
        if (n[1] == 0) return;
        long[] un = Reviews.unusedApps(a);
        progress.setText(String.format(Locale.US, "Reviewed %,d of %,d", n[0], n[1]) + (un[0] > 0 ? " · " + Report.size(un[1]) + " if you remove or archive the unused ones" : ""));
    }

    // ------------------------------------------------------------------ rows
    private static final class Holder {
        View card; ImageView thumb; TextView ext, title, sub, flag, status; Button keep;
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            if (v == null) v = rowView();
            bind((Holder) v.getTag(), rows.get(i));
            return v;
        }
    }

    private View rowView() {
        Holder h = new Holder();
        LinearLayout wrap = new LinearLayout(a);
        wrap.setPadding(dp(16), dp(5), dp(16), dp(5));
        LinearLayout row = Ui.row(a);
        row.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 18));
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.setMinimumHeight(dp(76));
        row.setGravity(Gravity.CENTER_VERTICAL);
        wrap.addView(row, new LinearLayout.LayoutParams(-1, -2));
        h.card = Ui.pressable(row);

        FrameLayout box = new FrameLayout(a);
        box.setBackground(Ui.round(Ui.surface2, dp(12)));
        h.thumb = new ImageView(a);
        h.thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        h.thumb.setClipToOutline(true);
        h.thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        h.ext = Ui.text(a, "APP", 11, Ui.text2, true);
        h.ext.setGravity(Gravity.CENTER);
        h.ext.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(h.ext, new FrameLayout.LayoutParams(-1, -1));
        box.addView(h.thumb, new FrameLayout.LayoutParams(-1, -1));
        box.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND); box.setClipToOutline(true);
        row.addView(box, new LinearLayout.LayoutParams(dp(56), dp(56)));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, dp(8), 0);
        h.title = Ui.text(a, "", 15, Ui.text, true); Ui.ellipsizeMiddle(h.title);
        h.sub = Ui.text(a, "", 13, Ui.text2, false); h.sub.setMaxLines(2);
        h.flag = Ui.text(a, "", 13, Ui.text, false); h.flag.setMaxLines(2);
        h.status = Ui.text(a, "", 13, Ui.text2, true);
        col.addView(h.title); col.addView(h.sub); col.addView(h.flag); col.addView(h.status);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

        h.keep = Ui.button(a, "Keep", false);
        h.keep.setTextSize(14);
        h.keep.setPadding(dp(14), 0, dp(14), 0);
        h.keep.setBackground(Ui.bordered(a, Ui.btnDark, Ui.cardBorder, 24));
        Ui.pressable(h.keep);
        row.addView(h.keep, new LinearLayout.LayoutParams(-2, -2));
        wrap.setTag(h);
        return wrap;
    }

    private void bind(Holder h, final Row r) {
        h.title.setText(r.title());
        String sub = Report.size(r.size()) + (!Session.appStats ? "" : r.app.lastUsed <= 0 ? " · never opened, as far as Android knows" : " · opened " + Ui.ago(r.app.lastUsed, Session.result.now));
        h.thumb.setImageDrawable(icon(r.app.pkg));
        h.sub.setText(sub);

        final boolean kept = r.appKept();
        List<Option> plan = r.appPlan();
        Option shown = null;                              // what it is flagged for: the plan's option, or for a kept app what would be suggested
        if (!plan.isEmpty()) shown = plan.get(0);
        else for (Unit u : r.units) if (shown == null) shown = AppPlan.suggestion(u);
        String flag = "Not flagged", status = "";
        int statusColor = Ui.text2;
        boolean seen = Reviews.app(a, r);
        if (shown != null) {
            flag = "⚑ " + shown.technique + ": " + shown.why;
            status = status(r) + (seen && !kept && !r.appApproved() ? " · reviewed" : "");
            if (!kept) statusColor = r.appApproved() || seen ? Ui.green : Ui.lightBlue;
        }
        h.flag.setText(flag); h.flag.setTextColor(shown == null ? Ui.text2 : Ui.tier[shown.risk]);
        h.status.setText(status); h.status.setTextColor(statusColor);
        h.status.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);

        h.keep.setVisibility(r.flagged() ? View.VISIBLE : View.GONE);
        h.keep.setText(kept ? "Include" : "Keep");
        h.keep.setContentDescription(kept ? "Suggest something for " + r.title() + " again" : "Keep " + r.title() + ", suggest nothing for it");
        h.keep.setOnClickListener(new View.OnClickListener() {
            public void onClick(View b) {
                PlanStore.setAppKept(a, r.units, !kept);
                Reviews.markApp(a, r);
                refresh();
                b.announceForAccessibility(r.title() + (kept ? " included again." : " kept."));
            }
        });
        h.card.setContentDescription(r.title() + ". " + sub.replace(" · ", ", ") + ". "
                + (shown == null ? "Not flagged." : shown.technique + ". " + shown.why + ". Risk: " + Ui.TIER_SPOKEN[shown.risk] + ". " + status + ".") + " Double tap for details.");
        h.card.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { a.push(new DetailScreen(a, r)); } });
    }

    /** "Suggested · frees 1.2 GB", "Approved by you · frees 1.2 GB" or "Kept by you". */
    static String status(Row r) {
        if (r.appKept()) return "Kept by you";
        long frees = 0; boolean exact = true;
        for (Option o : r.appPlan()) { frees += o.saved; exact &= o.exact; }
        return (r.appApproved() ? "✓ Approved by you" : "Suggested") + " · frees " + Report.size(frees) + (exact ? "" : " (estimate)");
    }

    private Drawable icon(String pkg) {
        Drawable d = ICONS.get(pkg);
        if (d == null) {
            try { d = a.getPackageManager().getApplicationIcon(pkg); } catch (PackageManager.NameNotFoundException e) { d = null; }
            if (d != null) ICONS.put(pkg, d);
        }
        return d;
    }

    /** A file's short type for its tile ("JPEG", "PDF", "FILE"). */
    static String ext(FileItem f) {
        if (f.type != null && !f.type.equals("other") && !f.type.equals("bin")) return f.type.toUpperCase(Locale.US);
        String n = f.name(); int i = n.lastIndexOf('.');
        return i > 0 && n.length() - i <= 6 ? n.substring(i + 1).toUpperCase(Locale.US) : "FILE";
    }
}
