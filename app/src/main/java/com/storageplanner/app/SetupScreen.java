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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Report;
import com.storageplanner.core.ReviewPlan;

/**
 * Home: your storage at a glance, your plan (once there is one), and one button to analyse. Permissions show only
 * while missing. Settings hold the rules and the other options;
 * a debug build (Dev) adds Google Photos and the Algorithm Lab here.
 */
public final class SetupScreen extends Screen {
    private LinearLayout L, permCard, devBox, stateBox;
    private TextView usedLine, freeLine, filesStatus, usageStatus;
    private View filesBtn, usageBtn;
    private FrameLayout filesDisc, usageDisc;
    private MeterView meter;
    private RingView ring;
    // the running state, updated in place while the analysis runs (a rebuild would drop a tap in progress)
    private String shownState = "";
    private TextView runTitle, runLine, runPct;
    private BarView runBar;
    private LinearLayout runFound, runReview, runPause;

    public SetupScreen(MainActivity a) { super(a); }

    public String title() { return "Storage Planner"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        L = new LinearLayout(a);
        L.setOrientation(LinearLayout.VERTICAL);
        L.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(L);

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
        card(st, 4);

        // the state of the analysis: idle, running or done (see renderState)
        stateBox = new LinearLayout(a);
        stateBox.setOrientation(LinearLayout.VERTICAL);
        card(stateBox, 16);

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

        // settings and, in developer mode, the Algorithm Lab
        devBox = new LinearLayout(a);
        devBox.setOrientation(LinearLayout.VERTICAL);
        card(devBox, 16);
        refresh();
        return sv;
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
        boolean running = AnalysisState.running, loading = ResultFiles.loading;
        boolean results = Session.hasResults() && !running && !loading;
        FinalPlan.Totals t = results ? ReviewPlan.plannedTotals(PlanStore.entries(a), null) : null;
        meter.set(total, used, t == null ? 0 : t.freed());
        meter.setContentDescription(Report.gb(used) + " used of " + Report.gb(total) + (t == null ? "" : ", your plan frees " + Report.size(t.freed())));

        boolean files = AndroidPlatform.hasFilesAccess(a), usage = AndroidPlatform.hasUsageAccess(a);
        permCard.setVisibility(files && usage ? View.GONE : View.VISIBLE);
        filesStatus.setText(files ? "Access to files" : "Storage Planner needs access to your files to find photos, videos, downloads and WhatsApp media. It only reads them.");
        filesBtn.setVisibility(files ? View.GONE : View.VISIBLE);
        usageStatus.setText(usage ? "Usage access" : "Optional: usage access shows app sizes, caches and apps you haven't opened in months.");
        usageBtn.setVisibility(usage ? View.GONE : View.VISIBLE);
        tintDisc(filesDisc, files); tintDisc(usageDisc, usage);

        renderState(running, loading, results);

        devBox.removeAllViews();
        LinearLayout settings = Ui.listRow(a, com.storageplanner.R.drawable.ic_settings, Ui.accent, "Settings", "Rules, analysis, updates and other options", null,
                new View.OnClickListener() { public void onClick(View v) { a.push(new SettingsScreen(a)); } });
        LinearLayout train = Ui.listRow(a, com.storageplanner.R.drawable.ic_sparkle, Ui.purple, "Train the model",
                "Show it which pictures you would keep or delete", null,
                new View.OnClickListener() { public void onClick(View v) { a.push(new TrainScreen(a)); } });
        LinearLayout gp = !Dev.TOOLS ? null : Ui.listRow(a, com.storageplanner.R.drawable.ic_photo, Ui.amber, "Google Photos",
                gphotosLine(), null,
                new View.OnClickListener() { public void onClick(View v) { a.push(new GooglePhotosScreen(a)); } });
        if (gp != null) devBox.addView(gp);
        Ui.addView(devBox, train, gp == null ? 0 : 10);
        Ui.addView(devBox, settings, 10);
        if (Dev.on(a)) {
            LinearLayout lab = Ui.listRow(a, com.storageplanner.R.drawable.ic_lab, Ui.purple, "Algorithm Lab", "Developer tools", null,
                    new View.OnClickListener() { public void onClick(View v) { a.push(new LabScreen(a)); } });
            lab.setContentDescription("Algorithm Lab: debug tools for developers. Double tap to open.");
            Ui.addView(devBox, lab, 10);
        }
    }

    /** The Google Photos row's subtitle: a check that is running, the last check's findings, or what it does. */
    private String gphotosLine() {
        if (GPhotosRun.running) return "Checking… " + GPhotosRun.files + " photos and videos so far";
        com.storageplanner.core.Takeout.Result r = GooglePhotos.cached(GooglePhotos.TAKEOUT);
        if (r != null) return Report.size(r.suggestedBytes()) + " to delete in Google Photos · Free up space";
        return "Copies, blurry shots and big videos in Google Photos · Free up space";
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
        a.startAnalysis(PlanStore.measure(a));
        refresh();
    }

    public void progress(String stage, int done, int total) {
        if (stateBox == null) return;
        if ("running".equals(shownState) && AnalysisState.running) updateRunning(); else refresh();
    }

    public void finished(String msg) {
        if (stateBox == null) return;
        refresh();
    }

    // ------------------------------------------------------------------ the three states
    private static String num(long n) { return String.format(java.util.Locale.US, "%,d", n); }

    private LinearLayout put(LinearLayout p, View v, int top) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(top); p.addView(v, lp); return p; }

    private void renderState(boolean running, boolean loading, boolean results) {
        String sig = running ? "running" : loading ? "loading" : results ? "done" : "idle";
        String cs = cleanupState();
        if (running && sig.equals(shownState) && cs.equals(shownCleanup)) { updateRunning(); return; }     // in place: a rebuild would drop a tap
        shownState = sig; shownCleanup = cs;
        stateBox.removeAllViews();
        runTitle = null; runLine = null; runPct = null; runBar = null; runFound = null; runReview = null; runPause = null;
        cleanupSteps = null;
        cleanup();
        if (running) running();
        else if (loading) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.heading(a, "Loading your last plan…", 18));
            Ui.addView(c, Ui.progress(a, 0.3f, Ui.gradBlue), 12);
            put(stateBox, c, 0);
        } else if (results) done();
        else idle();
        history();
        if (!tipDismissed()) {
            put(stateBox, Ui.tip(a, "Tip: Keep at least 5–10% free space for better performance.", new Runnable() { public void run() { dismissTip(); refresh(); } }), 16);
        }
    }

    // ------------------------------------------------------------------ your clean-up
    private CleanupSteps cleanupSteps;
    /** What the clean-up cards show, apart from their numbers. */
    private String shownCleanup = "";

    private static String cleanupState() {
        CleanupRun p = CleanupRun.plan, n = CleanupRun.note;
        return (n == null || !n.d.open() ? "" : n.d.step + (CleanupRun.running() ? " later" : "")) + "|" + (p == null ? "" : p.d.id + p.d.step + p.making() + p.waiting() + p.d.closed + p.d.last());
    }


    /** The clean-up that runs or waits, with its three steps and the way on; then the last one, until its x. The same after the app was closed. */
    private void cleanup() {
        if (CleanupRun.note != null && CleanupRun.note.d.open()) {              // a notification's question you left
            LinearLayout c = Ui.card(a);
            c.addView(Ui.text(a, CleanupRun.noteWaits() ? CleanupRun.running() ? "The question from your notification can be answered when your clean-up is done or stopped" : "The question from your notification waits for your answer" : "Moving files to the Recycle bin", 15, Ui.text, true));
            cleanupButton(c, CleanupRun.noteWaits() ? CleanupRun.running() ? "See the question" : "Answer" : "See the clean-up", new View.OnClickListener() { public void onClick(View v) { CleanupRun.show(a, true); } });
            put(stateBox, c, 0);
            put(stateBox, new View(a), 16);
        }
        final CleanupRun r = CleanupRun.plan;
        if (r == null || !r.d.open() && r.d.closed) return;
        LinearLayout c = Ui.card(a);
        if (r.d.open()) {
            c.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_broom, Ui.accent, "Your clean-up", 18, Ui.text, "Files", new View.OnClickListener() {
                public void onClick(View v) { CleanupRun.show(a, false); }
            }));
            cleanupSteps = new CleanupSteps(a, r);
            Ui.addView(c, cleanupSteps, 12);
            if (r.cut()) cleanupButton(c, "Carry on", new View.OnClickListener() { public void onClick(View v) { r.carryOn(a); if (r.making() || r.waiting()) CleanupRun.show(a, false); else refresh(); } });
            else cleanupButton(c, r.waiting() ? "Answer" : "See the clean-up", new View.OnClickListener() { public void onClick(View v) { CleanupRun.show(a, false); } });
        } else {
            LinearLayout h = Ui.row(a);
            TextView t = Ui.text(a, "Last clean-up: " + r.d.last(), 15, Ui.text, true);
            h.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            FrameLayout x = new FrameLayout(a);
            x.setBackground(Ui.round(0, dp(22)));
            x.addView(Ui.icon(a, com.storageplanner.R.drawable.ic_close, Ui.text2, 18), new FrameLayout.LayoutParams(dp(18), dp(18), android.view.Gravity.CENTER));
            x.setContentDescription("Close the note on your last clean-up");
            x.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.close(a); refresh(); } });
            Ui.pressable(x);
            h.addView(x, new LinearLayout.LayoutParams(dp(48), dp(48)));
            c.addView(h);
            LinearLayout see = Ui.pill(a, "See what changed", 0, com.storageplanner.R.drawable.ic_arrow_right, false);
            see.setMinimumHeight(dp(48));
            see.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { CleanupRun.show(a, false); } });
            Ui.addView(c, see, 10);
        }
        put(stateBox, c, 0);
        put(stateBox, new View(a), 16);
    }

    private void cleanupButton(LinearLayout c, String label, View.OnClickListener l) {
        LinearLayout b = Ui.pill(a, label, com.storageplanner.R.drawable.ic_broom, true);
        b.setMinimumHeight(dp(52));
        b.setOnClickListener(l);
        Ui.addView(c, b, 14);
    }

    /** From MainActivity while copies are made or files move: only the numbers change, so a tap is not dropped. */
    void cleanupProgress() { if (cleanupSteps != null && CleanupRun.open()) cleanupSteps.update(CleanupRun.plan); }

    private boolean tipDismissed() {
        try { return a.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).getBoolean("tip_free_space_dismissed", false); }
        catch (Throwable t) { return false; }
    }

    private void dismissTip() {
        try { a.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).edit().putBoolean("tip_free_space_dismissed", true).apply(); }
        catch (Throwable ignored) {}
    }

    private LinearLayout startButton(String label) {
        LinearLayout b = Ui.pill(a, label, com.storageplanner.R.drawable.ic_sparkle, true);
        b.setMinimumHeight(dp(56));
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { startAnalysis(); } });
        return b;
    }

    private void lookRow(LinearLayout c, int icon, int tint, String title, String sub, int top) {
        LinearLayout r = Ui.row(a);
        r.setFocusable(true);
        r.setContentDescription(title + ". " + sub);
        r.addView(Ui.iconTile(a, icon, tint, 40));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, title, 15, Ui.text, true));
        mid.addView(Ui.text(a, sub, 13, Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
        r.addView(mid, ml);
        Ui.addView(c, r, top);
    }

    /** Idle: nothing analysed yet (or the analysis was stopped with nothing to show). */
    private void idle() {
        LinearLayout c = Ui.card(a);
        c.addView(Ui.heading(a, "Find what you can free", 20));
        String paused = AnalysisRunner.pausedLine(a);
        Ui.add(c, Ui.text(a, paused != null ? paused + ". Carry on from where you stopped."
                : "Nothing is deleted until you review the plan and confirm.", 14, Ui.text2, false), 4);
        if (AnalysisState.message != null && !AnalysisState.message.isEmpty()) Ui.add(c, Ui.text(a, AnalysisState.message, 14, Ui.keepInk, false), 8);
        Ui.addView(c, startButton(AnalysisRunner.paused(a) != null ? "Resume analysing" : "Start analysing"), 14);
        put(stateBox, c, 0);

        LinearLayout how = Ui.card(a);
        how.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_search, Ui.accent, "What it looks for", 18, Ui.text, null, null));
        lookRow(how, com.storageplanner.R.drawable.ic_photo, Ui.purple, "Copies", "exact copies, shots of the same moment, sent copies", 12);
        lookRow(how, com.storageplanner.R.drawable.ic_warning, Ui.amber, "Blurry and by mistake", "blurry, dark or accidental pictures and clips", 10);
        lookRow(how, com.storageplanner.R.drawable.ic_sparkle, Ui.pink, "Forwards and memes", "greetings and forwards from chats", 10);
        lookRow(how, Ui.actionIcon(FinalPlan.COMPRESS), Ui.purple, "Too big", "photos, videos and music that can be made smaller", 10);
        lookRow(how, com.storageplanner.R.drawable.ic_doc, Ui.lightBlue, "Old papers", "past tickets, one-time codes, old bills", 10);
        lookRow(how, com.storageplanner.R.drawable.ic_apps, Ui.green, "Leftovers", "installers (APK), old downloads and backups", 10);
        put(stateBox, how, 16);
    }

    /** Running: progress, pause / stop, what is found so far, and Review plan. */
    private void running() {
        LinearLayout c = Ui.card(a);
        LinearLayout head = Ui.row(a);
        runTitle = Ui.text(a, "Analysing…", 20, Ui.text, true);
        head.addView(runTitle, new LinearLayout.LayoutParams(0, -2, 1));
        runPct = Ui.text(a, "", 20, Ui.lightBlue, true);
        head.addView(runPct);
        head.addView(Ui.info(a, "the analysis", "It runs in the background: you can use other apps, and a notification tells you when your plan is ready.\n\n"
                + "Pause keeps what is done, and you can carry on any time. Meanwhile you can review what is found so far."));
        c.addView(head);
        runLine = Ui.text(a, "", 14, Ui.text2, false);
        runLine.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.add(c, runLine, 4);
        runBar = Ui.progress(a, 0f, Ui.gradBlue);
        Ui.addView(c, runBar, 12);
        LinearLayout btns = Ui.row(a);
        runPause = Ui.pill(a, "Pause", com.storageplanner.R.drawable.ic_pause, false);
        runPause.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            AnalysisState.cancelled = true;
            refresh();
            v.announceForAccessibility("Pausing");
        } });
        LinearLayout stop = Ui.pill(a, "Stop", com.storageplanner.R.drawable.ic_close, false);
        stop.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { askStop(); } });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, -2, 1); b1.rightMargin = dp(10);
        btns.addView(runPause, b1);
        btns.addView(stop, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.addView(c, btns, 14);
        put(stateBox, c, 0);

        LinearLayout found = Ui.card(a);
        found.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_chart, Ui.accent, "Found so far", 18, Ui.text, null, null));
        runFound = new LinearLayout(a);
        runFound.setOrientation(LinearLayout.VERTICAL);
        Ui.addView(found, runFound, 8);
        runReview = Ui.pill(a, "Review plan (found so far)", 0, com.storageplanner.R.drawable.ic_arrow_right, true);
        runReview.setMinimumHeight(dp(52));
        runReview.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            a.askSoFar(true);                                      // Review plan opens once the plan of what is found so far is made
            refresh();
        } });
        Ui.addView(found, runReview, 12);
        put(stateBox, found, 16);

        LinearLayout keep = Ui.card(a);
        LinearLayout kr = Ui.row(a);
        LinearLayout kc = new LinearLayout(a);
        kc.setOrientation(LinearLayout.VERTICAL);
        kc.addView(Ui.text(a, "Keep the screen on", 16, Ui.text, true));
        kc.addView(Ui.text(a, "About 3 times faster.", 13, Ui.text2, false));
        kr.addView(kc, new LinearLayout.LayoutParams(0, -2, 1));
        kr.addView(Ui.info(a, "keeping the screen on", "Android gives the app more speed while it is open on the screen: about 3 times more than with the phone locked or another app open.\n\n"
                + "The screen dims after 30 seconds. Touch it to brighten it."));
        android.widget.Switch sw = new android.widget.Switch(a);
        sw.setChecked(Perf.keepScreenOn(a));
        sw.setContentDescription("Keep the screen on while analysing");
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(st, new int[]{Ui.accent, Ui.text2}));
        sw.setTrackTintList(new android.content.res.ColorStateList(st, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x44)}));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { Perf.setKeepScreenOn(a, on); a.updateKeepScreenOn(); }
        });
        LinearLayout.LayoutParams swl = new LinearLayout.LayoutParams(-2, -2); swl.leftMargin = dp(12);
        kr.addView(sw, swl);
        keep.addView(kr);
        put(stateBox, keep, 16);
        a.updateKeepScreenOn();
        updateRunning();
    }

    private void updateRunning() {
        if (runTitle == null) return;
        boolean stopping = AnalysisState.cancelled;
        long bd = AnalysisState.bytesDone, bt = AnalysisState.bytesTotal;
        int fd = AnalysisState.filesDone, ft = AnalysisState.filesTotal;
        float fr = ft > 0 ? (float) Math.min(1.0, bt > 0 ? bd / (double) bt : fd / (double) ft) : 0f;
        runTitle.setText(stopping ? (AnalysisState.discard ? "Stopping…" : "Pausing…") : "Analysing…");
        runPct.setText(ft > 0 ? Math.round(fr * 100) + "%" : "");
        String l = AnalysisState.looking;
        String line = ft > 0 ? num(fd) + " of " + num(ft) + " files · " + Report.gb(bd) + " of " + Report.gb(bt) : "Listing your files";
        if (!stopping && l != null) line += " · " + l;
        if (AnalysisState.measuring && !stopping) line = AnalysisState.stage + (AnalysisState.total > 0 ? ", " + AnalysisState.done + " of " + AnalysisState.total : "");
        runLine.setText(line);
        runBar.set(ft > 0 ? Math.max(0.02f, fr) : 0.08f, Ui.gradBlue);
        runFound.removeAllViews();
        java.util.List<Object[]> piles = AnalysisState.ready;
        long f = AnalysisState.freed;
        if (f >= 0) {
            TextView big = Ui.text(a, Report.size(f), 28, Ui.text, true);
            big.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            runFound.addView(big);
        }
        if (piles.isEmpty()) runFound.addView(Ui.text(a, f >= 0 ? "Nothing to free in the files done so far." : "The first files are being looked at.", 14, Ui.text2, false));
        for (Object[] p : piles) {
            LinearLayout row = Ui.row(a);
            row.setMinimumHeight(dp(40));
            row.addView(Ui.text(a, (String) p[0], 15, Ui.text, false), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(Ui.text(a, Report.size((Long) p[1]), 15, Ui.lightBlue, true));
            runFound.addView(row);
        }
        boolean usable = !piles.isEmpty() && !stopping && !AnalysisState.wantPlan;
        ((TextView) runReview.getChildAt(0)).setText(AnalysisState.wantPlan ? "Getting your plan ready…" : "Review plan (found so far)");
        runReview.setEnabled(usable); runReview.setAlpha(usable ? 1f : 0.5f);
        runPause.setEnabled(!stopping); runPause.setAlpha(stopping ? 0.5f : 1f);
    }

    private void askStop() {
        if (!AnalysisState.running) return;
        String done = AnalysisState.filesTotal > 0 ? String.format(java.util.Locale.US, "%,d of %,d files are done", AnalysisState.filesDone, AnalysisState.filesTotal)
                + (AnalysisState.freed > 0 ? ", with " + Report.size(AnalysisState.freed) + " that can be freed." : ".") : "Nothing is analysed yet.";
        new android.app.AlertDialog.Builder(a).setTitle("Stop the analysis?").setMessage(done
                        + "\n\nKeep the plan so far: you can carry on from here later.\nThrow it away: everything found out about your files is deleted, also what the last analysis found. The next one starts from the beginning.")
                .setPositiveButton("Stop and keep the plan", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { AnalysisState.cancelled = true; refresh(); }
                })
                .setNeutralButton("Throw it away", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { AnalysisState.discard = true; AnalysisState.cancelled = true; refresh(); }
                })
                .setNegativeButton("Keep analysing", null).show();
    }

    /** Done: the plan, biggest wins, what uses space, space inside apps. */
    private void done() {
        final java.util.List<FinalPlan.Entry> all = PlanStore.entries(a);
        FinalPlan.Totals t = ReviewPlan.plannedTotals(all, null);
        java.util.Set<String> reviewed = Reviews.set(a, all);
        ReviewPlan.Progress pr = ReviewPlan.progress(all, null, reviewed);
        String pz = AnalysisRunner.pausedLine(a);

        LinearLayout c = Ui.heroCard(a);
        TextView state = Ui.text(a, pz != null ? "PAUSED · " + pz.toUpperCase(java.util.Locale.ROOT).replace("PAUSED · ", "") : "YOUR PLAN",
                12, pz != null ? Ui.amber : Ui.lavender, true);
        state.setLetterSpacing(0.06f);
        c.addView(state);
        Ui.add(c, Ui.text(a, "Your plan frees " + Report.size(t.freed()), 26, Ui.text, true), 6);
        LinearLayout sub = Ui.row(a);
        sub.addView(Ui.text(a, (Session.result != null && Session.result.now > 0 ? "Analysed " + Ui.date(Session.result.now) + (pz == null ? " · " : "") : ""), 13, Ui.text2, false));
        TextView again = Ui.text(a, "Analyse again", 13, Ui.accent, true);
        if (pz != null) again.setVisibility(View.GONE);                    // paused: the Resume button below
        again.setMinHeight(dp(36)); again.setGravity(android.view.Gravity.CENTER_VERTICAL);
        again.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { startAnalysis(); } });
        sub.addView(again);
        Ui.addView(c, sub, 4);
        Ui.add(c, Ui.text(a, "Reviewed " + num(pr.reviewed) + " of " + num(pr.planned) + " files", 15, Ui.text, true), 14);
        String freesNow = PlanScreen.reviewedFrees(ReviewPlan.reviewedTotals(all, null, reviewed));
        if (freesNow != null) Ui.add(c, Ui.text(a, freesNow, 13, Ui.text2, false), 2);
        Ui.addView(c, Ui.progress(a, pr.planned == 0 ? 0f : pr.reviewed / (float) pr.planned, Ui.gradGreen), 8);
        LinearLayout go = Ui.pill(a, "Review plan", 0, com.storageplanner.R.drawable.ic_arrow_right, true);
        go.setMinimumHeight(dp(52));
        go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new PlanScreen(a)); } });
        Ui.addView(c, go, 14);
        if (pz != null) {
            LinearLayout resume = Ui.pill(a, "Resume analysing", com.storageplanner.R.drawable.ic_play, false);
            resume.setMinimumHeight(dp(52));
            resume.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { startAnalysis(); } });
            Ui.addView(c, resume, 10);
        }
        c.setContentDescription("Your plan frees " + Report.size(t.freed()) + ". Reviewed " + pr.reviewed + " of " + pr.planned + " files." + (freesNow == null ? "" : " " + freesNow + "."));
        put(stateBox, c, 0);
        LinearLayout daily = NoticeViews.home(a, new Runnable() { public void run() { refresh(); } });
        if (daily != null) put(stateBox, daily, 16);
        String note = Reviews.note(a);
        if (note != null) put(stateBox, Ui.tip(a, note, new Runnable() { public void run() { Reviews.dismissNote(a); refresh(); } }), 16);

        searchCard();
        wins(all, reviewed);

        // what uses space
        if (!Session.breakdown.isEmpty()) {
            LinearLayout sp = Ui.card(a);
            sp.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_chart, Ui.accent, "What's using space", 18, Ui.text, "See all", new View.OnClickListener() {
                public void onClick(View v) { a.push(new PlanScreen(a)); }
            }));
            final java.util.Map<String, Long> bd = Session.breakdown;
            java.util.List<String> cats = new java.util.ArrayList<String>(bd.keySet());
            java.util.Collections.sort(cats, new java.util.Comparator<String>() { public int compare(String x, String y) { return Long.compare(bd.get(y), bd.get(x)); } });
            int n = 0;
            for (String cat : cats) {
                if (bd.get(cat) <= 0 || n++ >= 5) continue;
                LinearLayout r = Ui.row(a);
                r.setMinimumHeight(dp(40));
                r.addView(Ui.text(a, cat, 15, Ui.text, false), new LinearLayout.LayoutParams(0, -2, 1));
                r.addView(Ui.text(a, Report.size(bd.get(cat)), 15, Ui.lightBlue, true));
                Ui.addView(sp, r, n == 1 ? 8 : 0);
            }
            put(stateBox, sp, 16);
        }
        appSpace();
    }

    /** "Search your pictures": a field-like row that opens SearchScreen, with how much is analysed once the index is ready. */
    private void searchCard() {
        com.storageplanner.core.PictureIndex ix = Session.index;
        String sub;
        if (ix != null && ix.coverage().total > 0)
            sub = num(ix.coverage().analysed) + " of " + num(ix.coverage().total) + " pictures analysed · try dog, receipt, beach";
        else if (ix == null && Session.indexBuilding()) sub = "Getting your pictures ready…";
        else sub = "Find pictures by what is in them: dog, receipt, beach, text";
        LinearLayout r = Ui.listRow(a, com.storageplanner.R.drawable.ic_search, Ui.accent, "Search your pictures", sub, null,
                new View.OnClickListener() { public void onClick(View v) { a.push(new SearchScreen(a)); } });
        r.setContentDescription("Search your pictures by tag. " + sub + ". Double tap to open.");
        put(stateBox, r, 16);
    }

    /** The sections with most to win, big and sure first (core/SortOrder): each opens in the review. The figure is what you reviewed in it frees. */
    private void wins(java.util.List<FinalPlan.Entry> all, java.util.Set<String> reviewed) {
        java.util.List<com.storageplanner.core.SortOrder.Win> l = com.storageplanner.core.SortOrder.wins(all, Reviews.keyer(), 3);
        if (l.isEmpty()) return;
        LinearLayout box = Ui.card(a);
        box.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_star, Ui.accent, "Biggest wins", 18, Ui.text, "All", new View.OnClickListener() {
            public void onClick(View v) { a.push(new PlanScreen(a)); }
        }));
        for (com.storageplanner.core.SortOrder.Win w : l) {
            final String type = w.type;
            final ReviewPlan.Section s = w.section;
            ReviewPlan.Progress p = s.progress(reviewed);
            String sure = s.group() == null ? "" : " · " + com.storageplanner.core.Sureness.label(s.group());
            LinearLayout r = Ui.row(a);
            r.setMinimumHeight(dp(56));
            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(LinearLayout.VERTICAL);
            mid.addView(Ui.text(a, s.title, 15, Ui.text, true));
            mid.addView(Ui.text(a, num(s.files.size()) + (s.files.size() == 1 ? " file" : " files") + " · " + Report.size(s.bytes) + sure + " · " + (p.done() ? "reviewed ✓" : p.percent() + "% reviewed"), 13, p.done() ? Ui.green : Ui.text2, false));
            r.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
            String frees = "frees " + Report.size(s.freed(reviewed));
            r.addView(Ui.text(a, frees, 14, Ui.lightBlue, true));
            r.setContentDescription(s.title + ", " + s.files.size() + " files" + sure.replace(" · ", ", ") + ", " + (p.done() ? "reviewed" : p.percent() + " percent reviewed") + ", " + frees + ". Double tap to review.");
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new SectionScreen(a, type, s.id)); } });
            Ui.pressable(r);
            Ui.addView(box, r, 6);
        }
        put(stateBox, box, 16);
    }

    /** Space inside other apps that only Android or the app itself can free (not part of the plan). */
    private void appSpace() {
        if (Session.result == null || !Session.appStats) return;
        long caches = 0;
        for (com.storageplanner.core.AppItem ap : Session.result.apps) caches += ap.cacheBytes;
        java.util.List<com.storageplanner.core.AppItem> streaming = com.storageplanner.core.Streaming.withDownloads(Session.result.apps);
        long[] unused = AppSpace.unusedApps();
        if (caches <= 0 && streaming.isEmpty() && unused[0] == 0) return;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_apps, Ui.accent, "Inside your apps", 18, Ui.text, null, null));
        Ui.add(box, Ui.text(a, "Not in the plan: only Android or the app can free this.", 13, Ui.text2, false), 2);
        if (caches > 0) {
            LinearLayout r = Ui.listRow(a, com.storageplanner.R.drawable.ic_broom, Ui.accent, "Clear all app caches",
                    android.os.Build.VERSION.SDK_INT >= 30 ? "Every app at once · Android asks you to confirm" : "Every app's cache, one by one",
                    Report.size(caches), new View.OnClickListener() { public void onClick(View v) { AppSpace.clearAllCaches(a); } });
            Ui.addView(box, r, 8);
        }
        if (!streaming.isEmpty()) {
            long sum = 0;
            for (com.storageplanner.core.AppItem ap : streaming) sum += ap.dataBytes;
            String names = streaming.get(0).label + (streaming.size() > 1 ? " and " + (streaming.size() - 1) + " more" : "");
            LinearLayout r = Ui.listRow(a, com.storageplanner.R.drawable.ic_video, Ui.accent, "Downloads in video and music apps", names, Report.size(sum),
                    new View.OnClickListener() { public void onClick(View v) { a.push(new StreamingScreen(a)); } });
            Ui.addView(box, r, 8);
        }
        if (unused[0] > 0) {
            LinearLayout r = Ui.listRow(a, com.storageplanner.R.drawable.ic_apps, Ui.green, "Apps you don't use", num(unused[0]) + (unused[0] == 1 ? " app" : " apps") + " · not opened in months",
                    Report.size(unused[1]), new View.OnClickListener() { public void onClick(View v) { a.push(ListScreen.apps(a)); } });
            Ui.addView(box, r, 8);
        }
        put(stateBox, box, 16);
    }

    /** "Freed so far": what past clean-ups freed, from the history; the way to History as soon as it has a line. */
    private void history() {
        long freed = 0, last = 0;
        java.util.Set<String> runs = new java.util.HashSet<String>();
        for (HistoryStore.Record r : HistoryStore.all(a)) {
            freed += r.freed();
            if (r.freed() <= 0) continue;                    // a clean-up that only kept files freed nothing
            if (r.run != null) runs.add(r.run);
            last = Math.max(last, r.time);
        }
        if (HistoryStore.all(a).isEmpty()) return;
        LinearLayout c = Ui.card(a);
        c.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_history, Ui.accent, "Freed so far", 18, Ui.text, "History", new View.OnClickListener() {
            public void onClick(View v) { a.push(ChangesScreen.history(a)); }
        }));
        Ui.add(c, Ui.text(a, freed <= 0 ? "Nothing freed yet. History has what past clean-ups did." : Report.size(freed) + " in " + num(Math.max(1, runs.size())) + (runs.size() <= 1 ? " clean-up" : " clean-ups") + (last > 0 ? " · last on " + Ui.date(last) : ""), 15, Ui.text, true), 8);
        put(stateBox, c, 16);
    }
}
