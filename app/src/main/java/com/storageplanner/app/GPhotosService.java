package com.storageplanner.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import com.storageplanner.core.Report;

/**
 * Keeps a Google Photos run ({@link GPhotosRun}) going while the user is in other apps or the screen is off: a
 * foreground service with a progress notification and a Stop button. It only reads what the user picked.
 */
public final class GPhotosService extends Service {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(TestMode.wrap(base)); }

    static final String ACTION_STOP = "com.storageplanner.app.action.GPHOTOS_STOP";
    private static final int ID = 7;
    private static GPhotosService live;
    private PowerManager.WakeLock wake;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            GPhotosRun.cancel = true;
            return START_NOT_STICKY;
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID, note());
        } catch (Throwable t) { LabLog.error(this, "Google Photos: foreground", t); }
        if (live != null) return START_NOT_STICKY;              // already working
        live = this;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StoragePlanner:gphotos");
            wake.acquire(3 * 60 * 60 * 1000L);
        } catch (Throwable ignored) {}
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                try { GPhotosRun.work(app); }
                finally {
                    GPhotosRun.UI.post(new Runnable() { public void run() { stopNow(); } });
                }
            }
        }, "gphotos").start();
        return START_NOT_STICKY;
    }

    private void stopNow() {
        live = null;
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Throwable ignored) {}
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (live == this) live = null;
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    /** Shows the run's progress in the notification (main thread). */
    static void update() {
        GPhotosService s = live;
        if (s == null || !GPhotosRun.running) return;
        try {
            NotificationManager nm = (NotificationManager) s.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.notify(ID, s.note());
        } catch (Throwable ignored) {}
    }

    private Notification note() {
        AnalysisService.ensureChannels(this);
        long done = GPhotosRun.doneBytes, total = GPhotosRun.totalBytes;
        int pct = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
        String text = GPhotosRun.stage + (GPhotosRun.files > 0 ? " · " + GPhotosRun.files + " photos and videos" : "")
                + (total > 0 ? " · " + Report.size(done) + " of " + Report.size(total) : "");
        Intent open = new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        PendingIntent pi = PendingIntent.getActivity(this, 7, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 8, new Intent(this, GPhotosService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, "analysis")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Checking Google Photos")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(pi)
                .setProgress(100, pct, total <= 0)
                .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Stop", stop).build());
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }
}
