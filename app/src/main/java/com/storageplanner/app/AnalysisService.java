package com.storageplanner.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import com.storageplanner.core.Report;
import com.storageplanner.core.Scanner;

/**
 * Foreground service (type dataSync: local file processing) that runs the analysis, so it keeps going
 * while the user is in other apps or the screen is off. Started by MainActivity while it is in the
 * foreground; shows an ongoing progress notification with Cancel, then a "plan is ready" notification.
 * Keep in a daily notification comes here too (it needs no foreground service).
 * START_NOT_STICKY: if the process is killed anyway, MainActivity reports the interrupted scan.
 */
public final class AnalysisService extends Service {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(TestMode.wrap(base)); }

    static final String ACTION_START = "com.storageplanner.app.action.START";
    static final String ACTION_CANCEL = "com.storageplanner.app.action.CANCEL";
    /** Clean up: make the smaller copies (CleanupRun.copies), then the app asks you before anything goes to the bin. */
    static final String ACTION_CLEANUP = "com.storageplanner.app.action.CLEANUP";
    static final String ACTION_STOP_CLEANUP = "com.storageplanner.app.action.STOP_CLEANUP";
    /** Keep, in a daily notification (NoticeStore): nothing of the analysis runs for it. */
    static final String ACTION_NOTICE_KEEP = "com.storageplanner.app.action.NOTICE_KEEP";
    /** Resume, in the daily reminder of a paused analysis (NoticeStore.showResume). */
    static final String ACTION_RESUME = "com.storageplanner.app.action.RESUME";
    static final String EXTRA_MEASURE = "measure", EXTRA_SAMPLE = "sample";

    private static final String CH_PROGRESS = "analysis", CH_RESULT = "results";
    static final int ID_PROGRESS = 1, ID_RESULT = 2;
    private static final long WAKE_TIMEOUT_MS = 60 * 60 * 1000L;

    private static boolean workerActive;             // main thread only
    private long lastNotify;
    private int lastStartId;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        lastStartId = startId;
        if (ACTION_NOTICE_KEEP.equals(action)) {
            NoticeStore.keep(getApplicationContext(), String.valueOf(intent.getStringExtra(NoticeStore.EXTRA_KIND)), intent.getLongExtra(NoticeStore.EXTRA_AT, 0));
            PlanStore.flush();
            final int id = startId;
            new Thread(new Runnable() { public void run() {                       // the service stays until it is written: Android may end the app right after
                Saver.drain(5000);
                AnalysisState.UI.post(new Runnable() { public void run() { if (!workerActive) stopSelf(id); } });
            } }, "keep").start();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP_CLEANUP.equals(action)) {
            CleanupRun.stop(getApplicationContext());
            if (!workerActive) stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (ACTION_CLEANUP.equals(action)) {
            goForeground(cleanupNotification());
            boolean on = CleanupRun.plan != null && CleanupRun.plan.making();        // only one you started just now: nothing goes on by itself
            if (workerActive || !on) { if (!on) stopSelf(startId); return START_NOT_STICKY; }
            workerActive = true;
            new Thread(new Runnable() { public void run() { cleanup(); } }, "cleanup").start();
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL.equals(action)) {
            AnalysisState.cancelled = true;
            if (!workerActive) stopSelf(startId);
            else notifyProgress("Pausing", 0, 0, true);
            return START_NOT_STICKY;
        }
        if (ACTION_RESUME.equals(action)) {
            boolean cleaning = workerActive && !AnalysisState.running;
            try { goForeground(cleaning ? cleanupNotification() : progressNotification(AnalysisState.stage, AnalysisState.done, AnalysisState.total, false)); }
            catch (RuntimeException e) {                                      // Android doesn't allow it from here after all
                NoticeStore.resumeFailed(getApplicationContext(), "Tap to open the app: it resumes there.");
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            boolean already = AnalysisState.running;
            String why = already ? null : AnalysisRunner.resume(getApplicationContext());
            if (why == null) clearResultNotification(getApplicationContext());    // "Analysis paused: frees ... so far" is over
            if (!already && why == null) return analyse(PlanStore.measure(getApplicationContext()), false, startId);
            if (already) NoticeStore.analysisChanged(getApplicationContext()); else NoticeStore.resumeFailed(getApplicationContext(), why);
            if (!workerActive) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(startId); }
            return START_NOT_STICKY;
        }
        // started with startForegroundService: must go foreground right away, even if already running
        goForeground(progressNotification(AnalysisState.stage, AnalysisState.done, AnalysisState.total, false));
        if (intent == null) {
            if (!workerActive) stopSelf(startId);
            return START_NOT_STICKY;
        }
        return analyse(intent.getBooleanExtra(EXTRA_MEASURE, true), intent.getBooleanExtra(EXTRA_SAMPLE, false), startId);
    }

    private int analyse(final boolean measure, final boolean sample, int startId) {
        if (workerActive) return START_NOT_STICKY;
        workerActive = true;
        if (!AnalysisState.running) AnalysisState.begin();
        new Thread(new Runnable() { public void run() { work(measure, sample); } }, "analysis").start();
        return START_NOT_STICKY;
    }

    private void work(boolean measure, boolean sample) {
        PowerManager.WakeLock wl = null;
        AnalysisRunner.Outcome o = null;
        try {
            Perf.raiseThread(getApplicationContext());
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StoragePlanner:analysis");
                wl.setReferenceCounted(false);
                wl.acquire(WAKE_TIMEOUT_MS);
            }
            o = AnalysisRunner.run(getApplicationContext(), measure, sample, AnalysisRunner.progress(new Scanner.Progress() {
                public void update(String stage, int done, int total) { notifyProgress(stage, done, total, false); }
                public boolean cancelled() { return AnalysisState.cancelled; }
            }));
        } catch (Throwable t) {
            o = new AnalysisRunner.Outcome();
            o.message = "Analysis failed: " + t;
            AnalysisState.finished(o.message, false);      // the runner did not get to report it
        } finally {
            try { if (wl != null && wl.isHeld()) wl.release(); } catch (Throwable ignored) {}
            final AnalysisRunner.Outcome fo = o;
            AnalysisState.UI.post(new Runnable() { public void run() { done(fo); } });
        }
    }

    private void cleanup() {
        PowerManager.WakeLock wl = null;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StoragePlanner:cleanup");
                wl.setReferenceCounted(false);
                wl.acquire(WAKE_TIMEOUT_MS);
            }
            final PowerManager.WakeLock lock = wl;
            CleanupRun.copies(getApplicationContext(), new CleanupRun.Progress() {
                public void update() {
                    try { if (lock != null) lock.acquire(WAKE_TIMEOUT_MS); } catch (Throwable ignored) {}      // its hour begins again with each file: there can be thousands
                    long now = SystemClock.uptimeMillis();
                    if (now - lastNotify >= 500) {
                        lastNotify = now;
                        try { NotificationManager nm = nm(); if (nm != null) nm.notify(ID_PROGRESS, cleanupNotification()); } catch (Throwable ignored) {}
                    }
                    MainActivity.cleanupProgress();
                }
            });
        } catch (Throwable t) {
            // whatever was made stays; the rest is reported as not made smaller
        } finally {
            try { if (wl != null && wl.isHeld()) wl.release(); } catch (Throwable ignored) {}
            AnalysisState.UI.post(new Runnable() {
                public void run() {
                    workerActive = false;
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    CleanupRun.copiesFinished(getApplicationContext());
                    CleanupRun r = CleanupRun.plan;
                    boolean asks = r != null && r.waiting(), cut = r != null && r.cut();
                    if (MainActivity.current == null || !MainActivity.current.showing(CleaningScreen.class)) try {
                        NotificationManager nm = nm();
                        if (nm != null) nm.notify(ID_RESULT, builder(CH_RESULT).setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(openApp())
                                .setSmallIcon(android.R.drawable.stat_notify_sdcard)
                                .setContentTitle(asks ? "Your clean-up waits for your answer" : cut ? "Your clean-up was interrupted" : "Your clean-up is done")
                                .setContentText(asks ? "Nothing moves to the Recycle bin before that. Tap to open Storage Planner." : cut ? "Tap to open Storage Planner and carry on." : "Tap to open Storage Planner.").build());
                    } catch (Throwable ignored) {}
                    stopSelf(lastStartId);
                }
            });
        }
    }

    private Notification cleanupNotification() {
        int d = CleanupRun.tried, t = CleanupRun.total;
        String cur = CleanupRun.current;
        Notification.Builder b = builder(CH_PROGRESS)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Making smaller copies · " + d + " of " + t)
                .setContentText(CleanupRun.stopping() ? "Stopping after this file…" : cur != null ? cur : "Starting…")
                .setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true)
                .setContentIntent(openApp())
                .setProgress(Math.max(1, t), Math.min(d, t), t <= 0);
        if (!CleanupRun.stopping()) {
            Intent ci = new Intent(this, AnalysisService.class).setAction(ACTION_STOP_CLEANUP);
            PendingIntent cp = PendingIntent.getService(this, 2, ci, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Stop", cp).build());
        }
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    /** Main thread: replace the ongoing notification with the outcome and stop. */
    private void done(AnalysisRunner.Outcome o) {
        workerActive = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        // the visible app already shows the outcome; otherwise leave a notification
        if (AnalysisState.listener == null) try {
            NotificationManager nm = nm();
            if (nm != null) {
                Notification.Builder b = builder(CH_RESULT)
                        .setAutoCancel(true)
                        .setOnlyAlertOnce(true)
                        .setContentIntent(openApp());
                if (o != null && o.ok && o.paused) {
                    b.setSmallIcon(android.R.drawable.stat_notify_sdcard)
                     .setContentTitle("Analysis paused: frees " + Report.gb(o.saved) + " so far")
                     .setContentText("Tap to review what is ready, or resume.");
                } else if (o != null && o.ok) {
                    b.setSmallIcon(android.R.drawable.stat_notify_sdcard)
                     .setContentTitle("Your storage plan is ready: frees " + Report.gb(o.saved))
                     .setContentText("Tap to review it. Nothing has been deleted or changed.");
                } else if (o != null && o.cancelled) {
                    b.setSmallIcon(android.R.drawable.stat_notify_sdcard)
                     .setContentTitle("Analysis stopped")
                     .setContentText("Tap to open Storage Planner.");
                } else {
                    b.setSmallIcon(android.R.drawable.stat_notify_error)
                     .setContentTitle("Analysis failed")
                     .setContentText(o != null && o.message != null ? o.message : "Tap to open Storage Planner and try again.");
                }
                nm.notify(ID_RESULT, b.build());
            }
        } catch (Throwable ignored) {}
        stopSelf(lastStartId);        // a start that arrived meanwhile keeps the service alive
    }

    @Override public void onDestroy() {
        if (workerActive) { AnalysisState.cancelled = true; CleanupRun.serviceEnds(); }    // stopped by the system mid-way: end the worker cleanly
        super.onDestroy();
    }

    // ------------------------------------------------------------------ notifications
    private void goForeground(Notification n) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(ID_PROGRESS, n);
    }

    /** Worker thread; at most every 500 ms. */
    private void notifyProgress(String stage, int done, int total, boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastNotify < 500) return;
        lastNotify = now;
        try {
            NotificationManager nm = nm();
            if (nm != null) nm.notify(ID_PROGRESS, progressNotification(stage, done, total, AnalysisState.cancelled));
        } catch (Throwable ignored) {}
    }

    private Notification progressNotification(String stage, int done, int total, boolean cancelling) {
        String text = cancelling ? "Pausing…"
                : total > 0 ? stage + "  " + done + " of " + total : (done > 0 ? stage + "  " + done : (stage == null || stage.isEmpty() ? "Starting" : stage) + "…");
        Notification.Builder b = builder(CH_PROGRESS)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(AnalysisState.freed > 0 ? "Analysing · frees " + Report.size(AnalysisState.freed) + " so far" : "Analysing your storage")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp())
                .setProgress(total > 0 ? total : 0, total > 0 ? Math.min(done, total) : 0, total <= 0);
        if (!cancelling) {
            Intent ci = new Intent(this, AnalysisService.class).setAction(ACTION_CANCEL);
            PendingIntent cp = PendingIntent.getService(this, 1, ci, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                    "Pause", cp).build());
        }
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    private Notification.Builder builder(String channel) {
        ensureChannels(this);
        return new Notification.Builder(this, channel)
                .setCategory(CH_PROGRESS.equals(channel) ? Notification.CATEGORY_PROGRESS : Notification.CATEGORY_STATUS);
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private NotificationManager nm() { return (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE); }

    static void ensureChannels(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CH_PROGRESS) != null) return;
        NotificationChannel p = new NotificationChannel(CH_PROGRESS, "Analysis progress", NotificationManager.IMPORTANCE_LOW);
        p.setDescription("Shown while Storage Planner analyses your storage in the background");
        p.setShowBadge(false);
        NotificationChannel r = new NotificationChannel(CH_RESULT, "Plan ready", NotificationManager.IMPORTANCE_DEFAULT);
        r.setDescription("Tells you when your storage plan is ready");
        nm.createNotificationChannel(p);
        nm.createNotificationChannel(r);
    }

    /** Remove a finished "plan ready" notification (the user is looking at the app). */
    static void clearResultNotification(Context c) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(ID_RESULT);
        } catch (Throwable ignored) {}
    }
}
