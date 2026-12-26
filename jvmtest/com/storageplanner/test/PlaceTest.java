package com.storageplanner.test;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Place;
import com.storageplanner.core.SortOrder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Where a list opens again: at the file you left it at, or the next one in its order; never at a number that means another file now. */
public final class PlaceTest {
    static int checks, fails;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }

    static SortOrder.Key key(String rel, long size, long date) {
        return SortOrder.key(FinalPlan.build(Collections.singletonList(new FileItem(rel, "/s/" + rel, size, date)), new java.util.HashMap<String, com.storageplanner.core.Unit>(), null, null, null));
    }

    public static void main(String[] args) {
        List<SortOrder.Key> keys = new ArrayList<SortOrder.Key>();
        for (int i = 0; i < 10; i++) keys.add(key("DCIM/" + i + ".jpg", 1000 - 100 * i, 50 + i));        // biggest first, and oldest first
        Place p = Place.at(SortOrder.SAVING, "DCIM/4.jpg", -37, keys.get(4));
        Place q = Place.fromText(p.toText());
        check("kept and read again: order, file, offset", q.order.equals(SortOrder.SAVING) && q.id.equals("DCIM/4.jpg") && q.top == -37 && !q.atEnd());
        check("its file is found in the order too", q.next(keys) == 4);

        List<SortOrder.Key> less = new ArrayList<SortOrder.Key>(keys);
        less.remove(4);
        check("the file is gone: the next one", q.next(less) == 4 && less.get(4) == keys.get(5));
        less = new ArrayList<SortOrder.Key>(keys.subList(3, 10));
        less.remove(1);
        check("many before it gone as well: still the next one", less.get(q.next(less)) == keys.get(5));
        check("nothing after it: the last one", q.next(keys.subList(0, 3)) == 2);
        check("an empty list", q.next(new ArrayList<SortOrder.Key>()) == -1);
        less = new ArrayList<SortOrder.Key>(keys);
        less.remove(4);
        less.add(0, key("Download/new.jpg", 5000, 99));
        check("new files before it move it along", less.get(q.next(less)) == keys.get(5));
        Place old = Place.fromText(Place.at(SortOrder.OLDEST, "DCIM/4.jpg", 0, keys.get(4)).toText());
        check("by date", old.next(keys.subList(5, 10)) == 0);

        check("a path may hold anything, a tab too", Place.fromText(Place.at(SortOrder.SAVING, "a\tb/c d.jpg", 3, keys.get(1)).toText()).id.equals("a\tb/c d.jpg"));
        Place end = Place.fromText(Place.end(SortOrder.NEWEST).toText());
        check("past the last card", end.atEnd() && end.order.equals(SortOrder.NEWEST));
        Place app = Place.fromText(Place.app(SortOrder.UNUSED, "com.example", 12, 7).toText());
        check("an app: by its package, else by its number, or the last one", app.id.equals("com.example") && app.top == 12 && app.next(20) == 7 && app.next(3) == 2 && app.next(0) == -1);
        check("nothing kept, or not readable: none", Place.fromText(null) == null && Place.fromText("") == null && Place.fromText("saving\tx\t0\t\t\t\ta") == null && Place.fromText("saving\t1") == null);

        System.out.println("PlaceTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) System.exit(1);
    }
}
