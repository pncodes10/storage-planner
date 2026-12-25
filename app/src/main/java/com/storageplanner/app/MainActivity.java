package com.storageplanner.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Hosts a simple back stack of screens. The analysis runs in AnalysisService; results are saved to
 * app-private storage and reloaded after process death, and the back stack is restored from
 * onSaveInstanceState descriptors.
 */
public final class MainActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(TestMode.wrap(base)); }

    private static final String KEY_STACK = "stack";
    static MainActivity current;

    private final List<Screen> stack = new ArrayList<Screen>();
    private SetupScreen setup;
    /** Screen descriptors waiting for the results to finish loading from disk (null = fresh start). */
    private ArrayList<String> pendingStack;
    private boolean awaitingLoad;

    private final AnalysisState.Listener listener = new AnalysisState.Listener() {
        public void onProgress(String stage, int done, int total) {
            setup.progress(stage, done, total);
            if (!stack.isEmpty() && top() instanceof PlanScreen) ((PlanScreen) top()).progress();
        }
        public void onFinished(String msg, boolean ok) {
            setup.finished(msg);
            if (ok && Session.hasResults()) finishedPlan();
            else if (!stack.isEmpty()) top().refresh();
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        current = this;
        Ui.init(this);
        MirageGroupsAssets.ensure(this);         // the word -> concept -> group table for Mirage's names
        Session.loadKept(this);
        styleBars();
        setup = new SetupScreen(this);
        push(setup);
        ArrayList<String> saved = b != null ? b.getStringArrayList(KEY_STACK) : null;
        if (ResultFiles.consumeInterrupted(this)) {
            AnalysisState.message = AnalysisState.INTERRUPTED;
            saved = new ArrayList<String>();             // stay on the setup screen; older results stay one tap away
        }
        if (Session.hasResults()) {
            if (!AnalysisState.running) restoreStack(saved);
        } else if (ResultFiles.loading) {                 // started by a previous instance; it calls back current
            pendingStack = saved; awaitingLoad = true;
        } else if (!AnalysisState.running && ResultFiles.exists(this)) {
            pendingStack = saved; awaitingLoad = true;
            ResultFiles.open(this);
        }
        setup.refresh();
        CleanupRun.read(this);                   // a clean-up that was not finished shows on Home again
        Updater.cleanUp(this);
        if (b == null && Updater.autoCheck(this)) checkForUpdates(false);       // on every start (not on a rotation or restore)
        DatasetStore.prepare(this);
        if (b == null && Updater.autoCheck(this)) TrainedModel.check(this, false, null);   // and a newer trained model
        DailyJob.sync(this);
        if (b == null) NoticeTap.take(this, getIntent());
    }

    /** A tap on a notification while the app is open. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        NoticeTap.take(this, i);
    }

    @Override protected void onResume() {
        super.onResume();
        current = this;
        resumed = true;
        AnalysisState.listener = listener;
        if (AnalysisState.pendingOverview && !AnalysisState.running && Session.hasResults()) {
            AnalysisState.pendingOverview = false;       // finished while we were away
            setup.refresh();
            finishedPlan();
        } else if (!stack.isEmpty()) top().refresh();
        if (!AnalysisState.running) AnalysisService.clearResultNotification(this);
        updateKeepScreenOn();
    }

    @Override protected void onPause() {
        resumed = false;
        updateKeepScreenOn();
        if (AnalysisState.listener == listener) AnalysisState.listener = null;
        PlanStore.flush();
        if (!stack.isEmpty()) top().onHide();             // stop audio/video when the app goes to the background
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (awaitingLoad) {
            if (pendingStack != null) out.putStringArrayList(KEY_STACK, pendingStack);
            return;
        }
        ArrayList<String> d = new ArrayList<String>();
        for (int i = 1; i < stack.size(); i++) {
            String x = stack.get(i).descriptor();
            if (x != null) d.add(x);
        }
        out.putStringArrayList(KEY_STACK, d);
    }

    @Override protected void onDestroy() {
        if (current == this) current = null;
        if (AnalysisState.listener == listener) AnalysisState.listener = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------------ saved results + back stack restore
    /** The saved results are in Session now, or could not be read (ResultFiles.open). */
    static void resultsLoaded() { MainActivity m = current; if (m != null) m.onResultsLoaded(); }

    private void onResultsLoaded() {
        ArrayList<String> p = pendingStack;
        boolean waited = awaitingLoad;
        pendingStack = null; awaitingLoad = false;
        setup.refresh();
        if (waited && Session.hasResults() && !AnalysisState.running && stack.size() == 1) restoreStack(p);
        else if (!stack.isEmpty()) top().refresh();
        NoticeStore.learnOwed(this);
        NoticeTap.go(this);
    }

    /** Rebuilds the stack above the setup screen; null = fresh start. Stale entries are skipped. */
    private void restoreStack(List<String> descriptors) {
        if (descriptors == null) return;                  // fresh start: the home screen shows the plan
        for (String d : com.storageplanner.core.Screens.restore(descriptors)) {     // screens that are gone: Review plan instead
            Screen s = null;
            try { s = fromDescriptor(d); } catch (Throwable ignored) {}
            if (s != null) stack.add(s);
        }
        if (stack.size() > 1) show(top());
    }

    private Screen fromDescriptor(String d) {
        if (d == null) return null;
        if (Dev.screen(d) && !Dev.TOOLS) return null;     // saved by a build with the developer tools
        if (d.equals("plan")) return new PlanScreen(this);
        if (d.equals("confirm")) return new ConfirmScreen(this);
        if (d.equals("later")) return new LaterScreen(this);
        if (d.equals("settings")) return new SettingsScreen(this);
        if (d.equals("licences")) return new LicencesScreen(this);
        if (d.startsWith("licence:")) return new LicenceTextScreen(this, d.substring(8));
        if (d.equals("train")) return new TrainScreen(this);
        if (d.startsWith("plantype:")) {
            String[] p = d.split(":", -1);
            return p.length >= 2 ? new TypeScreen(this, p[1]) : null;
        }
        if (d.startsWith("section:")) {
            String[] p = d.split(":", -1);
            return p.length >= 3 ? new SectionScreen(this, p[1], p[2]) : null;
        }
        if (d.equals("list:APPS")) return ListScreen.apps(this);
        if (d.startsWith("viewer:")) {
            com.storageplanner.core.FileItem f = Session.fileByRel.get(d.substring(7));
            return f != null ? new ViewerScreen(this, f) : null;
        }
        if (d.equals("gphotos")) return new GooglePhotosScreen(this);
        if (d.equals("gphotos-setup")) return new GoogleSetupScreen(this);
        if (d.startsWith("gphotos-result:")) return new GPhotosResultScreen(this, d.substring(15));
        if (d.startsWith("gphotos-section:")) {
            String[] p = d.split(":", -1);
            return p.length >= 3 ? new GPhotosSectionScreen(this, p[1], p[2]) : null;
        }
        if (d.equals("rules")) return new RulesScreen(this);
        if (d.equals("lab")) return new LabScreen(this);
        if (d.startsWith("lab:")) {                       // opened with a picture ("Open in Algorithm Lab"): the picture again, or an empty Lab if it is gone
            com.storageplanner.core.FileItem f = Session.fileByRel.get(d.substring(4));
            return f != null ? LabScreen.with(this, java.util.Collections.singletonList(f)) : new LabScreen(this);
        }
        if (d.equals("sample")) return new SampleScreen(this);
        if (d.equals("videolab")) return new VideoLabScreen(this);
        if (d.equals("ziplab")) return new ZipLabScreen(this);
        if (d.equals("motionlab")) return new MotionLabScreen(this);
        if (d.equals("streaming")) return Session.result != null ? new StreamingScreen(this) : null;
        if (d.startsWith("search:")) return SearchScreen.restore(this, d.substring(7));
        if (d.startsWith("compare:")) {
            com.storageplanner.core.FileItem f = Session.fileByRel.get(d.substring(8));
            Group g = Group.of(f);
            return g != null ? new CompareScreen(this, g, g.best, f == g.best ? null : f) : null;
        }
        if (d.startsWith("detail:")) {
            Row r = Row.fromRef(d.substring(7));
            return r != null ? new DetailScreen(this, r) : null;
        }
        return null;
    }

    /** Back to the start screen (its progress shows the analysis that was just started). */
    void showStart() {
        if (!stack.isEmpty()) top().onHide();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        show(top());
        top().refresh();
    }

    /** The analysis ended with results: Home shows them, but someone who is reviewing stays where they are. */
    private void finishedPlan() {
        boolean reviewing = false;
        for (Screen s : stack) reviewing |= s instanceof PlanScreen || s instanceof SectionScreen || s instanceof ListScreen || s instanceof CleaningScreen;
        if (!reviewing) { showFreshOverview(); return; }
        openSoFar = false;
        PlanStore.invalidate();
        setup.refresh();
        if (top() != setup) top().refresh();
        toast(AnalysisRunner.paused(this) != null ? "Paused. The plan now has everything analysed so far." : "The analysis is finished. The plan now has everything.");
    }

    private void showFreshOverview() {
        if (!stack.isEmpty()) top().onHide();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        PlanStore.invalidate();
        setup.refresh();
        show(top());
        if (openSoFar) { openSoFar = false; push(new PlanScreen(this)); }          // it ended before the plan so far was made
    }

    /** Set when you tap Review plan while the analysis runs: Review plan opens when the plan of what is found so far is made. */
    private static boolean openSoFar;

    /** Asks for a plan of what is found so far; the analysis goes on. open: Review plan opens with it. */
    void askSoFar(boolean open) {
        if (!AnalysisState.running || AnalysisState.cancelled) return;
        openSoFar = open;
        AnalysisState.wantPlan = true;
    }

    /** Main thread, from the analysis: the plan of what is found so far is in Session (or could not be made). */
    static void soFarReady(boolean ok) {
        MainActivity m = current;
        boolean open = openSoFar;
        openSoFar = false;
        if (m == null || m.stack.isEmpty()) return;
        if (!ok) { m.toast("The plan so far could not be made. Try again in a moment."); m.top().refresh(); return; }
        m.setup.refresh();
        if (open && m.stack.size() == 1) m.push(new PlanScreen(m));
        else m.top().refresh();
    }

    /** Puts another screen in place of the one on top (the same thing, read again). */
    void replaceTop(Screen s) {
        top().onHide();
        stack.set(stack.size() - 1, s);
        show(s);
    }

    private Screen top() { return stack.get(stack.size() - 1); }

    /** Refreshes the screen on top (background work that changed what it shows). */
    void refreshTop() { if (!stack.isEmpty() && resumed) top().refresh(); }

    /** The analysis screen: opens the running analysis's progress. */
    void showProgress() {
        if (stack.size() > 1) showStart(); else if (!stack.isEmpty()) top().refresh();
    }

    /** Resume: carries on a paused analysis (unchanged files done before are taken over in seconds). */
    void carryOn() {
        if (!AndroidPlatform.hasFilesAccess(this)) { toast("Allow access to files first."); return; }
        startAnalysis(PlanStore.measure(this));
    }

    /** The plan was rebuilt (rules changed): the screen on top shows it. */
    static void planChanged() {
        MainActivity m = current;
        if (m != null && !m.stack.isEmpty()) m.top().refresh();
    }

    private static boolean cleanupQueued;

    /** From any thread, while smaller copies are made: the clean-up screen shows them; Home only changes its line (a rebuild would drop a tap). */
    static void cleanupProgress() {
        if (cleanupQueued) return;
        cleanupQueued = true;
        AnalysisState.UI.postDelayed(new Runnable() { public void run() {
            cleanupQueued = false;
            MainActivity m = current;
            if (m == null || m.stack.isEmpty()) return;
            if (m.top() instanceof CleaningScreen) m.cleaning().progress(); else m.setup.cleanupProgress();
        } }, 300);
    }

    /** Whether the app is on the screen. */
    static boolean open() { return current != null && current.resumed; }

    /** Whether you are looking at Home: the app is open and nothing lies on top of it. */
    boolean homeOpen() { return resumed && current == this && !stack.isEmpty() && top() == setup; }

    /** The clean-up screen, when it is on top (showing). */
    CleaningScreen cleaning() { return (CleaningScreen) top(); }

    /** Files can only be moved, and smaller copies made, while no analysis runs: offers to pause it, and does this once it has stopped. */
    void pauseFirst(final Runnable then) {
        new android.app.AlertDialog.Builder(this).setTitle("Pause the analysis?")
                .setMessage("Files can only be moved while no analysis runs. What it has done is kept, and you can resume it afterwards.")
                .setNegativeButton("Not now", null)
                .setPositiveButton("Pause it", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                    if (AnalysisState.running) AnalysisState.cancelled = true;
                    paused(then, System.currentTimeMillis() + 5 * 60000L);
                } }).show();
    }

    private static void paused(final Runnable then, final long end) {
        if (current == null) return;
        if (!AnalysisState.running) { then.run(); return; }
        if (System.currentTimeMillis() > end) { current.toast("The analysis is still busy. Try again when it has paused."); return; }
        AnalysisState.UI.postDelayed(new Runnable() { public void run() { paused(then, end); } }, 300);
    }

    /** Whether the screen on top is of this kind (and the app is open). */
    boolean showing(Class<? extends Screen> k) { return !stack.isEmpty() && k.isInstance(top()); }

    public void push(Screen s) {
        if (!stack.isEmpty()) top().onHide();
        stack.add(s);
        show(s);
    }

    private TextView barTitle;

    private void show(Screen s) {
        View v = s.view();
        if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundColor(Ui.bg);
        frame.addView(topBar(s), new LinearLayout.LayoutParams(-1, -2));
        if (TestMode.on()) {
            TextView t = Ui.text(this, "TEST MODE: only the test folder, separate data", 13, 0xFF1B1300, true);
            t.setGravity(android.view.Gravity.CENTER);
            t.setBackgroundColor(Ui.amber);
            t.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            frame.addView(t, new LinearLayout.LayoutParams(-1, -2));
        }
        frame.addView(v, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(frame);
        setTitle(s.title());                                   // announced by TalkBack on screen change
        updateKeepScreenOn();
        v.post(new Runnable() { public void run() { getWindow().getDecorView().sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED); } });
    }

    // ------------------------------------------------------------------ keep the screen on while analysing
    // Android gives an app that is not on screen much less speed (measured on an S23 FE: about 3 times slower, more with the
    // phone locked), and no priority setting gets that back. So while the analysis screen is open and the analysis runs, the
    // screen is kept on (if the user leaves that on), and dimmed after a while to save battery. The touch that brightens the
    // dimmed screen does nothing else, so it cannot press Pause by accident.
    private static final long DIM_AFTER_MS = 30000;
    private static final float DIM_LEVEL = 0.02f;
    private boolean resumed, keepOn, dimmed, swallowTouch;
    private final Runnable dimLater = new Runnable() { public void run() { if (keepOn) setDim(true); } };

    /** Turns keep-screen-on (and the dimming) on or off to match what is showing; call after anything that may change it. */
    void updateKeepScreenOn() {
        boolean want = resumed && !stack.isEmpty() && stack.size() == 1 && AnalysisState.running && Perf.keepScreenOn(this);
        if (want == keepOn) return;
        keepOn = want;
        if (want) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            dimSoon();
        } else {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            AnalysisState.UI.removeCallbacks(dimLater);
            setDim(false);
        }
    }

    /** Whether the screen is being kept on right now (for the analysis screen's line). */
    boolean keepingScreenOn() { return keepOn; }

    private void dimSoon() {
        AnalysisState.UI.removeCallbacks(dimLater);
        AnalysisState.UI.postDelayed(dimLater, DIM_AFTER_MS);
    }

    private void setDim(boolean on) {
        if (dimmed == on) return;
        dimmed = on;
        android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = on ? DIM_LEVEL : android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        int act = ev.getActionMasked();
        if (dimmed && act == android.view.MotionEvent.ACTION_DOWN) {        // first touch on the dimmed screen: only brighten it
            setDim(false);
            swallowTouch = true;
        }
        if (swallowTouch) {
            if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) swallowTouch = false;
            if (keepOn) dimSoon();
            return true;
        }
        if (keepOn) dimSoon();
        return super.dispatchTouchEvent(ev);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent ev) {
        if (dimmed) setDim(false);
        if (keepOn) dimSoon();
        return super.dispatchKeyEvent(ev);
    }

    /** Changes the title in the compact bar (and the spoken one) of the screen on top, e.g. when a screen changes phase. */
    void setBarTitle(String t) {
        setTitle(t);
        if (barTitle != null) barTitle.setText(t);
    }

    /** The app's own top bar: the big header on the home screens, else back button + title (+ the settings gear). */
    private View topBar(Screen s) {
        final MainActivity a = this;
        boolean home = s instanceof SetupScreen || (s instanceof PlanScreen && stack.size() <= 2);
        boolean gear = home || s instanceof PlanScreen;
        View.OnClickListener openSettings = new View.OnClickListener() { public void onClick(View x) { push(new SettingsScreen(a)); } };
        LinearLayout bar = Ui.row(this);
        bar.setPadding(Ui.dp(this, 16), Ui.dp(this, home ? 14 : 10), Ui.dp(this, 16), Ui.dp(this, home ? 8 : 6));
        barTitle = null;
        if (home) {
            bar.addView(Ui.appTile(this, 56));
            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            TextView t = Ui.heading(this, "Storage Planner", 26);
            mid.addView(t);
            mid.addView(Ui.text(this, "Free up space. Keep your phone running smoothly.", 14, Ui.text2, false));
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1);
            ml.leftMargin = Ui.dp(this, 14); ml.rightMargin = Ui.dp(this, 10);
            bar.addView(mid, ml);
        } else {
            View back = Ui.iconButton(this, com.storageplanner.R.drawable.ic_back, "Back");
            back.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { onBackPressed(); } });
            bar.addView(back);
            barTitle = Ui.heading(this, s.title(), 20);
            barTitle.setMaxLines(2);
            barTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
            tl.leftMargin = Ui.dp(this, 14); tl.rightMargin = Ui.dp(this, 10);
            bar.addView(barTitle, tl);
        }
        if (gear) {
            View g = Ui.iconButton(this, com.storageplanner.R.drawable.ic_settings, "Settings");
            g.setOnClickListener(openSettings);
            bar.addView(g);
        }
        return bar;
    }

    @Override public void onBackPressed() {
        if (stack.size() > 1) {
            top().onHide();
            stack.remove(stack.size() - 1);
            Screen t = top();
            t.refresh();
            show(top());                                     // refresh may have put a newer one in its place
        } else super.onBackPressed();
    }

    /** Status and navigation bars in the page colour with light icons (the app is always dark). */
    private void styleBars() {
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.bg));
        getWindow().setStatusBarColor(Ui.bg);
        getWindow().setNavigationBarColor(Ui.bg);
        View d = getWindow().getDecorView();
        int flags = d.getSystemUiVisibility();
        flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        d.setSystemUiVisibility(flags);
    }

    // ------------------------------------------------------------------ permissions
    void requestFilesAccess() {
        if (Build.VERSION.SDK_INT >= 30) openSettings(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, true);
        else requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == NoticeViews.REQ_ONCE || code == NoticeViews.REQ_TAPPED) NoticeViews.answered(this, code, res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED, res.length > 0);
        if (!stack.isEmpty()) top().refresh();
    }

    void openSettings(String action, boolean withPackage) {
        try {
            Intent i = new Intent(action);
            if (withPackage) i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
            catch (Throwable t2) { toast("Open Settings and grant the permission to Storage Planner manually."); }
        }
    }

    // ------------------------------------------------------------------ updates (see Updater)
    /** Shown in Settings > App updates. */
    static String updateStatus = "";

    static void setUpdateStatus(String s) {
        updateStatus = s;
        MainActivity m = current;
        if (m != null && !m.stack.isEmpty() && m.top() instanceof SettingsScreen) ((SettingsScreen) m.top()).showUpdateStatus();
    }

    /** manual = the user tapped the button: say the result even when there is nothing new or the check failed. */
    void checkForUpdates(final boolean manual) {
        if (Updater.busy()) { if (manual) toast("Already working on an update."); return; }
        setUpdateStatus("Checking for updates…");
        Updater.check(this, new Updater.CheckListener() {
            public void done(final Updater.Release r, String error) {
                MainActivity m = current;
                if (m == null) return;
                if (error != null) { setUpdateStatus(manual ? error : ""); return; }
                if (r == null) { setUpdateStatus("You have the latest version (" + Updater.installedVersion(m) + ")."); return; }
                setUpdateStatus("Version " + r.version + " is available.");
                m.offerUpdate(r);
            }
        });
    }

    private void offerUpdate(final Updater.Release r) {
        String msg = "Version " + r.version + " is available (you have " + Updater.installedVersion(this) + ")."
                + (r.size > 0 ? " Download size: " + mb(r.size) + "." : "")
                + (r.notes.isEmpty() ? "" : "\n\n" + (r.notes.length() > 600 ? r.notes.substring(0, 600) + "…" : r.notes));
        new android.app.AlertDialog.Builder(this)
                .setTitle("Update available")
                .setMessage(msg)
                .setPositiveButton("Update now", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { downloadUpdate(r); }
                })
                .setNegativeButton("Later", null)
                .show();
    }

    private void downloadUpdate(final Updater.Release r) {
        setUpdateStatus("Downloading version " + r.version + "…");
        Updater.download(this, r, new Updater.DownloadListener() {
            public void progress(long done, long total) {
                setUpdateStatus("Downloading version " + r.version + ": " + (total > 0 ? (int) (done * 100 / total) + "%" : mb(done)));
            }
            public void done(File apk, String error) {
                MainActivity m = current;
                if (error != null) { setUpdateStatus(error); return; }
                setUpdateStatus("Version " + r.version + " downloaded and verified.");
                if (m == null) return;
                String msg = Updater.install(m, apk);
                if (msg != null) setUpdateStatus(msg);
            }
        });
    }

    private static String mb(long b) { return String.format(Locale.US, "%.1f MB", b / 1e6); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ------------------------------------------------------------------ analysis (runs in AnalysisService)
    void startAnalysis(final boolean measure) { startAnalysis(measure, false); }

    /** Once: Android's dialog to lift battery limits. In the background a limited app gets a fraction of the CPU. */
    private void askBatteryOnce() {
        android.content.SharedPreferences p = getSharedPreferences("perf", MODE_PRIVATE);
        if (p.getBoolean("asked_battery", false) || Perf.batteryExempt(this)) return;
        p.edit().putBoolean("asked_battery", true).apply();
        Perf.askBatteryExemption(this);
    }

    /** sample: only the pictures picked on Try on my pictures; the start screen shows the progress, then the plan. */
    void startAnalysis(final boolean measure, final boolean sample) {
        if (TrainRun.running) { toast("Train the model is analysing its pictures. Pause it there first (Train the model > Pause analysis)."); return; }
        if (!CleanupRun.known()) { CleanupRun.whenKnown(this, new Runnable() { public void run() { startAnalysis(measure, sample); } }); return; }
        if (CleanupRun.running()) { toast("A clean-up is running. Analyse again when it is done."); return; }
        if (AnalysisState.running) { showProgress(); return; }
        if (!sample && AnalysisRunner.paused(this) == null) {                        // from the start: every mark goes, and with them what a waiting clean-up was allowed to do
            if (CleanupRun.later(this)) return;
            if (CleanupRun.open()) {
                new android.app.AlertDialog.Builder(this).setTitle("Start a new analysis?").setMessage(CleanupRun.plan.d.ends())
                        .setNegativeButton("Not now", null)
                        .setNeutralButton("See the clean-up", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { CleanupRun.show(MainActivity.this, false); } })
                        .setPositiveButton("Start", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                            CleanupRun.endOpen(MainActivity.this);
                            startAnalysis(measure, false);
                        } }).show();
                return;
            }
        }
        if (!AnalysisState.begin()) { showProgress(); return; }
        DailyCheck.stop();
        PlanStore.share(this);
        if (!sample && AnalysisRunner.paused(this) == null) Reviews.clear(this);     // a new analysis: nothing is reviewed yet
        if (!sample) { if (showing(PlanScreen.class)) { setup.refresh(); top().refresh(); } else showProgress(); }
        // the scan runs whether or not this is granted; it only decides whether the notification shows
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 2);
        Intent i = new Intent(this, AnalysisService.class)
                .setAction(AnalysisService.ACTION_START)
                .putExtra(AnalysisService.EXTRA_MEASURE, measure)
                .putExtra(AnalysisService.EXTRA_SAMPLE, sample);
        askBatteryOnce();
        try {
            startForegroundService(i);
        } catch (Throwable t) {
            // the system refused the service: run in this process as before (stops if Android kills the app)
            final android.content.Context app = getApplicationContext();
            new Thread(new Runnable() {
                public void run() { AnalysisRunner.run(app, measure, sample, AnalysisRunner.progress(null)); }
            }, "analysis").start();
        }
    }

    // ------------------------------------------------------------------ Algorithm Lab: picture picker
    private static final int REQ_PICK = 4711;
    private LabScreen picking;

    void pickImages(LabScreen s) {
        picking = s;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, REQ_PICK); }
        catch (Throwable t) {
            try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), REQ_PICK); }
            catch (Throwable t2) { toast("No file picker on this phone."); }
        }
    }

    private static final int REQ_PICK_VIDEO = 4712;
    private VideoLabScreen pickingVideo;

    void pickVideo(VideoLabScreen s) {
        pickingVideo = s;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*");
        try { startActivityForResult(i, REQ_PICK_VIDEO); }
        catch (Throwable t) {
            try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), REQ_PICK_VIDEO); }
            catch (Throwable t2) { toast("No file picker on this phone."); }
        }
    }

    private static final int REQ_PICK_FILES = 4713;
    private Screen pickingFiles;

    /** Lets the user pick several files of type {@code mime}; they go to {@code s.picked} (a lab, or Settings for a model file). */
    void pickFiles(Screen s, String mime) {
        pickingFiles = s;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, REQ_PICK_FILES); }
        catch (Throwable t) {
            try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), REQ_PICK_FILES); }
            catch (Throwable t2) { toast("No file picker on this phone."); }
        }
    }

    private static final int REQ_TAKEOUT_ZIPS = 4714, REQ_TAKEOUT_TREE = 4715;

    /** Lets the user pick the zip files of a Google Takeout export (read only). */
    void pickTakeoutZips() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/x-zip", "application/octet-stream"})
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, REQ_TAKEOUT_ZIPS); } catch (Throwable t) { toast("No file picker on this phone."); }
    }

    /** Lets the user pick the folder of an extracted Takeout export (read only). */
    void pickTakeoutFolder() {
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TAKEOUT_TREE); }
        catch (Throwable t) { toast("No folder picker on this phone."); }
    }

    private void keepRead(android.net.Uri u) {
        try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Throwable ignored) {}
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_TAKEOUT_ZIPS || req == REQ_TAKEOUT_TREE) {
            if (res != RESULT_OK || data == null) return;
            if (GPhotosRun.running) { toast("A Google Photos check is already running."); return; }
            if (req == REQ_TAKEOUT_TREE) {
                if (data.getData() == null) return;
                keepRead(data.getData());
                GPhotosRun.startTakeout(this, null, data.getData());
            } else {
                java.util.List<android.net.Uri> got = new ArrayList<android.net.Uri>();
                if (data.getClipData() != null)
                    for (int i = 0; i < data.getClipData().getItemCount(); i++) got.add(data.getClipData().getItemAt(i).getUri());
                else if (data.getData() != null) got.add(data.getData());
                if (got.isEmpty()) return;
                for (android.net.Uri u : got) keepRead(u);
                GPhotosRun.startTakeout(this, got, null);
            }
            refreshTop();
            return;
        }
        if (req == TrashAction.REQ) { TrashAction.onResult(this, res == RESULT_OK); return; }
        if (req == AppSpace.REQ_CLEAR_CACHES) { AppSpace.onClearResult(this, res == RESULT_OK); return; }
        if (req == REQ_PICK_FILES) {
            Screen z = pickingFiles;
            if (z == null && !stack.isEmpty() && (top() instanceof ZipLabScreen || top() instanceof MotionLabScreen || top() instanceof PdfLabScreen || top() instanceof SettingsScreen)) z = top();   // the app was restarted meanwhile
            pickingFiles = null;
            if (z == null || res != RESULT_OK || data == null) return;
            java.util.List<android.net.Uri> got = new ArrayList<android.net.Uri>();
            if (data.getClipData() != null)
                for (int i = 0; i < data.getClipData().getItemCount(); i++) got.add(data.getClipData().getItemAt(i).getUri());
            else if (data.getData() != null) got.add(data.getData());
            if (got.isEmpty()) return;
            if (z instanceof ZipLabScreen) ((ZipLabScreen) z).picked(got);
            else if (z instanceof MotionLabScreen) ((MotionLabScreen) z).picked(got);
            else if (z instanceof PdfLabScreen) ((PdfLabScreen) z).picked(got);
            else if (z instanceof SettingsScreen) ((SettingsScreen) z).pickedModel(got.get(0));
            return;
        }
        if (req == REQ_PICK_VIDEO) {
            VideoLabScreen v = pickingVideo;
            if (v == null && !stack.isEmpty() && top() instanceof VideoLabScreen) v = (VideoLabScreen) top();   // the app was restarted meanwhile
            pickingVideo = null;
            if (v != null && res == RESULT_OK && data != null && data.getData() != null) v.picked(data.getData());
            return;
        }
        if (req != REQ_PICK || res != RESULT_OK || data == null) return;
        java.util.List<android.net.Uri> uris = new ArrayList<android.net.Uri>();
        if (data.getClipData() != null)
            for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        LabScreen s = picking;
        if (s == null && !stack.isEmpty() && top() instanceof LabScreen) s = (LabScreen) top();   // the app was restarted meanwhile
        picking = null;
        if (s != null) s.picked(uris);
    }


}
