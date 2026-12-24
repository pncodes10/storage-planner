package com.storageplanner.app;

import android.content.Context;

import com.storageplanner.core.MirageGroups;

import java.util.List;

/**
 * Loads the word -> concept -> group table that ships in the APK (assets/mirage/mirage_groups.tsv, see core/MirageGroups and
 * tools/mirage-groups) and installs it for the search, the tags panel and the trained model's tags. Reading it takes a few milliseconds.
 * Names Mirage said that the table has no group for are written to the Algorithm Lab's log (on the phone only; nothing is sent).
 */
final class MirageGroupsAssets {
    private MirageGroupsAssets() {}

    private static Context app;
    private static boolean loaded;

    /** Installs the table once (safe to call again). */
    static synchronized void ensure(Context c) {
        if (loaded) return;
        app = c.getApplicationContext();
        try {
            MirageGroups g = MirageGroups.load(app.getAssets().open("mirage/mirage_groups.tsv"));
            MirageGroups.install(g);
            loaded = true;
            android.util.Log.i("StoragePlanner", "Mirage groups: " + g.size() + " words");
        } catch (Throwable t) {
            android.util.Log.w("StoragePlanner", "Mirage groups table not loaded: " + t);       // names then keep only their own words
        }
    }

    /** Writes the names seen so far without a group to the Lab log, once each (a list for the next table update). */
    static void logUnknown() {
        Context c = app;
        if (c == null) return;
        List<String> u = MirageGroups.takeUnknown();
        if (u.isEmpty()) return;
        StringBuilder b = new StringBuilder();
        for (String w : u) { if (b.length() > 0) b.append("; "); b.append(w); }
        LabLog.line(c, "Mirage names without a group (" + u.size() + "): " + b);
    }
}
