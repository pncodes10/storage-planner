package com.storageplanner.test;

import com.storageplanner.core.Dwell;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * When a row on screen counts as looked at: a quarter of a second each, once, also while scrolling slowly, not on a flick;
 * and only after you scrolled, above the centre of the screen; at the end of the list after two seconds at rest.
 */
public final class DwellTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    /** Every row is above the centre (a card), and the list was moved. */
    static final Dwell.Above<Integer> ALL = new Dwell.Above<Integer>() { public boolean is(Integer k) { return true; } };
    static Dwell<Integer> moved() { Dwell<Integer> d = new Dwell<Integer>(); d.moved(); return d; }
    /** Rows with a lower number than this are above the centre. */
    static Dwell.Above<Integer> below(final int n) { return new Dwell.Above<Integer>() { public boolean is(Integer k) { return k < n; } }; }
    /** Looks every 50 ms for ms milliseconds, from the time given. */
    static List<Integer> rest(Dwell<Integer> d, long from, long ms, List<Integer> rows, int centre) {
        List<Integer> out = new ArrayList<Integer>();
        for (long t = 0; t <= ms; t += 50) out.addAll(d.look(from + t, rows, 0, below(centre)));
        return out;
    }

    public static void main(String[] args) {
        // at rest
        Dwell<Integer> d = moved();
        List<Integer> two = Arrays.asList(1, 2);
        List<Integer> got = new ArrayList<Integer>();
        long at = -1;
        for (long t = 1000; t <= 2000; t += 50) { List<Integer> up = d.look(t, two, 0, ALL); if (!up.isEmpty()) { at = t - 1000; got.addAll(up); } }
        check("at rest: both after a quarter of a second, once (" + at + " ms)", got.equals(two) && at == 250);
        check("nothing left to wait for", !d.waiting());

        // scrolling slowly: one new row every 300 ms, the list never rests
        d = moved();
        got.clear();
        for (int k = 0; k < 60; k++) got.addAll(d.look(k * 50, Arrays.asList(k / 6, k / 6 + 1, k / 6 + 2), 0.4, ALL));
        check("slow scrolling: every row that passed counts, each once", got.size() >= 11 && got.size() == new java.util.HashSet<Integer>(got).size() && got.containsAll(Arrays.asList(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)));

        // a flick: rows pass while the list flies, then it rests
        d = moved();
        got.clear();
        for (int k = 0; k < 20; k++) got.addAll(d.look(k * 50, Arrays.asList(k / 10, k / 10 + 1), 6, ALL));
        check("a flick marks nothing, however long a row is visible", got.isEmpty() && !d.waiting());
        got.addAll(d.look(1000, Arrays.asList(90, 91), 0.1, ALL));
        check("where it stops, time starts at zero", got.isEmpty() && d.waiting());
        for (int k = 1; k < 5; k++) got.addAll(d.look(1000 + k * 50, Arrays.asList(90, 91), 0, ALL));
        check("not before its time", got.isEmpty());
        got.addAll(d.look(1250, Arrays.asList(90, 91), 0, ALL));
        check("then what rests on screen counts", got.equals(Arrays.asList(90, 91)));

        // leaving early starts again; a long gap between two looks counts little
        d = moved();
        d.look(0, Collections.singletonList(1), 0, ALL); d.look(100, Collections.singletonList(1), 0, ALL); d.look(200, Collections.singletonList(1), 0, ALL);
        d.look(240, Collections.<Integer>emptyList(), 0, ALL);
        check("off the screen before its time: starts again", d.look(260, Collections.singletonList(1), 0, ALL).isEmpty() && d.look(360, Collections.singletonList(1), 0, ALL).isEmpty());
        d = moved();
        d.look(0, Collections.singletonList(1), 0, ALL);
        check("a gap (the app was away) is not time on screen", d.look(60000, Collections.singletonList(1), 0, ALL).isEmpty());
        d.stop();
        check("covered: what was collected is gone", !d.waiting() && d.look(60050, Collections.singletonList(1), 0, ALL).isEmpty() && d.look(60150, Collections.singletonList(1), 0, ALL).isEmpty());

        // once, until the rows mean something else
        d = moved();
        for (int k = 0; k <= 6; k++) d.look(k * 50, two, 0, ALL);
        d.stop();
        got.clear();
        for (int k = 0; k <= 10; k++) got.addAll(d.look(5000 + k * 50, two, 0, ALL));
        check("counted rows do not count again", got.isEmpty());
        d.again();
        for (int k = 0; k <= 10; k++) got.addAll(d.look(9000 + k * 50, two, 0, ALL));
        check("not before you scroll again, though their content changed", got.isEmpty());
        d.moved();
        for (int k = 0; k <= 10; k++) got.addAll(d.look(9600 + k * 50, two, 0, ALL));
        check("then they do", got.equals(two));

        // opened, and nothing touched: rows 0 to 5 are on screen, the centre is between 2 and 3
        List<Integer> six = Arrays.asList(0, 1, 2, 3, 4, 5), none = Collections.<Integer>emptyList();
        d = new Dwell<Integer>();
        check("opening marks nothing, however long it stays", rest(d, 0, 5000, six, 3).isEmpty() && !d.waiting());
        d.moved();
        check("you scroll one row on: what is above the centre and had its time counts", d.look(5100, Arrays.asList(1, 2, 3, 4, 5, 6), 1, below(4)).equals(Arrays.asList(0, 1, 2, 3)));
        check("below the centre nothing does, however long", rest(d, 5150, 3000, Arrays.asList(1, 2, 3, 4, 5, 6), 4).isEmpty());
        check("the next row over the centre, only that one", d.look(8200, Arrays.asList(2, 3, 4, 5, 6, 7), 1, below(5)).equals(Collections.singletonList(4)));

        // a screenful looked at, then a flick to the next
        d = moved();
        rest(d, 0, 300, six, 0);
        got = new ArrayList<Integer>(d.look(350, Arrays.asList(4, 5, 6, 7, 8, 9), 9, below(7)));
        check("a flick carries looked-at rows over the centre: they count; the new ones don't", got.equals(six));
        got = new ArrayList<Integer>(d.look(400, Arrays.asList(20, 21, 22), 9, below(21)));
        got.addAll(d.look(450, Arrays.asList(30, 31, 32), 9, below(31)));
        check("rows that only fly past never count", got.isEmpty());
        got.addAll(rest(d, 500, 1000, Arrays.asList(30, 31, 32), 32));
        check("where the flick ends, the ones above the centre do after their time", got.equals(Arrays.asList(30, 31)));

        // leaving at the bottom
        d = moved();
        rest(d, 0, 300, six, 0);
        check("back up: a row that leaves at the bottom does not count", d.look(350, Arrays.asList(0, 1, 2), 1, below(0)).isEmpty());
        check("and starts again when it comes back", d.look(400, six, 1, below(4)).equals(Arrays.asList(0, 1, 2)) && rest(d, 450, 300, six, 4).equals(Collections.singletonList(3)));

        // the plan changed underneath: other files stand in the same rows
        d = moved();
        rest(d, 0, 300, six, 0);
        d.again();
        check("nothing of the old list outlives it: no time, no waiting row, no scroll", rest(d, 400, 3000, six, 6).isEmpty());
        d.moved();
        check("the next scroll counts for the new one", d.look(3500, six, 0.5, below(3)).equals(Arrays.asList(0, 1, 2)));
        d.stop();
        check("covered for a moment: the time starts again, your scroll stays", d.look(9000, six, 0, below(6)).isEmpty() && rest(d, 9050, 300, six, 6).equals(Arrays.asList(3, 4, 5)));

        // the end of the list: what is still on screen, below the centre too, after two seconds at rest
        List<Integer> tail = Arrays.asList(7, 8, 9);
        d = moved();
        long first = -1;
        got.clear();
        for (long t = 0; t <= 4000; t += 50) { List<Integer> up = d.end(t, tail, false); if (!up.isEmpty() && first < 0) first = t; got.addAll(up); }
        check("at the end: all of them after two seconds, once (" + first + " ms)", got.equals(tail) && first == 2000 && !d.waiting());
        d = moved();
        got.clear();
        for (long t = 0; t < 1900; t += 50) got.addAll(d.end(t, tail, false));
        check("not before, and it keeps looking", got.isEmpty() && d.waiting());
        got.addAll(d.end(1900, null, false));
        for (long t = 1950; t < 3900; t += 50) got.addAll(d.end(t, tail, false));
        check("the list moved: the two seconds start again", got.isEmpty());
        got.addAll(d.end(3950, tail, false));
        check("then they count", got.equals(tail));
        d = new Dwell<Integer>();
        got.clear();
        for (long t = 0; t < 9000; t += 50) got.addAll(d.end(t, tail, false));
        check("opened at its end: nothing by itself", got.isEmpty() && !d.waiting());
        d.moved();
        for (long t = 9000; t <= 11000; t += 50) got.addAll(d.end(t, tail, false));
        check("two seconds after your scroll they count", got.equals(tail));
        d = new Dwell<Integer>();
        got.clear();
        for (long t = 0; t <= 2000; t += 50) got.addAll(d.end(t, tail, true));
        check("too short to scroll: two seconds are enough", got.equals(tail));
        d = new Dwell<Integer>();
        got.clear();
        for (long t = 0; t < 1500; t += 50) got.addAll(d.end(t, tail, true));
        d.stop();
        for (long t = 60000; t < 61900; t += 50) got.addAll(d.end(t, tail, true));
        check("covered or the app away: they start again", got.isEmpty());
        d.end(61900, tail, true);
        d = new Dwell<Integer>();
        d.end(0, tail, true);
        check("a gap is not two seconds", d.end(5000, tail, true).isEmpty());
        d = moved();
        for (long t = 0; t < 1500; t += 50) d.end(t, tail, false);
        d.changed();
        got.clear();
        for (long t = 1500; t < 3450; t += 50) got.addAll(d.end(t, tail, false));
        check("you decided on one: the two seconds start again,", got.isEmpty());
        got.addAll(d.end(3500, tail, false));
        check("without another scroll", got.equals(tail));

        System.out.println((checks - fails) + "/" + checks + " dwell checks pass");
        if (fails > 0) System.exit(1);
    }
}
