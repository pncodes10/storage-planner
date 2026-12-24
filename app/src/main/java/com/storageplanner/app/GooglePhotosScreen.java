package com.storageplanner.app;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.Report;
import com.storageplanner.core.Takeout;

import java.util.Locale;

/**
 * Google Photos: Google Photos' own "Free up space" for the phone, the check of a Google Takeout export (all on the
 * phone, no setup), and the optional Google account features (storage, check photos picked in Google Photos) behind a
 * one-time setup. Nothing here deletes anything: findings open in Google Photos, where the user deletes them.
 */
public final class GooglePhotosScreen extends Screen {
    private LinearLayout content;

    public GooglePhotosScreen(MainActivity a) { super(a); }

    public String title() { return "Google Photos"; }

    @Override public String descriptor() { return "gphotos"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(content);
        refresh();
        return sv;
    }

    private static String num(long n) { return String.format(Locale.US, "%,d", n); }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();

        // what this is
        LinearLayout head = Ui.heroCard(a);
        LinearLayout hr = Ui.row(a);
        hr.addView(Ui.iconTile(a, com.storageplanner.R.drawable.ic_photo, Ui.amber, 48));
        LinearLayout ht = new LinearLayout(a);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.addView(Ui.heading(a, "Google Photos", 20));
        ht.addView(Ui.text(a, "Find copies, similar and blurry shots, big videos and screenshots in your Google Photos.", 14, Ui.text2, false));
        LinearLayout.LayoutParams htl = new LinearLayout.LayoutParams(0, -2, 1); htl.leftMargin = dp(14);
        hr.addView(ht, htl);
        head.addView(hr);
        Ui.add(head, Ui.text(a, "Google doesn't let apps delete from Google Photos, so each finding opens in Google Photos and you delete it there. "
                + "Nothing on your phone is deleted from here.", 13, Ui.text2, false), 12);
        content.addView(head, new LinearLayout.LayoutParams(-1, -2));

        freeUp();
        takeout();
        account();

        LinearLayout priv = Ui.card(a);
        priv.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_shield, "Privacy", null, null));
        Ui.add(priv, Ui.text(a, "A Takeout export is checked on this phone only: nothing is sent anywhere. If you sign in with Google, the app talks "
                + "only to Google, only after you sign in, and only to read your storage and the photos you pick. The sign-in stays on this phone; "
                + "sign out any time.", 13, Ui.text2, false), 8);
        add(priv, 16);
    }

    private void add(View v, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(top);
        content.addView(v, lp);
    }

    private LinearLayout button(LinearLayout parent, String label, int icon, boolean primary, View.OnClickListener l, int top) {
        LinearLayout b = Ui.pill(a, label, icon, primary);
        b.setOnClickListener(l);
        Ui.addView(parent, b, top);
        return b;
    }

    // ------------------------------------------------------------------ Free up space
    private void freeUp() {
        LinearLayout c = Ui.card(a);
        c.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_broom, Ui.green, "Free up space on this phone", 18, Ui.text, null, null));
        Ui.add(c, Ui.text(a, "Google Photos can remove the copies on this phone of photos and videos that are already backed up. They stay in "
                + "Google Photos. Google Photos shows you how much it frees and asks before it removes anything.", 14, Ui.text2, false), 8);
        button(c, GooglePhotos.installed(a) ? "Open Google Photos' Free up space" : "Get Google Photos", com.storageplanner.R.drawable.ic_broom, false,
                new View.OnClickListener() { public void onClick(View v) { GooglePhotos.freeUpSpace(a); } }, 12);
        add(c, 16);
    }

    // ------------------------------------------------------------------ Takeout
    private void takeout() {
        LinearLayout c = Ui.card(a);
        c.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_folder, Ui.lightBlue, "Check a Google Takeout export", 18, Ui.text, null, null));
        boolean run = GPhotosRun.running && GooglePhotos.TAKEOUT.equals(GPhotosRun.which);
        if (run) { running(c); add(c, 16); return; }
        if (GPhotosRun.error != null && GooglePhotos.TAKEOUT.equals(GPhotosRun.which)) {
            Ui.add(c, Ui.text(a, GPhotosRun.error, 14, Ui.amber, true), 8);
        }
        Takeout.Result r = GooglePhotos.result(a, GooglePhotos.TAKEOUT);
        if (r != null) summary(c, r, GooglePhotos.TAKEOUT);
        Ui.add(c, Ui.text(a, (r == null ? "" : "Check a newer export: ") + "1. On takeout.google.com choose only Google Photos and export as .zip. "
                + "2. Download the zip files to this phone. 3. Pick all of them here (or the folder you unzipped them into; not Download itself, Android doesn't allow that). Works without signing in; everything stays on this phone.",
                14, Ui.text2, false), 10);
        button(c, "Pick the Takeout zip files", com.storageplanner.R.drawable.ic_folder, r == null, new View.OnClickListener() {
            public void onClick(View v) { a.pickTakeoutZips(); } }, 12);
        button(c, "Pick an extracted folder", com.storageplanner.R.drawable.ic_folder, false, new View.OnClickListener() {
            public void onClick(View v) { a.pickTakeoutFolder(); } }, 8);
        if (PlanStore.developer(a)) button(c, "Make a sample export (developer)", com.storageplanner.R.drawable.ic_lab, false, new View.OnClickListener() {
            public void onClick(View v) {
                a.toast("Making Download/StoragePlanner/takeout-sample.zip…");
                new Thread(new Runnable() {
                    public void run() {
                        String m;
                        try { m = "Made " + GPhotosSample.make().getName() + " in Download/StoragePlanner. Pick it with Pick the Takeout zip files."; }
                        catch (Throwable t) { m = "Could not make it: " + GoogleAccount.msg(t); LabLog.error(a, "Google Photos sample", t); }
                        final String fm = m;
                        GPhotosRun.UI.post(new Runnable() { public void run() { a.toast(fm); } });
                    }
                }, "gphotos-sample").start();
            } }, 8);
        button(c, "Open Google Takeout", com.storageplanner.R.drawable.ic_download, false, new View.OnClickListener() {
            public void onClick(View v) {
                try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://takeout.google.com/settings/takeout/custom/photos"))); }
                catch (Throwable t) { a.toast("No browser on this phone."); }
            } }, 8);
        add(c, 16);
    }

    private void running(LinearLayout c) {
        Ui.add(c, Ui.text(a, GPhotosRun.stage + "…", 15, Ui.text, true), 8);
        long done = GPhotosRun.doneBytes, total = GPhotosRun.totalBytes;
        Ui.addView(c, Ui.progress(a, total > 0 ? Math.min(1f, done / (float) total) : 0.05f, Ui.gradBlue), 10);
        String line = num(GPhotosRun.files) + " photos and videos" + (total > 0 ? " · " + Report.size(done) + " of " + Report.size(total) : "");
        TextView t = Ui.add(c, Ui.text(a, line, 13, Ui.text2, false), 6);
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if (!GPhotosRun.current.isEmpty()) {
            TextView cur = Ui.add(c, Ui.text(a, GPhotosRun.current, 12, Ui.text2, false), 2);
            Ui.ellipsizeMiddle(cur);
        }
        Ui.add(c, Ui.text(a, "It keeps going in the background. Your files are only read.", 13, Ui.text2, false), 8);
        button(c, GPhotosRun.cancel ? "Stopping…" : "Stop", com.storageplanner.R.drawable.ic_pause, false, new View.OnClickListener() {
            public void onClick(View v) { GPhotosRun.cancel = true; refresh(); } }, 10);
    }

    /** The saved result in brief, and the way to its findings. */
    private void summary(LinearLayout c, final Takeout.Result r, final String which) {
        java.util.Set<String> done = GooglePhotos.done(a, which);
        int todo = 0; long bytes = 0;
        for (Takeout.Item i : r.suggested()) if (!done.contains(i.id())) { todo++; bytes += i.size; }
        TextView big = Ui.text(a, Report.size(r.bytes), 30, Ui.text, true);
        Ui.add(c, big, 8);
        Ui.add(c, Ui.text(a, num(r.photos) + " photos · " + num(r.videos) + " videos · checked " + Ui.date(r.created), 13, Ui.text2, false), 2);
        LinearLayout row = Ui.listRow(a, Ui.actionIcon(com.storageplanner.core.FinalPlan.DELETE), Ui.removeInk, "See what to delete",
                todo == 0 ? "Nothing left to do" : num(todo) + " to delete in Google Photos · " + Report.size(bytes), null,
                new View.OnClickListener() { public void onClick(View v) { a.push(new GPhotosResultScreen(a, which)); } });
        Ui.addView(c, row, 12);
    }

    // ------------------------------------------------------------------ the Google account (optional)
    private void account() {
        LinearLayout c = Ui.card(a);
        c.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_shield, Ui.purple, "Your Google account (optional)", 18, Ui.text, null, null));
        if (!GoogleAccount.configured(a)) {
            Ui.add(c, Ui.text(a, "Needs setup", 15, Ui.amber, true), 8);
            Ui.add(c, Ui.text(a, "Signing in shows your Google storage and lets you pick photos in Google Photos to check. It needs a one-time setup "
                    + "in Google Cloud by whoever builds this app: an OAuth client for this app's package name and signing key. "
                    + "The Takeout check above works without it.", 14, Ui.text2, false), 6);
            button(c, "Set up", com.storageplanner.R.drawable.ic_settings, false, new View.OnClickListener() {
                public void onClick(View v) { a.push(new GoogleSetupScreen(a)); } }, 12);
            add(c, 16);
            return;
        }
        if (!GoogleAccount.status.isEmpty()) Ui.add(c, Ui.text(a, GoogleAccount.status, 14, Ui.amber, true), 8);
        if (!GoogleAccount.signedIn(a)) {
            Ui.add(c, Ui.text(a, "Sign in to see your Google storage and to check photos you pick in Google Photos. The app asks Google only for "
                    + "these: the photos you pick, and the storage figures of your account.", 14, Ui.text2, false), 8);
            button(c, GoogleAccount.busy ? "Signing in…" : "Sign in with Google", 0, true, new View.OnClickListener() {
                public void onClick(View v) { GoogleAccount.signIn(a); refresh(); } }, 12);
            button(c, "Setup", com.storageplanner.R.drawable.ic_settings, false, new View.OnClickListener() {
                public void onClick(View v) { a.push(new GoogleSetupScreen(a)); } }, 8);
            add(c, 16);
            return;
        }
        String email = GoogleAccount.email(a);
        Ui.add(c, Ui.text(a, "Signed in" + (email.isEmpty() ? "" : " as " + email), 14, Ui.green, true), 8);
        storage(c);
        // photos picked in Google Photos
        Ui.addView(c, Ui.divider(a), 14);
        Ui.add(c, Ui.text(a, "Check photos you pick", 16, Ui.text, true), 12);
        Ui.add(c, Ui.text(a, "Pick photos in Google Photos (a trip, a month...). The app downloads them, checks them on this phone for copies, "
                + "similar and blurry shots, and forgets them. Videos are only measured, not downloaded.", 13, Ui.text2, false), 4);
        boolean run = GPhotosRun.running && GooglePhotos.PICKED.equals(GPhotosRun.which);
        if (run) running(c);
        else {
            if (GPhotosRun.error != null && GooglePhotos.PICKED.equals(GPhotosRun.which)) Ui.add(c, Ui.text(a, GPhotosRun.error, 14, Ui.amber, true), 8);
            Takeout.Result r = GooglePhotos.result(a, GooglePhotos.PICKED);
            if (r != null) summary(c, r, GooglePhotos.PICKED);
            button(c, "Pick photos in Google Photos", com.storageplanner.R.drawable.ic_photo, r == null, new View.OnClickListener() {
                public void onClick(View v) { GoogleAccount.pick(a); } }, 12);
        }
        Ui.addView(c, Ui.divider(a), 14);
        button(c, "Sign out", 0, false, new View.OnClickListener() {
            public void onClick(View v) { GoogleAccount.signOut(a); a.toast("Signed out."); refresh(); } }, 12);
        add(c, 16);
    }

    private boolean loadingQuota, quotaTried;

    private void storage(LinearLayout c) {
        long[] q = GoogleAccount.lastQuota(a);
        if ((q == null || System.currentTimeMillis() - q[4] > 10 * 60 * 1000L) && !quotaTried) { quotaTried = true; loadQuota(); }
        if (q == null) { Ui.add(c, Ui.text(a, loadingQuota ? "Reading your storage…" : "Storage not read yet.", 14, Ui.text2, false), 10); return; }
        long limit = q[0], usage = q[1], drive = q[2];
        Ui.add(c, Ui.text(a, "Google storage", 13, Ui.text2, false), 12);
        Ui.add(c, Ui.text(a, Report.size(usage) + (limit > 0 ? " of " + Report.size(limit) : ""), 26, Ui.text, true), 2);
        if (limit > 0) Ui.addView(c, Ui.progress(a, Math.min(1f, usage / (float) limit), usage > 0.9 * limit ? Ui.gradViolet : Ui.gradBlue), 8);
        Ui.add(c, Ui.text(a, "Google Photos and Gmail " + Report.size(Math.max(0, usage - drive)) + " · Drive " + Report.size(drive)
                + (limit > 0 ? " · " + Report.size(Math.max(0, limit - usage)) + " free" : ""), 13, Ui.text2, false), 6);
        Ui.add(c, Ui.text(a, "Google does not split Photos from Gmail.", 12, Ui.text2, false), 2);
    }

    private void loadQuota() {
        if (loadingQuota) return;
        loadingQuota = true;
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                try { GoogleAccount.quota(a); } catch (Throwable t) { err = GoogleAccount.msg(t); LabLog.error(a, "Google storage", t); }
                final String fe = err;
                GPhotosRun.UI.post(new Runnable() {
                    public void run() {
                        loadingQuota = false;
                        if (fe != null) GoogleAccount.status = "Could not read your storage: " + fe;
                        refresh();
                    }
                });
            }
        }, "google-quota").start();
    }
}
