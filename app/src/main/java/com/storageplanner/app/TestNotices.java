package com.storageplanner.app;

import android.view.View;
import android.widget.LinearLayout;

import com.storageplanner.R;
import com.storageplanner.core.DailyTime;
import com.storageplanner.core.Later;
import com.storageplanner.core.Notices;

import java.util.Collections;

/**
 * Test mode only (Settings > Developer): the daily notifications without waiting for their time. Each button runs the real
 * check on the test folder; only the clock is left out, and nothing is noted as shown.
 */
final class TestNotices {
    private TestNotices() {}

    static void buttons(final MainActivity a, LinearLayout dev) {
        button(a, dev, "Show the biggest file now", R.drawable.ic_bulb, new Runnable() { public void run() { check(a, Notices.BIG); } });
        button(a, dev, "Make two bad shots from today", R.drawable.ic_photo, new Runnable() { public void run() {
            if (!AndroidPlatform.hasFilesAccess(a)) { a.toast("Allow access to files first."); return; }
            TestFiles.badShots(a, new TestFiles.Done() { public void done(String m) { a.toast(m); } });
        } });
        button(a, dev, "Look at new photos now", R.drawable.ic_bulb, new Runnable() { public void run() { check(a, Notices.SHOTS); } });
        button(a, dev, "Make delete-later files due", R.drawable.ic_history, new Runnable() { public void run() {
            int n = 0;
            for (Later.Item i : PlanStore.later(a).all()) {
                com.storageplanner.core.FinalPlan.Entry e = PlanStore.entry(a, i.rel);
                if (e != null && i.same(e.file) && PlanStore.setLater(a, e, DailyCheck.today())) n++;
            }
            if (n == 0) a.toast("No file has a date."); else check(a, Notices.LATER);
        } });
        button(a, dev, "Show the resume reminder now", R.drawable.ic_play, new Runnable() { public void run() { check(a, Notices.RESUME); } });
    }

    private static void check(final MainActivity a, String kind) {
        if (!TestMode.on()) return;
        if (DailyCheck.busy()) { a.toast("Something else is running. Try again in a moment."); return; }
        DailyCheck.start(a, DailyTime.NONE, Collections.singleton(kind), new DailyCheck.Done() { public void done(boolean ok, String said) {
            LabLog.line(a, "Daily check (test): " + said);
            a.toast(said);
        } });
    }

    private static void button(MainActivity a, LinearLayout dev, String label, int icon, final Runnable r) {
        LinearLayout b = Ui.pill(a, label, icon, false);
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2); l.topMargin = Ui.dp(a, 10);
        dev.addView(b, l);
    }
}
