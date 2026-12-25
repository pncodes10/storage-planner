package com.storageplanner.app;

import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.storageplanner.core.Cleanup;

/** The three steps of a clean-up with what each has done, on Home and on top of the clean-up screen; the one that is on stands out. */
final class CleanupSteps extends LinearLayout {
    private final TextView[] number = new TextView[3], name = new TextView[3], says = new TextView[3];
    private final LinearLayout[] row = new LinearLayout[3];
    private final TextView safe;

    CleanupSteps(MainActivity a, CleanupRun run) {
        super(a);
        setOrientation(VERTICAL);
        for (int i = 0; i < 3; i++) {
            LinearLayout r = Ui.row(a);
            number[i] = Ui.text(a, String.valueOf(i + 1), 14, Ui.text2, true);
            number[i].setGravity(Gravity.CENTER);
            number[i].setMinWidth(Ui.dp(a, 30));
            number[i].setMinHeight(Ui.dp(a, 30));
            number[i].setPadding(Ui.dp(a, 6), 0, Ui.dp(a, 6), 0);
            r.addView(number[i], new LayoutParams(-2, -2));
            LinearLayout mid = new LinearLayout(a);
            mid.setOrientation(VERTICAL);
            mid.addView(name[i] = Ui.text(a, Cleanup.name(i + 1), 15, Ui.text2, true));
            mid.addView(says[i] = Ui.text(a, "", 14, Ui.text2, false));
            LayoutParams ml = new LayoutParams(0, -2, 1); ml.leftMargin = Ui.dp(a, 12);
            r.addView(mid, ml);
            r.setFocusable(true);
            row[i] = r;
            Ui.addView(this, r, i == 0 ? 0 : 10);
        }
        safe = Ui.text(a, "", 14, Ui.keepInk, true);
        Ui.add(this, safe, 12);
        update(run);
    }

    /** New numbers in the same views: a tap is not dropped, and a screen reader keeps its place. */
    void update(CleanupRun run) {
        Cleanup d = run.d;
        int now = d.current();
        for (int k = 1; k <= 3; k++) {
            int i = k - 1;
            boolean on = k == now;
            set(says[i], d.says(k, run.making()));
            number[i].setTextColor(on ? Ui.onAccent : Ui.text2);
            number[i].setBackground(Ui.round(on ? Ui.accent : Ui.track, Ui.dp(getContext(), 15)));
            name[i].setTextColor(on ? Ui.text : Ui.text2);
            says[i].setTextColor(on ? Ui.text : Ui.text2);
            row[i].setContentDescription("Step " + k + " of 3" + (on ? ", now" : k < now ? ", done" : "") + ". " + Cleanup.name(k) + ": " + d.says(k, run.making()));
        }
        String s = d.safe();
        safe.setVisibility(s == null ? GONE : VISIBLE);
        if (s != null) set(safe, s);
    }

    private static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }
}
