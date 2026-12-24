package com.storageplanner.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Build;

import com.storageplanner.R;
import com.storageplanner.core.DailyTime;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Notices;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;

import java.io.File;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The daily notifications: their settings, what they offered (core/Notices, files/notices.tsv), and putting them up. What
 * they show is decided in DailyCheck, a tap on Delete is handled in NoticeTap, a tap on Keep here. A notification only
 * names files: nothing is ever moved from here. Main thread.
 */
final class NoticeStore {
    private NoticeStore() {}

    /** Both kinds are on until you switch them off, on a new phone and after an update (Pranesh, Dec 24). None comes before Home has told you about them. */
    private static final boolean DEFAULT_ON = true;
    private static final int DEFAULT_MINUTE = 20 * 60;

    private static final String FILE = "notices.tsv", PREFS = "notices";
    private static final String CH_SUGGEST = "suggestions", CH_LATER = "delete_later";
    static final String EXTRA_KIND = "notice_kind", EXTRA_AT = "notice_at";

    private static Notices notices;

    static Notices get(Context c) {
        if (notices == null) notices = Notices.fromText(PlanStore.readAtomic(new File(c.getFilesDir(), FILE)));
        return notices;
    }

    static void save(Context c) {
        final String text = get(c).toText();
        final File f = new File(c.getFilesDir(), FILE);
        Saver.run(new Runnable() { public void run() { PlanStore.writeAtomic(f, text); } });
    }

    // ------------------------------------------------------------------ settings
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, 0); }

    /** The phone has a Recycle bin for apps (Android 11): without it there is nothing a notification could offer. */
    static boolean supported() { return TrashAction.supported(); }

    static boolean on(Context c, String kind) { return Notices.LATER.equals(kind) || prefs(c).getBoolean(kind, DEFAULT_ON); }
    static boolean anyOn(Context c) { return on(c, Notices.BIG) || on(c, Notices.SHOTS); }

    static void setOn(Context c, String kind, boolean on) {
        if (on && !anyOn(c)) skipPast(c, minute(c));
        SharedPreferences.Editor e = prefs(c).edit().putBoolean(kind, on);
        if (on) e.putBoolean("told", true);                                    // Settings says next to the switch what it is
        e.apply();
        if (!on) drop(c, kind);
        DailyJob.sync(c);
    }

    /** The time of day, in minutes. */
    static int minute(Context c) { return prefs(c).getInt("minute", DEFAULT_MINUTE); }

    static void setMinute(Context c, int m) {
        skipPast(c, m);
        prefs(c).edit().putInt("minute", Math.max(0, Math.min(24 * 60 - 1, m))).apply();
        DailyJob.sync(c);
    }

    /** A time that is just over when it is set (or when the notifications start) is not made up for: the first one comes the next day. */
    private static void skipPast(Context c, int minute) {
        long d = DailyTime.justPast(System.currentTimeMillis(), minute, ZoneId.systemDefault());
        if (d != DailyTime.NONE) setLastDay(c, d);
    }

    static long lastDay(Context c) { return prefs(c).getLong("last_day", DailyTime.NONE); }
    static void setLastDay(Context c, long d) { prefs(c).edit().putLong("last_day", d).apply(); }
    /** Shots up to this moment were looked at. */
    static long lastShots(Context c) { return prefs(c).getLong("last_shots", 0); }
    static void setLastShots(Context c, long ms) { prefs(c).edit().putLong("last_shots", ms).apply(); }

    /** Home has said that these notifications come, and what they are. */
    static boolean told(Context c) { return prefs(c).getBoolean("told", false); }
    static void setTold(Context c) {
        if (told(c)) return;
        skipPast(c, minute(c));
        prefs(c).edit().putBoolean("told", true).apply();
        DailyJob.sync(c);
    }

    /** You closed Home's card about them; blocked: the one that offers to turn them on in Android. */
    static boolean cardClosed(Context c, boolean blocked) { return prefs(c).getBoolean(blocked ? "closed_blocked" : "closed", false); }
    static void closeCard(Context c, boolean blocked) { prefs(c).edit().putBoolean(blocked ? "closed_blocked" : "closed", true).apply(); }

    /** Android's own question about notifications is asked by the app once. */
    static boolean asked(Context c) { return prefs(c).getBoolean("asked", false); }
    static void setAsked(Context c, boolean yes) { prefs(c).edit().putBoolean("asked", yes).apply(); }

    /** The kinds the daily check has something to do for now. */
    static boolean wanted(Context c, String kind) {
        if (!supported()) return false;
        if (Notices.LATER.equals(kind)) for (com.storageplanner.core.Later.Item i : PlanStore.later(c).all()) if (!i.told) return true;
        return !Notices.LATER.equals(kind) && told(c) && on(c, kind);
    }

    /** Android lets these notifications through. */
    static boolean allowed(Context c, String kind) {
        NotificationManager nm = nm(c);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        channels(c);
        NotificationChannel ch = nm.getNotificationChannel(channel(kind));
        return ch == null || ch.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    // ------------------------------------------------------------------ putting them up
    private static NotificationManager nm(Context c) { return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE); }
    private static String channel(String kind) { return Notices.LATER.equals(kind) ? CH_LATER : CH_SUGGEST; }
    private static int id(String kind) { return Notices.BIG.equals(kind) ? 11 : Notices.SHOTS.equals(kind) ? 12 : 13; }

    private static void channels(Context c) {
        NotificationManager nm = nm(c);
        if (nm == null || nm.getNotificationChannel(CH_SUGGEST) != null) return;
        NotificationChannel s = new NotificationChannel(CH_SUGGEST, "Daily suggestion", NotificationManager.IMPORTANCE_DEFAULT);
        s.setDescription("The biggest file your plan would delete, and new blurry or blank photos");
        NotificationChannel l = new NotificationChannel(CH_LATER, "Delete later", NotificationManager.IMPORTANCE_DEFAULT);
        l.setDescription("Reminds you on the day you set for a file");
        nm.createNotificationChannel(s);
        nm.createNotificationChannel(l);
    }

    /** Remembers what it offers and shows it; false when Android blocks it. picture: of the first file, or null. */
    static boolean show(Context c, Notices.Notice n, Bitmap picture) {
        if (n.items.isEmpty() || !allowed(c, n.kind)) return false;
        get(c).show(n);
        save(c);
        Notices.Item first = n.items.get(0);
        int k = n.items.size();
        String size = Report.size(n.bytes()), title, text;
        if (Notices.BIG.equals(n.kind)) { title = "Free up " + size + "?"; text = first.name() + "\n" + first.why; }
        else if (Notices.SHOTS.equals(n.kind)) {
            title = k == 1 ? "A new photo looks blurry or blank" : k + " new photos look blurry or blank";
            text = (k == 1 ? first.name() + " · " + size + "\n" + first.why : size + " together. Tap to see them.");
        } else {
            title = k == 1 ? "Time to delete this one?" : "Time to delete " + k + " files?";
            text = k == 1 ? first.name() + " · " + size + "\nYou chose today for it." : size + " together. You chose today for them.";
        }
        PendingIntent open = open(c, n);
        Notification.Builder b = builder(c, n.kind).setContentTitle(title).setContentText(text.replace('\n', ' '))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_trash), k == 1 ? "Delete" : "Delete them", open).build())
                .addAction(keepAction(c, n, k == 1 ? "Keep" : "Keep them"))
                .setPublicVersion(builder(c, n.kind).setContentTitle(k == 1 ? "1 file could free " + size : k + " files could free " + size).build());
        if (picture != null) {
            b.setLargeIcon(picture);
            b.setStyle(new Notification.BigPictureStyle().bigPicture(picture).bigLargeIcon((Bitmap) null).setSummaryText(text.replace('\n', ' ')));
        } else b.setStyle(new Notification.BigTextStyle().bigText(text));
        nm(c).notify(id(n.kind), b.build());
        return true;
    }

    private static Notification.Builder builder(Context c, String kind) {
        channels(c);
        return new Notification.Builder(c, channel(kind)).setSmallIcon(android.R.drawable.stat_notify_sdcard)
                .setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(false);
    }

    /** Delete, and a tap on the notification: the app opens and asks. The intent only says which notification it was. */
    private static PendingIntent open(Context c, Notices.Notice n) {
        Intent i = new Intent(c, MainActivity.class).putExtra(EXTRA_KIND, n.kind).putExtra(EXTRA_AT, n.at)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, id(n.kind), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Action keepAction(Context c, Notices.Notice n, String word) {
        Intent i = new Intent(c, AnalysisService.class).setAction(AnalysisService.ACTION_NOTICE_KEEP).putExtra(EXTRA_KIND, n.kind).putExtra(EXTRA_AT, n.at);
        Notification.Action.Builder b = new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_check_circle), word,
                PendingIntent.getService(c, id(n.kind), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        if (Build.VERSION.SDK_INT >= 31) b.setAuthenticationRequired(true);          // a locked phone asks to be unlocked first
        return b.build();
    }

    /** Takes a notification down and forgets what it offered. */
    static void drop(Context c, String kind) {
        try { nm(c).cancel(id(kind)); } catch (Throwable ignored) {}
        if (get(c).close(kind) != null) save(c);
    }

    /** Takes them all down, as the app restarts into or out of test mode; what they offered is kept with its own data. */
    static void hideAll(Context c) { for (String k : Notices.KINDS) try { nm(c).cancel(id(k)); } catch (Throwable ignored) {} }

    // ------------------------------------------------------------------ Keep
    /** Keep, in the notification: that notification's files are never suggested again. Works without the plan. */
    static void keep(Context c, String kind, long at) {
        if (CleanupRun.waitsFor(kind, at)) { CleanupRun.keepInstead(c); return; }          // the app is asking about these at the moment
        Notices.Notice n = get(c).find(kind, at);
        if (n == null) { try { nm(c).cancel(id(kind)); } catch (Throwable ignored) {} return; }      // an older one: nothing is known about it
        keep(c, n.items);
        get(c).close(kind);
        save(c);
        try {
            nm(c).notify(id(kind), builder(c, kind).setContentTitle(n.items.size() == 1 ? "Kept" : "Kept all " + n.items.size())
                    .setContentText("Not suggested again.").setTimeoutAfter(4000).build());
        } catch (Throwable ignored) {}
        MainActivity.planChanged();
    }

    /**
     * These files are never suggested again: they are settled (every later plan and analysis goes by that), with a line in
     * History, and the model learns that you keep them, at once or when the plan is loaded next.
     */
    static void keep(Context c, Collection<Notices.Item> l) {
        List<FileItem> files = new ArrayList<FileItem>();
        List<HistoryStore.Record> lines = new ArrayList<HistoryStore.Record>();
        String run = String.valueOf(System.currentTimeMillis());
        for (Notices.Item i : l) {
            files.add(i.file());
            HistoryStore.Record r = new HistoryStore.Record();
            r.time = System.currentTimeMillis(); r.run = run; r.status = HistoryStore.KEPT; r.name = i.name(); r.path = i.abs; r.size = i.size;
            r.why = "You chose to keep it when the app asked."; r.pile = i.pile.isEmpty() ? "" : Piles.title(i.pile);
            lines.add(r);
        }
        HistoryStore.all(c).addAll(0, lines);
        HistoryStore.save(c);
        get(c).owe(l);
        save(c);
        learnOwed(c);
        PlanStore.settle(c, files);
    }

    /** The model learns from what was kept in a notification, once the plan is there to say what each file is. */
    static void learnOwed(Context c) {
        Notices n = get(c);
        if (n.owed.isEmpty() || !Session.hasResults() || AnalysisState.running) return;
        List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
        int before = n.owed.size();
        for (java.util.Iterator<Notices.Item> it = n.owed.iterator(); it.hasNext(); ) {
            Notices.Item i = it.next();
            FinalPlan.Entry e = PlanStore.entry(c, i.rel);
            if (e == null) continue;                                       // a new shot: the next analysis brings it into the plan
            if (i.same(e.file)) l.add(FinalPlan.as(e, FinalPlan.KEEP));
            it.remove();
        }
        if (n.owed.size() != before) save(c);
        if (!l.isEmpty()) PlanStore.learnFrom(c, l, true);
    }
}
