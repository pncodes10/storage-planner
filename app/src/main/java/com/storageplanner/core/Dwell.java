package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which rows of a list you have looked at. Three things make a row count, once:
 * - its time: {@link #NEED_MS} on screen, anywhere on it. Slow scrolling counts; a flick does not: while the list moves
 *   faster than {@link #FAST} screens a second, no row collects time and what was collected is lost. A row that leaves the
 *   screen before its time is up starts again.
 * - you moved: {@link #moved} since the list was opened or built again. Opening a list, or the app putting it at a place,
 *   marks nothing.
 * - its place: above the centre of the screen. A row that has its time waits for that, also through a flick; when it leaves
 *   at the top on the way it was above the centre too, when it leaves at the bottom it starts again.
 * The rows at the end of a list never get above the centre. They count when the list has been at its end, still, for
 * {@link #END_MS} ({@link #end}); a list with nothing to scroll is at its end as soon as it opens, and only there no move
 * of yours is needed.
 * Pure Java; the screens tell it what is visible and what is above (app/DwellWatch; app/CardDeck, where a card is always in
 * place and your first touch is the move).
 */
public final class Dwell<K> {
    public static final long NEED_MS = 250;
    /** How long a list stands still at its end until the rows still on screen count. */
    public static final long END_MS = 2000;
    /** Screens a second. At this speed a row is still visible for half a second. */
    public static final double FAST = 2;
    /** Time between two looks counts for this much at most (the app may have been away in between). */
    static final long STEP_MS = 120;

    /** Which rows are above the centre of the screen, those that left at the top included. */
    public interface Above<K> { boolean is(K row); }

    private final Map<K, Long> got = new HashMap<K, Long>();
    /** Rows that have their time and wait to be above the centre, in the order they got it. */
    private final Set<K> ready = new LinkedHashSet<K>();
    private final Set<K> done = new HashSet<K>();
    private long last = -1;
    private boolean moved;
    private long endLast = -1, endSum;
    private boolean ending;

    /**
     * The rows visible now (at least half of each), how fast the list moves, in screens a second, and which rows are above
     * the centre. Returns the rows that count with this look; each is returned once.
     */
    public List<K> look(long now, Collection<K> visible, double speed, Above<K> above) {
        long step = last < 0 ? 0 : Math.max(0, Math.min(STEP_MS, now - last));
        last = now;
        List<K> out = new ArrayList<K>();
        Set<K> here = new HashSet<K>(visible);
        if (Math.abs(speed) > FAST) got.clear();
        else {
            got.keySet().retainAll(here);
            for (K k : visible) {
                if (done.contains(k) || ready.contains(k)) continue;
                Long t = got.get(k);                               // null: it only just came into view
                long sum = t == null ? 0 : t + step;
                if (sum >= NEED_MS) { got.remove(k); ready.add(k); } else got.put(k, sum);
            }
        }
        for (Iterator<K> i = ready.iterator(); i.hasNext(); ) {
            K k = i.next();
            if (moved && above.is(k)) { i.remove(); done.add(k); out.add(k); }
            else if (!here.contains(k)) i.remove();                // gone at the bottom
        }
        return out;
    }

    /**
     * The rows wholly on screen while the list is at its end (null: it is not, or it moves); whole: all of the list is on
     * screen, nothing can be scrolled. Returns those that count now, after two seconds in one go; each is returned once.
     */
    public List<K> end(long now, Collection<K> full, boolean whole) {
        List<K> out = new ArrayList<K>();
        ending = false;
        if (full == null || !whole && !moved) { endLast = -1; return out; }
        endSum = endLast < 0 ? 0 : endSum + Math.max(0, Math.min(STEP_MS, now - endLast));
        endLast = now;
        for (K k : full) if (!done.contains(k)) {
            if (endSum >= END_MS) { got.remove(k); ready.remove(k); done.add(k); out.add(k); } else ending = true;
        }
        return out;
    }

    /** You scrolled the list, or touched the card. */
    public void moved() { moved = true; }

    /** Whether a row on screen is still collecting its time. (One that only waits for its place needs no more looks until something moves.) */
    public boolean waiting() { return !got.isEmpty() || ending; }

    /** The list is covered or gone: what was collected so far does not count. Rows that counted stay counted. */
    public void stop() { got.clear(); ready.clear(); last = -1; endLast = -1; ending = false; }

    /** You decided on a file: the same rows stand where they stood, and may count again after their time. */
    public void changed() { stop(); done.clear(); }

    /** The list was opened, built again or put at another place: rows may count again, and only once you moved it again. */
    public void again() { changed(); moved = false; }
}
