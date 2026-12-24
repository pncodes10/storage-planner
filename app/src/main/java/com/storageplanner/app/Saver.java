package com.storageplanner.app;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The one thread that writes the app's own files (plan choices, reviewed marks, history, decisions, results, labels), in
 * the order they were asked for. One place, so the app can wait until everything is written before it restarts
 * (see TestMode.set).
 */
final class Saver {
    private Saver() {}

    private static final ExecutorService THREAD = Executors.newSingleThreadExecutor();

    static void run(Runnable write) { THREAD.execute(write); }

    /** Waits until everything asked for so far is written; false when it took longer than this. Never call it on this thread. */
    static boolean drain(long ms) {
        final CountDownLatch done = new CountDownLatch(1);
        THREAD.execute(new Runnable() { public void run() { done.countDown(); } });
        try { return done.await(ms, TimeUnit.MILLISECONDS); } catch (InterruptedException e) { return false; }
    }
}
