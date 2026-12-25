package com.storageplanner.app;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.storageplanner.R;
import com.storageplanner.core.BinCheck;
import com.storageplanner.core.Cleanup;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;
import com.storageplanner.core.ReviewPlan;

import java.util.Map;

/**
 * Clean up, carried out (CleanupRun): on top its three steps, then the one that is on: the smaller copies being made (a
 * bar, the file being copied, Stop), the one question before files go to the Recycle bin, or the summary: what was freed, how
 * many files were removed and made smaller, what was left as it was and why, with "See what changed" and the History
 * search. Below it every file with what has happened to it. It shows the same after the app was closed; then nothing goes
 * on before you say so. A notification's question has its own page of this kind, with its files in the question.
 */
public final class CleaningScreen extends Screen {
    /** This is the notification's clean-up, not the plan's. */
    final boolean ofNote;
    private CleanupRun run;
    private LinearLayout content;
    private Adapter adapter;
    private ListView list;
    /** While copies are made only these change. */
    private boolean copying;
    private CleanupSteps steps;
    private RingView ring;
    private BarView bar;
    private TextView made, now, saved;

    CleaningScreen(MainActivity a, boolean ofNote) { super(a); this.ofNote = ofNote; }

    public String title() { CleanupRun r = ofNote ? CleanupRun.note : CleanupRun.plan; return r != null && !r.d.open() ? "Cleaned up" : r != null && !r.making() && !r.moving() ? "Your clean-up" : "Cleaning up"; }

    protected View build() {
        list = new ListView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(8), 0, dp(12));
        list.addHeaderView(content, null, false);
        list.setDividerHeight(0);
        list.setClipToPadding(false);
        list.setPadding(dp(16), 0, dp(16), dp(28));
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        list.setVerticalScrollBarEnabled(false);
        list.setItemsCanFocus(true);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) { Object it = p.getItemAtPosition(pos); if (it instanceof Cleanup.Item) tapped((Cleanup.Item) it); }
        });
        refresh();
        return list;
    }

    @Override public void refresh() {
        if (content == null) return;
        CleanupRun r = ofNote ? CleanupRun.note : CleanupRun.plan;
        if (copying && r == run && r.making()) { progress(); return; }
        run = r;
        copying = false; steps = null;
        content.removeAllViews();
        a.setBarTitle(title());
        if (run == null) Ui.add(content, Ui.text(a, CleanupRun.known() ? "Nothing is being cleaned up. Start from Clean up." : "Looking for your last clean-up…", 15, Ui.text2, false), 8);
        else {
            if (!ofNote && run.d.open()) {
                LinearLayout c = Ui.card(a);
                c.addView(steps = new CleanupSteps(a, run));
                content.addView(c, new LinearLayout.LayoutParams(-1, -2));
            }
            if (run.making()) copying();
            else if (run.cut()) cut();
            else if (run.d.open()) bin();
            else summary();
            if (!ofNote && !run.d.items.isEmpty()) Ui.addView(content, Ui.sectionHeader(a, 0, run.d.open() ? "What's done so far" : "Every file of it", null, null), 24);
        }
        adapter.notifyDataSetChanged();
    }

    /** From MainActivity, while copies are made or files move: the same views with new numbers, so a tap is not dropped. */
    void progress() {
        if (content == null || run == null) return;
        if (!copying) { if (run.moving()) refresh(); return; }                 // another one's progress is no reason to build this one again under a finger
        Cleanup d = run.d;
        int n = d.tried(), t = d.copies(), pct = t <= 0 ? 0 : Math.round(100f * Math.min(n, t) / t);
        float part = t <= 0 ? 0f : Math.min(1f, n / (float) t);
        steps.update(run);
        ring.set(part, String.valueOf(pct), "%", "Done", pct + " percent of the smaller copies are made");
        bar.set(part, Ui.gradViolet);
        set(made, n + " of " + t + " files");
        String cur = CleanupRun.current;
        set(now, CleanupRun.stopping() ? "Stopping after this file…" : cur != null ? "Now: " + cur : "Starting…");
        long s = d.saves();
        saved.setVisibility(s > 0 ? View.VISIBLE : View.GONE);
        set(saved, "Saved so far: " + Report.size(s));
        for (int i = 0; i < list.getChildCount(); i++) {                    // the rows on screen
            View v = list.getChildAt(i);
            if (v.getTag() instanceof Holder) ((Holder) v.getTag()).state(v);
        }
    }

    private static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }

    // ------------------------------------------------------------------ making smaller copies
    private void copying() {
        LinearLayout card = Ui.heroCard(a);
        LinearLayout top = Ui.row(a);
        ring = new RingView(a, 104);
        top.addView(ring, new LinearLayout.LayoutParams(dp(104), dp(104)));
        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        TextView hd = Ui.heading(a, "Making smaller copies", 14);
        hd.setTextColor(Ui.text2);
        right.addView(Ui.medium(hd));
        made = Ui.text(a, "", 26, Ui.text, true);
        made.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        right.addView(made);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -2, 1); rl.leftMargin = dp(18);
        top.addView(right, rl);
        card.addView(top);
        bar = Ui.progress(a, 0f, Ui.gradViolet);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(16);
        card.addView(bar, bl);
        now = Ui.add(card, Ui.text(a, "", 14, Ui.text2, false), 8);
        saved = Ui.add(card, Ui.text(a, "", 14, Ui.text, true), 6);
        Ui.addView(content, card, 14);
        reused();
        Ui.add(content, Ui.text(a, "Each copy is checked to look the same before anything else happens. Your originals are not touched yet.", 14, Ui.text2, false), 14);
        Ui.add(content, Ui.text(a, "Videos take a minute or two each. It carries on in the background; you can leave this screen.", 13, Ui.text2, false), 8);
        final LinearLayout stop = Ui.pill(a, CleanupRun.stopping() ? "Stopping…" : "Stop after this file", R.drawable.ic_pause, false);
        stop.setMinimumHeight(dp(52));
        stop.setEnabled(!CleanupRun.stopping());
        stop.setAlpha(CleanupRun.stopping() ? 0.5f : 1f);
        stop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                CleanupRun.stop(a);
                copying = false;                                              // once, for the button
                refresh();
            }
        });
        Ui.addView(content, stop, 20);
        copying = true;
        progress();
    }

    private void reused() {
        int n = run.d.reused();
        if (n > 0) Ui.add(content, Ui.text(a, n == 1 ? "1 copy was made earlier and is used again." : String.format(java.util.Locale.US, "%,d copies were made earlier and are used again.", n), 14, Ui.text2, false), 12);
    }

    private static String others(int n) { return n == 1 ? "the other one" : "the other " + String.format(java.util.Locale.US, "%,d", n); }

    private void button(String label, int icon, boolean primary, int top, View.OnClickListener l) {
        LinearLayout b = Ui.pill(a, label, icon, primary);
        b.setMinimumHeight(dp(primary ? 56 : 52));
        b.setOnClickListener(l);
        Ui.addView(content, b, top);
    }

    /** The app was closed while copies were made: it goes on when you say so. */
    private void cut() {
        LinearLayout hero = Ui.heroCard(a);
        hero.addView(Ui.heading(a, "Interrupted", 22));
        Ui.add(hero, Ui.text(a, "The app was closed while it made smaller copies. The ones that are done are kept. Nothing goes on until you say so.", 15, Ui.text, false), 10);
        Ui.addView(content, hero, 14);
        reused();
        final int left = run.d.left();
        button("Carry on", R.drawable.ic_broom, true, 20, new View.OnClickListener() { public void onClick(View v) { run.carryOn(a); } });
        button("Go on without " + others(left), 0, false, 10, new View.OnClickListener() { public void onClick(View v) { run.withoutRest(a); } });
        since();
    }

    /** "12 files you reviewed since then come in the next clean-up." */
    private void since() {
        java.util.List<FinalPlan.Entry> all = PlanStore.entries(a);
        java.util.Set<String> mine = new java.util.HashSet<String>();
        for (Cleanup.Item it : run.d.items) mine.add(it.rel);
        int n = 0;
        for (FinalPlan.Entry e : ReviewPlan.finalization(all, Reviews.set(a, all)).reviewed) if (!mine.contains(e.file.rel)) n++;
        if (n > 0) Ui.add(content, Ui.text(a, Piles.count(n, "file") + " you reviewed since then " + (n == 1 ? "comes" : "come") + " in the next clean-up.", 14, Ui.text2, false), 12);
    }

    // ------------------------------------------------------------------ the Recycle bin step
    private void bin() {
        final boolean notice = ofNote, waiting = run.waiting();
        final int left = run.d.left();
        if (waiting && AnalysisState.running) {
            LinearLayout hero = Ui.heroCard(a);
            hero.addView(Ui.heading(a, "An analysis is running", 22));
            Ui.add(hero, Ui.text(a, "Files can only be moved while no analysis runs. What it has done is kept, and you can resume it afterwards.", 15, Ui.text, false), 10);
            Ui.addView(content, hero, 14);
            if (notice) asked();
            button("Pause it and answer", R.drawable.ic_pause, true, 20, new View.OnClickListener() { public void onClick(View v) {
                a.pauseFirst(new Runnable() { public void run() { MainActivity.planChanged(); } });
            } });
            return;
        }
        if (waiting && CleanupRun.running()) {                                  // the other clean-up is at work; this question comes back when it is done
            LinearLayout hero = Ui.heroCard(a);
            hero.addView(Ui.heading(a, "This can wait", 22));
            Ui.add(hero, Ui.text(a, notice ? "Your clean-up is making smaller copies. You can answer this question when they are done, or after you stop it. Nothing moves before that."
                    : "Files from your notification are moving to the Recycle bin. The question comes right after that.", 15, Ui.text, false), 10);
            Ui.addView(content, hero, notice ? 0 : 14);
            if (notice) { asked(); button("See the clean-up", R.drawable.ic_broom, true, 20, new View.OnClickListener() { public void onClick(View v) { CleanupRun.show(a, false); } }); }
            return;
        }
        run.prepareAsk(a);
        final CleanupRun.Ask q = run.question();
        LinearLayout hero = Ui.heroCard(a);
        LinearLayout hr = Ui.row(a);
        hr.addView(Ui.statusDisc(a, R.drawable.ic_trash, Ui.amber, 52));
        int n = q == null ? 0 : q.go.size();
        TextView hh = Ui.heading(a, !waiting ? run.moving() ? "Moving to the Recycle bin…" : "All files have moved" : q == null ? "Checking the files…" : n == 0 ? left > 0 && q.held.isEmpty() ? "Nothing to move yet" : "Nothing can move" : "Move " + Piles.count(n, "file") + " to the Recycle bin?", 22);
        LinearLayout.LayoutParams hhl = new LinearLayout.LayoutParams(0, -2, 1); hhl.leftMargin = dp(14);
        hr.addView(hh, hhl);
        hero.addView(hr);
        if (!waiting) Ui.add(hero, Ui.text(a, run.moving() ? "You can put them back for 30 days." : "The app was closed right after that. The rest is done as soon as the plan is loaded and no analysis runs.", 15, Ui.text, false), 14);
        else if (q == null) Ui.add(hero, Ui.text(a, "One last look on the phone: every file is as it was analysed, and a copy leaves a copy.", 15, Ui.text, false), 14);
        else {
            if (n > 0) Ui.add(hero, Ui.text(a, Report.size(q.bytes) + ": " + (q.remove > 0 ? Piles.count(q.remove, "file") + " to remove" : "")
                    + (q.originals > 0 ? (q.remove > 0 ? " and " : "") + Piles.count(q.originals, "original") + " with a smaller copy ready" : "")
                    + ". You can put them back for 30 days.", 15, Ui.text, false), 14);
            Map<String, Integer> why = new java.util.TreeMap<String, Integer>();
            for (String w : q.held.values()) why.put(w, why.containsKey(w) ? why.get(w) + 1 : 1);
            for (Map.Entry<String, Integer> e : why.entrySet())
                Ui.add(hero, Ui.text(a, Piles.count(e.getValue(), "file") + (e.getValue() == 1 ? " stays: " : " stay: ") + e.getKey(), 14, Ui.amber, false), 8);
        }
        if (notice) content.addView(hero, new LinearLayout.LayoutParams(-1, -2)); else Ui.addView(content, hero, 14);
        if (notice) asked(); else { if (q != null && waiting) which(q); reused(); }
        if (q == null || !waiting) return;
        if (n > 0 || left == 0) {
            LinearLayout go = Ui.pill(a, n == 0 ? "Finish" : "Move to the Recycle bin", R.drawable.ic_trash, true);
            go.setMinimumHeight(dp(56));
            go.setBackground(Ui.round(Ui.REMOVE, dp(28)));
            Ui.pressable(go);
            for (int i = 0; i < go.getChildCount(); i++) {
                View ch = go.getChildAt(i);
                if (ch instanceof TextView) ((TextView) ch).setTextColor(0xFFFFFFFF);
                else if (ch instanceof ImageView) ((ImageView) ch).setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
            }
            go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { run.yes(a); } });
            Ui.addView(content, go, 20);
        }
        if (left > 0) button("Make " + others(left) + " smaller first", R.drawable.ic_broom, n == 0, n == 0 ? 20 : 10, new View.OnClickListener() { public void onClick(View v) { run.carryOn(a); } });
        if (n > 0 || left > 0) button(notice ? "No, not now" : "No, leave everything where it is", 0, false, 10, new View.OnClickListener() { public void onClick(View v) { run.no(a); } });
        if (notice) button("Keep, never suggest again", R.drawable.ic_shield, false, 10, new View.OnClickListener() { public void onClick(View v) { run.keepInstead(a); } });
        if (!notice) since();
        Ui.add(content, Ui.text(a, notice ? "Nothing moves until you answer. If you leave this screen, Home brings you back to it. On some phones Android asks once more for photos and videos."
                : "Nothing moves until you answer. You can leave this screen or close the app: Home brings you back to it. On some phones Android asks once more for photos and videos.", 13, Ui.text2, false), 12);
    }

    /** What the question is about, a line each; a tap lists the files. */
    private void which(CleanupRun.Ask q) {
        LinearLayout box = Ui.card(a);
        int lines = 0;
        if (q.remove > 0) lines += opens(line(box, Ui.actionIcon(FinalPlan.DELETE), Ui.actionInk(FinalPlan.DELETE), Piles.count(q.remove, "file") + " to remove", "see which, or keep one after all", lines), box, ActingScreen.REMOVE);
        if (q.originals > 0) lines += opens(line(box, Ui.actionIcon(FinalPlan.COMPRESS), Ui.actionInk(FinalPlan.COMPRESS), Piles.count(q.originals, "original") + " with a smaller copy ready", "see which, or keep one after all", lines), box, ActingScreen.ORIGINALS);
        if (!q.held.isEmpty()) lines += opens(line(box, Ui.actionIcon(FinalPlan.KEEP), Ui.actionInk(FinalPlan.KEEP), Piles.count(q.held.size(), "file") + (q.held.size() == 1 ? " stays" : " stay"), "see which and why", lines), box, ActingScreen.STAY);
        if (lines > 0) Ui.addView(content, box, 14);
    }

    private int opens(int one, LinearLayout box, final int list) {
        LinearLayout r = (LinearLayout) box.getChildAt(box.getChildCount() - 1);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(20), dp(20)); al.leftMargin = dp(8);
        r.addView(Ui.icon(a, R.drawable.ic_arrow_right, Ui.text2, 20), al);
        r.setContentDescription(r.getContentDescription() + ". Double tap to see which.");
        r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ActingScreen.ofRun(a, run, list)); } });
        Ui.pressable(r);
        return one;
    }

    /** The files of the notification this question came from, with picture and reason. */
    private void asked() {
        LinearLayout box = Ui.card(a);
        int k = 0;
        java.util.List<Cleanup.Item> items = run.d.items;
        for (final Cleanup.Item it : items) {
            final FileItem f = it.file();
            if (k++ == 30) {
                TextView more = Ui.add(box, Ui.link(a, "and " + Piles.count(items.size() - 30, "more file"), new View.OnClickListener() { public void onClick(View v) { a.push(ActingScreen.ofRun(a, run, ActingScreen.NOTICE)); } }), 10);
                more.setContentDescription("All " + items.size() + " files");
                break;
            }
            LinearLayout r = Ui.row(a);
            int kind = FileKind.of(f), px = dp(items.size() == 1 ? 96 : 60);
            android.widget.FrameLayout pic = new android.widget.FrameLayout(a);
            if (kind == FileKind.IMAGE || kind == FileKind.VIDEO) {
                android.widget.ImageView iv = new android.widget.ImageView(a);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                pic.setBackground(Ui.round(Ui.track, dp(10)));
                pic.setClipToOutline(true);
                pic.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
                Thumbs.load(iv, f, px);
            } else { px = dp(48); pic.addView(Ui.iconTile(a, R.drawable.ic_file, Ui.accent, 48)); }
            r.addView(pic, new LinearLayout.LayoutParams(px, px));
            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(LinearLayout.VERTICAL);
            mid.addView(Ui.text(a, it.name(), 15, Ui.text, true));
            mid.addView(Ui.text(a, Report.size(it.size) + " · " + it.why, 13, Ui.text2, false));
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
            r.addView(mid, ml);
            r.setContentDescription(it.name() + ", " + Report.size(it.size) + ". " + it.why + " Double tap to look closer.");
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ViewerScreen(a, f)); } });
            Ui.pressable(r);
            Ui.addView(box, r, k == 1 ? 0 : 12);
        }
        Ui.addView(content, box, 14);
    }

    // ------------------------------------------------------------------ the summary
    private void summary() {
        final Cleanup d = run.d;
        LinearLayout hero = Ui.heroCard(a);
        LinearLayout hr = Ui.row(a);
        hr.addView(Ui.statusDisc(a, R.drawable.ic_check_circle, Ui.green, 64));
        LinearLayout ht = new LinearLayout(a);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.addView(Ui.medium(Ui.text(a, "You freed", 14, Ui.text2, false)));
        TextView big = Ui.text(a, Report.size(d.freed()), 38, Ui.text, true);
        big.setMaxLines(1);
        big.setAutoSizeTextTypeUniformWithConfiguration(24, 38, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        ht.addView(big, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams htl = new LinearLayout.LayoutParams(0, -2, 1); htl.leftMargin = dp(16);
        hr.addView(ht, htl);
        hero.addView(hr);
        hero.setFocusable(true);
        hero.setContentDescription("You freed " + Report.size(d.freed()));
        content.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout box = Ui.card(a);
        int lines = 0, n = d.removed();
        if (n > 0) lines += line(box, Ui.actionIcon(FinalPlan.DELETE), Ui.actionInk(FinalPlan.DELETE), Piles.count(n, "file") + " moved to the Recycle bin", "restore them there for 30 days", lines);
        if ((n = d.madeSmaller()) > 0) lines += line(box, Ui.actionIcon(FinalPlan.COMPRESS), Ui.actionInk(FinalPlan.COMPRESS), Piles.count(n, "file") + " made smaller",
                "the new copies end in " + CleanupRun.SUFFIX + "; the originals are in the Recycle bin", lines);
        if ((n = d.bothThere()) > 0) lines += line(box, R.drawable.ic_doc, Ui.text2, n + (n == 1 ? " smaller copy made, the original is still here" : " smaller copies made, originals still here"),
                (n == 1 ? "it was" : "they were") + " not moved to the bin, so both are on the phone now", lines);
        if ((n = d.count(Cleanup.State.NOT_SMALLER)) > 0) lines += line(box, R.drawable.ic_history, Ui.text2, Piles.count(n, "file") + " not made smaller",
                (n == 1 ? "left exactly as it was" : "left exactly as they were") + ": " + join(d.notes(Cleanup.State.NOT_SMALLER).keySet()), lines);
        if ((n = d.count(Cleanup.State.KEPT)) > 0) lines += line(box, Ui.actionIcon(FinalPlan.KEEP), Ui.actionInk(FinalPlan.KEEP), Piles.count(n, "file") + " you keep",
                ofNote ? n == 1 ? "it is not suggested again" : "they are not suggested again" : n == 1 ? "it left the plan and is not suggested again" : "they left the plan and are not suggested again", lines);
        boolean no = false;
        for (Map.Entry<String, Integer> e : d.notes(Cleanup.State.STAYED).entrySet()) {
            String why = e.getKey();
            n = e.getValue();
            if (Cleanup.NO.equals(why) || Cleanup.ANDROID_NO.equals(why)) {
                if (!no) lines += line(box, R.drawable.ic_info, Ui.text2, ofNote ? "You said no" : "You said no to moving some files",
                        !ofNote ? "they stay where they are, and in your plan" : run.fromLater() ? "still in your list of files to delete later" : "still in your plan, and in no notification for a week", lines);
                no = true;
            } else if (Cleanup.NOT_LISTED.equals(why)) lines += line(box, R.drawable.ic_info, Ui.text2, Piles.count(n, "file") + " not moved",
                    "Android could not find " + (n == 1 ? "it" : "them") + " in its file list, even after looking again", lines);
            else if (Cleanup.REFUSED.equals(why)) lines += line(box, R.drawable.ic_warning, Ui.amber, Piles.count(n, "file") + " could not be moved", d.error.isEmpty() ? "Android gave no reason" : d.error, lines);
            else lines += line(box, R.drawable.ic_shield, Ui.amber, Piles.count(n, "file") + " left where " + (n == 1 ? "it is" : "they are"),
                    why + (why.equals(BinCheck.CHANGED) || why.equals(BinCheck.GONE) || why.equals(BinCheck.NO_APP) ? ": analyse again" : ""), lines);
        }
        if (!d.error.isEmpty() && !d.notes(Cleanup.State.STAYED).containsKey(Cleanup.REFUSED)) lines += line(box, R.drawable.ic_warning, Ui.amber, "Some files could not be moved", d.error, lines);
        if ((n = d.count(Cleanup.State.GONE)) > 0) lines += line(box, R.drawable.ic_info, Ui.text2, Piles.count(n, "file") + " no longer where " + (n == 1 ? "it was" : "they were"), (n == 1 ? "it is" : "they are") + " not in the Recycle bin either", lines);
        if ((n = d.count(Cleanup.State.OTHER)) > 0) lines += line(box, R.drawable.ic_info, Ui.text2, Piles.count(n, "file") + " moved from a notification", "you answered that one by itself", lines);
        if (lines == 0) Ui.add(box, Ui.text(a, "Nothing was changed.", 15, Ui.text, false), 8);
        Ui.addView(content, box, 14);
        reused();

        LinearLayout see = Ui.pill(a, "See what changed", 0, R.drawable.ic_arrow_right, true);
        see.setMinimumHeight(dp(56));
        see.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ChangesScreen.ofRun(a, d.id)); } });
        Ui.addView(content, see, 22);
        LinearLayout hist = Ui.pill(a, "History: look up a file", R.drawable.ic_history, false);
        hist.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(ChangesScreen.history(a)); } });
        Ui.addView(content, hist, 10);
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

    private static String join(java.util.Collection<String> l) {
        StringBuilder b = new StringBuilder();
        int k = 0;
        for (String s : l) { if (k++ == 6) break; b.append(b.length() == 0 ? "" : "; ").append(s); }
        return b.toString();
    }

    // ------------------------------------------------------------------ every file, with what has happened to it
    /** Opens what there is to see: what happened to it (History), or the file. */
    private void tapped(Cleanup.Item it) {
        HistoryStore.Record r = null;
        if (it.hasCopy() || it.state == Cleanup.State.BIN || Cleanup.BACK.equals(it.note)) r = HistoryStore.find(a, it.abs, it.copy);
        if (r != null) { ChangesScreen.details(a, r); return; }
        FileItem f = ChangesScreen.at(it.abs);
        if (f == null) { a.toast(it.name() + " is not where it was."); return; }
        f.type = it.type;
        a.push(new ViewerScreen(a, f));
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return ofNote || run == null ? 0 : run.d.items.size(); }
        public Object getItem(int i) { return run.d.items.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                h = new Holder();
                LinearLayout row = Ui.row(a);
                row.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 18));
                row.setPadding(dp(10), dp(10), dp(12), dp(10));
                row.setMinimumHeight(dp(76));
                h.pic = new ImageView(a);
                h.pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.pic.setBackground(Ui.round(Ui.track, dp(12)));
                h.pic.setClipToOutline(true);
                row.addView(h.pic, new LinearLayout.LayoutParams(dp(56), dp(56)));
                LinearLayout mid = new LinearLayout(a);
                mid.setOrientation(LinearLayout.VERTICAL);
                h.name = Ui.text(a, "", 15, Ui.text, true);
                Ui.ellipsizeMiddle(h.name);
                h.what = Ui.text(a, "", 13, Ui.text2, false);
                mid.addView(h.name); mid.addView(h.what);
                LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
                row.addView(mid, ml);
                LinearLayout cell = new LinearLayout(a);
                cell.setPadding(0, dp(5), 0, dp(5));
                cell.addView(row, new LinearLayout.LayoutParams(-1, -2));
                cell.setTag(h);
                v = cell;
            } else h = (Holder) v.getTag();
            h.it = run.d.items.get(i);
            h.name.setText(h.it.name());
            h.said = null;
            h.state(v);
            return v;
        }
    }

    private final class Holder {
        ImageView pic; TextView name, what;
        Cleanup.Item it;
        String said;

        void state(View cell) {
            String s = run.d.says(it);
            if (s.equals(said)) return;
            said = s;
            what.setText(s);
            boolean bin = it.state == Cleanup.State.BIN;
            what.setTextColor(it.state == Cleanup.State.MAKING ? Ui.lightBlue : it.state == Cleanup.State.READY || bin && it.smaller() ? Ui.smallerInk : bin ? Ui.removeInk : Ui.text2);
            cell.setContentDescription(it.name() + ". " + s + ". Double tap for more.");
            FileItem f = it.file();
            if (bin && !it.note.isEmpty()) { f = new FileItem(it.rel, it.note, it.size, it.mtime); f.type = it.type; }
            int k = FileKind.of(it.file());
            if (k == FileKind.IMAGE || k == FileKind.VIDEO) { pic.setScaleType(ImageView.ScaleType.CENTER_CROP); pic.setImageTintList(null); Thumbs.load(pic, f, 120); }
            else { pic.setTag(null); pic.setScaleType(ImageView.ScaleType.CENTER); pic.setImageResource(R.drawable.ic_file); pic.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.accent)); }
        }
    }
}
