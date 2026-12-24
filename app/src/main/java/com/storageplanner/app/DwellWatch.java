package com.storageplanner.app;

import android.os.SystemClock;
import android.view.View;
import android.widget.AbsListView;
import android.widget.ListView;

import com.storageplanner.core.Dwell;

import java.util.ArrayList;
import java.util.List;

/**
 * Watches a list for rows you have looked at (core/Dwell): looks at what is on screen every few frames while a row is
 * still collecting its time, and stops when nothing is, when the list is covered (another screen, a dialog, the app in the
 * background) or when it is not on screen.
 */
abstract class DwellWatch {
    private static final long EVERY_MS = 50;

    private final ListView list;
    private final Dwell<Integer> dwell = new Dwell<Integer>();
    private int lastPos = -1, lastTop;
    private long lastAt;
    private final Runnable tick = new Runnable() { public void run() { look(); } };

    DwellWatch(ListView list) {
        this.list = list;
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int state) { start(); }
            public void onScroll(AbsListView v, int first, int count, int total) { start(); }
        });
    }

    /** These rows (positions in the list) have been looked at. */
    abstract void seen(List<Integer> rows);

    /** Whether this row can count at all (not a heading, not one that is reviewed already). */
    abstract boolean counts(int row);

    private boolean scheduled;

    /** Something is on screen, or moved: look at it from now on. */
    void start() { later(EVERY_MS); }

    private void later(long ms) {
        if (scheduled) return;
        scheduled = true;
        list.postDelayed(tick, ms);
    }

    /** The list is covered or gone. */
    void stop() { list.removeCallbacks(tick); scheduled = false; dwell.stop(); lastPos = -1; }

    /** The rows show something else now. */
    void again() { dwell.again(); lastPos = -1; start(); }

    private void look() {
        scheduled = false;
        // a dialog or the notification shade takes the window's focus; a covered or removed list is not shown
        if (!list.isShown() || !list.hasWindowFocus() || list.getHeight() <= 0) { dwell.stop(); lastPos = -1; if (list.isShown()) later(400); return; }
        long now = SystemClock.uptimeMillis();
        double speed = 0;
        int first = list.getFirstVisiblePosition(), h = list.getHeight();
        if (lastPos >= 0 && now > lastAt) {                                   // how far the row we remember has moved
            View v = lastPos >= first && lastPos < first + list.getChildCount() ? list.getChildAt(lastPos - first) : null;
            speed = v == null ? Double.MAX_VALUE : (v.getTop() - lastTop) * 1000.0 / (now - lastAt) / h;     // gone from the screen within one look: a flick
        }
        List<Integer> visible = new ArrayList<Integer>();
        for (int i = 0; i < list.getChildCount(); i++) {
            View ch = list.getChildAt(i);
            int shown = Math.min(ch.getBottom(), h) - Math.max(ch.getTop(), 0);
            if (ch.getHeight() > 0 && shown * 2 >= ch.getHeight() && counts(first + i)) visible.add(first + i);
        }
        View mid = list.getChildAt(list.getChildCount() / 2);
        lastPos = mid == null ? -1 : first + list.getChildCount() / 2; lastTop = mid == null ? 0 : mid.getTop(); lastAt = now;
        List<Integer> up = dwell.look(now, visible, speed);
        if (dwell.waiting() || Math.abs(speed) > Dwell.FAST) start();
        if (!up.isEmpty()) seen(up);
    }
}
