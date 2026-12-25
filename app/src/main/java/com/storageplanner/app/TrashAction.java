package com.storageplanner.app;

import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;

import com.storageplanner.core.BinCheck;
import com.storageplanner.core.FileItem;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Moves files to the phone's Recycle bin (Android's trash, Android 11+): the only place in the app that removes files.
 * It never deletes a file outright: trashed files stay in the bin for 30 days and can be put back (History, or the Files
 * app's bin), after which Android removes them.
 *
 * The app has asked its own question before this starts (CleanupRun.Ask): nothing here may count on Android asking.
 *
 * - Photos, videos and music: Android's trash request (MediaStore.createTrashRequest). Whether Android shows a dialog of its
 *   own for it depends on the phone: newer versions of its media component show none to an app with all-files access. It
 *   takes only items of those collections, by id: a general "files" item or a download makes Android refuse the whole
 *   request ("All requested items must be referenced by specific ID": 2.2.0 and 2.2.1).
 * - Other files (documents, downloads, leftovers, installers): Android has no trash request for them. They are marked as
 *   trashed in Android's media index (IS_TRASHED), which the all-files access allows: the same Recycle bin, the same 30
 *   days.
 * - A file Android does not list yet is scanned into its index first.
 *
 * The APK audit (tools/audit_apk.py) allows the trash request and changes to the media index from this class only;
 * delete and write requests stay forbidden everywhere.
 */
final class TrashAction {
    private TrashAction() {}

    static final int REQ = 4720;
    /** Files per Android request (one dialog each, on phones where Android shows one). */
    static final int BATCH = 500;

    /** What happened to the files, by path. */
    static final class Result {
        final Set<String> moved = new HashSet<String>(), notListed = new HashSet<String>(), no = new HashSet<String>();   // in the bin; Android does not know them; you said no to Android
        final Map<String, String> refused = new java.util.concurrent.ConcurrentHashMap<String, String>();                 // held back by the last check: why
        String error;                                                                                                     // what went wrong, in words
    }

    /** Main thread. batch: these are in the bin now, more may come; finished: all had their turn. */
    interface Done { void batch(java.util.Collection<String> moved); void finished(Result r); }

    private static final List<List<Uri>> queue = new ArrayList<List<Uri>>();
    private static final List<List<String>> queuePaths = new ArrayList<List<String>>();
    private static List<String> asking;
    private static final List<String> direct = new ArrayList<String>();       // other files, trashed in the index after your OK
    private static final Map<String, Uri> directUri = new LinkedHashMap<String, Uri>();
    private static Result result;
    private static Done done;
    /** The last check before each move (core/BinCheck); what it holds back goes to result.refused. */
    private static BinCheck check;
    static BinCheck.Phone phone(Context c) {
        final Context app = c.getApplicationContext();
        return new BinCheck.Phone() {
            public long[] stat(String abs) { File f = new File(abs); return f.isFile() ? new long[]{f.length(), f.lastModified()} : null; }
            public boolean installed(String pkg) {
                try { return app.getPackageManager().getApplicationInfo(pkg, 0) != null; } catch (Throwable t) { return false; }
            }
        };
    }
    static boolean enabled() { return true; }

    static boolean supported() { return enabled() && Build.VERSION.SDK_INT >= 30; }

    static String why() {
        return "Moving files to the Recycle bin needs Android 11 or newer. Your plan is saved; delete the files in your gallery or file manager.";
    }

    /**
     * After your yes: looks the files up (scanning those Android does not list yet), hands them to Android, then tells d what happened.
     * checks: one for each file; it is asked again right before each request, and a file that fails stays where it is.
     */
    static void start(final MainActivity a, List<FileItem> files, final List<BinCheck.Item> checks, final Done d) {
        result = new Result();
        if (!supported()) { a.toast(why()); d.finished(result); return; }
        for (FileItem f : files) if (!TestMode.allows(f.abs)) {              // test mode: only the test folder's files, or nothing at all
            result.error = "Test mode: " + f.name() + " is outside the test folder. Nothing was moved.";
            LabLog.line(a, result.error);
            d.finished(result);
            return;
        }
        queue.clear(); queuePaths.clear(); direct.clear(); directUri.clear();
        done = d;
        final List<String> paths = new ArrayList<String>();
        for (FileItem f : files) if (!paths.contains(f.abs)) paths.add(f.abs);
        final Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                check = new BinCheck(checks, phone(a));                       // which copies stay, for the whole clean-up
                List<String> go = new ArrayList<String>();
                for (String p : paths) if (allowed(p)) go.add(p);
                paths.retainAll(new HashSet<String>(go));
                final Map<String, Uri[]> found = resolve(app, paths);
                AnalysisState.UI.post(new Runnable() { public void run() { plan(a, paths, found); } });
            }
        }, "trash-lookup").start();
    }

    /** Asks the check; a file that must not go is noted with the reason. */
    private static boolean allowed(String path) {
        String why = check.refuse(path);
        if (why == null) return true;
        result.refused.put(path, why);
        return false;
    }

    /** Main thread: Android's request for the media, a batch at a time, then the other files. */
    private static void plan(MainActivity a, List<String> paths, Map<String, Uri[]> found) {
        List<Uri> batch = new ArrayList<Uri>();
        List<String> bp = new ArrayList<String>();
        for (String p : paths) {
            Uri[] u = found.get(p);
            if (u == null) { result.notListed.add(p); continue; }
            if (u[0] != null) {
                batch.add(u[0]); bp.add(p);
                if (batch.size() == BATCH) { queue.add(batch); queuePaths.add(bp); batch = new ArrayList<Uri>(); bp = new ArrayList<String>(); }
            } else { direct.add(p); directUri.put(p, u[1]); }
        }
        if (!batch.isEmpty()) { queue.add(batch); queuePaths.add(bp); }
        next(a);
    }

    private static void next(final MainActivity a) {
        if (!queue.isEmpty()) {
            final List<Uri> l = queue.remove(0);
            final List<String> paths = queuePaths.remove(0);
            new Thread(new Runnable() {                                       // an earlier dialog may have been open for long: check again
                public void run() {
                    final List<Uri> ok = new ArrayList<Uri>();
                    final List<String> okPaths = new ArrayList<String>();
                    for (int i = 0; i < l.size(); i++) if (allowed(paths.get(i))) { ok.add(l.get(i)); okPaths.add(paths.get(i)); }
                    AnalysisState.UI.post(new Runnable() { public void run() { ask(a, ok, okPaths); } });
                }
            }, "trash-check").start();
            return;
        }
        if (!direct.isEmpty()) { trashDirect(a); return; }
        finish(a);
    }

    private static void ask(MainActivity a, List<Uri> l, List<String> paths) {
        if (l.isEmpty()) { next(a); return; }
        asking = paths;
        try {
            PendingIntent pi = MediaStore.createTrashRequest(a.getContentResolver(), l, true);
            a.startIntentSenderForResult(pi.getIntentSender(), REQ, null, 0, 0, 0);
        } catch (Throwable t) {
            asking = null;
            result.error = "Android did not accept the request (" + t.getMessage() + ")";
            LabLog.line(a, "Recycle bin request refused: " + t);
            next(a);                      // the other batches and files may still go
        }
    }

    /** From MainActivity.onActivityResult: Android's answer for the batch it asked about. */
    static void onResult(MainActivity a, boolean ok) {
        if (asking == null) return;
        List<String> now = new ArrayList<String>();
        if (ok) { for (String p : asking) if (!new File(p).exists()) now.add(p); }
        else result.no.addAll(asking);
        asking = null;
        if (Dev.TOOLS) { if (!now.isEmpty()) TestMode.moved(); }
        result.moved.addAll(now);
        done.batch(now);
        next(a);
    }

    /** The files Android has no request for: the index marks them trashed. */
    private static void trashDirect(final MainActivity a) {
        final List<String> l = new ArrayList<String>(direct);
        final Map<String, Uri> uris = new LinkedHashMap<String, Uri>(directUri);
        direct.clear();
        final ContentResolver cr = a.getContentResolver();
        new Thread(new Runnable() {
            public void run() {
                final Set<String> ok = new HashSet<String>();
                String err = null;
                for (String p : l) {
                    if (!allowed(p)) continue;
                    try {
                        ContentValues v = new ContentValues();
                        v.put(MediaStore.MediaColumns.IS_TRASHED, 1);
                        cr.update(uris.get(p), v, null, null);
                        if (!new File(p).exists()) {
                            ok.add(p);
                            if (Dev.TOOLS) { TestMode.moved(); }
                        }
                    } catch (Throwable t) { if (err == null) err = t.toString(); }
                }
                final String e = err;
                AnalysisState.UI.post(new Runnable() {
                    public void run() {
                        result.moved.addAll(ok);
                        done.batch(ok);
                        if (e != null) { result.error = "Android refused some files (" + e + ")"; LabLog.line(a, "Recycle bin (index) failed: " + e); }
                        finish(a);
                    }
                });
            }
        }, "trash-index").start();
    }

    /** Says what happened; the clean-up does the rest. */
    private static void finish(MainActivity a) {
        Done d = done;
        done = null;
        d.finished(result);
    }

    // ------------------------------------------------------------------ looking files up in Android's media index
    /**
     * For each path Android lists: {the item in its own collection (photos, videos, music, downloads) for the trash request,
     * or null; the general files item}. Paths it does not list are scanned once, then looked up again.
     */
    static Map<String, Uri[]> resolve(Context c, List<String> paths) {
        ContentResolver cr = c.getContentResolver();
        Map<String, Uri[]> out = query(cr, paths, false);
        List<String> missing = new ArrayList<String>();
        for (String p : paths) if (!out.containsKey(p) && new File(p).isFile()) missing.add(p);
        if (!missing.isEmpty()) {
            final CountDownLatch latch = new CountDownLatch(missing.size());
            MediaScannerConnection.scanFile(c, missing.toArray(new String[0]), null, new MediaScannerConnection.OnScanCompletedListener() {
                public void onScanCompleted(String path, Uri uri) { latch.countDown(); }
            });
            try { latch.await(20, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            out.putAll(query(cr, missing, false));
        }
        return out;
    }

    private static Map<String, Uri[]> query(ContentResolver cr, List<String> paths, boolean trashed) {
        Map<String, Uri[]> out = new LinkedHashMap<String, Uri[]>();
        Uri files = MediaStore.Files.getContentUri("external");
        for (int i = 0; i < paths.size(); i += 300) {
            List<String> part = paths.subList(i, Math.min(paths.size(), i + 300));
            StringBuilder q = new StringBuilder(MediaStore.MediaColumns.DATA + " IN (");
            for (int k = 0; k < part.size(); k++) q.append(k == 0 ? "?" : ",?");
            q.append(')');
            Bundle args = new Bundle();
            args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, q.toString());
            args.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, part.toArray(new String[0]));
            if (trashed) args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY);
            Cursor cu = null;
            try {
                cu = cr.query(files, new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA,
                        MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.MediaColumns.IS_DOWNLOAD}, args, null);
                if (cu == null) continue;
                while (cu.moveToNext()) {
                    long id = cu.getLong(0);
                    int type = cu.getInt(2);
                    Uri own = type == MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE ? MediaStore.Images.Media.getContentUri("external")
                            : type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO ? MediaStore.Video.Media.getContentUri("external")
                            : type == MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO ? MediaStore.Audio.Media.getContentUri("external")
                            : null;          // Android's trash request takes photos, videos and music only (a download makes it refuse the lot)
                    out.put(cu.getString(1), new Uri[]{own == null ? null : ContentUris.withAppendedId(own, id), ContentUris.withAppendedId(files, id)});
                }
            } catch (Throwable ignored) {
            } finally { if (cu != null) cu.close(); }
        }
        return out;
    }

    // ------------------------------------------------------------------ putting a file back
    /** Puts a file from the bin back where it was (its path in the bin, ".trashed-...-NAME"); off the main thread. True if it is back. */
    static boolean putBack(Context c, String binPath, String originalPath) {
        if (!TestMode.allows(binPath) || !TestMode.allows(originalPath)) return false;
        try {
            List<String> l = new ArrayList<String>();
            l.add(binPath);
            Map<String, Uri[]> m = query(c.getContentResolver(), l, true);
            Uri[] u = m.get(binPath);
            if (u == null) return false;
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.IS_TRASHED, 0);
            c.getContentResolver().update(u[1], v, null, null);
            return new File(originalPath).exists() || !new File(binPath).exists();
        } catch (Throwable t) {
            return false;
        }
    }
}
