package com.storageplanner.app;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;

import com.storageplanner.core.Takeout;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Google Photos in the app: the saved results (from a Takeout export, or from photos picked in Google Photos), which
 * findings the user has dealt with, and the ways into the Google Photos app (open an item, its own "Free up space").
 * Nothing here deletes anything: the user deletes in Google Photos, and the phone's own files are never touched.
 */
final class GooglePhotos {
    private GooglePhotos() {}

    static final String PKG = "com.google.android.apps.photos";
    /** The two results: from a Takeout export, from photos picked in Google Photos (needs the account setup). */
    static final String TAKEOUT = "takeout", PICKED = "picked";

    static String label(String which) { return PICKED.equals(which) ? "Photos you picked" : "Google Takeout export"; }

    // ------------------------------------------------------------------ results on disk
    static File dir(Context c) { File d = new File(c.getFilesDir(), "gphotos"); d.mkdirs(); return d; }

    static File thumbDir(Context c) { File d = new File(c.getCacheDir(), "gphotos-thumbs"); d.mkdirs(); return d; }

    /** The small picture of a photo (made while it was read), or null. */
    static File thumb(Context c, Takeout.Item it) {
        File f = new File(thumbDir(c), it.thumbKey() + ".jpg");
        return f.isFile() ? f : null;
    }

    private static final Map<String, Takeout.Result> cache = new HashMap<String, Takeout.Result>();
    private static final Map<String, Set<String>> doneCache = new HashMap<String, Set<String>>();

    static synchronized Takeout.Result result(Context c, String which) {
        if (cache.containsKey(which)) return cache.get(which);
        Takeout.Result r = null;
        File f = new File(dir(c), which + ".tsv");
        if (f.isFile()) {
            try { r = Takeout.load(read(f), null); } catch (Throwable t) { LabLog.error(c, "Google Photos: reading the saved result", t); }
        }
        cache.put(which, r);
        return r;
    }

    /** The result if it is already in memory (null when not loaded yet or none): for places that must not wait. */
    static synchronized Takeout.Result cached(String which) { return cache.get(which); }

    static synchronized void save(Context c, String which, Takeout.Result r) {
        try {
            write(new File(dir(c), which + ".tsv"), Takeout.save(r));
            // a new result: what was marked done before may not be in it, but marks by id stay valid (same items)
        } catch (Throwable t) { LabLog.error(c, "Google Photos: saving the result", t); }
        cache.put(which, r);
    }

    static synchronized void forget(Context c, String which) {
        try { write(new File(dir(c), which + ".tsv"), ""); write(new File(dir(c), which + "-done.txt"), ""); }      // emptied: reads as nothing
        catch (Throwable t) { LabLog.error(c, "Google Photos: forgetting the result", t); }
        cache.put(which, null);
        doneCache.remove(which);
    }

    /** The ids of the items the user has marked done (deleted in Google Photos, or decided to keep). */
    static synchronized Set<String> done(Context c, String which) {
        Set<String> s = doneCache.get(which);
        if (s != null) return s;
        s = new HashSet<String>();
        File f = new File(dir(c), which + "-done.txt");
        if (f.isFile()) {
            try { for (String l : read(f).split("\n")) if (!l.isEmpty()) s.add(l); } catch (Throwable ignored) {}
        }
        doneCache.put(which, s);
        return s;
    }

    static synchronized void setDone(Context c, String which, Takeout.Item it, boolean on) {
        Set<String> s = done(c, which);
        if (on ? !s.add(it.id()) : !s.remove(it.id())) return;
        StringBuilder b = new StringBuilder();
        for (String id : s) b.append(id).append('\n');
        try { write(new File(dir(c), which + "-done.txt"), b.toString()); } catch (Throwable t) { LabLog.error(c, "Google Photos: saving done marks", t); }
    }

    static String read(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        } finally { in.close(); }
    }

    /** Writes the app's own file (no temporary file: the app removes and renames no files, see tools/audit_apk.py). */
    static void write(File f, String s) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(s.getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); } finally { o.close(); }
    }

    // ------------------------------------------------------------------ the Google Photos app
    static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Throwable t) { return false; }
    }

    static void openStore(MainActivity a) {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + PKG))); }
        catch (Throwable t) {
            try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + PKG))); }
            catch (Throwable t2) { a.toast("Could not open the Play Store."); }
        }
    }

    static void openApp(MainActivity a) {
        Intent i = a.getPackageManager().getLaunchIntentForPackage(PKG);
        if (i == null) { openStore(a); return; }
        try { a.startActivity(i); } catch (Throwable t) { a.toast("Could not open Google Photos."); }
    }

    /**
     * Google Photos' own "Free up space" (removes the phone's copies of photos and videos that are already backed up).
     * Google does not document a link to it, so in turn: Google Photos' answer to Android's "free up space" request, an
     * activity of Google Photos open to other apps whose name says free up space, else Google Photos itself with the steps.
     * Which one worked goes to the app's log.
     */
    static void freeUpSpace(MainActivity a) {
        if (!installed(a)) { a.toast("Google Photos is not installed. Opening the Play Store."); openStore(a); return; }
        PackageManager pm = a.getPackageManager();
        Intent manage = new Intent("android.os.storage.action.MANAGE_STORAGE").setPackage(PKG);
        if (pm.resolveActivity(manage, 0) != null && start(a, manage)) { LabLog.line(a, LabLog.now() + " Free up space: Google Photos' storage action"); return; }
        try {
            PackageInfo pi = pm.getPackageInfo(PKG, PackageManager.GET_ACTIVITIES);
            if (pi.activities != null)
                for (ActivityInfo ai : pi.activities) {
                    String n = ai.name.toLowerCase(Locale.ROOT);
                    if (!ai.exported || ai.permission != null || !(n.contains("freeupspace") || n.contains("free_up_space") || n.contains("freeup"))) continue;
                    if (start(a, new Intent().setClassName(PKG, ai.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                        LabLog.line(a, LabLog.now() + " Free up space: " + ai.name);
                        return;
                    }
                }
        } catch (Throwable t) { LabLog.error(a, "Free up space: looking in Google Photos", t); }
        LabLog.line(a, LabLog.now() + " Free up space: no direct way in, opened Google Photos");
        a.toast("In Google Photos: tap your profile picture, then \"Free up space\".");
        openApp(a);
    }

    private static boolean start(MainActivity a, Intent i) {
        try { a.startActivity(i); return true; } catch (ActivityNotFoundException | SecurityException e) { return false; }
    }

    /**
     * Opens one item in Google Photos: its photos.google.com address (from Takeout's .json) goes to the Google Photos app
     * when it takes such links, else to the browser. Without an address (picked photos), Google Photos opens and a note
     * says what to look for.
     */
    static void open(MainActivity a, Takeout.Item it) {
        if (!it.url.isEmpty()) {
            Uri u = Uri.parse(it.url);
            Intent app = new Intent(Intent.ACTION_VIEW, u).setPackage(PKG);
            if (a.getPackageManager().resolveActivity(app, 0) != null && start(a, app)) return;
            if (start(a, new Intent(Intent.ACTION_VIEW, u))) return;
        }
        a.toast("In Google Photos, look for " + it.name + (it.taken > 0 ? " from " + Ui.date(it.taken) : "") + ".");
        openApp(a);
    }

    /** Shares the list "Delete these N in Google Photos (X MB)" (everything suggested and not marked done). */
    static void shareList(MainActivity a, String which) {
        Takeout.Result r = result(a, which);
        if (r == null) return;
        String text = Takeout.deleteList(r, done(a, which), java.util.TimeZone.getDefault());
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "Delete in Google Photos");
        i.putExtra(Intent.EXTRA_TEXT, text);
        try { a.startActivity(Intent.createChooser(i, "Share the list")); } catch (Throwable t) { a.toast("Nothing to share it with."); }
    }
}
