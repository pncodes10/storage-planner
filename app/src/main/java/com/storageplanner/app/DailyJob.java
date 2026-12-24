package com.storageplanner.app;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.PersistableBundle;

import com.storageplanner.core.DailyTime;
import com.storageplanner.core.Notices;

import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;

/**
 * The daily time. One job waits for the next time of day you chose (Android keeps it over a restart); when it starts it
 * first sets the next one, under a second id, so the chain never ends, also when Android stops it. Whether now is the time is
 * asked of the clock then (core/DailyTime): after a changed clock or time zone a job comes at the wrong moment, sets itself
 * right and shows nothing. While an analysis runs it suggests from what is found so far. No receiver and no exact alarm: a few minutes late is fine. There is no job while nothing is
 * switched on and nothing is set to delete later.
 */
public final class DailyJob extends JobService {
    private static final int ID_A = 41, ID_B = 42;
    private static final long AGAIN_MS = 15 * 60000L, SOON_MS = 60000L;

    /** The id of the job that runs now (setting a job with its id would stop it), 0 when none does. Main thread. */
    private static int active;

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(TestMode.wrap(base)); }

    // ------------------------------------------------------------------ setting it
    private static JobScheduler js(Context c) { return (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE); }

    private static Set<String> wanted(Context c) {
        Set<String> s = new HashSet<String>();
        for (String k : Notices.KINDS) if (NoticeStore.wanted(c, k)) s.add(k);
        if (NoticeStore.wanted(c, Notices.RESUME)) s.add(Notices.RESUME);
        return s;
    }

    private static long due(Context c) { return DailyTime.due(System.currentTimeMillis(), NoticeStore.minute(c), ZoneId.systemDefault(), NoticeStore.lastDay(c)); }

    /** Makes the waiting job fit the settings: none, or one at the next time (soon, when today's was missed less than three hours ago). */
    static void sync(Context ctx) {
        Context c = ctx.getApplicationContext();
        if (js(c) == null || active != 0) return;                              // one that runs sets the next itself, and syncs when done
        if (wanted(c).isEmpty()) { cancel(c); return; }
        NoticeStore.first(c);
        long now = System.currentTimeMillis();
        long at = due(c) != DailyTime.NONE ? now + SOON_MS : DailyTime.next(now, NoticeStore.minute(c), ZoneId.systemDefault(), NoticeStore.lastDay(c));
        long has = planned(c);
        if (has > 0 && Math.abs(has - at) < 2 * SOON_MS) return;
        plan(c, at);
    }

    /** When the waiting job is for, in ms; 0 when there is none. */
    static long planned(Context c) {
        JobScheduler j = js(c);
        if (j == null) return 0;
        for (int id : new int[]{ID_A, ID_B}) {
            JobInfo i = id == active ? null : j.getPendingJob(id);
            if (i != null) return i.getExtras().getLong("at", 0);
        }
        return 0;
    }

    private static void plan(Context c, long at) {
        JobScheduler j = js(c);
        int id = active == ID_A ? ID_B : ID_A;
        if (active == 0) j.cancel(ID_B);
        PersistableBundle x = new PersistableBundle();
        x.putLong("at", at);
        long wait = Math.max(1000, at - System.currentTimeMillis());
        try {
            j.schedule(new JobInfo.Builder(id, new ComponentName(c, DailyJob.class)).setMinimumLatency(wait)
                    .setPersisted(true).setExtras(x).build());
        } catch (Throwable t) { android.util.Log.w("StoragePlanner", "The daily job could not be set", t); }
    }

    static void cancel(Context c) {
        JobScheduler j = js(c);
        if (j != null) { j.cancel(ID_A); j.cancel(ID_B); }
        DailyCheck.stop();
    }

    // ------------------------------------------------------------------ running it
    @Override public boolean onStartJob(final JobParameters p) {
        final Context c = getApplicationContext();
        active = p.getJobId();
        plan(c, DailyTime.next(System.currentTimeMillis(), NoticeStore.minute(c), ZoneId.systemDefault(), NoticeStore.lastDay(c)));
        Set<String> kinds = wanted(c);
        long day = due(c);
        if (day != DailyTime.NONE && PlanStore.later(c).due(day, true).isEmpty()) kinds.remove(Notices.LATER);      // nothing due today: the plan need not be loaded for it
        boolean something = !kinds.isEmpty(), shots = kinds.contains(Notices.SHOTS);
        if (AnalysisState.running) kinds.remove(Notices.SHOTS);                 // it has the same tools in hand, and takes the new photos along
        if (!DailyCheck.resumeDue(c)) kinds.remove(Notices.RESUME);
        if (day == DailyTime.NONE || !something) return over();                 // switched off, shown already, or the wrong moment
        if (kinds.isEmpty() && !shots) { NoticeStore.setLastDay(c, day); return over(); }       // nothing to remind you of at today's time: not an hour later either
        if (kinds.isEmpty() || DailyCheck.busy()) { plan(c, System.currentTimeMillis() + AGAIN_MS); return over(); }       // a clean-up or a training: again in a while
        DailyCheck.start(c, day, kinds, new DailyCheck.Done() { public void done(boolean finished, String said) {
            if (active != p.getJobId()) return;                                // Android stopped it meanwhile
            if (!finished && due(c) != DailyTime.NONE) plan(c, System.currentTimeMillis() + AGAIN_MS);
            over();
            jobFinished(p, false);
        } });
        return true;
    }

    private boolean over() {
        active = 0;
        if (wanted(getApplicationContext()).isEmpty()) cancel(getApplicationContext());
        return false;
    }

    /** Android wants the time back: nothing more is shown, and it goes on in a while if the day's is not out yet. */
    @Override public boolean onStopJob(JobParameters p) {
        DailyCheck.stop();
        Context c = getApplicationContext();
        if (due(c) != DailyTime.NONE) plan(c, System.currentTimeMillis() + AGAIN_MS);
        active = 0;
        return false;
    }
}
