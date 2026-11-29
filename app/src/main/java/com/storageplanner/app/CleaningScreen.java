package com.storageplanner.app;

import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;

/**
 * Clean up, carried out (CleanupRun): first the smaller copies are made (a bar, the file being copied, Stop), then
 * Android asks to move the files to the Recycle bin, then the summary: what was freed, how many files were removed and
 * made smaller, what was left as it was and why, with "See what changed" and the History search.
 */
public final class CleaningScreen extends Screen {
    private LinearLayout content;
    private boolean askedBin;

    public CleaningScreen(MainActivity a) { super(a); }

    public String title() { return CleanupRun.DONE.equals(CleanupRun.phase) ? "Cleaned up" : "Cleaning up"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(16), dp(20), dp(28));
        sv.addView(content);
        refresh();
        return sv;
    }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();
        String ph = CleanupRun.phase;
        if (CleanupRun.COPIES.equals(ph)) copying();
        else if (CleanupRun.BIN.equals(ph)) bin();
        else if (CleanupRun.DONE.equals(ph)) summary();
        else Ui.add(content, Ui.text(a, "Nothing is being cleaned up. Start from Clean up.", 15, Ui.text2, false), 8);
    }

    // ------------------------------------------------------------------ making smaller copies
    private void copying() {
        int d = CleanupRun.copiesDone, t = CleanupRun.copiesTotal;
        Ui.add(content, Ui.heading(a, "Making smaller copies", 24), 4);
        Ui.add(content, Ui.text(a, "Each copy is checked to look the same before anything else happens. Your originals are not touched yet.", 14, Ui.text2, false), 6);
        LinearLayout card = Ui.card(a);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        TextView n = Ui.text(a, d + " of " + t + " files", 28, Ui.text, true);
        n.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(n);
        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(Math.max(1, t)); bar.setProgress(d);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(10);
        card.addView(bar, bl);
        String cur = CleanupRun.current;
        Ui.add(card, Ui.text(a, CleanupRun.stop ? "Stopping after this file…" : cur != null ? "Now: " + cur : "Starting…", 14, Ui.text2, false), 8);
        if (CleanupRun.copySaved > 0) Ui.add(card, Ui.text(a, "Saved so far: " + Report.size(CleanupRun.copySaved), 14, Ui.text, true), 6);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(16);
        content.addView(card, cl);
        Ui.add(content, Ui.text(a, "Videos take a minute or two each. It carries on in the background; you can leave this screen.", 13, Ui.text2, false), 12);
        Button stop = Ui.button(a, CleanupRun.stop ? "Stopping…" : "Stop after this file", false);
        stop.setEnabled(!CleanupRun.stop);
        stop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                CleanupRun.stop = true;
                a.startService(new Intent(a, AnalysisService.class).setAction(AnalysisService.ACTION_STOP_CLEANUP));
                refresh();
            }
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(52)); sl.topMargin = dp(20);
        content.addView(stop, sl);
    }

    // ------------------------------------------------------------------ the Recycle bin step
    private void bin() {
        final int n = CleanupRun.binCount();
        Ui.add(content, Ui.heading(a, "Move to the Recycle bin", 24), 4);
        String made = CleanupRun.copiesTotal > 0 ? (CleanupRun.copiesTotal - CleanupRun.notSmaller) + " smaller copies are made. " : "";
        Ui.add(content, Ui.text(a, made + Piles.count(n, "file") + " go to the Recycle bin: the files to remove, and the originals of the smaller copies. "
                + "Android asks you to confirm. You can restore them for 30 days.", 15, Ui.text, false), 8);
        Button go = Ui.button(a, "Move " + Piles.count(n, "file") + " to the Recycle bin", true);
        go.setTextColor(0xFFFFFFFF);
        go.setBackground(Ui.round(Ui.REMOVE, dp(28)));
        go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { askedBin = true; CleanupRun.toBin(a); } });
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, dp(56)); gl.topMargin = dp(22);
        content.addView(go, gl);
        // the first time the screen shows this step, ask right away
        if (!askedBin) { askedBin = true; content.post(new Runnable() { public void run() { if (CleanupRun.BIN.equals(CleanupRun.phase)) CleanupRun.toBin(a); } }); }
    }

    // ------------------------------------------------------------------ the summary
    private void summary() {
        a.setTitle(title());
        if (a.getActionBar() != null) a.getActionBar().setTitle(title());
        Ui.add(content, Ui.text(a, "You freed", 15, Ui.text2, false), 4);
        TextView big = Ui.text(a, Report.size(CleanupRun.freed), 40, Ui.text, true);
        content.addView(big);
        LinearLayout box = Ui.card(a);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        int lines = 0;
        if (CleanupRun.removed > 0) lines += line(box, "✕", Ui.REMOVE, Piles.count(CleanupRun.removed, "file") + " moved to the Recycle bin", "restore them there for 30 days", lines);
        if (CleanupRun.madeSmaller > 0) lines += line(box, "↘", Ui.SMALLER, Piles.count(CleanupRun.madeSmaller, "file") + " made smaller",
                "the new copies end in " + CleanupRun.SUFFIX + "; the originals are in the Recycle bin", lines);
        if (CleanupRun.copiesKept > 0) lines += line(box, "⧉", Ui.text2, CleanupRun.copiesKept + (CleanupRun.copiesKept == 1 ? " smaller copy" : " smaller copies") + " made, originals still here",
                "they were not moved to the bin, so both are on the phone now", lines);
        if (CleanupRun.notSmaller > 0) lines += line(box, "◷", Ui.text2, Piles.count(CleanupRun.notSmaller, "file") + " not made smaller",
                "left exactly as they were" + (CleanupRun.reasons.isEmpty() ? "" : ": " + join(CleanupRun.reasons)), lines);
        if (CleanupRun.notListed > 0) lines += line(box, "?", Ui.text2, Piles.count(CleanupRun.notListed, "file") + " not moved",
                "Android could not find them in its file list, even after looking again", lines);
        if (CleanupRun.binError != null) lines += line(box, "!", Ui.REMOVE, "Some files could not be moved", CleanupRun.binError, lines);
        if (CleanupRun.declined) lines += line(box, "↺", Ui.text2, "You said no in Android's dialog", "those files stay where they are", lines);
        if (lines == 0) Ui.add(box, Ui.text(a, "Nothing was changed.", 15, Ui.text, false), 8);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(16);
        content.addView(box, bl);

        Button see = Ui.button(a, "See what changed", true);
        see.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ChangesScreen.ofRun(a, CleanupRun.run)); } });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(54)); sl.topMargin = dp(22);
        content.addView(see, sl);
        Button hist = Ui.button(a, "History: look up a file", false);
        hist.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ChangesScreen.history(a)); } });
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, dp(52)); hl.topMargin = dp(10);
        content.addView(hist, hl);
        TextView tip = Ui.text(a, "Found a file in the Recycle bin and not sure why? Copy its name and paste it in History.", 13, Ui.text2, false);
        tip.setGravity(Gravity.CENTER);
        Ui.add(content, tip, 14);
    }

    private int line(LinearLayout box, String sym, int color, String what, String how, int before) {
        if (before > 0) box.addView(Ui.divider(a));
        LinearLayout r = Ui.row(a);
        r.setPadding(0, dp(10), 0, dp(10));
        TextView ic = Ui.text(a, sym, 16, 0xFFFFFFFF, true);
        ic.setGravity(Gravity.CENTER);
        ic.setBackground(Ui.round(color, dp(18)));
        ic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(ic, new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, what, 15, Ui.text, true));
        mid.addView(Ui.text(a, how, 13, Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
        r.addView(mid, ml);
        r.setContentDescription(what + ", " + how);
        box.addView(r);
        return 1;
    }

    private static String join(java.util.List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(b.length() == 0 ? "" : "; ").append(s);
        return b.toString();
    }
}
