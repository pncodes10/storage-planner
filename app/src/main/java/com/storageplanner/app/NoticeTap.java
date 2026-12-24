package com.storageplanner.app;

import android.content.Context;
import android.content.Intent;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Notices;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Delete in a daily notification (or a tap on it): opens the clean-up's question for exactly the files it showed. The intent
 * only names the notification, never a file: what it offered comes from the app's own notes, so another app's intent can at
 * most bring up that question. Everything is looked at again first (still the same file, still suggested for the same reason,
 * nothing in it to protect); the last check on the phone is the question's own (CleanupRun.prepareAsk). Main thread.
 */
final class NoticeTap {
    private NoticeTap() {}

    private static String kind;
    private static long at;
    private static int tries;

    /** Takes the notification out of the intent that opened the app, once: not when the app is opened again from the recent apps. */
    static void take(MainActivity a, Intent i) {
        if (i == null || i.getStringExtra(NoticeStore.EXTRA_KIND) == null) return;
        String k = i.getStringExtra(NoticeStore.EXTRA_KIND);
        long t = i.getLongExtra(NoticeStore.EXTRA_AT, 0);
        i.removeExtra(NoticeStore.EXTRA_KIND);
        if ((i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        kind = k; at = t; tries = 0;
        go(a);
    }

    /** Goes on with a tap that waits, if there is one; called again when the saved plan is loaded. */
    static void go(final MainActivity a) {
        if (kind == null || a != MainActivity.current) return;
        if (ResultFiles.loading) return;                                              // MainActivity.onResultsLoaded comes back here
        if (Notices.RESUME.equals(kind)) {
            kind = null;
            if (AnalysisState.running) a.showProgress();
            else if (!NoticeStore.isResume(a, at) || AnalysisRunner.paused(a) == null) a.toast("Nothing is left to resume.");
            else a.carryOn();
            return;
        }
        if (CleanupRun.busy()) {                                                      // perhaps the question for this very notification
            kind = null;
            if (!a.showing(CleaningScreen.class)) a.push(new CleaningScreen(a));
            return;
        }
        final Notices.Notice n = NoticeStore.get(a).find(kind, at);
        if (n == null) { over(a, null, "This notification is out of date. Your plan has the files it suggests now."); return; }
        if (AnalysisState.running) { pause(a); return; }
        if (!Session.hasResults()) { over(a, n.kind, "The saved plan could not be read, so nothing was changed. Analyse again."); return; }
        if (Session.rebuilding() || !PlanStore.ready(a)) {                            // the model's answers are a moment behind
            if (tries++ > 100) { over(a, null, "The plan is still being made. Tap the notification again in a moment."); return; }
            AnalysisState.UI.postDelayed(new Runnable() { public void run() { go(a); } }, 150);
            return;
        }
        kind = null;
        if (Notices.SHOTS.equals(n.kind)) NewShots.join(a, new Runnable() { public void run() { check(n); } });
        else check(n);
    }

    /** A clean-up and an analysis don't go together: offers to pause it, and goes on when it has stopped. */
    private static void pause(final MainActivity a) {
        final String k = kind; final long t = at;
        kind = null;
        new android.app.AlertDialog.Builder(a).setTitle("Pause the analysis?")
                .setMessage("Files can only be moved while no analysis runs. What it has done is kept, and you can resume it afterwards.")
                .setNegativeButton("Not now", null)
                .setPositiveButton("Pause it", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                    if (AnalysisState.running) AnalysisState.cancelled = true;
                    kind = k; at = t; tries = 0;
                    paused(System.currentTimeMillis() + 5 * 60000L);
                } }).show();
    }

    private static void paused(final long end) {
        MainActivity a = MainActivity.current;
        if (kind == null || a == null) return;
        if (!AnalysisState.running) { go(a); return; }
        if (System.currentTimeMillis() > end) { over(a, null, "The analysis is still busy. Tap the notification again when it has paused."); return; }
        AnalysisState.UI.postDelayed(new Runnable() { public void run() { paused(end); } }, 300);
    }

    private static void over(MainActivity a, String drop, String why) {
        kind = null;
        if (drop != null) NoticeStore.drop(a, drop);
        a.toast(why);
    }

    /** Asks the gallery again off the main thread, then checks each file. */
    static void check(final Notices.Notice n) {
        final Context c = MainActivity.current == null ? null : MainActivity.current.getApplicationContext();
        if (c == null) return;
        new Thread(new Runnable() { public void run() {
            final Set<String> fav = new AndroidPlatform(c).favourites();
            AnalysisState.UI.post(new Runnable() { public void run() { ask(n, fav, 0); } });
        } }, "notice-check").start();
    }

    private static void ask(final Notices.Notice n, final Set<String> fav, final int tries) {
        final MainActivity a = MainActivity.current;
        if (a == null || CleanupRun.busy() || AnalysisState.running) return;
        if ((Session.rebuilding() || !PlanStore.ready(a)) && tries < 100) {            // new shots have just joined the plan
            AnalysisState.UI.postDelayed(new Runnable() { public void run() { ask(n, fav, tries + 1); } }, 150);
            return;
        }
        List<FinalPlan.Entry> go = new ArrayList<FinalPlan.Entry>();
        Map<String, Integer> out = new java.util.LinkedHashMap<String, Integer>();
        boolean later = Notices.LATER.equals(n.kind);
        for (Notices.Item i : n.items) {
            FinalPlan.Entry e = PlanStore.entry(a, i.rel);
            String why = e == null ? "no longer in your plan" : !i.same(e.file) ? "changed since the notification"
                    : later ? null : !Notices.suggested(e) || !i.same(e) ? "your plan says something else for it now" : null;
            if (why == null) why = Notices.refuse(e.file, fav == null ? null : (Boolean) fav.contains(e.file.abs));
            if (why == null) { go.add(later ? FinalPlan.as(e, FinalPlan.DELETE) : e); continue; }
            Integer k = out.get(why);
            out.put(why, k == null ? 1 : k + 1);
        }
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> o : out.entrySet())
            b.append(b.length() == 0 ? "" : "\n").append(n.items.size() == 1 ? n.items.get(0).name() : com.storageplanner.core.Piles.count(o.getValue(), "file")).append(": ").append(o.getKey()).append('.');
        if (go.isEmpty()) {
            NoticeStore.drop(a, n.kind);
            new android.app.AlertDialog.Builder(a).setTitle("Nothing to delete").setMessage(b).setPositiveButton("OK", null).show();
            return;
        }
        if (b.length() > 0) a.toast("Left out: " + b);
        CleanupRun.startNotice(a, n, go);
    }
}
