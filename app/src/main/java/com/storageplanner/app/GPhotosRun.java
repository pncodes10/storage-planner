package com.storageplanner.app;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import com.storageplanner.core.ImageFeatures;
import com.storageplanner.core.Report;
import com.storageplanner.core.Takeout;
import com.storageplanner.core.ZipStream;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Reads a Google Takeout export (zip files or an extracted folder the user picked) or the photos picked in Google
 * Photos, in the background ({@link GPhotosService} keeps it going when the app is not on screen), and saves the
 * result. One run at a time. Read only: the picked files are opened for reading and nothing on the phone is changed,
 * apart from the app's own result file and small pictures in its cache.
 *
 * <p>Zips are read as a stream, front to back; one thread reads, a few measure the photos (decode, fingerprint,
 * sharpness, small picture), with at most a handful of photos held in memory at once.
 */
final class GPhotosRun {
    private GPhotosRun() {}

    // ------------------------------------------------------------------ state, read by the screens
    static volatile boolean running, cancel;
    static volatile String which = GooglePhotos.TAKEOUT;
    static volatile String stage = "", current = "", error = null;
    static volatile long doneBytes, totalBytes;
    static volatile int files;
    /** The last run's notes for the user (parts that could not be read). */
    static volatile String lastNote = "";

    static final Handler UI = new Handler(Looper.getMainLooper());

    /** One file the user picked: a zip part, or a file in a picked folder (path: inside that folder). */
    static final class Input {
        final Uri uri; final String name, path; final long size; final boolean zip;
        Input(Uri uri, String name, String path, long size) {
            this.uri = uri; this.name = name; this.path = path; this.size = size;
            this.zip = name.toLowerCase(Locale.ROOT).endsWith(".zip");
        }
    }

    private static List<Uri> pendingDocs;
    private static Uri pendingTree;
    private static Runnable pendingJob;

    /** Starts reading the zip files the user picked. */
    static void startTakeout(Context c, List<Uri> docs, Uri tree) {
        if (running) return;
        pendingDocs = docs; pendingTree = tree; pendingJob = null;
        begin(c, GooglePhotos.TAKEOUT, "Getting ready");
    }

    /** Starts a job (the picked photos) the same way. */
    static void startJob(Context c, String which, Runnable job) {
        if (running) return;
        pendingDocs = null; pendingTree = null; pendingJob = job;
        begin(c, which, "Getting ready");
    }

    private static void begin(Context c, String w, String s) {
        running = true; cancel = false; which = w; stage = s; current = ""; error = null; doneBytes = 0; totalBytes = 0; files = 0;
        Context app = c.getApplicationContext();
        Intent i = new Intent(app, GPhotosService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i); else app.startService(i);
        } catch (Throwable t) {                                   // no foreground service allowed right now: run anyway
            LabLog.error(app, "Google Photos: could not start the background service", t);
            new Thread(new Runnable() { public void run() { work(app); } }, "gphotos").start();
        }
        changed();
    }

    /** Called by the service, on its own thread. */
    static void work(Context app) {
        try {
            if (pendingJob != null) pendingJob.run();
            else takeout(app, pendingDocs, pendingTree);
        } catch (Throwable t) {
            error = t.getMessage() == null ? t.toString() : t.getMessage();
            LabLog.error(app, "Google Photos: the run stopped", t);
        } finally {
            if (pendingDocs != null) for (Uri u : pendingDocs) release(app, u);
            if (pendingTree != null) release(app, pendingTree);
            pendingDocs = null; pendingTree = null; pendingJob = null;
            running = false;
            changed();
        }
    }

    private static void release(Context c, Uri u) {
        try { c.getContentResolver().releasePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Throwable ignored) {}
    }

    private static long lastPost;

    /** Tells the screen on top to show the new state (at most a few times a second). */
    static void changed() {
        long now = System.currentTimeMillis();
        boolean end = !running;
        if (!end && now - lastPost < 1000) return;
        lastPost = now;
        UI.post(new Runnable() {
            public void run() {
                MainActivity m = MainActivity.current;
                if (m != null) m.refreshTop();
                GPhotosService.update();
            }
        });
    }

    // ------------------------------------------------------------------ Takeout
    private static void takeout(final Context app, List<Uri> docs, Uri tree) throws Exception {
        ContentResolver cr = app.getContentResolver();
        List<Input> in = new ArrayList<Input>();
        stage = "Looking at what you picked";
        changed();
        if (docs != null) for (Uri u : docs) in.add(describe(cr, u, null));
        if (tree != null) listTree(cr, tree, in);
        long total = 0;
        for (Input i : in) total += Math.max(0, i.size);
        totalBytes = total;
        int zips = 0;
        for (Input i : in) if (i.zip) zips++;
        LabLog.line(app, LabLog.now() + " Google Photos: Takeout, " + in.size() + " files (" + zips + " zip) · " + Report.size(total));
        if (in.isEmpty()) { error = "Nothing to read in what you picked."; return; }
        boolean tgz = false;
        for (Input i : in) { String n = i.name.toLowerCase(Locale.ROOT); if (n.endsWith(".tgz") || n.endsWith(".tar.gz")) tgz = true; }
        if (tgz && zips == 0) { error = "This export is a .tgz file. Export again on takeout.google.com and choose .zip as the file type."; return; }

        final Takeout.Reader rd = new Takeout.Reader(new Measurer(app), null);
        Pipeline p = new Pipeline(rd);
        StringBuilder notes = new StringBuilder();
        StringBuilder sources = new StringBuilder();
        long before = 0;
        try {
            for (Input i : in) {
                if (cancel) break;
                if (i.zip) {
                    stage = "Reading " + i.name;
                    if (sources.length() > 0) sources.append(", ");
                    sources.append(i.name);
                    InputStream s = null;
                    try {
                        s = cr.openInputStream(i.uri);
                        if (s == null) throw new java.io.IOException("cannot open it");
                        ZipStream z = new ZipStream(s);
                        for (ZipStream.Entry e; (e = z.next()) != null; ) {
                            if (cancel) break;
                            if (e.isDirectory()) continue;
                            current = e.name;
                            if (!e.readable()) { rd.note("cannot read " + e.name + " in " + i.name); continue; }
                            p.offer(rd.read(i.name, e.name, e.size, z.data()));
                            doneBytes = before + z.position();
                            files = rd.media;
                            changed();
                        }
                    } catch (Throwable t) {
                        notes.append(i.name).append(": ").append(t.getMessage() == null ? t.toString() : t.getMessage()).append('\n');
                        LabLog.error(app, "Google Photos: reading " + i.name, t);
                    } finally {
                        if (s != null) try { s.close(); } catch (Throwable ignored) {}
                    }
                } else {
                    stage = "Reading the folder";
                    current = i.path;
                    InputStream s = null;
                    try {
                        if (Takeout.kind(i.name) != 0 || i.name.toLowerCase(Locale.ROOT).endsWith(".json")) {
                            s = cr.openInputStream(i.uri);
                            if (s != null) p.offer(rd.read("folder", i.path, i.size, s));
                        }
                    } catch (Throwable t) {
                        notes.append(i.path).append(": ").append(t.getMessage()).append('\n');
                    } finally {
                        if (s != null) try { s.close(); } catch (Throwable ignored) {}
                    }
                    files = rd.media;
                    changed();
                }
                before += Math.max(0, i.size);
                doneBytes = before;
            }
        } finally {
            p.finish();
        }
        if (cancel) { stage = "Stopped"; LabLog.line(app, LabLog.now() + " Google Photos: stopped by the user"); return; }
        if (tree != null) { if (sources.length() > 0) sources.append(", "); sources.append("a folder"); }
        stage = "Grouping";
        changed();
        Takeout.Result r = rd.finish();
        r.created = System.currentTimeMillis();
        r.sources = sources.toString();
        for (String n : rd.notes()) notes.append(n).append('\n');
        lastNote = notes.toString().trim();
        if (r.items.isEmpty()) {
            error = rd.jsons > 0 ? "No photos or videos were found, only their .json files. Takeout splits big exports into "
                    + "several zip files: pick all of them." : "No Google Photos photos or videos were found in what you picked.";
            LabLog.line(app, LabLog.now() + " Google Photos: nothing found. " + lastNote);
            return;
        }
        GooglePhotos.save(app, GooglePhotos.TAKEOUT, r);
        LabLog.line(app, LabLog.now() + " Google Photos: " + r.photos + " photos, " + r.videos + " videos, " + Report.size(r.bytes)
                + "; .json matched " + r.matched + " of " + r.items.size() + "; suggested " + r.suggested().size() + " (" + Report.size(r.suggestedBytes()) + ")"
                + (lastNote.isEmpty() ? "" : "; notes: " + lastNote.replace('\n', ' ')));
    }

    static Input describe(ContentResolver cr, Uri u, String path) {
        String name = u.getLastPathSegment() == null ? "export.zip" : u.getLastPathSegment();
        long size = -1;
        Cursor c = null;
        try {
            c = cr.query(u, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null);
            if (c != null && c.moveToFirst()) {
                if (!c.isNull(0)) name = c.getString(0);
                if (!c.isNull(1)) size = c.getLong(1);
            }
        } catch (Throwable ignored) {
        } finally { if (c != null) c.close(); }
        return new Input(u, name, path == null ? name : path, size);
    }

    /** Every file under a picked folder; paths start with the folder's own name ("Takeout/Google Photos/..."). */
    private static void listTree(ContentResolver cr, Uri tree, List<Input> out) {
        String rootId = DocumentsContract.getTreeDocumentId(tree);
        String rootName = "folder";
        Cursor c = null;
        try {
            c = cr.query(DocumentsContract.buildDocumentUriUsingTree(tree, rootId), new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst() && !c.isNull(0)) rootName = c.getString(0);
        } catch (Throwable ignored) {
        } finally { if (c != null) c.close(); }
        List<String[]> stack = new ArrayList<String[]>();
        stack.add(new String[]{rootId, rootName});
        while (!stack.isEmpty() && !cancel) {
            String[] d = stack.remove(stack.size() - 1);
            Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, d[0]);
            Cursor k = null;
            try {
                k = cr.query(kids, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE}, null, null, null);
                while (k != null && k.moveToNext()) {
                    String id = k.getString(0), name = k.getString(1), mime = k.getString(2);
                    long size = k.isNull(3) ? -1 : k.getLong(3);
                    String path = d[1] + "/" + name;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) stack.add(new String[]{id, path});
                    else out.add(new Input(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, path, size));
                }
            } catch (Throwable ignored) {
            } finally { if (k != null) k.close(); }
            stage = "Looking at what you picked · " + out.size() + " files";
            changed();
        }
    }

    // ------------------------------------------------------------------ one reader, a few measurers
    /** Photos waiting to be measured go through a short queue to a few worker threads; the rest are added at once. */
    static final class Pipeline {
        private static final Object STOP = new Object();
        private final Takeout.Reader rd;
        private final BlockingQueue<Object> q = new ArrayBlockingQueue<Object>(4);
        private final List<Thread> workers = new ArrayList<Thread>();

        Pipeline(Takeout.Reader rd) {
            this.rd = rd;
            int n = Math.max(1, Math.min(3, Runtime.getRuntime().availableProcessors() - 1));
            for (int i = 0; i < n; i++) {
                Thread t = new Thread(new Runnable() {
                    public void run() {
                        try {
                            while (true) {
                                Object o = q.take();
                                if (o == STOP) return;
                                Takeout.Pending p = (Takeout.Pending) o;
                                if (!cancel) Pipeline.this.rd.measure(p);
                                Pipeline.this.rd.add(p);
                            }
                        } catch (InterruptedException ignored) {}
                    }
                }, "gphotos-measure-" + i);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                t.start();
                workers.add(t);
            }
        }

        void offer(Takeout.Pending p) throws InterruptedException {
            if (p == null) return;
            if (p.needsMeasure()) q.put(p); else rd.add(p);
        }

        void finish() {
            try {
                for (int i = 0; i < workers.size(); i++) q.put(STOP);
                for (Thread t : workers) t.join();
            } catch (InterruptedException ignored) {}
        }
    }

    /** Decodes a photo from its bytes like the phone scan does (long edge about 1024 px, upright) and keeps a small picture. */
    static final class Measurer implements Takeout.Measurer {
        private final File thumbs;
        Measurer(Context c) { thumbs = GooglePhotos.thumbDir(c); }

        public boolean measure(byte[] b, int len, Takeout.Item it) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(b, 0, len, o);
            int W = o.outWidth, H = o.outHeight;
            if (W <= 0 || H <= 0) return false;
            int sample = 1;
            while (Math.max(W, H) / (sample * 2) >= 1024) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bm = BitmapFactory.decodeByteArray(b, 0, len, o);
            if (bm == null) return false;
            Bitmap sc = null;
            try {
                int rot = 0;
                try {
                    int ori = new ExifInterface(new ByteArrayInputStream(b, 0, len)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                    rot = ori == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : ori == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : ori == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
                } catch (Throwable ignored) {}
                double s = Math.min(1.0, 1024.0 / Math.max(bm.getWidth(), bm.getHeight()));
                Matrix m = new Matrix();
                m.postScale((float) s, (float) s);
                if (rot != 0) m.postRotate(rot);
                sc = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
                int w = sc.getWidth(), h = sc.getHeight();
                int[] px = new int[w * h];
                sc.getPixels(px, 0, w, 0, 0, w, h);
                int[] l = new int[w * h];
                for (int i = 0; i < px.length; i++) {
                    int p = px[i];
                    l[i] = (299 * ((p >> 16) & 255) + 587 * ((p >> 8) & 255) + 114 * (p & 255)) / 1000;
                }
                px = null;
                boolean swap = rot == 90 || rot == 270;
                it.width = swap ? H : W; it.height = swap ? W : H;
                it.phash = ImageFeatures.phash(l, w, h); it.hasPhash = true;
                it.sharp = ImageFeatures.sharpness(l, w, h);
                saveThumb(sc, it.thumbKey());
                return true;
            } finally {
                if (sc != null && sc != bm) sc.recycle();
                bm.recycle();
            }
        }

        private static final java.util.Set<String> writing = new java.util.HashSet<String>();

        /** Saves the small picture straight under its name (one writer per name; the app removes and renames no files). */
        void saveThumb(Bitmap sc, String key) {
            File f = new File(thumbs, key + ".jpg");
            synchronized (writing) { if (f.isFile() || !writing.add(key)) return; }
            double s = 240.0 / Math.max(sc.getWidth(), sc.getHeight());
            Bitmap t = s < 1 ? Bitmap.createScaledBitmap(sc, Math.max(1, (int) (sc.getWidth() * s)), Math.max(1, (int) (sc.getHeight() * s)), true) : sc;
            try {
                FileOutputStream out = new FileOutputStream(f);
                try { t.compress(Bitmap.CompressFormat.JPEG, 75, out); } finally { out.close(); }
            } catch (Throwable ignored) {
            } finally {
                if (t != sc) t.recycle();
                synchronized (writing) { writing.remove(key); }
            }
        }
    }
}
