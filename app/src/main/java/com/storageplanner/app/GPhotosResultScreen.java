package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Environment;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Report;
import com.storageplanner.core.Takeout;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;

/**
 * What a Google Photos check found, like the Review plan: the library's size, what could be deleted in Google Photos,
 * how much of it is done, a card per section (copies, similar, blurry, big videos, screenshots) and the list to share.
 */
public final class GPhotosResultScreen extends Screen {
    private final String which;
    private LinearLayout content;

    public GPhotosResultScreen(MainActivity a, String which) { super(a); this.which = which; }

    public String title() { return "Google Photos"; }

    @Override public String descriptor() { return "gphotos-result:" + which; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(content);
        refresh();
        return sv;
    }

    static String num(long n) { return String.format(Locale.US, "%,d", n); }

    static int icon(String section) {
        switch (section) {
            case Takeout.COPIES: return com.storageplanner.R.drawable.ic_file;
            case Takeout.SIMILAR: return com.storageplanner.R.drawable.ic_photo;
            case Takeout.BLURRY: return com.storageplanner.R.drawable.ic_warning;
            case Takeout.BIG_VIDEOS: return com.storageplanner.R.drawable.ic_video;
            default: return com.storageplanner.R.drawable.ic_photo;
        }
    }

    static int tint(String section) {
        switch (section) {
            case Takeout.COPIES: return Ui.lightBlue;
            case Takeout.SIMILAR: return Ui.purple;
            case Takeout.BLURRY: return Ui.amber;
            case Takeout.BIG_VIDEOS: return Ui.pink;
            default: return Ui.green;
        }
    }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();
        Takeout.Result r = GooglePhotos.result(a, which);
        if (r == null) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.heading(a, "Nothing checked yet", 18));
            Ui.add(c, Ui.text(a, "Go back and pick a Takeout export.", 15, Ui.text2, false), 4);
            content.addView(c);
            return;
        }
        Set<String> done = GooglePhotos.done(a, which);
        int all = 0, finished = 0; long allBytes = 0, left = 0;
        for (Takeout.Item i : r.suggested()) {
            all++; allBytes += i.size;
            if (done.contains(i.id())) finished++; else left += i.size;
        }

        LinearLayout h = Ui.heroCard(a);
        TextView st = Ui.text(a, GooglePhotos.label(which).toUpperCase(Locale.ROOT) + " · " + Ui.date(r.created), 12, Ui.lavender, true);
        st.setLetterSpacing(0.06f);
        h.addView(st);
        Ui.add(h, Ui.medium(Ui.text(a, "In Google Photos you could delete", 14, Ui.text2, false)), 8);
        TextView big = Ui.text(a, Report.size(allBytes), 40, Ui.text, true);
        big.setMaxLines(1);
        h.addView(big);
        Ui.add(h, Ui.text(a, num(all) + " of " + num(r.photos) + " photos and " + num(r.videos) + " videos (" + Report.size(r.bytes) + " in all)", 13, Ui.text2, false), 2);
        LinearLayout rv = Ui.row(a);
        rv.addView(Ui.medium(Ui.text(a, "Done " + num(finished) + " of " + num(all), 15, Ui.text, true)), new LinearLayout.LayoutParams(0, -2, 1));
        rv.addView(Ui.text(a, all == 0 ? "" : (finished * 100 / all) + "%", 15, Ui.green, true));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(16);
        h.addView(rv, rl);
        Ui.addView(h, Ui.progress(a, all == 0 ? 0f : finished / (float) all, Ui.gradGreen), 8);
        Ui.add(h, Ui.text(a, "Open each one in Google Photos, delete it there, and mark it done here. Items you delete go to Google Photos' "
                + "bin; space comes back when the bin is emptied (after 60 days, or empty it yourself).", 13, Ui.text2, false), 12);
        h.setFocusable(true);
        content.addView(h, new LinearLayout.LayoutParams(-1, -2));

        Ui.addView(content, Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_folder, "What was found", null, null), 24);
        for (final String sec : Takeout.SECTIONS) {
            Takeout.Section s = r.section(sec);
            int n = 0, d = 0; long b = 0;
            for (Takeout.Item i : s.suggested()) { n++; b += i.size; if (done.contains(i.id())) d++; }
            String sub = n == 0 ? "Nothing found" : num(n) + " to delete · " + Report.size(b) + (d > 0 ? " · " + num(d) + " done" : "");
            LinearLayout row = Ui.listRow(a, icon(sec), tint(sec), Takeout.title(sec), sub, null,
                    n == 0 ? null : new View.OnClickListener() { public void onClick(View v) { a.push(new GPhotosSectionScreen(a, which, sec)); } });
            if (n > 0 && d == n) row.addView(Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 28), 2);
            Ui.addView(content, row, 10);
        }

        LinearLayout box = Ui.card(a);
        box.addView(Ui.sectionHeader(a, Ui.actionIcon(FinalPlan.DELETE), Ui.removeInk, "Delete these " + num(all - finished) + " in Google Photos (" + Report.size(left) + ")", 16, Ui.text, null, null));
        Ui.add(box, Ui.text(a, "The list of what is not done yet, with a link to each in Google Photos: share it (to yourself, or to a computer) or save it.", 13, Ui.text2, false), 6);
        LinearLayout share = Ui.pill(a, "Share the list", com.storageplanner.R.drawable.ic_arrow_right, true);
        share.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { GooglePhotos.shareList(a, which); } });
        Ui.addView(box, share, 10);
        LinearLayout save = Ui.pill(a, "Save the list to Downloads", com.storageplanner.R.drawable.ic_download, false);
        save.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveList(); } });
        Ui.addView(box, save, 8);
        Ui.addView(content, box, 24);

        LinearLayout info = Ui.card(a);
        info.addView(Ui.sectionHeader(a, com.storageplanner.R.drawable.ic_info, "About this check", null, null));
        StringBuilder s = new StringBuilder();
        if (!r.sources.isEmpty()) s.append("From ").append(r.sources).append(".\n");
        if (GooglePhotos.TAKEOUT.equals(which))
            s.append("Linked to Google Photos: ").append(num(r.matched)).append(" of ").append(num(r.items.size()))
                    .append(" (the others open Google Photos itself).\n");
        if (r.unreadable > 0) s.append(num(r.unreadable)).append(" photos could not be opened here; they are counted by size only.\n");
        if (r.inTrash > 0) s.append(num(r.inTrash)).append(" items already in the bin were left out.\n");
        if (!GPhotosRun.lastNote.isEmpty() && which.equals(GPhotosRun.which)) s.append(GPhotosRun.lastNote).append('\n');
        s.append("Checked on this phone; nothing was sent anywhere.");
        Ui.add(info, Ui.text(a, s.toString().trim(), 13, Ui.text2, false), 8);
        LinearLayout forget = Ui.pill(a, "Forget this check", com.storageplanner.R.drawable.ic_trash, false);
        forget.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new AlertDialog.Builder(a).setTitle("Forget this check?").setMessage("The findings and your done marks are removed from this app. "
                        + "Nothing in Google Photos or on your phone changes.")
                        .setPositiveButton("Forget", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { GooglePhotos.forget(a, which); a.onBackPressed(); }
                        }).setNegativeButton("Cancel", null).show();
            }
        });
        Ui.addView(info, forget, 12);
        Ui.addView(content, info, 16);
    }

    private void saveList() {
        Takeout.Result r = GooglePhotos.result(a, which);
        if (r == null) return;
        try {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "StoragePlanner");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("cannot make " + dir);
            String name = "google-photos-to-delete-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".txt";
            GooglePhotos.write(new File(dir, name), Takeout.deleteList(r, GooglePhotos.done(a, which), java.util.TimeZone.getDefault()));
            a.toast("Saved to Download/StoragePlanner/" + name);
        } catch (Throwable t) {
            a.toast("Could not save it (" + GoogleAccount.msg(t) + "). Use Share instead.");
        }
    }
}
