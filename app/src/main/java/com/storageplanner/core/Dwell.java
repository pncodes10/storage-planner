package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which rows of a list you have looked at: each row collects its own time on screen and counts once, after
 * {@link #NEED_MS}. Slow scrolling counts; a flick does not: while the list moves faster than {@link #FAST} screens a
 * second, no row collects time and what was collected is lost. A row that leaves the screen before its time is up starts
 * again. Pure Java; the screens tell it what is visible (app/DwellWatch).
 */
public final class Dwell<K> {
    public static final long NEED_MS = 250;
    /** Screens a second. At this speed a row is still visible for half a second. */
    public static final double FAST = 2;
    /** Time between two looks counts for this much at most (the app may have been away in between). */
    static final long STEP_MS = 120;

    private final Map<K, Long> got = new HashMap<K, Long>();
    private final Set<K> done = new HashSet<K>();
    private long last = -1;

    /**
     * The rows visible now (at least half of each) and how fast the list moves, in screens a second. Returns the rows whose
     * time is up with this look; each is returned once.
     */
    public List<K> look(long now, Collection<K> visible, double speed) {
        long step = last < 0 ? 0 : Math.max(0, Math.min(STEP_MS, now - last));
        last = now;
        List<K> out = new ArrayList<K>();
        if (Math.abs(speed) > FAST) { got.clear(); return out; }
        got.keySet().retainAll(new HashSet<K>(visible));
        for (K k : visible) {
            if (done.contains(k)) continue;
            Long t = got.get(k);                                   // null: it only just came into view
            long sum = t == null ? 0 : t + step;
            if (sum >= NEED_MS) { got.remove(k); done.add(k); out.add(k); } else got.put(k, sum);
        }
        return out;
    }

    /** Whether a row on screen is still collecting its time. */
    public boolean waiting() { return !got.isEmpty(); }

    /** The list is covered or gone: what was collected so far does not count. Rows that counted stay counted. */
    public void stop() { got.clear(); last = -1; }

    /** Rows may count again (their files or suggestions changed). */
    public void again() { stop(); done.clear(); }
}
