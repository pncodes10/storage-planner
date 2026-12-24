package com.storageplanner.app;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.PictureIndex;
import com.storageplanner.core.PictureQuery;
import com.storageplanner.core.PictureTags;
import com.storageplanner.core.Report;
import com.storageplanner.core.Tags;

import java.util.List;

/**
 * "Show tags": a panel at the bottom of the screen listing everything the app knows about one picture (PictureTags): kind,
 * scene, what Mirage saw, people, text, plan tags and the terms search holds for it; the ones the current search matched are
 * highlighted. A tag with a search term can be tapped to add it to the search, when the screen that opened the picture can.
 */
final class TagsSheet {
    /** What a tap on a tag does (the search screen adds it to its search); null when there is no search to add to. */
    interface Searcher { void search(String term); }

    private TagsSheet() {}

    static void show(final MainActivity a, final FileItem f, PictureQuery q, final Searcher searcher) {
        List<PictureTags.Group> groups;
        try {
            Tags.T plan = null;
            Tags.Context ctx = Session.tags();
            if (ctx != null) plan = Tags.of(f, ctx, Session.result != null ? Session.result.now : System.currentTimeMillis());
            groups = PictureTags.of(f, plan, Session.flags(), q);
        } catch (Throwable t) {
            a.toast("Could not read the tags: " + t.getMessage());
            return;
        }
        final int pad = Ui.dp(a, 18);
        final AlertDialog[] dlg = new AlertDialog[1];

        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.surface);
        float r = Ui.dp(a, 20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        panel.setBackground(bg);
        panel.setPadding(pad, Ui.dp(a, 14), pad, Ui.dp(a, 8));

        TextView title = Ui.text(a, "Tags", 18, Ui.text, true);
        panel.addView(title);
        TextView name = Ui.text(a, f.name() + " · " + Report.size(f.size), 13, Ui.text2, false);
        Ui.ellipsizeMiddle(name);
        panel.addView(name);
        int matched = PictureTags.matched(groups);
        if (q != null && q.hasText()) {
            Ui.add(panel, Ui.text(a, matched > 0 ? "Highlighted tags matched your search." : "None of its tags matched your search words exactly (it was found by a close match).", 13, Ui.keepInk, false), 4);
        }
        if (searcher != null) Ui.add(panel, Ui.text(a, "Tap a tag to add it to your search.", 12, Ui.text2, false), 2);

        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        for (PictureTags.Group g : groups) addGroup(a, body, g, searcher, dlg);
        ScrollView sv = new ScrollView(a);
        sv.addView(body);
        int h = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.55f);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, h); sl.topMargin = Ui.dp(a, 6);
        panel.addView(sv, sl);
        TextView close = Ui.link(a, "Close", new View.OnClickListener() { public void onClick(View v) { dlg[0].dismiss(); } });
        close.setGravity(Gravity.CENTER);
        panel.addView(close, new LinearLayout.LayoutParams(-1, -2));

        dlg[0] = new AlertDialog.Builder(a).setView(panel).create();
        dlg[0].show();
        Window w = dlg[0].getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(-1, -2);
        }
    }

    private static void addGroup(final MainActivity a, LinearLayout body, PictureTags.Group g, final Searcher searcher, final AlertDialog[] dlg) {
        TextView head = Ui.text(a, g.title, 14, Ui.text2, true);
        head.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 4));
        body.addView(head);
        if (!g.chips) {
            for (final PictureTags.Item it : g.items) {
                final TextView t = Ui.text(a, it.label, 14, Ui.text, false);
                t.setTextIsSelectable(true);
                body.addView(t);
                if (!it.detail.isEmpty()) body.addView(Ui.text(a, it.detail, 12, Ui.text2, false));
                if (it.full != null) {
                    final boolean[] open = {false};
                    TextView more = Ui.link(a, "Show all text", null);
                    more.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            open[0] = !open[0];
                            t.setText(open[0] ? it.full : it.label);
                            ((TextView) v).setText(open[0] ? "Show less" : "Show all text");
                        }
                    });
                    body.addView(more);
                }
            }
            return;
        }
        FlowLayout flow = new FlowLayout(a, Ui.dp(a, 8));
        for (final PictureTags.Item it : g.items) {
            String text = it.detail.isEmpty() ? it.label : it.label + " · " + it.detail;
            TextView c = Ui.chip(a, text, it.matched);
            if (it.matched) c.setContentDescription(text + ", matched your search");
            if (it.term != null && searcher != null) {
                final String term = it.term;
                c.setContentDescription(text + ". Double tap to add it to your search.");
                c.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        dlg[0].dismiss();
                        a.onBackPressed();                  // the picture goes; the search it came from takes the tag
                        searcher.search(term);
                    }
                });
            } else c.setClickable(false);
            flow.addView(c);
        }
        body.addView(flow);
    }
}
