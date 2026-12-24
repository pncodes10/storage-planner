package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Later;
import com.storageplanner.core.Notices;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The files with a day to delete them on, the soonest first: delete those that are due, change or forget a date, or keep one. */
public final class LaterScreen extends Screen {
    private LinearLayout content;

    public LaterScreen(MainActivity a) { super(a); }

    public String title() { return "Delete later"; }

    @Override public String descriptor() { return "later"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(28));
        sv.addView(content);
        refresh();
        return sv;
    }

    /** "3 files, 1 due"; null when no file has a day. */
    static String line(MainActivity a) {
        Later l = PlanStore.later(a);
        int due = l.due(DailyCheck.today(), false).size();
        return l.size() == 0 ? null : Piles.count(l.size(), "file") + (due > 0 ? ", " + due + " due" : "");
    }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();
        List<Later.Item> l = PlanStore.later(a).all();
        if (l.isEmpty()) {
            Ui.add(content, Ui.text(a, "No file has a date. Long-press a file in your plan and choose Delete later.", 15, Ui.text2, false), 8);
            return;
        }
        Ui.addView(content, Ui.titled(Ui.text(a, "On its day the app asks you. Nothing is deleted by itself.", 14, Ui.text2, false),
                Ui.info(a, "deleting later", "The app reminds you once, on the day you chose, and asks before anything goes. Until then a clean-up leaves these files alone.")), 0);
        long today = DailyCheck.today();
        final List<FinalPlan.Entry> due = new ArrayList<FinalPlan.Entry>();
        for (Later.Item i : PlanStore.later(a).due(today, false)) { FinalPlan.Entry e = entry(i); if (e != null) due.add(e); }
        if (!due.isEmpty()) {
            LinearLayout go = Ui.pill(a, due.size() == 1 ? "Delete the one that is due" : "Delete the " + due.size() + " that are due", com.storageplanner.R.drawable.ic_trash, true);
            go.setMinimumHeight(dp(52));
            go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { ask(due); } });
            Ui.addView(content, go, 14);
        }
        for (final Later.Item i : l) {
            final FinalPlan.Entry e = entry(i);
            FrameLayout pic = new FrameLayout(a);
            int kind = e == null ? -1 : FileKind.of(e.file);
            if (kind == FileKind.IMAGE || kind == FileKind.VIDEO) {
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pic.setBackground(Ui.round(Ui.track, dp(10)));
                pic.setClipToOutline(true);
                pic.addView(iv, new FrameLayout.LayoutParams(-1, -1));
                Thumbs.load(iv, e.file, dp(52));
            } else pic.addView(Ui.iconTile(a, com.storageplanner.R.drawable.ic_file, Ui.accent, 44));
            long d = i.day - today;
            String when = d < 0 ? "due since " + LaterPicker.date(i.day) : d == 0 ? "due today" : d == 1 ? "tomorrow" : LaterPicker.date(i.day);
            LinearLayout r = Ui.listRow(a, pic, i.name(), e == null ? "Changed, or not in your plan any more · " + when : Report.size(i.size) + " · " + when, null,
                    new View.OnClickListener() { public void onClick(View v) { menu(i, e); } });
            Ui.addView(content, r, 10);
        }
    }

    private FinalPlan.Entry entry(Later.Item i) { FinalPlan.Entry e = PlanStore.entry(a, i.rel); return e != null && i.same(e.file) ? e : null; }

    private void menu(final Later.Item i, final FinalPlan.Entry e) {
        final List<String> l = new ArrayList<String>();
        if (e != null) { l.add("Delete now"); l.add("Change the date"); l.add("Keep, never suggest again"); l.add("Look closer"); }
        l.add("Forget the date");
        new AlertDialog.Builder(a).setTitle(i.name()).setItems(l.toArray(new String[0]), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int k) {
                if (k == l.size() - 1) { PlanStore.forgetLater(a, i.rel); refresh(); return; }
                if (k == 3) { a.push(new ViewerScreen(a, e.file)); return; }
                if (PlanStore.locked()) { a.toast(PlanStore.lockedText()); return; }
                if (k == 0) ask(Collections.singletonList(e));
                else if (k == 1) LaterPicker.open(a, e, new Runnable() { public void run() { refresh(); } });
                else { NoticeStore.keep(a, Collections.singletonList(Notices.Item.of(e))); a.toast("Kept. It is not suggested again."); refresh(); }
            }
        }).setNegativeButton("Cancel", null).show();
    }

    /** The same question, with the same checks, as from the reminder. */
    private void ask(List<FinalPlan.Entry> l) {
        if (PlanStore.locked()) { a.toast(PlanStore.lockedText()); return; }
        if (AnalysisState.running) { a.toast("Pause the analysis first."); return; }
        Notices.Notice n = new Notices.Notice(Notices.LATER, System.currentTimeMillis());
        for (FinalPlan.Entry e : l) n.items.add(Notices.Item.of(FinalPlan.as(e, FinalPlan.DELETE)));
        NoticeTap.check(n);
    }
}
