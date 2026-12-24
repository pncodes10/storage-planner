package com.storageplanner.app;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * The "Mirage model" box at the top of the Algorithm Lab and v2 vs v3: whether the model is on the phone, a button to
 * download it now (the first analysis also downloads it by itself), and one to remove it to free the space.
 */
final class MirageCard {
    private MirageCard() {}

    static void addTo(final MainActivity a, LinearLayout root) {
        final LinearLayout box = Ui.card(a);
        LinearLayout head = Ui.row(a);
        head.addView(Ui.iconTile(a, com.storageplanner.R.drawable.ic_database, Ui.purple, 40));
        TextView ht = Ui.heading(a, "Mirage model", 17);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, -2, 1); hl.leftMargin = Ui.dp(a, 12);
        head.addView(ht, hl);
        box.addView(head);
        final TextView status = Ui.text(a, "", 13, Ui.text2, false);
        Ui.add(box, status, 10);
        final BarView bar = Ui.progress(a, 0f, Ui.gradViolet);
        bar.setVisibility(View.GONE);
        final View go = Ui.pill(a, "Download Mirage model (22 MB)", com.storageplanner.R.drawable.ic_download, true);
        final View remove = Ui.pill(a, "Remove Mirage model (frees 22 MB)", com.storageplanner.R.drawable.ic_trash, false);
        remove.setContentDescription("Remove the Mirage model from this phone. The next analysis downloads it again.");
        Ui.addView(box, bar, 12);
        Ui.addView(box, go, 12);
        Ui.addView(box, remove, 12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = Ui.dp(a, 12);
        root.addView(box, lp);

        final Runnable refresh = new Runnable() {
            public void run() {
                boolean have = MirageModel.installed(a), busy = MirageModel.busy();
                go.setVisibility(have || busy ? View.GONE : View.VISIBLE);
                remove.setVisibility(have && !busy ? View.VISIBLE : View.GONE);
                if (busy && bar.getVisibility() != View.VISIBLE) status.setText("Mirage model: being downloaded by the analysis…");
                else if (!busy) status.setText(have
                        ? "Mirage model: on this phone (22 MB). It stays when the app is updated."
                        : !MirageEngine.supported()
                        ? "Mirage model: not downloaded. Mirage runs only on 64-bit ARM phones, so it can't run on this one."
                        : "Mirage model: not downloaded. It is not part of the app, so updates stay small. The next analysis "
                          + "downloads it by itself (22 MB, one time, Wi-Fi or mobile data), or download it now. It is checked "
                          + "against a fixed checksum and kept in the app's private storage.");
            }
        };
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                go.setVisibility(View.GONE);
                bar.set(0f, null);
                bar.setVisibility(View.VISIBLE);
                status.setText("Downloading the Mirage model...");
                MirageModel.download(a, new MirageModel.Listener() {
                    public void progress(long done, long total) {
                        bar.set(done / (float) Math.max(1, total), null);
                        status.setText(String.format(Locale.US, "Downloading the Mirage model... %.1f of %.1f MB", done / 1e6, total / 1e6));
                    }
                    public void done(String error) {
                        bar.setVisibility(View.GONE);
                        refresh.run();
                        if (error != null) status.setText("Mirage model: " + error + ". Try again.");
                    }
                });
            }
        });
        remove.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (MirageModel.busy()) return;
                MirageModel.remove(a);
                refresh.run();
                a.toast("Mirage model removed. The next analysis downloads it again.");
            }
        });
        refresh.run();
    }
}

/** Small styling helpers shared by the Lab screens (dark fields, tinted check boxes, titled cards, monospace result boxes). */
final class LabKit {
    private LabKit() {}

    /** Dark rounded field with a border; text and hint in theme colours. */
    static <T extends android.widget.EditText> T field(T e) {
        android.content.Context c = e.getContext();
        e.setTextColor(Ui.text);
        e.setHintTextColor(Ui.text2);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        e.setMinHeight(Ui.dp(c, 48));
        e.setBackground(Ui.bordered(c, Ui.track, Ui.cardBorder, 14));
        e.setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10));
        e.setHighlightColor(Ui.alpha(Ui.accent, 0x55));
        return e;
    }

    private static android.content.res.ColorStateList accentList() {
        return new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.accent, Ui.text2});
    }

    /** Check box with accent tint, theme text colour, 15sp, and a 48dp touch height. */
    static <T extends android.widget.CompoundButton> T check(T b) {
        b.setButtonTintList(accentList());
        b.setTextColor(Ui.text);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        b.setMinHeight(Ui.dp(b.getContext(), 48));
        return b;
    }

    static void tint(android.widget.SeekBar s) {
        s.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.accent));
        s.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.accent));
        s.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.alpha(Ui.text2, 0x55)));
    }

    /** A card with a titled header (icon + title) added to {@code root} with a top margin; returns the card for its content. */
    static LinearLayout section(android.content.Context c, LinearLayout root, int icon, int tint, String title, int topDp) {
        LinearLayout card = Ui.card(c);
        card.addView(Ui.sectionHeader(c, icon, tint, title, 18, Ui.text, null, null));
        Ui.addView(root, card, topDp);
        return card;
    }

    /** Selectable monospace text on a dark field (results, logs). */
    static TextView mono(android.content.Context c, String s) {
        TextView t = Ui.text(c, s, 12, Ui.text, false);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setBackground(Ui.bordered(c, Ui.track, Ui.cardBorder, 14));
        t.setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10));
        return t;
    }
}
