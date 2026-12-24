package com.storageplanner.app;

import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.R;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;

/**
 * Clean up, carried out (CleanupRun): first the smaller copies are made (a bar, the file being copied, Stop), then the
 * app asks once whether the files may go to the Recycle bin, then the summary: what was freed, how many files were removed and
 * made smaller, what was left as it was and why, with "See what changed" and the History search.
 */
public final class CleaningScreen extends Screen {
    private LinearLayout content;

    public CleaningScreen(MainActivity a) { super(a); }

    public String title() { return CleanupRun.DONE.equals(CleanupRun.phase) ? "Cleaned up" : "Cleaning up"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(28));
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
        LinearLayout card = Ui.heroCard(a);
        LinearLayout top = Ui.row(a);
        RingView ring = new RingView(a, 104);
        int pct = t <= 0 ? 0 : Math.round(100f * Math.min(d, t) / t);
        ring.set(t <= 0 ? 0f : Math.min(1f, d / (float) t), String.valueOf(pct), "%", "Done", pct + " percent of the smaller copies are made");
        top.addView(ring, new LinearLayout.LayoutParams(dp(104), dp(104)));
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        TextView hd = Ui.heading(a, "Making smaller copies", 14);
        hd.setTextColor(Ui.text2);
        right.addView(Ui.medium(hd));
        TextView n = Ui.text(a, d + " of " + t + " files", 26, Ui.text, true);
        n.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        right.addView(n);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -2, 1); rl.leftMargin = dp(18);
        top.addView(right, rl);
        card.addView(top);
        BarView bar = Ui.progress(a, t <= 0 ? 0f : Math.min(1f, d / (float) t), Ui.gradViolet);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(16);
        card.addView(bar, bl);
        String cur = CleanupRun.current;
        Ui.add(card, Ui.text(a, CleanupRun.stop ? "Stopping after this file…" : cur != null ? "Now: " + cur : "Starting…", 14, Ui.text2, false), 8);
        if (CleanupRun.copySaved > 0) Ui.add(card, Ui.text(a, "Saved so far: " + Report.size(CleanupRun.copySaved), 14, Ui.text, true), 6);
        content.addView(card, new LinearLayout.LayoutParams(-1, -2));
        Ui.add(content, Ui.text(a, "Each copy is checked to look the same before anything else happens. Your originals are not touched yet.", 14, Ui.text2, false), 14);
        Ui.add(content, Ui.text(a, "Videos take a minute or two each. It carries on in the background; you can leave this screen.", 13, Ui.text2, false), 8);
        LinearLayout stop = Ui.pill(a, CleanupRun.stop ? "Stopping…" : "Stop after this file", R.drawable.ic_pause, false);
        stop.setMinimumHeight(dp(52));
        stop.setEnabled(!CleanupRun.stop);
        stop.setAlpha(CleanupRun.stop ? 0.5f : 1f);
        stop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                CleanupRun.stop = true;
                a.startService(new Intent(a, AnalysisService.class).setAction(AnalysisService.ACTION_STOP_CLEANUP));
                refresh();
            }
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(20);
        content.addView(stop, sl);
    }

    // ------------------------------------------------------------------ the Recycle bin step
    private void bin() {
        CleanupRun.prepareAsk(a);
        final CleanupRun.Ask q = CleanupRun.question();
        boolean waiting = CleanupRun.waiting();
        LinearLayout hero = Ui.heroCard(a);
        LinearLayout hr = Ui.row(a);
        hr.addView(Ui.statusDisc(a, R.drawable.ic_trash, Ui.amber, 52));
        int n = q == null ? 0 : q.go.size();
        TextView hh = Ui.heading(a, q == null ? "Checking the files…" : !waiting ? "Moving to the Recycle bin…" : n == 0 ? "Nothing can move" : "Move " + Piles.count(n, "file") + " to the Recycle bin?", 22);
        LinearLayout.LayoutParams hhl = new LinearLayout.LayoutParams(0, -2, 1); hhl.leftMargin = dp(14);
        hr.addView(hh, hhl);
        hero.addView(hr);
        if (q == null) Ui.add(hero, Ui.text(a, "One last look on the phone: every file is as it was analysed, and a copy leaves a copy.", 15, Ui.text, false), 14);
        else {
            if (n > 0) Ui.add(hero, Ui.text(a, Report.size(q.bytes) + ": " + (q.remove > 0 ? Piles.count(q.remove, "file") + " to remove" : "")
                    + (q.originals > 0 ? (q.remove > 0 ? " and " : "") + Piles.count(q.originals, "original") + " with a smaller copy ready" : "")
                    + ". You can put them back for 30 days.", 15, Ui.text, false), 14);
            java.util.Map<String, Integer> why = new java.util.TreeMap<String, Integer>();
            for (String w : q.held.values()) why.put(w, why.containsKey(w) ? why.get(w) + 1 : 1);
            for (java.util.Map.Entry<String, Integer> e : why.entrySet())
                Ui.add(hero, Ui.text(a, Piles.count(e.getValue(), "file") + (e.getValue() == 1 ? " stays: " : " stay: ") + e.getKey(), 14, Ui.amber, false), 8);
        }
        content.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        final boolean notice = CleanupRun.notice != null;
        if (notice) asked();
        if (q == null || !waiting) return;
        LinearLayout go = Ui.pill(a, n == 0 ? "Finish" : "Move to the Recycle bin", R.drawable.ic_trash, true);
        go.setMinimumHeight(dp(56));
        go.setBackground(Ui.round(Ui.REMOVE, dp(28)));
        Ui.pressable(go);
        for (int i = 0; i < go.getChildCount(); i++) {
            View ch = go.getChildAt(i);
            if (ch instanceof TextView) ((TextView) ch).setTextColor(0xFFFFFFFF);
            else if (ch instanceof android.widget.ImageView) ((android.widget.ImageView) ch).setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        }
        go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { CleanupRun.yes(a); } });
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2); gl.topMargin = dp(20);
        content.addView(go, gl);
        if (n > 0) {
            LinearLayout keep = Ui.pill(a, notice ? "No, not now" : "No, leave everything where it is", 0, false);
            keep.setMinimumHeight(dp(52));
            keep.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { CleanupRun.no(a); } });
            Ui.addView(content, keep, 10);
        }
        if (notice) {
            LinearLayout never = Ui.pill(a, "Keep, never suggest again", R.drawable.ic_shield, false);
            never.setMinimumHeight(dp(52));
            never.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { CleanupRun.keepInstead(a); } });
            Ui.addView(content, never, 10);
        }
        Ui.add(content, Ui.text(a, "Nothing moves until you answer. If you leave this screen, Home brings you back to it. On some phones Android asks once more for photos and videos.", 13, Ui.text2, false), 12);
    }

    /** The files of the notification this question came from, with picture and reason. */
    private void asked() {
        LinearLayout box = Ui.card(a);
        int k = 0;
        for (final CleanupRun.Item it : CleanupRun.items) {
            if (k++ == 30) { Ui.add(box, Ui.text(a, "and " + Piles.count(CleanupRun.items.size() - 30, "more file"), 14, Ui.text2, false), 10); break; }
            LinearLayout r = Ui.row(a);
            int kind = FileKind.of(it.f), px = dp(CleanupRun.items.size() == 1 ? 96 : 60);
            android.widget.FrameLayout pic = new android.widget.FrameLayout(a);
            if (kind == FileKind.IMAGE || kind == FileKind.VIDEO) {
                android.widget.ImageView iv = new android.widget.ImageView(a);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                pic.setBackground(Ui.round(Ui.track, dp(10)));
                pic.setClipToOutline(true);
                pic.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
                Thumbs.load(iv, it.f, px);
            } else { px = dp(48); pic.addView(Ui.iconTile(a, R.drawable.ic_file, Ui.accent, 48)); }
            r.addView(pic, new LinearLayout.LayoutParams(px, px));
            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(LinearLayout.VERTICAL);
            mid.addView(Ui.text(a, it.f.name(), 15, Ui.text, true));
            mid.addView(Ui.text(a, Report.size(it.f.size) + " · " + it.why, 13, Ui.text2, false));
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
            r.addView(mid, ml);
            r.setContentDescription(it.f.name() + ", " + Report.size(it.f.size) + ". " + it.why + " Double tap to look closer.");
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ViewerScreen(a, it.f)); } });
            Ui.pressable(r);
            Ui.addView(box, r, k == 1 ? 0 : 12);
        }
        Ui.addView(content, box, 14);
    }

    // ------------------------------------------------------------------ the summary
    private void summary() {
        a.setTitle(title());
        a.setBarTitle(title());
        LinearLayout hero = Ui.heroCard(a);
        LinearLayout hr = Ui.row(a);
        hr.addView(Ui.statusDisc(a, R.drawable.ic_check_circle, Ui.green, 64));
        LinearLayout ht = new LinearLayout(a);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.addView(Ui.medium(Ui.text(a, "You freed", 14, Ui.text2, false)));
        TextView big = Ui.text(a, Report.size(CleanupRun.freed), 38, Ui.text, true);
        big.setMaxLines(1);
        big.setAutoSizeTextTypeUniformWithConfiguration(24, 38, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        ht.addView(big, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams htl = new LinearLayout.LayoutParams(0, -2, 1); htl.leftMargin = dp(16);
        hr.addView(ht, htl);
        hero.addView(hr);
        hero.setFocusable(true);
        hero.setContentDescription("You freed " + Report.size(CleanupRun.freed));
        content.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout box = Ui.card(a);
        int lines = 0;
        if (CleanupRun.removed > 0) lines += line(box, Ui.actionIcon(com.storageplanner.core.FinalPlan.DELETE), Ui.actionInk(com.storageplanner.core.FinalPlan.DELETE), Piles.count(CleanupRun.removed, "file") + " moved to the Recycle bin", "restore them there for 30 days", lines);
        if (CleanupRun.madeSmaller > 0) lines += line(box, Ui.actionIcon(com.storageplanner.core.FinalPlan.COMPRESS), Ui.actionInk(com.storageplanner.core.FinalPlan.COMPRESS), Piles.count(CleanupRun.madeSmaller, "file") + " made smaller",
                "the new copies end in " + CleanupRun.SUFFIX + "; the originals are in the Recycle bin", lines);
        if (CleanupRun.copiesKept > 0) lines += line(box, R.drawable.ic_doc, Ui.text2, CleanupRun.copiesKept + (CleanupRun.copiesKept == 1 ? " smaller copy" : " smaller copies") + " made, originals still here",
                (CleanupRun.copiesKept == 1 ? "it was" : "they were") + " not moved to the bin, so both are on the phone now", lines);
        if (CleanupRun.notSmaller > 0) lines += line(box, R.drawable.ic_history, Ui.text2, Piles.count(CleanupRun.notSmaller, "file") + " not made smaller",
                (CleanupRun.notSmaller == 1 ? "left exactly as it was" : "left exactly as they were") + (CleanupRun.reasons.isEmpty() ? "" : ": " + join(CleanupRun.reasons)), lines);
        if (CleanupRun.kept > 0) lines += line(box, Ui.actionIcon(com.storageplanner.core.FinalPlan.KEEP), Ui.actionInk(com.storageplanner.core.FinalPlan.KEEP), Piles.count(CleanupRun.kept, "file") + " you keep",
                CleanupRun.kept == 1 ? "it left the plan and is not suggested again" : "they left the plan and are not suggested again", lines);
        for (java.util.Map.Entry<String, Integer> e : CleanupRun.left.entrySet()) lines += line(box, R.drawable.ic_shield, Ui.amber, Piles.count(e.getValue(), "file") + " left where " + (e.getValue() == 1 ? "it is" : "they are"),
                e.getKey() + (e.getKey().equals(com.storageplanner.core.BinCheck.CHANGED) || e.getKey().equals(com.storageplanner.core.BinCheck.GONE) || e.getKey().equals(com.storageplanner.core.BinCheck.NO_APP) ? ": analyse again" : ""), lines);
        if (CleanupRun.notListed > 0) lines += line(box, R.drawable.ic_info, Ui.text2, Piles.count(CleanupRun.notListed, "file") + " not moved",
                "Android could not find " + (CleanupRun.notListed == 1 ? "it" : "them") + " in its file list, even after looking again", lines);
        if (CleanupRun.binError != null) lines += line(box, R.drawable.ic_warning, Ui.amber, "Some files could not be moved", CleanupRun.binError, lines);
        if (CleanupRun.declined) lines += line(box, R.drawable.ic_info, Ui.text2, CleanupRun.notice != null ? "You said no" : "You said no to moving some files",
                CleanupRun.notice == null ? "they stay where they are, and in your plan" : com.storageplanner.core.Notices.LATER.equals(CleanupRun.notice.kind) ? "still in your list of files to delete later" : "still in your plan, and in no notification for a week", lines);
        if (lines == 0) Ui.add(box, Ui.text(a, "Nothing was changed.", 15, Ui.text, false), 8);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(14);
        content.addView(box, bl);

        LinearLayout see = Ui.pill(a, "See what changed", 0, R.drawable.ic_arrow_right, true);
        see.setMinimumHeight(dp(56));
        see.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ChangesScreen.ofRun(a, CleanupRun.run)); } });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(22);
        content.addView(see, sl);
        LinearLayout hist = Ui.pill(a, "History: look up a file", R.drawable.ic_history, false);
        hist.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ChangesScreen.history(a)); } });
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2); hl.topMargin = dp(10);
        content.addView(hist, hl);
        TextView tip = Ui.text(a, "Found a file in the Recycle bin and not sure why? Copy its name and paste it in History.", 13, Ui.text2, false);
        tip.setGravity(Gravity.CENTER);
        Ui.add(content, tip, 14);
    }

    private int line(LinearLayout box, int icon, int color, String what, String how, int before) {
        if (before > 0) box.addView(Ui.divider(a));
        LinearLayout r = Ui.row(a);
        r.setPadding(0, dp(10), 0, dp(10));
        r.addView(Ui.iconTile(a, icon, color, 44));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(Ui.text(a, what, 15, Ui.text, true));
        mid.addView(Ui.text(a, how, 13, Ui.text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
        r.addView(mid, ml);
        r.setContentDescription(what + ", " + how);
        r.setFocusable(true);
        box.addView(r);
        return 1;
    }

    private static String join(java.util.List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(b.length() == 0 ? "" : "; ").append(s);
        return b.toString();
    }
}
