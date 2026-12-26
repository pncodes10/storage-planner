package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.Dataset;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Pairs;
import com.storageplanner.core.Sample;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Debug builds, Settings > Developer: pictures that look alike to the app and got different answers from you, side by side, and
 * what made the difference (core/Pairs). The pairs are chosen the first time and stay the same, so you can stop and go on.
 * The answers are in files/pairs.tsv and nowhere else: no choice, label, reviewed mark or training row changes.
 */
final class PairsScreen extends Screen {
    private static final String FILE = "pairs.tsv";

    /** Null while they are looked for. */
    private Pairs pairs;
    /** Where each picture is now, for those that are still there. */
    private Map<String, String> at = new HashMap<String, String>();
    private boolean looking;
    /** The pair on the page; pairs.size() = the result. */
    private int index = -1;
    private LinearLayout page;

    PairsScreen(MainActivity a) { super(a); }

    public String title() { return "Look-alike pairs"; }

    @Override public String descriptor() { return "pairs"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(page);
        refresh();
        return sv;
    }

    @Override public void refresh() {
        if (page == null || looking) return;
        if (pairs != null) { show(); return; }
        looking = true;
        page.removeAllViews();
        TextView t = Ui.add(page, Ui.text(a, "Looking for your look-alike pictures…", 15, Ui.text, false), 8);
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        final Context c = a.getApplicationContext();
        final List<Dataset.Row> choices = new ArrayList<Dataset.Row>(DatasetStore.get(a).rows());
        final int generation = DatasetStore.generation;
        new Thread(new Runnable() { public void run() {
            final Map<String, String> found = new HashMap<String, String>();
            Pairs.Finder finder = new Pairs.Finder() { public String find(String path) { String p = where(path); if (p != null) found.put(path, p); return p; } };
            Pairs p = Pairs.fromText(PlanStore.readAtomic(file(c)));
            final boolean isNew = p == null;
            if (isNew) p = Pairs.choose(choices, finder);
            else for (Pairs.Pair x : p.pairs) { finder.find(x.kept); finder.find(x.deleted); }
            final Pairs r = p;
            AnalysisState.UI.post(new Runnable() { public void run() {
                looking = false;
                if (generation != DatasetStore.generation) { refresh(); return; }       // forgotten meanwhile: look again
                pairs = r; at = found;
                if (isNew && !r.pairs.isEmpty()) { save(); LabLog.line(c, "--- " + LabLog.now() + "  Look-alike pairs: " + r.counts()); }
                index = next(0);
                show();
            } });
        } }, "pairs").start();
    }

    /** The picture's file now: where it was, or in the Recycle bin next to it; null when it is gone. */
    private static String where(String path) {
        String abs = TestMode.storageRoot() + "/" + path;
        return new File(abs).isFile() ? abs : CleanupRun.binPath(abs);
    }

    private static File file(Context c) { return new File(c.getFilesDir(), FILE); }

    /** "Forget what it learned": the answers name your pictures, so they go too. */
    static void forget(Context c) {
        final File f = file(c);
        Saver.run(new Runnable() { public void run() { new android.util.AtomicFile(f).delete(); } });
    }

    private void save() {
        final File f = file(a);
        final String text = pairs.toText();
        Saver.run(new Runnable() { public void run() { PlanStore.writeAtomic(f, text); } });
    }

    private boolean there(Pairs.Pair p) { return at.containsKey(p.kept) && at.containsKey(p.deleted); }

    /** The first pair from i on without an answer whose pictures are both there; pairs.size() when there is none. */
    private int next(int i) {
        for (int k = i; k < pairs.pairs.size(); k++) if (!pairs.pairs.get(k).answered() && there(pairs.pairs.get(k))) return k;
        return pairs.pairs.size();
    }

    private void go(int i) { index = Math.max(0, Math.min(i, pairs.pairs.size())); show(); ((ScrollView) page.getParent()).scrollTo(0, 0); }

    // ------------------------------------------------------------------ the page

    private void show() {
        page.removeAllViews();
        if (pairs.pairs.isEmpty()) {
            Ui.add(page, Ui.text(a, "No pair to ask about.", 16, Ui.text, true), 8);
            Ui.add(page, Ui.text(a, pairs.counts(), 14, Ui.text2, false), 6);
            return;
        }
        if (index >= pairs.pairs.size()) { result(); return; }
        final Pairs.Pair p = pairs.pairs.get(index);
        page.addView(Ui.titled(Ui.text(a, "Pair " + (index + 1) + " of " + pairs.pairs.size() + " · " + Sample.label(p.place), 15, Ui.text, true),
                Ui.info(a, "Look-alike pairs", "To the app these two look nearly the same, but you gave them different answers. Your reasons show what the app doesn't know about a picture.\n\n"
                        + pairs.counts() + "\n\nYour answers stay on this phone. The model doesn't learn from them, and no picture, choice or mark changes.")));
        LinearLayout two = Ui.row(a);
        two.setGravity(Gravity.TOP);
        picture(two, p.kept, "You kept this one", Ui.keepInk);
        picture(two, p.deleted, "You'd delete this one", Ui.removeInk);
        Ui.addView(page, two, 10);

        Ui.add(page, Ui.text(a, "What made the difference?", 17, Ui.text, true), 18);
        Ui.add(page, Ui.text(a, "Tap all that fit.", 13, Ui.text2, false), 2);
        final FlowLayout chips = new FlowLayout(a, dp(8));
        fill(chips, p);
        Ui.addView(page, chips, 10);

        final EditText own = new EditText(a);
        own.setTextColor(Ui.text);
        own.setHintTextColor(Ui.text2);
        own.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        own.setMinHeight(dp(48));
        own.setBackground(Ui.bordered(a, Ui.track, Ui.cardBorder, 14));
        own.setPadding(dp(14), dp(10), dp(14), dp(10));
        own.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        own.setHint("Or in your own words");
        own.setContentDescription("What made the difference, in your own words");
        own.setText(p.note);
        own.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int i, int n, int m) {}
            public void onTextChanged(CharSequence s, int i, int n, int m) {}
            public void afterTextChanged(Editable e) { p.note = e.toString(); save(); }
        });
        Ui.addView(page, own, 14);

        LinearLayout nav = Ui.row(a);
        if (index > 0) nav.addView(Ui.link(a, "‹ Previous", new View.OnClickListener() { public void onClick(View v) { go(index - 1); } }));
        nav.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout on = Ui.pill(a, index == pairs.pairs.size() - 1 ? "See the result" : "Next pair", 0, true);
        on.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { go(index + 1); } });
        nav.addView(on);
        Ui.addView(page, nav, 16);
    }

    private void picture(LinearLayout into, final String path, final String said, int ink) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        ImageView v = new ImageView(a);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setBackgroundColor(0xFF000000);
        String abs = at.get(path);
        String more;
        if (abs == null) more = "No longer on this phone";
        else {
            File f = new File(abs);
            final FileItem item = new FileItem(path, abs, f.length(), f.lastModified());
            Thumbs.load(v, item, 1080);
            more = Ui.date(f.lastModified()) + " · " + com.storageplanner.core.Report.size(f.length());
            v.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { large(item, said); } });
        }
        v.setContentDescription(said + ", " + more + (abs == null ? "" : ". Double tap to see it large"));
        col.addView(v, new LinearLayout.LayoutParams(-1, dp(260)));
        Ui.add(col, Ui.text(a, said, 14, ink, true), 8);
        Ui.add(col, Ui.text(a, more, 12, Ui.text2, false), 2);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1);
        if (into.getChildCount() > 0) l.leftMargin = dp(8);
        into.addView(col, l);
    }

    /** The picture alone, to zoom in: a dialog and not the viewer, which can change choices. */
    private void large(FileItem f, String said) {
        ZoomImageView z = new ZoomImageView(a);
        z.setContentDescription(said);
        Thumbs.load(z, f, 1600);
        LinearLayout box = new LinearLayout(a);
        box.addView(z, new LinearLayout.LayoutParams(-1, dp(420)));
        new AlertDialog.Builder(a).setTitle(said).setView(box).setNegativeButton("Close", null).show();
    }

    private void fill(final FlowLayout chips, final Pairs.Pair p) {
        chips.removeAllViews();
        for (int i = 0; i < Pairs.REASONS.length; i++) {
            final String[] r = Pairs.REASONS[(i + 3) % Pairs.REASONS.length];           // the reasons first, the answers of their own last
            boolean on = p.reasons.contains(r[0]);
            TextView t = Ui.chip(a, r[1], on);
            t.setTextSize(14);
            t.setMinHeight(dp(48));
            t.setContentDescription(r[1] + (on ? ", selected" : ""));
            t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { p.tap(r[0]); save(); fill(chips, p); } });
            chips.addView(t);
        }
    }

    private void result() {
        int left = next(0), gone = 0;
        for (Pairs.Pair p : pairs.pairs) if (!there(p)) gone++;
        Ui.add(page, Ui.text(a, left < pairs.pairs.size() ? "Some pairs have no answer yet." : "That's all. Thank you!", 17, Ui.text, true), 8);
        TextView t = Ui.add(page, Ui.text(a, pairs.summary(), 14, Ui.text, false), 12);
        t.setTextIsSelectable(true);
        Ui.add(page, Ui.text(a, pairs.counts() + (gone == 0 ? "" : " Since the round was made, " + gone + " of its pairs lost a picture."), 13, Ui.text2, false), 12);
        final int to = left < pairs.pairs.size() ? left : 0;
        LinearLayout b = Ui.pill(a, left < pairs.pairs.size() ? "Go to the first one left" : "Look through them again", 0, left < pairs.pairs.size());
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { go(to); } });
        Ui.addView(page, b, 16);
    }
}
