package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.Report;

import java.util.List;
import java.util.Locale;

/**
 * While the analysis runs: what can be freed so far (it grows as files are done), how much is looked at, the file being
 * looked at, and the piles ready so far. Files are looked at one batch at a time, the biggest first. Pause stops after
 * the files being looked at and opens the plan made from the files done; Play (on the Clean up screen) carries on from
 * there. The ✕ asks whether to keep what is done or throw this run away.
 */
public final class AnalysisScreen extends Screen {
    private TextView sub, freed, lookedAt, filesLine, looking, stage;
    private ShimmerBar bar;
    private ProgressRing ring;
    private LinearLayout ready;
    private LinearLayout pause, stop;
    private TextView pauseText, keepNote;

    public AnalysisScreen(MainActivity a) { super(a); }

    public String title() { return "Analysing your storage"; }

    protected View build() {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        LinearLayout L = new LinearLayout(a);
        L.setOrientation(LinearLayout.VERTICAL);
        L.setPadding(dp(16), dp(8), dp(16), dp(24));
        sv.addView(L);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        sub = Ui.add(L, Ui.text(a, "", 14, Ui.text2, false), 0);

        LinearLayout hero = Ui.heroCard(a);
        LinearLayout top = Ui.row(a);
        ring = new ProgressRing(a, 104);
        top.addView(ring, new LinearLayout.LayoutParams(dp(104), dp(104)));
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(Ui.medium(Ui.text(a, "Can be freed so far", 14, Ui.text2, false)));
        freed = Ui.text(a, "", 34, Ui.text, true);
        freed.setMaxLines(1);
        freed.setAutoSizeTextTypeUniformWithConfiguration(20, 34, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        freed.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        right.addView(freed, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -2, 1); rl.leftMargin = dp(18);
        top.addView(right, rl);
        hero.addView(top);
        bar = new ShimmerBar(a, 6);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(16);
        hero.addView(bar, bl);
        LinearLayout nums = Ui.row(a);
        lookedAt = Ui.text(a, "", 13, Ui.text2, false);
        filesLine = Ui.text(a, "", 13, Ui.text2, false);
        nums.addView(lookedAt, new LinearLayout.LayoutParams(0, -2, 1));
        nums.addView(filesLine);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2); nl.topMargin = dp(8);
        hero.addView(nums, nl);
        card(L, hero, 12);

        LinearLayout now = Ui.card(a);
        LinearLayout nr = Ui.row(a);
        nr.addView(Ui.iconTile(a, com.storageplanner.R.drawable.ic_search, Ui.blue, 44));
        LinearLayout nm = new LinearLayout(a);
        nm.setOrientation(LinearLayout.VERTICAL);
        nm.addView(Ui.text(a, "Now looking at", 13, Ui.text2, false));
        looking = Ui.text(a, "", 16, Ui.text, true);
        nm.addView(looking);
        stage = Ui.text(a, "", 13, Ui.text2, false);
        stage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        nm.addView(stage);
        LinearLayout.LayoutParams nml = new LinearLayout.LayoutParams(0, -2, 1); nml.leftMargin = dp(12);
        nr.addView(nm, nml);
        now.addView(nr);
        card(L, now, 12);

        // keep the screen on: Android slows the analysis down to about a third once the app is not on screen
        LinearLayout keep = Ui.card(a);
        LinearLayout kr = Ui.row(a);
        LinearLayout kc = new LinearLayout(a);
        kc.setOrientation(LinearLayout.VERTICAL);
        kc.addView(Ui.text(a, "Keep the screen on", 16, Ui.text, true));
        keepNote = Ui.text(a, "", 13, Ui.text2, false);
        kc.addView(keepNote);
        kr.addView(kc, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.Switch sw = new android.widget.Switch(a);
        sw.setChecked(Perf.keepScreenOn(a));
        sw.setContentDescription("Keep the screen on while analysing");
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(st, new int[]{Ui.accent, Ui.text2}));
        sw.setTrackTintList(new android.content.res.ColorStateList(st, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x44)}));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { Perf.setKeepScreenOn(a, on); refresh(); }
        });
        LinearLayout.LayoutParams swl = new LinearLayout.LayoutParams(-2, -2); swl.leftMargin = dp(12);
        kr.addView(sw, swl);
        keep.addView(kr);
        card(L, keep, 12);

        Ui.addView(L, Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_chart, "Ready so far", null, null), 20);
        ready = Ui.card(a);
        card(L, ready, 10);
        Ui.add(L, Ui.text(a, "Biggest files first, every check on each file before the next. Pause any time: the plan is made from "
                + "the files done, and the rest are left alone until you carry on. It runs in the background too, but Android gives it "
                + "only about a third of the speed while the app is not on screen.", 13, Ui.text2, false), 14);

        LinearLayout bottom = Ui.row(a);
        bottom.setPadding(dp(16), dp(10), dp(16), dp(14));
        pause = Ui.pill(a, "Pause and see plan", com.storageplanner.R.drawable.ic_pause, true);
        pause.setMinimumHeight(dp(54));
        pauseText = (TextView) pause.getChildAt(1);
        pause.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pause(); } });
        stop = Ui.pill(a, "", com.storageplanner.R.drawable.ic_close, false);
        stop.setMinimumHeight(dp(54));
        stop.setMinimumWidth(dp(54));
        stop.removeViewAt(1);
        stop.setContentDescription("Stop the analysis");
        stop.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { askStop(); } });
        bottom.addView(pause, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2); sl.leftMargin = dp(10);
        bottom.addView(stop, sl);
        root.addView(bottom);
        refresh();
        return root;
    }

    private void card(LinearLayout L, View c, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(top);
        L.addView(c, lp);
    }

    private void pause() {
        if (!AnalysisState.running) return;
        AnalysisState.cancelled = true;
        refresh();
        pause.announceForAccessibility("Pausing");
    }

    private void askStop() {
        if (!AnalysisState.running) return;
        String done = AnalysisState.filesTotal > 0 ? String.format(Locale.US, "%,d of %,d files are done", AnalysisState.filesDone, AnalysisState.filesTotal)
                + (AnalysisState.freed > 0 ? ", with " + Report.size(AnalysisState.freed) + " that can be freed." : ".") : "Nothing is analysed yet.";
        new AlertDialog.Builder(a).setTitle("Stop the analysis?").setMessage(done
                        + "\n\nKeep the plan so far: you can carry on from here later.\nThrow it away: the next analysis starts from the beginning.")
                .setPositiveButton("Stop and keep the plan", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { pause(); }
                })
                .setNeutralButton("Throw it away", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { AnalysisState.discard = true; pause(); }
                })
                .setNegativeButton("Keep analysing", null).show();
    }

    @Override public void refresh() {
        if (freed == null) return;
        a.updateKeepScreenOn();
        keepNote.setText(Perf.keepScreenOn(a)
                ? "About 3 times faster than with the phone locked or another app open. The screen dims after 30 seconds; touch it to brighten it."
                : "Off: the screen turns off as usual, and the analysis carries on at about a third of the speed.");
        boolean stopping = AnalysisState.cancelled;
        String note = AnalysisState.resumeNote;
        sub.setText(note != null ? note : "Biggest files first. Pause any time to use what is ready.");
        long f = AnalysisState.freed;
        freed.setText(f >= 0 ? Report.size(f) : "counting…");
        long bd = AnalysisState.bytesDone, bt = AnalysisState.bytesTotal;
        int fd = AnalysisState.filesDone, ft = AnalysisState.filesTotal;
        if (ft > 0) {
            float fr = (float) Math.min(1.0, bt > 0 ? bd / (double) bt : fd / (double) ft);
            bar.set(fr);
            int pct = Math.round(fr * 100);
            ring.set(fr, String.valueOf(pct), "%", "Looked at", "Analysis " + pct + " percent");
            lookedAt.setText(Report.gb(bd) + " of " + Report.gb(bt) + " looked at");
            filesLine.setText(String.format(Locale.US, "%,d of %,d files", fd, ft));
        } else {
            bar.set(0.08f);
            ring.set(0f, "…", "", "Listing", "Analysis: listing your files");
            lookedAt.setText("Listing your files");
            filesLine.setText("");
        }
        String l = AnalysisState.looking;
        looking.setText(stopping ? (AnalysisState.discard ? "Stopping…" : "Pausing after this file…") : l != null ? l : "Your file list");
        int d = AnalysisState.done, t = AnalysisState.total;
        String s = AnalysisState.stage;
        stage.setText(ft > 0 || t <= 0 ? (s == null ? "" : s) : s + "  " + d + " of " + t);
        ready.removeAllViews();
        List<Object[]> piles = AnalysisState.ready;
        if (piles.isEmpty()) {
            ready.setFocusable(true);
            ready.addView(Ui.text(a, f >= 0 ? "Nothing to free in the files done so far." : "The first files are being looked at.", 14, Ui.text2, false));
        } else {
            for (int i = 0; i < piles.size(); i++) {
                Object[] p = piles.get(i);
                LinearLayout row = Ui.row(a);
                row.setMinimumHeight(dp(44));
                row.addView(Ui.text(a, (String) p[0], 15, Ui.text, false), new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(Ui.text(a, Report.size((Long) p[1]), 15, Ui.lightBlue, true));
                ready.addView(row);
                if (i < piles.size() - 1) ready.addView(Ui.divider(a));
            }
        }
        boolean live = AnalysisState.running && !stopping;
        ring.setActive(live);                    // the motion runs only while the analysis does
        bar.setActive(live);
        pause.setEnabled(AnalysisState.running && !stopping);
        stop.setEnabled(AnalysisState.running && !stopping);
        pause.setAlpha(pause.isEnabled() ? 1f : 0.5f);
        stop.setAlpha(stop.isEnabled() ? 1f : 0.5f);
        pauseText.setText(stopping ? (AnalysisState.discard ? "Stopping…" : "Pausing…") : "Pause and see plan"); pause.setContentDescription(pauseText.getText());
    }

    /** Stops the motion while another screen is on top or the app is in the background; refresh() restarts it. */
    @Override public void onHide() {
        if (ring != null) ring.setActive(false);
        if (bar != null) bar.setActive(false);
    }

    /** "Paused: 1,240 of 8,912 files done" for the plan screens; null after a finished analysis. */
    static String pausedLine(MainActivity a) {
        int[] p = AnalysisRunner.paused(a);
        if (p == null) return null;
        return String.format(Locale.US, "Paused · %,d of %,d files done", p[1] - p[0], p[1]);
    }
}
