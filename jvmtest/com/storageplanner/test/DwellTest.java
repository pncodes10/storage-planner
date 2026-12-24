package com.storageplanner.test;

import com.storageplanner.core.Dwell;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** When a row on screen counts as looked at: a quarter of a second each, once, also while scrolling slowly, not on a flick. */
public final class DwellTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    public static void main(String[] args) {
        // at rest
        Dwell<Integer> d = new Dwell<Integer>();
        List<Integer> two = Arrays.asList(1, 2);
        List<Integer> got = new ArrayList<Integer>();
        long at = -1;
        for (long t = 1000; t <= 2000; t += 50) { List<Integer> up = d.look(t, two, 0); if (!up.isEmpty()) { at = t - 1000; got.addAll(up); } }
        check("at rest: both after a quarter of a second, once (" + at + " ms)", got.equals(two) && at == 250);
        check("nothing left to wait for", !d.waiting());

        // scrolling slowly: one new row every 300 ms, the list never rests
        d = new Dwell<Integer>();
        got.clear();
        for (int k = 0; k < 60; k++) got.addAll(d.look(k * 50, Arrays.asList(k / 6, k / 6 + 1, k / 6 + 2), 0.4));
        check("slow scrolling: every row that passed counts, each once", got.size() >= 11 && got.size() == new java.util.HashSet<Integer>(got).size() && got.containsAll(Arrays.asList(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)));

        // a flick: rows pass while the list flies, then it rests
        d = new Dwell<Integer>();
        got.clear();
        for (int k = 0; k < 20; k++) got.addAll(d.look(k * 50, Arrays.asList(k / 10, k / 10 + 1), 6));
        check("a flick marks nothing, however long a row is visible", got.isEmpty() && !d.waiting());
        got.addAll(d.look(1000, Arrays.asList(90, 91), 0.1));
        check("where it stops, time starts at zero", got.isEmpty() && d.waiting());
        for (int k = 1; k < 5; k++) got.addAll(d.look(1000 + k * 50, Arrays.asList(90, 91), 0));
        check("not before its time", got.isEmpty());
        got.addAll(d.look(1250, Arrays.asList(90, 91), 0));
        check("then what rests on screen counts", got.equals(Arrays.asList(90, 91)));

        // leaving early starts again; a long gap between two looks counts little
        d = new Dwell<Integer>();
        d.look(0, Collections.singletonList(1), 0); d.look(100, Collections.singletonList(1), 0); d.look(200, Collections.singletonList(1), 0);
        d.look(240, Collections.<Integer>emptyList(), 0);
        check("off the screen before its time: starts again", d.look(260, Collections.singletonList(1), 0).isEmpty() && d.look(360, Collections.singletonList(1), 0).isEmpty());
        d = new Dwell<Integer>();
        d.look(0, Collections.singletonList(1), 0);
        check("a gap (the app was away) is not time on screen", d.look(60000, Collections.singletonList(1), 0).isEmpty());
        d.stop();
        check("covered: what was collected is gone", !d.waiting() && d.look(60050, Collections.singletonList(1), 0).isEmpty() && d.look(60150, Collections.singletonList(1), 0).isEmpty());

        // once, until the rows mean something else
        d = new Dwell<Integer>();
        for (int k = 0; k <= 6; k++) d.look(k * 50, two, 0);
        d.stop();
        got.clear();
        for (int k = 0; k <= 10; k++) got.addAll(d.look(5000 + k * 50, two, 0));
        check("counted rows do not count again", got.isEmpty());
        d.again();
        for (int k = 0; k <= 10; k++) got.addAll(d.look(9000 + k * 50, two, 0));
        check("unless their content changed", got.equals(two));

        System.out.println((checks - fails) + "/" + checks + " dwell checks pass");
        if (fails > 0) System.exit(1);
    }
}
