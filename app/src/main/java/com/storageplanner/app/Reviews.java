package com.storageplanner.app;

import android.content.Context;

import com.storageplanner.core.AppPlan;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.ReviewMarks;
import com.storageplanner.core.ReviewPlan;
import com.storageplanner.core.Unit;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Reviewed" in the review flow (core/ReviewMarks): a file counts as reviewed when you looked at it (its tile stayed on
 * screen, its card was shown) or chose its action yourself, and only for the action it had then. Installed apps have
 * marks of their own, by unit id. Finalizing acts on reviewed items only. Kept in files/marks.tsv, also over a
 * new analysis: a mark stops counting by itself when the file or what is planned for it is another one. Main thread;
 * written a moment after the last change on the writer thread.
 */
final class Reviews {
    private Reviews() {}

    private static final String FILE = "marks.tsv";
    /** What 4.6.1 kept: paths looked at, and "pile TAB path". Only read, never changed. */
    private static final String OLD_SEEN = "seen.txt", OLD_REVIEWED = "reviewed.txt";

    private static ReviewMarks marks;
    private static Runnable pending;

    private static ReviewMarks stored(Context c) {
        if (marks == null) marks = ReviewMarks.fromText(PlanStore.readAtomic(new File(c.getFilesDir(), FILE)));
        return marks;
    }

    /** The marks; those of 4.6.1 are taken over the first time there is a plan to read them against. */
    private static ReviewMarks marks(Context c) {
        ReviewMarks m = stored(c);
        if (m.oldTaken || !Session.hasResults()) return m;
        List<FinalPlan.Entry> plan = PlanStore.entries(c);
        if (plan.isEmpty()) return m;
        int again = m.takeOld(plan, lines(c, OLD_SEEN), lines(c, OLD_REVIEWED));
        if (again > 0) c.getSharedPreferences("ui", 0).edit().putInt("review_again", again).apply();
        android.util.Log.i("StoragePlanner", "Reviewed marks of an earlier version: " + m.size() + " still count, " + again + " deletes need a new look");
        save(c);
        return m;
    }

    private static Set<String> lines(Context c, String file) {
        return new HashSet<String>(Arrays.asList(PlanStore.readAtomic(new File(c.getFilesDir(), file)).split("\n")));
    }

    // ------------------------------------------------------------------ files
    /** Whether this file is reviewed, with the action it has now. */
    static boolean is(Context c, FinalPlan.Entry e) { return marks(c).counts(e); }

    /** The paths of the reviewed files among the planned ones (what ReviewPlan counts with); a day to delete a file on counts as a review. */
    static Set<String> set(Context c, List<FinalPlan.Entry> all) {
        ReviewMarks m = marks(c);
        Set<String> s = new HashSet<String>();
        for (FinalPlan.Entry e : all) if (ReviewPlan.planned(e) && (e.later != 0 || m.counts(e))) s.add(e.file.rel);
        return s;
    }

    /** You looked at these files as they are shown, or chose their action: they count as reviewed. */
    static void mark(Context c, Collection<FinalPlan.Entry> l) {
        ReviewMarks m = marks(c);
        boolean added = false;
        for (FinalPlan.Entry e : l) added |= m.mark(e);
        if (added) save(c);
    }

    /** You decided on these files on purpose, whether that changed anything or not (a swipe, a tap, a button): reviewed, and what the trained model may learn from (Dataset.learns). */
    static void decide(Context c, Collection<FinalPlan.Entry> l) {
        ReviewMarks m = marks(c);
        boolean added = false;
        for (FinalPlan.Entry e : l) added |= m.decide(e);
        if (added) save(c);
    }

    /** Whether you decided on it on purpose: your own choice, or a swipe that agreed. */
    static boolean decided(Context c, FinalPlan.Entry e) { return e.chosen || marks(c).decided(e); }

    /** Files whose marks did their work: an earlier look says nothing about them any more. */
    static void forget(Context c, Collection<String> rels) { marks(c).remove(rels); save(c); }

    static ReviewMarks some(Context c, Collection<String> rels) { return marks(c).some(rels); }

    static void restore(Context c, Collection<String> rels, ReviewMarks before) { marks(c).restore(rels, before); save(c); }

    /** A new analysis starts: the marks of 4.6.1 are taken over now or never, as they say nothing about a later plan. The others stay. */
    static void takeOver(Context c) {
        if (ResultFiles.loading || marks(c).oldTaken) return;
        stored(c).oldTaken = true;                                        // there was no plan to read them against
        save(c);
    }

    /** Start over: nothing is reviewed any more. */
    static void clear(Context c) { stored(c).clear(); save(c); }

    /** Copies of one photo or moment belong together: the path of the copy the plan keeps (null: a file on its own). */
    static ReviewPlan.Keyer keyer() {
        return new ReviewPlan.Keyer() { public String of(FinalPlan.Entry e) { return PlanStore.groupKey(e.file); } };
    }

    // ------------------------------------------------------------------ installed apps
    /** The app and cache units something is suggested for. */
    private static List<Unit> planned(Row r) {
        List<Unit> l = new ArrayList<Unit>();
        for (Unit u : r.units) if (AppPlan.planned(u)) l.add(u);
        return l;
    }

    /** Whether everything suggested for this app is reviewed; false when nothing is. */
    static boolean app(Context c, Row r) {
        List<Unit> l = planned(r);
        for (Unit u : l) if (!AppPlan.reviewed(u, Session.kept, Session.accepted, marks(c))) return false;
        return !l.isEmpty();
    }

    /** You saw this app in the list, or decided on it: its suggestions count as reviewed. True when that is new. */
    static boolean markApp(Context c, Row r) {
        boolean added = false;
        for (Unit u : planned(r)) added |= marks(c).mark(u, PlanStore.appOption(u));
        if (added) save(c);
        return added;
    }

    /** {reviewed, all} of the installed apps something is suggested for. */
    static int[] apps(Context c) {
        int n = 0, all = 0;
        if (Session.result != null) for (com.storageplanner.core.AppItem a : Session.result.apps) {
            Row r = Row.forApp(a);
            if (!r.flagged()) continue;
            all++;
            if (app(c, r)) n++;
        }
        return new int[]{n, all};
    }

    /** {count, bytes} of the apps you reviewed that the plan uninstalls or archives. */
    static long[] unusedApps(Context c) {
        if (Session.ub == null || !Session.appStats) return new long[]{0, 0};
        return AppPlan.unused(Session.ub.units, Session.kept, Session.accepted, marks(c));
    }

    // ------------------------------------------------------------------ the note after the update from 4.6.1
    /** Tells once why fewer files count as reviewed than before the update; null when there is nothing to tell. */
    static String note(Context c) {
        marks(c);
        int n = c.getSharedPreferences("ui", 0).getInt("review_again", 0);
        return n <= 0 ? null : com.storageplanner.core.Piles.count(n, "file") + " you reviewed for deletion " + (n == 1 ? "needs" : "need")
                + " one more look. From this version, a review counts only for exactly what was shown. Your choices are unchanged.";
    }

    static void dismissNote(Context c) { c.getSharedPreferences("ui", 0).edit().remove("review_again").apply(); }

    // ------------------------------------------------------------------ file
    private static void save(final Context ctx) {
        PlanStore.changes++;
        if (pending != null) return;                    // a save is coming and takes these marks along
        final File f = new File(ctx.getFilesDir(), FILE);
        pending = new Runnable() {
            public void run() {
                pending = null;
                final String text = marks.toText();
                Saver.run(new Runnable() { public void run() { PlanStore.writeAtomic(f, text); } });
            }
        };
        AnalysisState.UI.postDelayed(pending, 800);
    }

    /** Hands the marks that wait for their delay to the writer now (the app goes to the background, or restarts). */
    static void flush() {
        if (pending == null) return;
        AnalysisState.UI.removeCallbacks(pending);
        pending.run();
    }
}
