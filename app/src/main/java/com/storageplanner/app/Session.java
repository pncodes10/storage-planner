package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.storageplanner.core.AppItem;
import com.storageplanner.core.Categories;
import com.storageplanner.core.Estimates;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.PictureIndex;
import com.storageplanner.core.Scanner;
import com.storageplanner.core.Unit;
import com.storageplanner.core.UnitBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** In-memory results of the last analysis + the user's review decisions (persisted). */
public final class Session {
    private Session() {}

    public static Scanner.Result result;
    public static UnitBuilder ub;
    public static Estimates est;
    public static boolean appStats;
    public static int sdk;
    /** Units you keep (installed apps; for files, decisions made before 3.0's plan, which still count) */
    public static final Set<String> kept = new HashSet<String>();
    /** unit id -> technique you approved (the same) */
    public static final Map<String, String> accepted = new HashMap<String, String>();

    public static Map<String, Long> breakdown = new HashMap<String, Long>();
    public static final Map<String, Unit> unitById = new HashMap<String, Unit>();
    public static final Map<String, FileItem> fileByRel = new HashMap<String, FileItem>();
    /** keeper rel -> files flagged as its copies (duplicates, burst extras, Sent copies) */
    public static final Map<String, List<String>> copiesOf = new HashMap<String, List<String>>();

    private static com.storageplanner.core.Tags.Context tagContext;

    /** Search over the tags of the analysed pictures; built on a thread after set(), null until it is ready and after clear(). */
    public static volatile PictureIndex index;
    private static int indexGeneration;
    private static boolean indexBuilding;

    /** True while the search index of the newest results is being built. */
    public static boolean indexBuilding() { return indexBuilding; }

    /**
     * Builds the search index of the current results on a thread (the tags are the ones the analysis already stored; nothing
     * is measured). A newer set() or clear() makes an older build's answer unwanted. Main thread.
     */
    private static void startIndex() {
        final int gen = ++indexGeneration;
        index = null;
        if (result == null || ub == null) { indexBuilding = false; return; }
        indexBuilding = true;
        final List<FileItem> files = new ArrayList<FileItem>(result.files);
        final UnitBuilder.Detections det = ub.det;
        new Thread(new Runnable() {
            public void run() {
                PictureIndex built = null;
                try {
                    built = PictureIndex.build(files, flagsFor(det));
                    MirageGroupsAssets.logUnknown();
                } catch (Throwable t) { android.util.Log.w("StoragePlanner", "search index failed: " + t); }
                final PictureIndex fin = built;
                AnalysisState.UI.post(new Runnable() {
                    public void run() {
                        if (gen != indexGeneration) return;                  // newer results arrived meanwhile
                        index = fin; indexBuilding = false;
                        if (fin != null) android.util.Log.i("StoragePlanner", "Search index: " + fin);
                        MainActivity.planChanged();
                    }
                });
            }
        }, "search-index").start();
    }

    /** The plan flags the search index keeps for a picture (duplicate, blurry, ...). */
    private static PictureIndex.Flags flagsFor(final UnitBuilder.Detections det) {
        final Set<String> blurry = new HashSet<String>(det.blurry);
        return new PictureIndex.Flags() {
            public void flags(FileItem f, java.util.Collection<String> out) {
                if (det.duplicateOf.containsKey(f.rel)) out.add("duplicate");
                if (det.burstExtraOf.containsKey(f.rel)) out.add("burst_extra");
                if (det.sentCopyOf.containsKey(f.rel)) out.add("sent_copy");
                if (blurry.contains(f.rel)) out.add("blurry");
                if (com.storageplanner.core.PhotoCategory.isScreenshot(f)) out.add("screenshot");
                if (Boolean.TRUE.equals(f.favourite)) out.add("favourite");
                if (f.code != null) out.add("code");
            }
        };
    }

    /** The same flags for a picture looked at on its own (the tags panel); null when there are no results. */
    static PictureIndex.Flags flags() { return ub == null ? null : flagsFor(ub.det); }

    /** What the file tags need from the whole scan; built on first use, dropped when results change. */
    public static com.storageplanner.core.Tags.Context tags() {
        if (tagContext == null && result != null && ub != null) tagContext = com.storageplanner.core.Tags.context(result, ub.det);
        return tagContext;
    }

    /** No results any more (an analysis was thrown away). Main thread. */
    public static void clear() {
        result = null; ub = null; est = null; tagContext = null;
        indexGeneration++; index = null; indexBuilding = false;
        unitById.clear(); fileByRel.clear(); copiesOf.clear();
        breakdown = new HashMap<String, Long>();
    }

    public static boolean hasResults() { return result != null && ub != null; }

    public static void set(Scanner.Result r, UnitBuilder b, Estimates e, boolean stats, int sdkInt) {
        result = r; ub = b; est = e; appStats = stats; sdk = sdkInt;
        tagContext = null;
        unitById.clear(); fileByRel.clear(); copiesOf.clear();
        for (Unit u : b.units) unitById.put(u.id, u);
        for (FileItem f : r.files) fileByRel.put(f.rel, f);
        link(b.det.duplicateOf); link(b.det.burstExtraOf); link(b.det.sentCopyOf);
        breakdown = Categories.breakdown(r);
        startIndex();
    }

    private static boolean rebuilding, rebuildAgain;
    private static final List<Runnable> rebuildWaiters = new ArrayList<Runnable>();

    /**
     * The rules changed: builds the units again from the scan result already in memory (no new scan), keeps your decisions, and
     * plans again. The work runs on a thread; {@code done} (may be null) runs on the main thread
     * after the new plan is in Session. Asking again while it runs makes it run once more afterwards with the newest rules.
     * Call on the main thread.
     */
    public static void rebuild(Context c, Runnable done) {
        final Context app = c.getApplicationContext();
        if (done != null) rebuildWaiters.add(done);
        if (result == null || est == null || ub == null) { finishRebuild(); return; }
        if (rebuilding) { rebuildAgain = true; return; }
        rebuilding = true; rebuildAgain = false;
        final Scanner.Result r = result; final Estimates e = est; final int sd = sdk;
        final com.storageplanner.core.RuleSet rules = RulesStore.get(app);
        final int v = RulesStore.version();
        new Thread(new Runnable() {
            public void run() {
                UnitBuilder b = null;
                try { b = new UnitBuilder(r, e, sd, rules); } catch (Throwable t) { b = null; }
                final UnitBuilder fb = b;
                AnalysisState.UI.post(new Runnable() {
                    public void run() {
                        rebuilding = false;
                        if (fb != null && result == r) set(r, fb, e, appStats, sdk);      // not if a newer scan arrived meanwhile
                        if (rebuildAgain || RulesStore.version() != v) { rebuildAgain = false; rebuild(app, null); }
                        else finishRebuild();
                    }
                });
            }
        }, "rebuild-plan").start();
    }

    /** True while rebuild() is working. */
    public static boolean rebuilding() { return rebuilding; }

    private static void finishRebuild() {
        List<Runnable> w = new ArrayList<Runnable>(rebuildWaiters);
        rebuildWaiters.clear();
        for (Runnable r : w) r.run();
        MainActivity.planChanged();
    }

    private static void link(Map<String, String> m) {
        for (Map.Entry<String, String> e : m.entrySet()) {
            List<String> l = copiesOf.get(e.getValue());
            if (l == null) { l = new ArrayList<String>(); copiesOf.put(e.getValue(), l); }
            l.add(e.getKey());
        }
    }

    // ---------------- review decisions, remembered across scans (by path / package); changed through PlanStore
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("review", Context.MODE_PRIVATE); }

    public static void loadKept(Context c) {
        kept.clear();
        kept.addAll(prefs(c).getStringSet("kept", new HashSet<String>()));
        accepted.clear();
        for (String e : prefs(c).getStringSet("accepted", new HashSet<String>())) {
            int i = e.indexOf('\t');
            if (i > 0) accepted.put(e.substring(0, i), e.substring(i + 1));
        }
    }

    static void saveDecisions(Context c) {
        Set<String> acc = new HashSet<String>();
        for (Map.Entry<String, String> e : accepted.entrySet()) acc.add(e.getKey() + "\t" + e.getValue());
        prefs(c).edit().putStringSet("kept", new HashSet<String>(kept)).putStringSet("accepted", acc).apply();
    }

    /**
     * What the final plan does with a picture: "deleted" (delete), "compressed", "kept" (you chose keep), "planned" (the
     * rules plan something, nothing chosen) or null (nothing planned). The same answer as the Review plan sections give.
     */
    public static String pictureState(Context c, FileItem f) {
        com.storageplanner.core.FinalPlan.Entry e = PlanStore.entry(c, f.rel);
        if (e == null) return null;
        boolean chosen = e.chosen;                       // you set it (or kept / approved it earlier)
        if (com.storageplanner.core.FinalPlan.DELETE.equals(e.action)) return chosen ? "deleted" : "planned";
        if (com.storageplanner.core.FinalPlan.COMPRESS.equals(e.action)) return chosen ? "compressed" : "planned";
        return chosen ? "kept" : null;
    }

    public static Unit appUnit(AppItem a) { return unitById.get("app:" + a.pkg); }
    public static Unit cacheUnit(AppItem a) { return unitById.get("cache:" + a.pkg); }


}
