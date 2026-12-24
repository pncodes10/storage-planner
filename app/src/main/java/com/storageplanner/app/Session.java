package com.storageplanner.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.storageplanner.core.AppItem;
import com.storageplanner.core.Categories;
import com.storageplanner.core.Estimates;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Option;
import com.storageplanner.core.PictureIndex;
import com.storageplanner.core.Planner;
import com.storageplanner.core.Report;
import com.storageplanner.core.Review;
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

    public static final int MODE_TARGET = 0, MODE_SAFE = 1;

    public static Scanner.Result result;
    public static UnitBuilder ub;
    public static Estimates est;
    public static long targetUsed;
    public static boolean appStats;
    public static int sdk;
    public static int mode = MODE_TARGET;
    public static final Set<String> kept = new HashSet<String>();
    /** unit id -> technique the user accepted (swiped right); locked into every plan */
    public static final Map<String, String> accepted = new HashMap<String, String>();

    public static Planner.Plan plan, safe;
    public static Map<String, List<Unit>> candidates = new HashMap<String, List<Unit>>();
    public static Map<String, Long> breakdown = new HashMap<String, Long>();
    public static final Map<String, Unit> unitById = new HashMap<String, Unit>();
    public static final Map<String, FileItem> fileByRel = new HashMap<String, FileItem>();
    /** keeper rel -> files flagged as its copies (duplicates, burst extras, Sent copies) */
    public static final Map<String, List<String>> copiesOf = new HashMap<String, List<String>>();

    /** Sorted pictures by category, newest first. */
    public static final Map<String, List<FileItem>> pictures = new HashMap<String, List<FileItem>>();
    /** Pictures that are worth reading but were not read yet (time limit), and whether sorting ran at all. */
    public static int picturesPending, picturesSorted;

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
        result = null; ub = null; est = null; plan = null; safe = null; tagContext = null;
        indexGeneration++; index = null; indexBuilding = false;
        unitById.clear(); fileByRel.clear(); copiesOf.clear(); pictures.clear();
        candidates = new HashMap<String, List<Unit>>(); breakdown = new HashMap<String, Long>();
    }

    public static boolean hasResults() { return result != null && ub != null && plan != null; }
    public static long used() { return result.total - result.free; }

    public static void set(Scanner.Result r, UnitBuilder b, Estimates e, long target, boolean stats, int sdkInt) {
        result = r; ub = b; est = e; targetUsed = target; appStats = stats; sdk = sdkInt;
        tagContext = null;
        unitById.clear(); fileByRel.clear(); copiesOf.clear();
        for (Unit u : b.units) unitById.put(u.id, u);
        for (FileItem f : r.files) fileByRel.put(f.rel, f);
        link(b.det.duplicateOf); link(b.det.burstExtraOf); link(b.det.sentCopyOf);
        candidates = Review.candidates(b.units);
        pictures.clear(); picturesPending = 0; picturesSorted = 0;
        for (FileItem f : r.files) {
            if (f.category == null) continue;
            picturesSorted++;
            if (f.textPending) picturesPending++;
            List<FileItem> l = pictures.get(f.category);
            if (l == null) { l = new ArrayList<FileItem>(); pictures.put(f.category, l); }
            l.add(f);
        }
        for (List<FileItem> l : pictures.values())
            java.util.Collections.sort(l, new java.util.Comparator<FileItem>() {
                public int compare(FileItem x, FileItem y) { return Long.compare(y.mtime, x.mtime); }
            });
        breakdown = Categories.breakdown(r);
        replan();
        startIndex();
    }

    private static boolean rebuilding, rebuildAgain;
    private static final List<Runnable> rebuildWaiters = new ArrayList<Runnable>();

    /**
     * The rules changed: builds the units again from the scan result already in memory (no new scan), keeps the kept and
     * accepted decisions, and plans again. The work runs on a thread; {@code done} (may be null) runs on the main thread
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
                        if (fb != null && result == r) set(r, fb, e, targetUsed, appStats, sdk);      // not if a newer scan arrived meanwhile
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

    public static void replan() {
        if (ub == null) return;
        long need = Math.max(0, used() - targetUsed);
        safe = Review.planWithDecisions(ub.units, kept, accepted, need, MODE_SAFE);
        plan = mode == MODE_SAFE ? safe : Review.planWithDecisions(ub.units, kept, accepted, need, MODE_TARGET);
    }

    // ---------------- review decisions, remembered across scans (by path / package)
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

    private static void saveDecisions(Context c) {
        Set<String> acc = new HashSet<String>();
        for (Map.Entry<String, String> e : accepted.entrySet()) acc.add(e.getKey() + "\t" + e.getValue());
        prefs(c).edit().putStringSet("kept", new HashSet<String>(kept)).putStringSet("accepted", acc).apply();
    }

    /** Keep = leave out of every plan (also cancels an earlier accept). */
    public static void setKept(Context c, List<Unit> units, boolean keep) {
        for (Unit u : units) { if (keep) { kept.add(u.id); accepted.remove(u.id); } else kept.remove(u.id); }
        saveDecisions(c);
        replan();
    }

    /** Accept = lock this item's planned action into the plan (also cancels an earlier keep). */
    public static void setAccepted(Context c, Unit u, String technique) {
        if (technique == null) accepted.remove(u.id);
        else { accepted.put(u.id, technique); kept.remove(u.id); }
        saveDecisions(c);
        replan();
    }

    /** Clears any decision on these units (used by Undo). */
    public static void clearDecision(Context c, List<Unit> units) {
        for (Unit u : units) { kept.remove(u.id); accepted.remove(u.id); }
        saveDecisions(c);
        replan();
    }

    /** Several decisions at once, with one save and one replan (a group of photos decided together). */
    public static void decide(Context c, java.util.Collection<Unit> keep, Map<Unit, String> accept, java.util.Collection<Unit> clear) {
        for (Unit u : clear) { kept.remove(u.id); accepted.remove(u.id); }
        for (Unit u : keep) { kept.add(u.id); accepted.remove(u.id); }
        for (Map.Entry<Unit, String> e : accept.entrySet()) { accepted.put(e.getKey().id, e.getValue()); kept.remove(e.getKey().id); }
        saveDecisions(c);
        replan();
    }

    /** {kept ? "kept" : null, accepted technique or null}: what Undo restores. */
    public static String[] state(Unit u) { return new String[]{kept.contains(u.id) ? "kept" : null, accepted.get(u.id)}; }

    /** Puts units back to earlier states (from state()), with one save and one replan. */
    public static void restore(Context c, Map<Unit, String[]> before) {
        for (Map.Entry<Unit, String[]> e : before.entrySet()) {
            String id = e.getKey().id;
            kept.remove(id); accepted.remove(id);
            if (e.getValue()[0] != null) kept.add(id);
            if (e.getValue()[1] != null) accepted.put(id, e.getValue()[1]);
        }
        saveDecisions(c);
        replan();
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

    /**
     * The user approved this unit and the approval still means something: the option it names still exists (a rule can be
     * switched off or changed later; the approval then stays saved, is ignored by the plan, and comes back if the option does).
     */
    public static boolean isAccepted(Unit u) {
        String t = accepted.get(u.id);
        return t != null && !kept.contains(u.id) && Review.optionFor(u, t) != null;
    }

    public static int acceptedInResults() {
        int n = 0;
        for (String id : accepted.keySet()) { Unit u = unitById.get(id); if (u != null && isAccepted(u)) n++; }
        return n;
    }

    /** Planned items with no decision yet, in review order: needs-confirmation first, then larger first. */
    public static List<Unit> undecided(String technique) {
        List<Unit> out = new ArrayList<Unit>();
        for (Map.Entry<Unit, Option> e : plan.chosen.entrySet()) {
            Unit u = e.getKey();
            if (kept.contains(u.id) || isAccepted(u)) continue;
            if (technique != null && !e.getValue().technique.equals(technique)) continue;
            out.add(u);
        }
        java.util.Collections.sort(out, new java.util.Comparator<Unit>() {
            public int compare(Unit x, Unit y) {
                Option a = plan.chosen.get(x), b = plan.chosen.get(y);
                if (a.risk != b.risk) return b.risk - a.risk;
                return Long.compare(b.saved, a.saved);
            }
        });
        return out;
    }

    public static int keptInResults() {
        int n = 0;
        for (String id : kept) if (unitById.containsKey(id)) n++;
        return n;
    }

    public static Unit appUnit(AppItem a) { return unitById.get("app:" + a.pkg); }
    public static Unit cacheUnit(AppItem a) { return unitById.get("cache:" + a.pkg); }

    public static Report.Context reportContext() {
        Report.Context c = new Report.Context();
        c.total = result.total; c.free = result.free; c.used = used(); c.targetUsed = targetUsed; c.est = est; c.det = ub.det;
        c.files = result.files.size(); c.unreadableDirs = result.unreadableDirs; c.sdk = sdk; c.now = result.now;
        return c;
    }
}
