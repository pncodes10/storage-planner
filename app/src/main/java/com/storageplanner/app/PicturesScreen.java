package com.storageplanner.app;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.PhotoCategory;
import com.storageplanner.core.Report;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One picture category as a grid. Tap a picture to view it; tap "Select" (or long-press a picture) to pick several, then
 * approve them for deletion or keep them. Filters: age. Nothing is deleted here either: the choice goes into the final plan
 * (PlanStore), like every choice in the Review plan. Searching pictures is SearchScreen.
 */
public final class PicturesScreen extends Screen implements PictureGrid.Host {
    private static final int[] AGE_DAYS = {0, 30, 90, 365};
    private static final String[] AGE_LABEL = {"Any age", "Older than 1 month", "Older than 3 months", "Older than 1 year"};

    private final String category;
    private List<FileItem> all = new ArrayList<FileItem>(), shown = new ArrayList<FileItem>();
    private int age;
    private boolean selecting;
    private final Set<String> picked = new HashSet<String>();
    private TextView summary, status;
    private Button selectBtn, ageBtn, deleteBtn, keepBtn, undoBtn;
    private LinearLayout actions;
    private PictureGrid grid;
    private PictureActions.Result lastUndo;
    private boolean confirmId;

    private PicturesScreen(MainActivity a, String category) { super(a); this.category = category; }

    static PicturesScreen category(MainActivity a, String c) { return new PicturesScreen(a, c); }

    public String title() { return PhotoCategory.label(category); }

    @Override public String descriptor() { return "pics:" + category; }

    private boolean locked() { return PlanStore.finalized(a) != 0; }

    protected View build() {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(10));
        LinearLayout hero = Ui.heroCard(a);
        hero.setPadding(dp(18), dp(14), dp(18), dp(14));
        summary = Ui.text(a, "", 18, Ui.text, true);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        hero.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        Ui.add(hero, Ui.text(a, PhotoCategory.describe(category), 13, Ui.text2, false), 4);
        root.addView(hero, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout bar = Ui.row(a);
        ageBtn = Ui.button(a, AGE_LABEL[0], false);
        ageBtn.setContentDescription("Filter by age: " + AGE_LABEL[0] + ". Double tap to change.");
        ageBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                age = (age + 1) % AGE_DAYS.length;
                ageBtn.setText(AGE_LABEL[age]);
                ageBtn.setContentDescription("Filter by age: " + AGE_LABEL[age] + ". Double tap to change.");
                filter();
            }
        });
        selectBtn = Ui.button(a, "Select", false);
        selectBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setSelecting(!selecting); } });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, -2, 1); b1.rightMargin = dp(8);
        bar.addView(ageBtn, b1); bar.addView(selectBtn, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(8);
        root.addView(bar, bl);

        grid = new PictureGrid(a, this, a.getSharedPreferences("review", 0).getInt("pics_zoom", 1));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, 0, 1); gl.topMargin = dp(8);
        root.addView(grid.view(), gl);

        status = Ui.text(a, "", 13, Ui.text2, false);
        Ui.add(root, status, 6);
        actions = Ui.row(a);
        deleteBtn = Ui.button(a, "Approve deletion", true);
        deleteBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { approve(); } });
        keepBtn = Ui.button(a, "Keep", false);
        keepBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { keep(); } });
        undoBtn = Ui.button(a, "Undo", false);
        undoBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { undo(); } });
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, -2, 1); a1.rightMargin = dp(8);
        LinearLayout.LayoutParams a2 = new LinearLayout.LayoutParams(-2, -2); a2.rightMargin = dp(8);
        actions.addView(deleteBtn, a1); actions.addView(keepBtn, a2); actions.addView(undoBtn, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2); al.topMargin = dp(6);
        root.addView(actions, al);
        load();
        setSelecting(false);
        return root;
    }

    @Override public void refresh() { if (grid != null) { load(); } }

    private void load() {
        all = Session.pictures.containsKey(category) ? Session.pictures.get(category) : new ArrayList<FileItem>();
        filter();
    }

    private void filter() {
        shown = new ArrayList<FileItem>();
        long now = Session.result.now;
        for (FileItem f : all) if (AGE_DAYS[age] == 0 || now - f.mtime > AGE_DAYS[age] * 86400000L) shown.add(f);
        picked.retainAll(rels(shown));
        long bytes = 0; for (FileItem f : shown) bytes += f.size;
        summary.setText(shown.size() + (shown.size() == 1 ? " picture" : " pictures") + " · " + Report.size(bytes));
        grid.setItems(shown);
        updateActions();
    }

    private static Set<String> rels(List<FileItem> l) { Set<String> s = new HashSet<String>(); for (FileItem f : l) s.add(f.rel); return s; }

    private void setSelecting(boolean on) {
        selecting = on;
        if (!on) picked.clear();
        confirmId = false;
        selectBtn.setText(on ? "Done" : "Select");
        selectBtn.setContentDescription(on ? "Stop selecting" : "Select pictures to approve for deletion or keep");
        grid.changed();
        updateActions();
    }

    private void updateActions() {
        int n = picked.size(); long b = 0;
        for (FileItem f : shown) if (picked.contains(f.rel)) b += f.size;
        actions.setVisibility(selecting || lastUndo != null ? View.VISIBLE : View.GONE);
        deleteBtn.setEnabled(n > 0); keepBtn.setEnabled(n > 0);
        deleteBtn.setAlpha(n > 0 ? 1f : 0.45f); keepBtn.setAlpha(n > 0 ? 1f : 0.45f);
        deleteBtn.setVisibility(selecting ? View.VISIBLE : View.GONE); keepBtn.setVisibility(selecting ? View.VISIBLE : View.GONE);
        undoBtn.setVisibility(lastUndo != null ? View.VISIBLE : View.GONE);
        deleteBtn.setText(confirmId ? "Tap again: ID documents" : n == 0 ? "Approve deletion" : "Approve deletion (" + n + ")");
        status.setText(selecting ? (n == 0 ? "Tap pictures to pick them." : n + " picked · " + Report.size(b) + ". Long-press a picture to view it.") : "");
    }

    private List<FileItem> pickedFiles() {
        List<FileItem> l = new ArrayList<FileItem>();
        for (FileItem f : shown) if (picked.contains(f.rel)) l.add(f);
        return l;
    }

    private boolean lockedToast() {
        if (!locked()) return false;
        a.toast("The plan is final. Tap Edit plan on the Review plan screen to change it.");
        return true;
    }

    private void approve() {
        List<FileItem> l = pickedFiles();
        if (l.isEmpty() || lockedToast()) return;
        if (PictureActions.hasId(l) && !confirmId) {          // sensitive: ask for a second tap, no dialog
            confirmId = true; updateActions();
            a.toast("Some of these look like ID documents. Tap again to approve them anyway.");
            return;
        }
        PictureActions.Result r = PictureActions.apply(a, l, FinalPlan.DELETE);
        lastUndo = r.changed > 0 ? r : null;
        a.toast(r.changed + (r.changed == 1 ? " picture" : " pictures") + " (" + Report.size(r.bytes) + ") set to delete. They are in the Review plan."
                + (r.lastCopy > 0 ? " One copy stays of each set of copies." : ""));
        setSelecting(false);
        load();
    }

    private void keep() {
        List<FileItem> l = pickedFiles();
        if (l.isEmpty() || lockedToast()) return;
        PictureActions.Result r = PictureActions.apply(a, l, FinalPlan.KEEP);
        lastUndo = r.changed > 0 ? r : null;
        a.toast(r.changed + (r.changed == 1 ? " picture is" : " pictures are") + " kept: left out of the plan.");
        setSelecting(false);
        load();
    }

    private void undo() {
        if (lastUndo == null) return;
        PictureActions.undo(a, lastUndo);
        lastUndo = null;
        a.toast("Undone.");
        load();
    }

    private void toggle(FileItem f) {
        if (!picked.remove(f.rel)) picked.add(f.rel);
        confirmId = false;
        grid.changed();
        updateActions();
    }

    // ------------------------------------------------------------------ PictureGrid.Host
    public boolean selecting() { return selecting; }
    public boolean picked(FileItem f) { return picked.contains(f.rel); }
    public void tap(FileItem f) { if (selecting) toggle(f); else a.push(new ViewerScreen(a, f)); }
    public void longPress(FileItem f) {
        if (selecting) a.push(new ViewerScreen(a, f));
        else { setSelecting(true); toggle(f); }
    }
    public void select(FileItem f) { setSelecting(true); toggle(f); }
    public void zoomed(int dir) {
        grid.setZoom(grid.zoom() + dir);
        a.getSharedPreferences("review", 0).edit().putInt("pics_zoom", grid.zoom()).apply();
    }
    public String stateOf(FileItem f) { return Session.pictureState(a, f); }
}
