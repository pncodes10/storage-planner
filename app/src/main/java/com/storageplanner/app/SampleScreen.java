package com.storageplanner.app;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.Lab;
import com.storageplanner.core.Option;
import com.storageplanner.core.PhotoCategory;
import com.storageplanner.core.Sample;
import com.storageplanner.core.Scanner;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Try on my pictures (debug): a number for each place on the phone (camera, screenshots, downloads, WhatsApp, ...).
 * Run starts the real Analyse limited to that many pictures from each place (at random or the newest): the same
 * pipeline, plan and screens as a full analysis, so every picture gets the options it would get there. "Lab check
 * only" runs each picked picture through the sorting and the rules one by one, as in the Algorithm Lab, with no plan.
 * Read-only: nothing on the phone is changed.
 */
public final class SampleScreen extends Screen {
    private static final String PREFS = "sample";
    private static final int SHOW_MAX = 400;           // pictures listed on screen; the log has all of them

    private final EditText[] boxes = new EditText[Sample.SOURCES.length];
    private EditText totalBox;
    private CheckBox boostBox;
    private TextView timing;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean busy, stop;
    private Button runBtn, stopBtn;
    private CheckBox sameBox, newestBox;
    private Button labBtn;
    private BarView bar;
    private TextView status, summary, list;

    public SampleScreen(MainActivity a) { super(a); }

    public String title() { return "Try on my pictures"; }

    @Override public String descriptor() { return "sample"; }

    private SharedPreferences prefs() { return a.getSharedPreferences(PREFS, 0); }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(28));
        sv.addView(root);
        LinearLayout hero = Ui.heroCard(a);
        LinearLayout hr = Ui.row(a);
        hr.addView(Ui.iconTile(a, com.storageplanner.R.drawable.ic_search, Ui.green, 44));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, -2, 1); hl.leftMargin = dp(12);
        hr.addView(Ui.heading(a, "Try on my pictures", 20), hl);
        hero.addView(hr);
        Ui.add(hero, Ui.text(a, "Type how many pictures to analyse from each place, then tap Analyse these pictures. It runs the same "
                + "analysis as Analyse my storage, on those pictures only, and opens the plan: every picture gets the options it would get "
                + "in a full analysis. Nothing is changed or deleted.", 14, Ui.text, false), 12);
        Ui.addView(root, hero, 0);
        Ui.add(root, Ui.text(a, "The plan then covers only these pictures (no other files, no apps) and replaces the last results until you "
                + "analyse your whole storage again. Duplicates, bursts and blur are found among the picked pictures only: pick the newest "
                + "to keep bursts together. Reading text takes a few seconds per picture, so 1,000 pictures can take over half an hour.", 13, Ui.text2, false), 12);

        SharedPreferences p = prefs();
        LinearLayout how = LabKit.section(a, root, com.storageplanner.R.drawable.ic_photo, Ui.purple, "How many pictures", 16);
        LinearLayout trow = Ui.row(a);
        trow.addView(Ui.text(a, "Total pictures to analyse (all places together; 0 = use the numbers below)", 15, Ui.text, true), new LinearLayout.LayoutParams(0, -2, 1));
        totalBox = LabKit.field(new EditText(a));
        totalBox.setInputType(InputType.TYPE_CLASS_NUMBER);
        totalBox.setText(String.valueOf(p.getInt("total", 0)));
        totalBox.setSelectAllOnFocus(true);
        totalBox.setGravity(android.view.Gravity.END);
        totalBox.setContentDescription("Total number of pictures to analyse");
        LinearLayout.LayoutParams tbl = new LinearLayout.LayoutParams(dp(110), -2); tbl.leftMargin = dp(10);
        trow.addView(totalBox, tbl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2); tl.topMargin = dp(12); tl.bottomMargin = dp(4);
        how.addView(trow, tl);
        LinearLayout opt = LabKit.section(a, root, com.storageplanner.R.drawable.ic_settings, Ui.amber, "Options", 14);
        boostBox = LabKit.check(new CheckBox(a));
        boostBox.setText("Speed-ups on (keeps the speed when the app is in the background). Switch off to compare with the old behaviour.");
        boostBox.setChecked(Perf.boost(a));
        boostBox.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) { Perf.setBoost(a, on); }
        });
        opt.addView(boostBox, new LinearLayout.LayoutParams(-1, -2));
        final Button battery = Ui.button(a, Perf.batteryExempt(a) ? "Battery: no limits for this app (on)" : "Allow background speed (battery limits off)", false);
        battery.setContentDescription("Ask Android to stop limiting this app's speed in the background");
        battery.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { Perf.askBatteryExemption(a); } });
        LinearLayout.LayoutParams bt = new LinearLayout.LayoutParams(-1, -2); bt.topMargin = dp(8);
        opt.addView(battery, bt);
        timing = Ui.text(a, Perf.lastTiming(a).isEmpty() ? "" : "Last run: " + Perf.lastTiming(a), 12, Ui.text2, false);
        timing.setTypeface(Typeface.MONOSPACE);
        timing.setTextIsSelectable(true);
        Ui.add(opt, timing, 8);
        for (int i = 0; i < Sample.SOURCES.length; i++) {
            String area = Sample.SOURCES[i];
            LinearLayout row = Ui.row(a);
            TextView l = Ui.text(a, Sample.label(area), 15, Ui.text, false);
            row.addView(l, new LinearLayout.LayoutParams(0, -2, 1));
            EditText e = LabKit.field(new EditText(a));
            e.setInputType(InputType.TYPE_CLASS_NUMBER);
            e.setText(String.valueOf(p.getInt(area, 0)));
            e.setSelectAllOnFocus(true);
            e.setMinWidth(dp(96));
            e.setGravity(android.view.Gravity.END);
            e.setContentDescription("Number of " + Sample.label(area) + " to try");
            LinearLayout.LayoutParams ebl = new LinearLayout.LayoutParams(dp(110), -2); ebl.leftMargin = dp(10);
            row.addView(e, ebl);
            boxes[i] = e;
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(8);
            how.addView(row, rl);
        }
        sameBox = LabKit.check(new CheckBox(a));
        sameBox.setText("Pick the same pictures as last time (to compare after changing a rule)");
        sameBox.setEnabled(p.contains("seed"));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(8);
        how.addView(sameBox, cl);
        newestBox = LabKit.check(new CheckBox(a));
        newestBox.setText("Take the newest pictures instead of random ones (keeps bursts and near-identical shots together)");
        newestBox.setChecked(p.getBoolean("newest", false));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2); nl.topMargin = dp(4);
        how.addView(newestBox, nl);

        LinearLayout runCard = LabKit.section(a, root, com.storageplanner.R.drawable.ic_play, Ui.lightBlue, "Run", 14);
        LinearLayout buttons = Ui.row(a);
        runBtn = Ui.button(a, "Analyse these pictures", true);
        runBtn.setContentDescription("Run the full analysis on the pictures picked from each place and open the plan");
        runBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { analyse(); } });
        stopBtn = Ui.button(a, "Stop", false);
        stopBtn.setEnabled(false);
        stopBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stop = true; status.setText("Stopping after this picture…"); } });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, -2, 1); b1.rightMargin = dp(8);
        buttons.addView(runBtn, b1); buttons.addView(stopBtn, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(12);
        runCard.addView(buttons, bl);

        Ui.add(runCard, Ui.text(a, "Lab check only: runs each picked picture through the sorting and your rules one by one, as the Algorithm Lab does, "
                + "and lists the results here, with every detail in the Lab log. No plan is made and your last results stay. Each picture is "
                + "judged on its own, so duplicates, bursts, blur and sent copies are not checked. Stop ends it after the current picture.", 13, Ui.text2, false), 14);
        labBtn = Ui.button(a, "Lab check only (no plan)", false);
        labBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { start(); } });
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(-1, -2); lb.topMargin = dp(8);
        runCard.addView(labBtn, lb);

        bar = Ui.progress(a, 0f, Ui.gradViolet);
        bar.setVisibility(View.GONE);
        Ui.addView(runCard, bar, 14);
        status = Ui.text(a, "", 14, Ui.lightBlue, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.add(runCard, status, 8);

        LinearLayout sumCard = LabKit.section(a, root, com.storageplanner.R.drawable.ic_chart, Ui.amber, "Summary", 14);
        summary = mono("Type the numbers and tap Run.");
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(12);
        sumCard.addView(summary, sl);
        LinearLayout listCard = LabKit.section(a, root, com.storageplanner.R.drawable.ic_photo, Ui.purple, "Pictures", 14);
        list = mono("");
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2); ll.topMargin = dp(12);
        listCard.addView(list, ll);

        LinearLayout logCard = LabKit.section(a, root, com.storageplanner.R.drawable.ic_history, Ui.pink, "Log", 14);
        Ui.add(logCard, Ui.text(a, "Every picture's measurements, the text read and each rule's verdict are in the Algorithm Lab log.", 13, Ui.text2, false), 10);
        LinearLayout logRow = Ui.row(a);
        Button save = Ui.button(a, "Save log", false);
        save.setContentDescription("Save the log to Download/StoragePlanner");
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveLog(false); } });
        Button share = Ui.button(a, "Share log", false);
        share.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveLog(true); } });
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1); l1.rightMargin = dp(8);
        logRow.addView(save, l1); logRow.addView(share, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams lrl = new LinearLayout.LayoutParams(-1, -2); lrl.topMargin = dp(10);
        logCard.addView(logRow, lrl);
        return sv;
    }

    private TextView mono(String s) {
        return LabKit.mono(a, s);
    }

    // ------------------------------------------------------------------ the limit
    /** Reads the fields, saves them (numbers, seed, newest); null and a message when no place has a number. */
    private Map<String, Integer> readCounts() {
        Map<String, Integer> want = new LinkedHashMap<String, Integer>();
        int total = 0;
        SharedPreferences.Editor ed = prefs().edit();
        for (int i = 0; i < boxes.length; i++) {
            int n;
            try { n = Integer.parseInt(boxes[i].getText().toString().replace(",", "").trim()); } catch (NumberFormatException e) { n = 0; }
            n = Math.max(0, Math.min(Sample.MAX_EACH, n));
            boxes[i].setText(String.valueOf(n));
            want.put(Sample.SOURCES[i], n);
            ed.putInt(Sample.SOURCES[i], n);
            total += n;
        }
        int cap;
        try { cap = Integer.parseInt(totalBox.getText().toString().replace(",", "").trim()); } catch (NumberFormatException e) { cap = 0; }
        cap = Math.max(0, Math.min(Sample.MAX_EACH, cap));
        totalBox.setText(String.valueOf(cap));
        ed.putInt("total", cap);
        if (total == 0 && cap == 0) { a.toast("Type how many pictures to analyse."); return null; }
        long seed = sameBox.isChecked() ? prefs().getLong("seed", System.currentTimeMillis()) : System.currentTimeMillis();
        ed.putLong("seed", seed).putBoolean("newest", newestBox.isChecked()).commit();       // the analysis reads them right away
        sameBox.setEnabled(true);
        return want;
    }

    /** The limit as saved on this screen, for the analysis (AnalysisRunner). */
    static Sample.Limit limit(android.content.Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, 0);
        Sample.Limit l = new Sample.Limit();
        for (String area : Sample.SOURCES) l.counts.put(area, p.getInt(area, 0));
        l.totalCap = p.getInt("total", 0);
        l.seed = p.getLong("seed", 1);
        l.newest = p.getBoolean("newest", false);
        return l;
    }

    /** Starts the real analysis on the picked pictures; the start screen shows the progress and the plan opens when it is done. */
    private void analyse() {
        if (busy) { a.toast("Wait for the Lab check to finish, or stop it."); return; }
        if (AnalysisState.running) { a.toast("An analysis is already running."); return; }
        if (!AndroidPlatform.hasFilesAccess(a)) { a.toast("Grant all files access first (on the start screen)."); return; }
        if (readCounts() == null) return;
        long total = new AndroidPlatform(a).totalBytes();
        double gb = Math.max(1, total / 1e9 * 70.0 / 128.0);          // the start screen's default target
        a.startAnalysis(gb, false, true);
        a.showStart();
    }

    // ------------------------------------------------------------------ Lab check only
    private void start() {
        if (busy) return;
        final Map<String, Integer> want = readCounts();
        if (want == null) return;
        int perPlace = 0; for (Integer n : want.values()) perPlace += n;
        if (perPlace == 0) { a.toast("Lab check uses the per-place numbers: type one for at least one place."); return; }
        final long seed = prefs().getLong("seed", System.currentTimeMillis());
        busy = true; stop = false;
        runBtn.setEnabled(false); labBtn.setEnabled(false); stopBtn.setEnabled(true);
        bar.set(0f, null); bar.setVisibility(View.VISIBLE);
        status.setText("Listing pictures…");
        summary.setText(""); list.setText("");
        a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final AndroidPlatform pf = new AndroidPlatform(a);
        final StringBuilder shown = new StringBuilder();
        final int[] listed = {0};
        worker.execute(new Runnable() {
            public void run() {
                LabLog.header(a);
                LabLog.line(a, "\n--- " + LabLog.now() + "  Try on my pictures");
                final long t0 = System.currentTimeMillis();
                Scanner.Progress pr = new Scanner.Progress() {
                    public void update(final String stage, final int done, final int total) {
                        ui.post(new Runnable() {
                            public void run() {
                                if (total > 0) {
                                    bar.set(done / (float) Math.max(1, total), null);
                                    long el = System.currentTimeMillis() - t0;
                                    String left = done > 1 ? String.format(Locale.US, ", about %d min left", Math.round(el / (double) done * (total - done) / 60000.0)) : "";
                                    status.setText(stop ? "Stopping after this picture…" : "Picture " + done + " of " + total + left);
                                } else status.setText(stage + (done > 0 ? " (" + done + " found)" : "") + "…");
                            }
                        });
                    }
                    public boolean cancelled() { return stop; }
                };
                Lab.Out log = new Lab.Out() { public void line(String s) { LabLog.line(a, s); } };
                Sample.Listener lst = new Sample.Listener() {
                    public void picture(Sample.Item it, int done, int total) {
                        boolean show = it.problem != null || !it.options.isEmpty();
                        if (!show || listed[0] >= SHOW_MAX) return;
                        listed[0]++;
                        final String line = line(it);
                        ui.post(new Runnable() { public void run() { shown.append(line).append('\n'); list.setText(shown); } });
                    }
                };
                Sample.Result res = null;
                Throwable err = null;
                try { res = Sample.run(pf, want, RulesStore.get(a).copy(), System.currentTimeMillis(), seed, pr, log, lst); }
                catch (Throwable t) { err = t; LabLog.error(a, "Try on my pictures", t); }
                final Sample.Result r = res;
                final Throwable e = err;
                if (r != null) { LabLog.line(a, ""); for (String s : Sample.summary(r)) LabLog.line(a, s); }
                ui.post(new Runnable() {
                    public void run() {
                        busy = false;
                        runBtn.setEnabled(true); labBtn.setEnabled(true); stopBtn.setEnabled(false); sameBox.setEnabled(true);
                        bar.setVisibility(View.GONE);
                        a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        if (r == null) { status.setText("Failed: " + e); return; }
                        StringBuilder b = new StringBuilder();
                        for (String s : Sample.summary(r)) b.append(s).append('\n');
                        summary.setText(b);
                        int kept = r.items.size() - listed[0];
                        if (shown.length() == 0) list.setText("No picture would get a suggestion.");
                        else if (listed[0] >= SHOW_MAX) list.append("… the first " + SHOW_MAX + " are shown; the log has every picture.\n");
                        status.setText((r.cancelled ? "Stopped. " : "Done. ") + r.done() + " pictures sorted. Pictures listed below get a suggestion"
                                + (kept > 0 ? "; " + kept + " others are kept." : "."));
                        status.announceForAccessibility(status.getText());
                    }
                });
            }
        });
    }

    /** "Camera  IMG_1.jpg (2.1 MB): People → Delete by My rule: Old (2.1 MB)". */
    static String line(Sample.Item it) {
        FileItem f = it.file;
        StringBuilder b = new StringBuilder();
        b.append(shortLabel(it.source)).append("  ").append(f.name()).append(String.format(Locale.US, " (%.1f MB)", f.size / 1e6));
        if (it.problem != null) return b.append(": skipped, ").append(it.problem).toString();
        b.append(": ").append(PhotoCategory.label(it.category));
        for (Option o : it.options)
            b.append(String.format(Locale.US, "\n    → %s by %s, frees %.1f MB", Sample.actionWord(o.action), o.technique, o.saved / 1e6));
        return b.toString();
    }

    private static String shortLabel(String area) {
        switch (area) {
            case "camera": return "Camera";
            case "screenshot": return "Screenshot";
            case "download": return "Download";
            case "wa_image": return "WhatsApp";
            case "wa_sent": return "WA sent";
            default: return "Pictures";
        }
    }

    private void saveLog(boolean share) {
        try {
            File f = LabLog.export(a);
            if (!share) { a.toast("Saved to Download/StoragePlanner/" + f.getName()); return; }
            FileItem item = new FileItem("Download/StoragePlanner/" + f.getName(), f.getAbsolutePath(), f.length(), f.lastModified());
            FileActions.share(a, item);
        } catch (Throwable t) {
            a.toast("Could not save the log: " + t.getMessage());
        }
    }
}
