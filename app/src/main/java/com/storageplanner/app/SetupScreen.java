package com.storageplanner.app;

import android.provider.Settings;
import android.view.View;
import android.util.TypedValue;
import android.content.res.ColorStateList;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import com.storageplanner.R;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Report;

/**
 * Home: your storage at a glance, your plan (once there is one), and one button to analyse. Permissions show only
 * while missing. Settings hold the target and the other options; developer mode adds the Algorithm Lab here.
 */
public final class SetupScreen extends Screen {
    private TextView updateLine;
    private LinearLayout L, permCard, planCard, devBox, howCard, analyzeBtn, cancelBtn;
    private TextView usedLine, freeLine, filesStatus, usageStatus, progressText;
    private View filesBtn, usageBtn;
    private FrameLayout filesDisc, usageDisc;
    private MeterView meter;
    private RingView ring;
    private BarView progressBar;

    public SetupScreen(MainActivity a) { super(a); }

    public String title() { return "Storage Planner"; }

    /** Sets the label of a {@link Ui#pill} (its text child) and its spoken description. */
    private static void pillText(LinearLayout pill, String s) {
        for (int i = 0; i < pill.getChildCount(); i++)
            if (pill.getChildAt(i) instanceof TextView) { ((TextView) pill.getChildAt(i)).setText(s); break; }
        pill.setContentDescription(s);
    }

    private static void enable(View v, boolean on) { v.setEnabled(on); v.setAlpha(on ? 1f : 0.5f); }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        L = new LinearLayout(a);
        L.setOrientation(LinearLayout.VERTICAL);
        L.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(L);

        // header: logo and the promise
        LinearLayout head = Ui.row(a);
        head.addView(Ui.appTile(a, 52));
        TextView promise = Ui.text(a, "Free up space safely. Everything stays on your phone, and nothing is deleted unless you say so.", 14, Ui.text2, false);
        LinearLayout.LayoutParams pl0 = new LinearLayout.LayoutParams(0, -2, 1); pl0.leftMargin = dp(14);
        head.addView(promise, pl0);
        head.setFocusable(true);
        card(head, 4);

        // storage hero: ring + numbers + capacity bar
        LinearLayout st = Ui.heroCard(a);
        LinearLayout top = Ui.row(a);
        ring = new RingView(a, 112);
        top.addView(ring, new LinearLayout.LayoutParams(dp(112), dp(112)));
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(Ui.medium(Ui.text(a, "Storage Used", 14, Ui.text2, false)));
        usedLine = Ui.text(a, "", 34, Ui.text, true);
        usedLine.setMaxLines(1);
        usedLine.setAutoSizeTextTypeUniformWithConfiguration(20, 34, 1, TypedValue.COMPLEX_UNIT_SP);
        right.addView(usedLine, new LinearLayout.LayoutParams(-1, -2));
        freeLine = Ui.text(a, "", 14, Ui.text2, false);
        right.addView(freeLine);
        LinearLayout.LayoutParams rl0 = new LinearLayout.LayoutParams(0, -2, 1); rl0.leftMargin = dp(18);
        top.addView(right, rl0);
        st.addView(top);
        meter = new MeterView(a);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, -2); ml.topMargin = dp(14);
        st.addView(meter, ml);
        card(st, 14);

        // analyse: the big pill
        LinearLayout row = Ui.row(a);
        analyzeBtn = Ui.pill(a, "Analyse my storage", com.storageplanner.R.drawable.ic_sparkle, true);
        analyzeBtn.setMinimumHeight(dp(56));
        analyzeBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (AnalysisState.running) a.showProgress(); else startAnalysis();
        } });
        cancelBtn = Ui.pill(a, "Pause", com.storageplanner.R.drawable.ic_pause, false);
        cancelBtn.setMinimumHeight(dp(56));
        cancelBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            AnalysisState.cancelled = true;
            refresh();
            v.announceForAccessibility("Pausing");
        } });
        row.addView(analyzeBtn, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2); cl.leftMargin = dp(10);
        row.addView(cancelBtn, cl);
        card(row, 16);

        progressBar = Ui.progress(a, 0f, Ui.gradBlue);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2); pl.topMargin = dp(14);
        L.addView(progressBar, pl);
        progressText = Ui.add(L, Ui.text(a, "", 14, Ui.text2, false), 6);
        progressText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.add(L, Ui.text(a, "Runs in the background: you can use other apps and you'll get a notification when your plan is ready.", 13, Ui.text2, false), 4);

        // permissions (only while missing)
        permCard = Ui.card(a);
        permCard.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_shield, "Before you start", null, null));
        LinearLayout fr = Ui.row(a);
        filesDisc = Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 36);
        fr.addView(filesDisc);
        filesStatus = Ui.text(a, "", 14, Ui.text, false);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, -2, 1); fl.leftMargin = dp(12);
        fr.addView(filesStatus, fl);
        Ui.addView(permCard, fr, 14);
        filesBtn = Ui.pill(a, "Allow access to files", 0, true);
        filesBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.requestFilesAccess(); } });
        add(permCard, filesBtn, 10);
        LinearLayout ur = Ui.row(a);
        usageDisc = Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 36);
        ur.addView(usageDisc);
        usageStatus = Ui.text(a, "", 14, Ui.text, false);
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(0, -2, 1); ul.leftMargin = dp(12);
        ur.addView(usageStatus, ul);
        Ui.addView(permCard, ur, 16);
        usageBtn = Ui.pill(a, "Allow usage access", 0, false);
        usageBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { a.openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, false); }
        });
        add(permCard, usageBtn, 10);
        card(permCard, 16);

        // your plan
        planCard = Ui.card(a);
        card(planCard, 16);

        // what the app does
        howCard = Ui.card(a);
        howCard.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_sparkle, "What it does", null, null));
        howRow(R.drawable.ic_search, Ui.blue, "Finds what you don't need", "Copies, blurry shots, memes, big videos, caches and apps you don't use.", 14);
        howRow(R.drawable.ic_compress, Ui.purple, "Makes files smaller", "Videos, photos and music shrink and still look the same.", 14);
        howRow(R.drawable.ic_shield, Ui.green, "You stay in charge", "Photos with people, favourites and anything you keep are never removed.", 14);
        card(howCard, 16);

        // app updates
        LinearLayout upd = Ui.card(a);
        upd.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_download, Ui.accent, "App updates", 18, Ui.text, null, null));
        Ui.add(upd, Ui.text(a, "Version " + Updater.installedVersion(a) + ". The only thing this app ever sends over the internet is a request "
                + "for the latest release on GitHub; nothing about your phone or files is sent. Updates are checked against a published "
                + "checksum, and Android asks you before installing.", 14, Ui.text2, false), 10);
        updateLine = Ui.add(upd, Ui.text(a, "", 15, Ui.text, false), 8);
        updateLine.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        CheckBox autoBox = new CheckBox(a);
        autoBox.setText("Check for updates every time the app starts");
        autoBox.setTextColor(Ui.text);
        autoBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        autoBox.setButtonTintList(ColorStateList.valueOf(Ui.accent));
        autoBox.setChecked(Updater.autoCheck(a));
        autoBox.setMinHeight(dp(48));
        autoBox.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { Updater.setAutoCheck(a, on); }
        });
        upd.addView(autoBox, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout updBtn = Ui.pill(a, "Check for updates", com.storageplanner.R.drawable.ic_download, false);
        updBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.checkForUpdates(true); } });
        Ui.addView(upd, updBtn, 8);
        card(upd, 16);

        // settings and, in developer mode, the Algorithm Lab
        devBox = new LinearLayout(a);
        devBox.setOrientation(LinearLayout.VERTICAL);
        card(devBox, 16);
        refresh();
        return sv;
    }

    private void howRow(int icon, int tint, String title, String sub, int top) {
        LinearLayout r = Ui.row(a);
        r.setFocusable(true);
        r.setContentDescription(title + ". " + sub);
        r.addView(Ui.iconTile(a, icon, tint, 44));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, title, 15, Ui.text, true));
        mid.addView(Ui.text(a, sub, 13, Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
        r.addView(mid, ml);
        Ui.addView(howCard, r, top);
    }

    private void add(LinearLayout p, View b, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(top);
        p.addView(b, lp);
    }

    private void card(View c, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(top);
        L.addView(c, lp);
    }

    @Override public void refresh() {
        if (L == null) return;
        AndroidPlatform pf = new AndroidPlatform(a);
        long total = pf.totalBytes(), free = pf.freeBytes(), used = total - free;
        float frac = total <= 0 ? 0f : Math.max(0f, Math.min(1f, used / (float) total));
        int pct = Math.round(frac * 100);
        ring.set(frac, String.valueOf(pct), "%", "Used", pct + " percent of storage used");
        usedLine.setText(Report.gb(used));
        usedLine.setContentDescription(Report.gb(used) + " used");
        SpannableString sp = new SpannableString("of " + Report.gb(total) + "  •  " + Report.gb(free) + " free");
        String tail = Report.gb(free) + " free";
        sp.setSpan(new ForegroundColorSpan(Ui.lightBlue), sp.length() - tail.length(), sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        freeLine.setText(sp);
        updateLine.setText(MainActivity.updateStatus);
        updateLine.setVisibility(MainActivity.updateStatus.isEmpty() ? View.GONE : View.VISIBLE);
        boolean running = AnalysisState.running, loading = ResultFiles.loading;
        boolean results = Session.hasResults() && !running && !loading;
        FinalPlan.Totals t = results ? FinalPlan.totals(PlanStore.entries(a), null) : null;
        meter.set(total, used, t == null ? 0 : t.freed(), (long) (PlanStore.targetGb(a) * 1e9));
        meter.setContentDescription(Report.gb(used) + " used of " + Report.gb(total) + (t == null ? "" : ", your plan frees " + Report.size(t.freed())));

        boolean files = AndroidPlatform.hasFilesAccess(a), usage = AndroidPlatform.hasUsageAccess(a);
        permCard.setVisibility(files && usage ? View.GONE : View.VISIBLE);
        filesStatus.setText(files ? "Access to files" : "Storage Planner needs access to your files to find photos, videos, downloads and WhatsApp media. It only reads them.");
        filesBtn.setVisibility(files ? View.GONE : View.VISIBLE);
        usageStatus.setText(usage ? "Usage access" : "Optional: usage access shows app sizes, caches and apps you haven't opened in months.");
        usageBtn.setVisibility(usage ? View.GONE : View.VISIBLE);
        tintDisc(filesDisc, files); tintDisc(usageDisc, usage);

        planCard.removeAllViews();
        planCard.setVisibility(results ? View.VISIBLE : View.GONE);
        howCard.setVisibility(results ? View.GONE : View.VISIBLE);
        if (results) {
            long fin = PlanStore.finalized(a);
            String pz = AnalysisScreen.pausedLine(a);
            LinearLayout h = Ui.row(a);
            h.addView(Ui.statusDisc(a, pz != null ? com.storageplanner.R.drawable.ic_pause : com.storageplanner.R.drawable.ic_check_circle,
                    pz != null ? Ui.amber : fin == 0 ? Ui.accent : Ui.green, 44));
            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(LinearLayout.VERTICAL);
            TextView head = Ui.text(a, pz != null ? "YOUR PLAN · " + pz.toUpperCase(java.util.Locale.ROOT)
                    : fin == 0 ? "YOUR PLAN · DRAFT" : "YOUR PLAN · FINALIZED", 12, pz != null ? Ui.amber : fin == 0 ? Ui.text2 : Ui.green, true);
            head.setLetterSpacing(0.08f);
            mid.addView(head);
            mid.addView(Ui.text(a, "Free up " + Report.size(t.freed()), 26, Ui.lightBlue, true));
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(14);
            h.addView(mid, ml);
            planCard.addView(h);
            Ui.add(planCard, Ui.text(a, PlanScreen.count(t.count(FinalPlan.DELETE), "file") + " to delete · " + PlanScreen.count(t.count(FinalPlan.COMPRESS), "file")
                    + " to compress", 14, Ui.text2, false), 8);
            LinearLayout open = Ui.pill(a, fin == 0 ? "See what gets cleaned" : "Open your clean-up", 0, com.storageplanner.R.drawable.ic_arrow_right, true);
            open.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new CleanupScreen(a)); } });
            Ui.addView(planCard, open, 14);
            planCard.setContentDescription("Your plan: free up " + Report.size(t.freed()));
            planCard.setFocusable(true);
        }

        int[] paused = AnalysisRunner.paused(a);
        pillText(analyzeBtn, running ? "See the progress" : paused != null ? "Carry on analysing" : Session.hasResults() ? "Analyse again" : "Analyse my storage");
        enable(analyzeBtn, !loading);
        cancelBtn.setVisibility(running ? View.VISIBLE : View.GONE);
        enable(cancelBtn, running && !AnalysisState.cancelled);
        if (running) {
            if (AnalysisState.cancelled) { progressBar.setVisibility(View.VISIBLE); progressBar.set(0.3f, Ui.gradBlue); progressText.setText("Pausing…"); }
            else progress(AnalysisState.stage, AnalysisState.done, AnalysisState.total);
        } else if (loading) {
            progressBar.setVisibility(View.VISIBLE);
            progressBar.set(0.3f, Ui.gradBlue);
            progressText.setText("Loading your last plan…");
        } else {
            progressBar.setVisibility(View.GONE);
            progressText.setText(AnalysisState.message != null ? AnalysisState.message : "");
        }

        devBox.removeAllViews();
        LinearLayout settings = Ui.listRow(a, com.storageplanner.R.drawable.ic_settings, Ui.accent, "Settings", "Target, analysis and other options", null,
                new View.OnClickListener() { public void onClick(View v) { a.push(new SettingsScreen(a)); } });
        LinearLayout train = Ui.listRow(a, com.storageplanner.R.drawable.ic_sparkle, Ui.purple, "Train the model",
                "Label 1,000 of your pictures keep, compress, extra compress or delete", null,
                new View.OnClickListener() { public void onClick(View v) { a.push(new TrainScreen(a)); } });
        devBox.addView(train);
        Ui.addView(devBox, settings, 10);
        if (PlanStore.developer(a)) {
            LinearLayout lab = Ui.listRow(a, com.storageplanner.R.drawable.ic_lab, Ui.purple, "Algorithm Lab", "Developer tools", null,
                    new View.OnClickListener() { public void onClick(View v) { a.push(new LabScreen(a)); } });
            lab.setContentDescription("Algorithm Lab: debug tools for developers. Double tap to open.");
            Ui.addView(devBox, lab, 10);
        }
    }

    /** Swaps a permission disc's icon and colour: green tick when granted, amber warning when missing. */
    private void tintDisc(FrameLayout d, boolean ok) {
        ViewGroup p = (ViewGroup) d.getParent();
        if (p == null) return;
        int i = p.indexOfChild(d);
        p.removeViewAt(i);
        FrameLayout n = Ui.statusDisc(a, ok ? com.storageplanner.R.drawable.ic_check_circle : com.storageplanner.R.drawable.ic_warning, ok ? Ui.green : Ui.amber, 36);
        p.addView(n, i);
        if (d == filesDisc) filesDisc = n; else usageDisc = n;
    }

    private void startAnalysis() {
        if (!AndroidPlatform.hasFilesAccess(a)) { a.toast("Allow access to files first."); return; }
        a.startAnalysis(PlanStore.targetGb(a), PlanStore.measure(a));
        refresh();
    }

    public void progress(String stage, int done, int total) {
        if (progressText == null || AnalysisState.cancelled) return;
        progressBar.setVisibility(View.VISIBLE);
        String freed = AnalysisState.freed > 0 ? " · frees " + Report.size(AnalysisState.freed) + " so far" : "";
        progressText.setText((total > 0 ? stage + "  " + done + " of " + total : (done > 0 ? stage + "  " + done : stage + "…")) + freed);
        progressBar.set(total > 0 ? done / (float) total : 0.3f, Ui.gradBlue);
    }

    public void finished(String msg) {
        if (progressText == null) return;
        progressText.setText(msg);
        refresh();
    }
}
