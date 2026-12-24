package com.storageplanner.core;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * When the daily notification is due: at one time of day, by the clock on the wall. Android's jobs count elapsed time, so
 * after a changed clock or another time zone a job comes at the wrong moment: each time it asks here whether now is the
 * time. Days are epoch days (LocalDate.toEpochDay). Pure Java.
 */
public final class DailyTime {
    private DailyTime() {}

    static final long MINUTE = 60000L;
    /** A job may come this much early and still count, and this much late (the phone slept, or a battery saver held it). */
    public static final long EARLY_MS = 5 * MINUTE, LATE_MS = 180 * MINUTE;

    /** No day: nothing was shown yet, or it is not the time. */
    public static final long NONE = Long.MIN_VALUE;

    /** The moment of this day's time; a time that daylight saving skips comes right after the gap. */
    static long at(LocalDate day, int minuteOfDay, ZoneId z) {
        return day.atTime(minuteOfDay / 60, minuteOfDay % 60).atZone(z).toInstant().toEpochMilli();
    }

    static LocalDate date(long now, ZoneId z) { return Instant.ofEpochMilli(now).atZone(z).toLocalDate(); }

    public static long today(long now, ZoneId z) { return date(now, z).toEpochDay(); }

    /**
     * The day whose notification is due now: its time is at most EARLY_MS ahead or LATE_MS ago, and it is not lastDay (the
     * last one shown). NONE when now is not the time. A time shortly before midnight still belongs to its own day.
     */
    public static long due(long now, int minuteOfDay, ZoneId z, long lastDay) {
        LocalDate d = date(now, z);
        for (LocalDate day : new LocalDate[]{d.plusDays(1), d, d.minusDays(1)}) {
            long t = at(day, minuteOfDay, z);
            if (now >= t - EARLY_MS && now <= t + LATE_MS) return day.toEpochDay() == lastDay ? NONE : day.toEpochDay();
        }
        return NONE;
    }

    /** The day whose time is over but still in the late hours (due would give it): to leave it out after a new time was set. */
    public static long justPast(long now, int minuteOfDay, ZoneId z) {
        long d = due(now, minuteOfDay, z, NONE);
        return d != NONE && at(LocalDate.ofEpochDay(d), minuteOfDay, z) <= now ? d : NONE;
    }

    /**
     * The next time after now. One that is only minutes away counts as now, so it gives the one after it. Not on lastDay, whose
     * notification has come already (due would give nothing then): after a later time was set, the next one is tomorrow.
     */
    public static long next(long now, int minuteOfDay, ZoneId z, long lastDay) {
        LocalDate d = date(now, z);
        long t = at(d, minuteOfDay, z);
        while (now >= t - EARLY_MS || d.toEpochDay() == lastDay) { d = d.plusDays(1); t = at(d, minuteOfDay, z); }
        return t;
    }

    /** What "delete later" offers, in the order shown. */
    public static final String[] LATER = {"1 day", "1 week", "1 month", "6 months", "1 year"};

    /** The day this choice falls on (a month after 31 January is the last day of February). */
    public static long later(long today, int choice) {
        LocalDate d = LocalDate.ofEpochDay(today);
        switch (choice) {
            case 0: return d.plusDays(1).toEpochDay();
            case 1: return d.plusWeeks(1).toEpochDay();
            case 2: return d.plusMonths(1).toEpochDay();
            case 3: return d.plusMonths(6).toEpochDay();
            default: return d.plusYears(1).toEpochDay();
        }
    }
}
