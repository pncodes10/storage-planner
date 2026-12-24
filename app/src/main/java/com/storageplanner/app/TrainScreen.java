package com.storageplanner.app;

import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Report;
import com.storageplanner.core.Sample;
import com.storageplanner.core.TrainSet;

/**
 * Train the model: 1,000 of your pictures (the newest from each place) analysed in the background, and shown here one
 * by one for you to label keep, compress, extra compress or delete. The circle counts the pictures analysed. A label becomes
 * a row the trained model learns from as soon as its picture is analysed (DatasetStore.labels). Debug builds: Download CSV
 * saves the pictures that are both labelled and analysed, with their tags and your label (see TrainSet.csv).
 */
public final class TrainScreen extends Screen implements TrainRun.Listener {
    private RingView ring;
    private TextView counts, status, where, pos;
    private ImageView image;
    private LinearLayout choices, card;
    private View pauseBtn;
    private TextView pauseText;
    private int index = -1;

    public TrainScreen(MainActivity a) { super(a); }

    public String title() { return "Train the model"; }

    public String descriptor() { return "train"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        LinearLayout L = new LinearLayout(a);
        L.setOrientation(LinearLayout.VERTICAL);
        L.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(L);

        // top: the circle with the pictures analysed, the counts, Download CSV
        LinearLayout top = Ui.row(a);
        ring = new RingView(a, 84);
        top.addView(ring, new LinearLayout.LayoutParams(dp(84), dp(84)));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        counts = Ui.text(a, "", 15, Ui.text, true);
        mid.addView(Ui.titled(counts, Ui.info(a, "Train the model", "Say for each picture whether you would keep it, make it smaller or delete it.\n\n"
                + "The trained model learns from your answers, on this phone. Nothing is sent anywhere."
                + (Dev.TOOLS ? "\n\nOnly the pictures' tags and your answers go in the CSV: no pictures, no file names." : ""))));
        status = Ui.text(a, "", 13, Ui.text2, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        mid.addView(status);
        pauseText = Ui.link(a, "Pause analysis", new View.OnClickListener() { public void onClick(View v) {
            if (TrainRun.running) TrainRun.pause(); else TrainRun.start(a.getApplicationContext());
        } });
        pauseText.setTextSize(14);
        mid.addView(pauseText);
        pauseBtn = pauseText;
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(14);
        top.addView(mid, ml);
        L.addView(top);
        if (Dev.TOOLS) {
        LinearLayout csv = Ui.pill(a, "Download CSV", com.storageplanner.R.drawable.ic_download, false);
        csv.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.toast(TrainRun.exportCsv()); } });
        Ui.addView(L, csv, 12);
        }

        // the picture to label
        card = Ui.card(a);
        image = new ImageView(a);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setAdjustViewBounds(false);
        image.setBackgroundColor(0xFF000000);
        card.addView(image, new LinearLayout.LayoutParams(-1, dp(380)));
        where = Ui.add(card, Ui.text(a, "", 14, Ui.text, true), 10);
        pos = Ui.add(card, Ui.text(a, "", 13, Ui.text2, false), 2);
        choices = new LinearLayout(a);                // two rows of two answers
        choices.setOrientation(LinearLayout.VERTICAL);
        Ui.add(card, Ui.text(a, "No picture is changed or deleted here.", 13, Ui.text, false), 8);
        Ui.addView(card, choices, 8);
        LinearLayout nav = Ui.row(a);
        TextView back = Ui.link(a, "‹ Previous", new View.OnClickListener() { public void onClick(View v) { show(index - 1); } });
        TextView skip = Ui.link(a, "Skip ›", new View.OnClickListener() { public void onClick(View v) { show(index + 1); } });
        skip.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        nav.addView(back, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(skip, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.addView(card, nav, 4);
        Ui.addView(L, card, 14);
        refresh();
        return sv;
    }

    @Override public void refresh() {
        if (ring == null) return;
        TrainRun.listener = this;
        TrainRun.open(a);
        changed();
    }

    @Override public void onHide() {
        if (TrainRun.listener == this) TrainRun.listener = null;
        a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** TrainRun: something changed (main thread). */
    public void changed() {
        if (ring == null) return;
        TrainSet s = TrainRun.set;
        int total = s == null ? TrainSet.SIZE : s.files.size(), done = s == null ? 0 : s.analysed(), lab = s == null ? 0 : s.labelled();
        ring.set(total == 0 ? 0f : done / (float) total, String.valueOf(done), "", "analysed", done + " of " + total + " pictures analysed");
        counts.setText(s == null ? "Getting your pictures ready…" : "Analysed " + done + " of " + total + " · labelled " + lab);
        String st = TrainRun.message != null ? TrainRun.message : TrainRun.running ? TrainRun.stage : done >= total && s != null ? "All pictures analysed." : "";
        status.setText(st);
        pauseBtn.setVisibility(s != null && done < total ? View.VISIBLE : View.GONE);
        pauseText.setText(TrainRun.running ? "Pause analysis" : "Carry on analysing");
        if (TrainRun.running) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        card.setVisibility(s == null ? View.GONE : View.VISIBLE);
        if (s != null && index < 0) show(s.nextUnlabelled(0));
    }

    private void show(int i) {
        TrainSet s = TrainRun.set;
        if (s == null) return;
        index = Math.max(0, Math.min(i, s.files.size()));
        choices.removeAllViews();
        if (index >= s.files.size()) {
            image.setImageDrawable(null);
            image.setVisibility(View.GONE);
            int left = s.nextUnlabelled(0);
            where.setText(left >= s.files.size() ? "All " + s.files.size() + " pictures labelled. Thank you!" : "End of the list.");
            pos.setText(left >= s.files.size() ? "The trained model learns from them, on this phone." : "Some pictures were skipped: tap Previous, or go to the first one left.");
            if (left < s.files.size()) {
                LinearLayout go = Ui.pill(a, "Go to the first one left", 0, false);
                final int target = left;
                go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { show(target); } });
                choices.addView(go, new LinearLayout.LayoutParams(-1, -2));
            }
            return;
        }
        FileItem f = s.files.get(index);
        image.setVisibility(View.VISIBLE);
        Thumbs.load(image, f, 1080);
        image.setContentDescription("Picture " + (index + 1) + ": " + Sample.label(f.area));
        where.setText(Sample.label(f.area) + " · " + Report.size(f.size) + " · " + new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(new java.util.Date(f.mtime)));
        String mine = s.labels.get(f.rel);
        pos.setText("Picture " + (index + 1) + " of " + s.files.size() + (s.rows.containsKey(f.rel) ? " · analysed" : " · not analysed yet")
                + (mine != null ? " · you said " + said(mine) : ""));
        LinearLayout row1 = Ui.row(a), row2 = Ui.row(a);
        choices.addView(row1, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams r2 = new LinearLayout.LayoutParams(-1, -2); r2.topMargin = dp(8);
        choices.addView(row2, r2);
        choice(row1, f, "Keep", FinalPlan.KEEP, Ui.actionIcon(FinalPlan.KEEP), mine);
        choice(row1, f, "Compress", FinalPlan.COMPRESS, Ui.actionIcon(FinalPlan.COMPRESS), mine);
        choice(row2, f, "Extra compress", TrainSet.EXTRA_COMPRESS, com.storageplanner.R.drawable.ic_compress, mine);
        choice(row2, f, "Delete", FinalPlan.DELETE, Ui.actionIcon(FinalPlan.DELETE), mine);
    }

    /** "extra compress" for extra_compress in "you said ...". */
    private static String said(String label) { return label.replace('_', ' '); }

    private void choice(LinearLayout into, final FileItem f, String label, final String action, int icon, String mine) {
        LinearLayout b = Ui.pill(a, label, icon, action.equals(mine));
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        b.setMinimumHeight(dp(52));
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            TrainRun.label(a, f.rel, action);
            TrainSet s = TrainRun.set;
            show(s == null ? index + 1 : s.nextUnlabelled(index + 1));
            changed();
        } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (into.getChildCount() > 0) lp.leftMargin = dp(8);
        into.addView(b, lp);
    }
}
