package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.widget.Toast;

import com.storageplanner.core.AppItem;
import com.storageplanner.core.AppPlan;
import com.storageplanner.core.Report;
import com.storageplanner.core.Streaming;

/**
 * Space inside other apps, which this app cannot remove itself: all app caches at once (Android's own "clear app
 * caches" screen, Android 11+, for apps with all-files access; you confirm in Android's dialog), and offline downloads
 * in video and music apps (only the app itself can delete them: open it, or its Android settings).
 */
final class AppSpace {
    private AppSpace() {}

    static final int REQ_CLEAR_CACHES = 4730;

    /** Android's screen that clears every app's cache; before Android 11, the installed apps, to clear one by one. */
    static void clearAllCaches(MainActivity a) {
        if (TestMode.on()) { a.toast("Off in test mode: this would clear your real apps' caches."); return; }
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
            try {
                a.startActivityForResult(new Intent(StorageManager.ACTION_CLEAR_APP_CACHE), REQ_CLEAR_CACHES);
                return;
            } catch (Throwable t) {
                LabLog.line(a, "clear app caches: " + t);
            }
        }
        Toast.makeText(a, "This phone can't clear all caches at once. Tap each app, then Storage > Clear cache.", Toast.LENGTH_LONG).show();
        a.push(ListScreen.apps(a));
    }

    /** Android's answer to {@link #clearAllCaches}. */
    static void onClearResult(MainActivity a, boolean ok) {
        LabLog.line(a, "clear app caches: " + (ok ? "done" : "not done"));
        Toast.makeText(a, ok ? "App caches cleared. Analyse again to see the new numbers." : "App caches were not cleared.",
                Toast.LENGTH_LONG).show();
    }

    /** {count, bytes} of the installed apps the plan uninstalls or archives; the ones you keep are left out. */
    static long[] unusedApps() {
        if (Session.ub == null || !Session.appStats) return new long[]{0, 0};
        return AppPlan.unused(Session.ub.units, Session.kept, Session.accepted);
    }

    /** Opens the app (its downloads are inside it); falls back to its Android settings page. */
    static void openApp(MainActivity a, AppItem app) {
        try {
            Intent i = a.getPackageManager().getLaunchIntentForPackage(app.pkg);
            if (i != null) { a.startActivity(i); return; }
        } catch (Throwable ignored) {}
        MediaOpen.appSettings(a, app.pkg);
    }

    /** What to do about one app's offline downloads, with buttons to open the app or its settings. */
    static void downloadsDialog(final MainActivity a, final AppItem app) {
        String where = Streaming.where(app.pkg);
        String msg = "About " + Report.size(app.dataBytes) + " of " + app.label + "'s data is probably offline downloads.\n\n"
                + "Android lets only " + app.label + " delete them. Open it" + (where != null ? ", go to " + where + "," : "")
                + " and delete what you have watched or no longer need.\n\n"
                + "Clear data in Android settings also removes them, but signs you out and resets the app.";
        new AlertDialog.Builder(a).setTitle(app.label + " downloads").setMessage(msg)
                .setPositiveButton("Open " + app.label, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { openApp(a, app); }
                })
                .setNeutralButton("App settings", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { MediaOpen.appSettings(a, app.pkg); }
                })
                .setNegativeButton("Cancel", null).show();
    }
}
