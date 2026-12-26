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

    /** All kinds are on until you switch them off, on a new phone and after an update (Pranesh, Dec 24). None comes before Home has told you about them. */
    private static final boolean DEFAULT_ON = true;
    private static final int DEFAULT_MINUTE = 20 * 60;

    private static final String FILE = "notices.tsv", PREFS = "notices";
    private static final String CH_SUGGEST = "suggestions", CH_LATER = "delete_later", CH_RESUME = "resume";
    /** They come as one group: only the first of a day makes a sound. */
    private static final String GROUP = "daily";
    private static final int ID_GROUP = 10;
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
    /** A kind that suggests files is on. */
    static boolean anyOn(Context c) { return on(c, Notices.BIG) || on(c, Notices.SHOTS); }

    static void setOn(Context c, String kind, boolean on) {
        if (on && !anyOn(c) && !on(c, Notices.RESUME)) skipPast(c, minute(c));
        SharedPreferences.Editor e = prefs(c).edit().putBoolean(kind, on);
        if (on && !Notices.RESUME.equals(kind)) e.putBoolean("told", true);                                    // Settings says next to the switch what it is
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

    /** The very first job: today's time, if it is just over, is not made up for. */
    static void first(Context c) { if (!prefs(c).contains("last_day")) { setLastDay(c, DailyTime.NONE); skipPast(c, minute(c)); } }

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
        // also while an analysis runs: should Android end it, the job that is waiting reminds you of the rest
        if (Notices.RESUME.equals(kind)) return on(c, kind) && (AnalysisState.running || AnalysisRunner.paused(c) != null);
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
    private static String channel(String kind) { return Notices.LATER.equals(kind) ? CH_LATER : Notices.RESUME.equals(kind) ? CH_RESUME : CH_SUGGEST; }
    private static int id(String kind) { return Notices.BIG.equals(kind) ? 11 : Notices.SHOTS.equals(kind) ? 12 : Notices.LATER.equals(kind) ? 13 : 14; }

    private static void channels(Context c) {
        NotificationManager nm = nm(c);
        if (nm == null || nm.getNotificationChannel(CH_RESUME) != null) return;
        NotificationChannel s = new NotificationChannel(CH_SUGGEST, "Daily suggestion", NotificationManager.IMPORTANCE_DEFAULT);
        s.setDescription("The biggest file your plan would delete, and new blurry or blank photos");
        NotificationChannel l = new NotificationChannel(CH_LATER, "Delete later", NotificationManager.IMPORTANCE_DEFAULT);
        l.setDescription("Reminds you on the day you set for a file");
        nm.createNotificationChannel(s);
        nm.createNotificationChannel(l);
        NotificationChannel r = new NotificationChannel(CH_RESUME, "Paused analysis", NotificationManager.IMPORTANCE_DEFAULT);
        r.setDescription("Reminds you once a day to carry on with an analysis that is paused");
        nm.createNotificationChannel(r);
    }

    /**
     * Remembers what it offers and shows it; false when Android blocks it. picture: of the first file, or null. left: files
     * not analysed yet. quiet: another one of the same day came just before.
     */
    static boolean show(Context c, Notices.Notice n, Bitmap picture, int left, boolean quiet) {
        if (n.items.isEmpty() || !allowed(c, n.kind)) return false;
        get(c).show(n);
        save(c);
        Notices.Item first = n.items.get(0);
        int k = n.items.size();
        String size = Report.size(n.bytes()), title, text;
        if (Notices.BIG.equals(n.kind)) { title = "Free up " + size + "?"; text = first.name() + "\n" + first.why + (left > 0 ? "\n" + Notices.soFar(left) : ""); }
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
        post(c, n.kind, b, quiet);
        return true;
    }

    /** The reminder that the analysis is paused, with a button that carries on; false when Android blocks it. */
    static boolean showResume(Context c, int[] paused, boolean quiet) {
        if (!allowed(c, Notices.RESUME)) return false;
        String[] w = Notices.resumeWords(paused[0], paused[1]);
        long at = System.currentTimeMillis();
        prefs(c).edit().putLong("resume_at", at).apply();
        PendingIntent home = PendingIntent.getActivity(c, ID_GROUP, new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        post(c, Notices.RESUME, builder(c, Notices.RESUME).setContentTitle(w[0]).setContentText(w[1]).setStyle(new Notification.BigTextStyle().bigText(w[1]))
                .setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(home)
                .addAction(new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_play), "Resume", resume(c, at)).build()), quiet);
        return true;
    }

    /**
     * Resume, in the notification. Android lets a tap on a notification start the service that analyses, without the app
     * opening. Not when you restricted the app's battery use: then, and without access to the files, the app opens and
     * resumes there.
     */
    private static PendingIntent resume(Context c, long at) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        boolean limited = Build.VERSION.SDK_INT >= 28 && am != null && am.isBackgroundRestricted();
        int f = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        if (limited || !AndroidPlatform.hasFilesAccess(c)) return PendingIntent.getActivity(c, id(Notices.RESUME), resumeInApp(c, at), f);
        return PendingIntent.getForegroundService(c, id(Notices.RESUME), new Intent(c, AnalysisService.class).setAction(AnalysisService.ACTION_RESUME), f);
    }

    /** Opens the app, which resumes (NoticeTap). */
    private static Intent resumeInApp(Context c, long at) {
        return new Intent(c, MainActivity.class).putExtra(EXTRA_KIND, Notices.RESUME).putExtra(EXTRA_AT, at)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    /** Whether the reminder that is up (or was, last) is this one: no other app's intent starts an analysis. */
    static boolean isResume(Context c, long at) { return at > 0 && at == prefs(c).getLong("resume_at", 0); }

    /** Resume was tapped, but it could not start from there: says why, and a tap opens the app to resume there. */
    static void resumeFailed(Context c, String why) {
        PendingIntent open = PendingIntent.getActivity(c, id(Notices.RESUME), resumeInApp(c, prefs(c).getLong("resume_at", 0)), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            nm(c).notify(id(Notices.RESUME), builder(c, Notices.RESUME).setContentTitle("Not resumed yet").setContentText(why)
                    .setStyle(new Notification.BigTextStyle().bigText(why)).setAutoCancel(true).setContentIntent(open).build());
        } catch (Throwable ignored) {}
    }

    /** An analysis started or ended: the reminder goes, and the job fits what is left. */
    static void analysisChanged(Context c) {
        hide(c, Notices.RESUME);
        DailyJob.sync(c);
    }

    /** Puts one up; a second one on the same day comes without a sound, under one heading with the first. */
    private static void post(Context c, String kind, Notification.Builder b, boolean quiet) {
        b.setGroup(GROUP);
        if (quiet) {
            b.setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY);                    // the sound would be the heading's, which has none
            nm(c).notify(ID_GROUP, builder(c, kind).setContentTitle("Storage Planner").setContentText("Today's suggestions and reminders").setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setGroup(GROUP).setGroupSummary(true).setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN).setAutoCancel(true).build());
        }
        nm(c).notify(id(kind), b.build());
    }

    /** Takes one down; the group's heading goes with the last one. */
    private static void hide(Context c, String kind) {
        try { nm(c).cancel(id(kind)); } catch (Throwable ignored) {}
        tidy(c, kind);
    }

    /** Takes the group's heading down when nothing but this kind is up. */
    private static void tidy(Context c, String kind) {
        try {
            boolean others = false;
            for (android.service.notification.StatusBarNotification s : nm(c).getActiveNotifications())
                others |= s.getId() > ID_GROUP && s.getId() <= 14 && s.getId() != id(kind);
            if (!others) nm(c).cancel(ID_GROUP);
        } catch (Throwable ignored) {}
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
        hide(c, kind);
        if (get(c).close(kind) != null) save(c);
    }

    /** Takes them all down, as the app restarts into or out of test mode; what they offered is kept with its own data. */
    static void hideAll(Context c) { for (int i = ID_GROUP; i <= 14; i++) try { nm(c).cancel(i); } catch (Throwable ignored) {} }

    // ------------------------------------------------------------------ Keep
    /** Keep, in the notification: that notification's files are never suggested again. Works without the plan. */
    static void keep(Context c, String kind, long at) {
        if (CleanupRun.waitsFor(kind, at)) { CleanupRun.keepNote(c); return; }          // the app is asking about these at the moment
        Notices.Notice n = get(c).find(kind, at);
        if (n == null) { hide(c, kind); return; }      // an older one: nothing is known about it
        keep(c, n.items);
        get(c).close(kind);
        save(c);
        try {
            nm(c).notify(id(kind), builder(c, kind).setContentTitle(n.items.size() == 1 ? "Kept" : "Kept all " + n.items.size())
                    .setContentText("Not suggested again.").setTimeoutAfter(4000).build());
            tidy(c, kind);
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

    private static boolean learning;

    /** The model learns from what was kept in a notification, once the plan is there to say what each file is. Owed until it is in the dataset. */
    static void learnOwed(final Context c) {
        final Notices n = get(c);
        if (learning || n.owed.isEmpty() || !Session.hasResults() || AnalysisState.running) return;
        List<FinalPlan.Entry> l = new ArrayList<FinalPlan.Entry>();
        final List<Notices.Item> paid = new ArrayList<Notices.Item>();
        for (Notices.Item i : n.owed) {
            FinalPlan.Entry e = PlanStore.entry(c, i.rel);
            if (e == null) continue;                                       // a new shot: the next analysis brings it into the plan
            if (i.same(e.file)) l.add(FinalPlan.as(e, FinalPlan.KEEP));
            paid.add(i);
        }
        if (paid.isEmpty()) return;
        Runnable then = new Runnable() { public void run() {
            learning = false;
            n.owed.removeAll(paid);
            save(c);
        } };
        learning = true;
        if (l.isEmpty()) then.run(); else PlanStore.learnFrom(c, l, true, true, then);
    }
}
