package com.storageplanner.app;

import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;

import com.storageplanner.core.BinCheck;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.Report;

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
 * - Photos, videos and music: Android's trash request (MediaStore.createTrashRequest), which shows Android's own
 *   confirmation. It takes only items of those collections, by id: a general "files" item or a download makes Android
 *   refuse the whole request ("All requested items must be referenced by specific ID": 2.2.0 and 2.2.1).
 * - Other files (documents, downloads, leftovers, installers): Android has no trash request for them. After you
 *   confirm in the app, they are marked as trashed in Android's media index (IS_TRASHED), which the all-files access
 *   allows: the same Recycle bin, the same 30 days.
 * - A file Android does not list yet is scanned into its index first.
 *
 * The APK audit (tools/audit_apk.py) allows the trash request and changes to the media index from this class only;
 * delete and write requests stay forbidden everywhere.
 */
final class TrashAction {
    private TrashAction() {}

    static final int REQ = 4720;
    /** Files per Android request (one system confirmation each). */
    static final int BATCH = 500;

    /** What happened, on the main thread: the paths now in the bin, how many could not be listed, whether you said no. */
    interface Done { void finished(Set<String> moved, int notIndexed, boolean declined); }

    private static final List<List<Uri>> queue = new ArrayList<List<Uri>>();
    private static final List<List<String>> queuePaths = new ArrayList<List<String>>();
    private static List<String> asking;
    private static final Set<String> moved = new HashSet<String>();
    private static final List<String> direct = new ArrayList<String>();       // other files, trashed in the index after your OK
    private static final Map<String, Uri> directUri = new LinkedHashMap<String, Uri>();
    private static int notIndexed;
    private static boolean declined;
    private static Done done;
    /** The last check before each move (core/BinCheck), and what it held back: path -> why. */
    private static BinCheck check;
    static final Map<String, String> refused = new java.util.concurrent.ConcurrentHashMap<String, String>();
    private static final BinCheck.Phone PHONE = new BinCheck.Phone() {
        public long[] stat(String abs) { File f = new File(abs); return f.isFile() ? new long[]{f.length(), f.lastModified()} : null; }
    };
    /** What went wrong last time, in words (null when nothing did); shown in the clean-up summary. */
    static String lastError;

    static boolean enabled() { return true; }

    static boolean supported() { return enabled() && Build.VERSION.SDK_INT >= 30; }

    static String why() {
        return "Moving files to the Recycle bin needs Android 11 or newer. Your plan is saved; delete the files in your gallery or file manager.";
    }

    /**
     * Looks the files up (scanning those Android does not list yet), then asks Android, then tells d what happened.
     * checks: one for each file; it is asked again right before each request, and a file that fails stays where it is.
     */
    static void start(final MainActivity a, List<FileItem> files, final List<BinCheck.Item> checks, final Done d) {
        lastError = null;
        refused.clear();
        if (!supported()) { a.toast(why()); d.finished(new HashSet<String>(), 0, false); return; }
        for (FileItem f : files) if (!TestMode.allows(f.abs)) {              // test mode: only the test folder's files, or nothing at all
            lastError = "Test mode: " + f.name() + " is outside the test folder. Nothing was moved.";
            LabLog.line(a, lastError);
            d.finished(new HashSet<String>(), 0, false);
            return;
        }
        queue.clear(); queuePaths.clear(); moved.clear(); direct.clear(); directUri.clear(); declined = false; notIndexed = 0;
        done = d;
        final List<String> paths = new ArrayList<String>();
        for (FileItem f : files) if (!paths.contains(f.abs)) paths.add(f.abs);
        final Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                check = new BinCheck(checks, PHONE);                       // which copies stay, for the whole clean-up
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
        refused.put(path, why);
        return false;
    }

    /** Main thread: Android's dialog for the media and downloads, a batch at a time, then the other files. */
    private static void plan(MainActivity a, List<String> paths, Map<String, Uri[]> found) {
        List<Uri> batch = new ArrayList<Uri>();
        List<String> bp = new ArrayList<String>();
        for (String p : paths) {
            Uri[] u = found.get(p);
            if (u == null) { notIndexed++; continue; }
            if (u[0] != null) {
                batch.add(u[0]); bp.add(p);
                if (batch.size() == BATCH) { queue.add(batch); queuePaths.add(bp); batch = new ArrayList<Uri>(); bp = new ArrayList<String>(); }
            } else { direct.add(p); directUri.put(p, u[1]); }
        }
        if (!batch.isEmpty()) { queue.add(batch); queuePaths.add(bp); }
        MainActivity.planChanged();                                       // the clean-up screen counts without the ones held back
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
        if (!direct.isEmpty()) { askDirect(a); return; }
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
            lastError = "Android did not accept the request (" + t.getMessage() + ")";
            LabLog.line(a, "Recycle bin request refused: " + t);
            next(a);                      // the other batches and files may still go
        }
    }

    /** From MainActivity.onActivityResult: Android's answer for the batch it asked about. */
    static void onResult(MainActivity a, boolean ok) {
        if (asking == null) return;
        if (ok) { for (String p : asking) if (!new File(p).exists()) moved.add(p); }
        else declined = true;
        asking = null;
        next(a);
    }

    /** The files Android has no dialog for: one confirmation in the app, then the index marks them trashed. */
    private static void askDirect(final MainActivity a) {
        long b = 0;
        for (String p : direct) b += new File(p).length();
        final int n = direct.size();
        new AlertDialog.Builder(a).setTitle("Move " + n + (n == 1 ? " other file" : " other files") + " to the Recycle bin?")
                .setMessage(n + (n == 1 ? " file" : " files") + " (" + Report.size(b) + ") are not photos, videos or music, so Android "
                        + "has no dialog of its own for them. They go to the same Recycle bin and can be put back for 30 days (History > the file > Put back).")
                .setPositiveButton("Move to bin", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { trashDirect(a); }
                })
                .setNegativeButton("Keep them", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { declined = true; direct.clear(); finish(a); }
                })
                .setCancelable(false).show();
    }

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
                        if (!new File(p).exists()) ok.add(p);
                    } catch (Throwable t) { if (err == null) err = t.toString(); }
                }
                final String e = err;
                AnalysisState.UI.post(new Runnable() {
                    public void run() {
                        moved.addAll(ok);
                        if (e != null) { lastError = "Android refused some files (" + e + ")"; LabLog.line(a, "Recycle bin (index) failed: " + e); }
                        finish(a);
                    }
                });
            }
        }, "trash-index").start();
    }

    /** Says what happened, and removes the moved files from the results and the plan. */
    private static void finish(final MainActivity a) {
        final Done d = done;
        done = null;
        final Set<String> gone = new HashSet<String>(moved);
        moved.clear();
        d.finished(gone, notIndexed, declined);
        if (gone.isEmpty()) return;
        List<String> rels = new ArrayList<String>();
        if (Session.result != null) {
            for (java.util.Iterator<FileItem> it = Session.result.files.iterator(); it.hasNext(); ) {
                FileItem f = it.next();
                if (gone.contains(f.abs)) { rels.add(f.rel); it.remove(); }
            }
        }
        PlanStore.forget(a, rels);
        Session.rebuild(a, new Runnable() { public void run() { ResultFiles.saveSessionAsync(a); } });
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
