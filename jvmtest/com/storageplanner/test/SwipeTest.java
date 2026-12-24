package com.storageplanner.test;

import com.storageplanner.core.Swipe;
import com.storageplanner.core.Swipe.Way;

/** What a drag on a review card means (core/Swipe): which way, how far, flicks, and springing back. */
public final class SwipeTest {
    static int n, bad;

    static void check(String what, boolean ok) { n++; if (!ok) { bad++; System.out.println("FAIL " + what); } }

    public static void main(String[] x) {
        float w = 1000, h = 1500;
        check("nothing moved", Swipe.end(0, 0, 0, 0, w, h) == Way.NONE);
        check("far left", Swipe.end(-300, 40, 0, 0, w, h) == Way.LEFT);
        check("far right", Swipe.end(300, -40, 0, 0, w, h) == Way.RIGHT);
        check("far up", Swipe.end(30, -350, 0, 0, w, h) == Way.UP);
        check("exactly a quarter counts", Swipe.end(-250, 0, 0, 0, w, h) == Way.LEFT);
        check("a little less springs back", Swipe.end(-240, 0, 0, 0, w, h) == Way.NONE);
        check("up needs a fifth of the height", Swipe.end(0, -290, 0, 0, w, h) == Way.NONE);
        check("down is nothing, however far or fast", Swipe.end(0, 900, 0, 9000, w, h) == Way.NONE);
        check("down and a bit sideways is nothing", Swipe.end(-200, 900, -9000, 9000, w, h) == Way.NONE);
        // flicks
        check("short flick left", Swipe.end(-80, 5, -1500, 0, w, h) == Way.LEFT);
        check("short flick up", Swipe.end(5, -100, 0, -2500, w, h) == Way.UP);
        check("a twitch is no flick", Swipe.end(-40, 0, -5000, 0, w, h) == Way.NONE);
        check("slow and short springs back", Swipe.end(-150, 0, -600, 0, w, h) == Way.NONE);
        check("dragged left, thrown back to the right: nothing", Swipe.end(-400, 0, 2500, 0, w, h) == Way.NONE);
        check("dragged right, thrown back to the left: nothing", Swipe.end(400, 0, -2500, 0, w, h) == Way.NONE);
        check("pulled up, thrown back down: nothing", Swipe.end(0, -500, 0, 4000, w, h) == Way.NONE);
        check("never the other way because of speed", Swipe.end(-80, 0, 5000, 0, w, h) == Way.NONE);
        // the way that moved most decides
        check("more left than up", Swipe.end(-400, -390, 0, 0, w, h) == Way.LEFT);
        check("more up than left", Swipe.end(-390, -400, 0, 0, w, h) == Way.UP);
        // while it follows
        check("no lean without a move", Swipe.leaning(0, 0) == Way.NONE);
        check("lean left", Swipe.leaning(-3, 1) == Way.LEFT);
        check("no word when it goes down", Swipe.leaning(1, 30) == Way.NONE && Swipe.progress(1, 30, w, h) == 0);
        check("progress grows to 1 where letting go counts", Math.abs(Swipe.progress(-125, 0, w, h) - 0.5f) < 1e-4 && Swipe.progress(-250, 0, w, h) == 1f && Swipe.progress(-900, 0, w, h) == 1f);
        check("progress up", Math.abs(Swipe.progress(0, -150, w, h) - 0.5f) < 1e-4);
        for (int dx = -600; dx <= 600; dx += 50) for (int dy = -600; dy <= 600; dy += 50) {
            Way end = Swipe.end(dx, dy, 0, 0, w, h);
            check("slow: it counts exactly when the card says so " + dx + "," + dy, (end != Way.NONE) == (Swipe.progress(dx, dy, w, h) >= 1f));
            check("and goes the way it leans", end == Way.NONE || end == Swipe.leaning(dx, dy));
        }
        check("a card without a size", Swipe.end(-300, 0, 0, 0, 0, 0) == Way.NONE);
        System.out.println(bad == 0 ? "SwipeTest: all " + n + " checks passed" : "SwipeTest: " + bad + " of " + n + " failed");
        if (bad > 0) System.exit(1);
    }
}
