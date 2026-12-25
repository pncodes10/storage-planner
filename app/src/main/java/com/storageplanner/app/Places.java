package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.storageplanner.core.Place;

/**
 * Where you left each section (its grid, its cards) and the Installed apps, kept on the phone also when the app is closed
 * (core/Place). Until you start over; there is no time limit.
 */
final class Places {
    private Places() {}

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("places", 0); }

    static Place get(Context c, String list) { return Place.fromText(p(c).getString(list, null)); }

    /** null: it was left at its top. */
    static void set(Context c, String list, Place at) {
        if (at == null) p(c).edit().remove(list).apply(); else p(c).edit().putString(list, at.toText()).apply();
    }

    /** Start over. */
    static void clear(Context c) { p(c).edit().clear().apply(); }
}
