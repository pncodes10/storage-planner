package com.storageplanner.test;

import com.storageplanner.core.DailyTime;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** When the daily notification is due: late and early jobs, once a day, changed clocks, time zones, daylight saving. */
public final class DailyTimeTest {
    static int checks, fails;
    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata"), BERLIN = ZoneId.of("Europe/Berlin"), NEW_YORK = ZoneId.of("America/New_York");
    static final int EIGHT = 20 * 60;

    static void check(String what, boolean ok) { checks++; if (!ok) { fails++; System.out.println("FAIL " + what); } }
    static long ms(String t, ZoneId z) { return LocalDateTime.parse(t).atZone(z).toInstant().toEpochMilli(); }
    static long day(String d) { return LocalDate.parse(d).toEpochDay(); }
    static long due(String t, int minute, ZoneId z, long last) { return DailyTime.due(ms(t, z), minute, z, last); }

    public static void main(String[] a) {
        long d24 = day("2026-12-24"), none = DailyTime.NONE;
        // ---- around the time
        check("at the time", due("2026-12-24T20:00:00", EIGHT, INDIA, none) == d24);
        check("a job a little early counts", due("2026-12-24T19:55:00", EIGHT, INDIA, none) == d24);
        check("a job much too early does not", due("2026-12-24T19:54:59", EIGHT, INDIA, none) == none);
        check("three hours late still counts", due("2026-12-24T23:00:00", EIGHT, INDIA, none) == d24);
        check("later than that the day is skipped", due("2026-12-24T23:00:01", EIGHT, INDIA, none) == none);
        check("the morning is not the time", due("2026-12-24T08:00:00", EIGHT, INDIA, none) == none);
        check("once a day", due("2026-12-24T20:30:00", EIGHT, INDIA, d24) == none);
        check("yesterday's does not stop today's", due("2026-12-24T20:30:00", EIGHT, INDIA, d24 - 1) == d24);
        check("a day noted by a clock that was ahead does not stop today's", due("2026-12-24T20:30:00", EIGHT, INDIA, d24 + 40) == d24);
        // ---- shortly before midnight: the late hours are on the next date
        check("23:30, at half past midnight: still yesterday's", due("2026-12-25T00:30:00", 23 * 60 + 30, INDIA, none) == d24);
        check("and not again when it was shown", due("2026-12-25T00:30:00", 23 * 60 + 30, INDIA, d24) == none);
        check("00:02, a job at 23:58 is the next day's", due("2026-12-24T23:58:00", 2, INDIA, none) == d24 + 1);
        // ---- the next time
        check("in the morning: today", DailyTime.next(ms("2026-12-24T08:00:00", INDIA), EIGHT, INDIA, DailyTime.NONE) == ms("2026-12-24T20:00:00", INDIA));
        check("at the time: tomorrow", DailyTime.next(ms("2026-12-24T20:00:00", INDIA), EIGHT, INDIA, DailyTime.NONE) == ms("2026-12-25T20:00:00", INDIA));
        check("in the evening: tomorrow", DailyTime.next(ms("2026-12-24T22:00:00", INDIA), EIGHT, INDIA, DailyTime.NONE) == ms("2026-12-25T20:00:00", INDIA));
        check("a job that came two minutes early plans tomorrow", DailyTime.next(ms("2026-12-24T19:58:00", INDIA), EIGHT, INDIA, DailyTime.NONE) == ms("2026-12-25T20:00:00", INDIA));
        check("shown at 18:15 and set back to 20:00: tomorrow", DailyTime.next(ms("2026-12-24T18:20:00", INDIA), EIGHT, INDIA, d24) == ms("2026-12-25T20:00:00", INDIA));
        check("shown yesterday: today", DailyTime.next(ms("2026-12-24T18:20:00", INDIA), EIGHT, INDIA, d24 - 1) == ms("2026-12-24T20:00:00", INDIA));
        check("shown today, asked after the time: tomorrow, not the day after", DailyTime.next(ms("2026-12-24T22:00:00", INDIA), EIGHT, INDIA, d24) == ms("2026-12-25T20:00:00", INDIA));
        long n = ms("2026-12-23T00:00:00", INDIA);
        boolean agree = true;
        for (int i = 0; i < 4 * 288; i++) { long now = n + i * 300000L, x = DailyTime.next(now, EIGHT, INDIA, d24); agree &= x > now && DailyTime.due(x, EIGHT, INDIA, d24) != DailyTime.NONE; }
        check("something can always come at the time it says", agree);
        check("over the end of a year", DailyTime.next(ms("2026-12-31T21:00:00", INDIA), EIGHT, INDIA, DailyTime.NONE) == ms("2027-01-01T20:00:00", INDIA));
        // ---- a new time is set
        check("8 PM set at 8:40 PM: not today any more", DailyTime.justPast(ms("2026-12-24T20:40:00", INDIA), EIGHT, INDIA) == d24);
        check("8 PM set at 7:58 PM: today's still comes", DailyTime.justPast(ms("2026-12-24T19:58:00", INDIA), EIGHT, INDIA) == none);
        check("8 PM set in the morning", DailyTime.justPast(ms("2026-12-24T08:00:00", INDIA), EIGHT, INDIA) == none);
        // ---- another time zone: the job was planned for 20:00 in India and comes at that moment, 15:30 in Berlin
        long flown = ms("2026-12-24T20:00:00", INDIA);
        check("20:00 in India is not the time in Berlin", DailyTime.due(flown, EIGHT, BERLIN, none) == none);
        check("it is planned again for 20:00 in Berlin", DailyTime.next(flown, EIGHT, BERLIN, DailyTime.NONE) == ms("2026-12-24T20:00:00", BERLIN));
        check("shown in India that day: not a second time in Berlin", DailyTime.due(ms("2026-12-24T20:00:00", BERLIN), EIGHT, BERLIN, d24) == none);
        // ---- daylight saving: 2:30 does not exist on 29 March in Berlin, and comes twice on 25 October
        int half3 = 2 * 60 + 30;
        long spring = DailyTime.next(ms("2026-03-28T12:00:00", BERLIN), half3, BERLIN, DailyTime.NONE);
        check("a time that is skipped comes right after the gap", spring == ms("2026-03-29T03:30:00", BERLIN));
        check("and counts for that day", DailyTime.due(spring, half3, BERLIN, none) == day("2026-03-29"));
        long autumn = DailyTime.next(ms("2026-10-24T12:00:00", BERLIN), half3, BERLIN, DailyTime.NONE);
        check("a time that comes twice is taken the first time", autumn == LocalDateTime.parse("2026-10-25T00:30:00").atZone(ZoneId.of("UTC")).toInstant().toEpochMilli());
        check("and not the second", DailyTime.due(autumn + 3600000L, half3, BERLIN, day("2026-10-25")) == none);
        check("20:00 stays 20:00 on the day the clocks change", DailyTime.next(ms("2026-03-08T00:10:00", NEW_YORK), EIGHT, NEW_YORK, DailyTime.NONE) == ms("2026-03-08T20:00:00", NEW_YORK));
        // ---- every minute of three days, with the answer noted each time: once a day, for any time of day
        for (int minute : new int[]{0, 1, half3, 9 * 60, EIGHT, 23 * 60 + 59}) for (ZoneId z : new ZoneId[]{INDIA, BERLIN, NEW_YORK}) {
            long last = none; int shown = 0;
            for (long t = ms("2026-03-27T12:30:00", z), end = t + 3 * 86400000L; t < end; t += 60000L) {
                long d = DailyTime.due(t, minute, z, last);
                if (d == none) continue;
                shown++;
                check("the days go up", last == none || d == last + 1);
                last = d;
            }
            check("three times in three days, minute " + minute + " " + z + " (was " + shown + ")", shown == 3);
        }
        // ---- days for "delete later"
        long jan31 = day("2027-01-31");
        check("a day", DailyTime.later(d24, 0) == day("2026-12-25"));
        check("a week", DailyTime.later(d24, 1) == day("2026-12-31"));
        check("a month after 31 January", DailyTime.later(jan31, 2) == day("2027-02-28"));
        check("six months", DailyTime.later(d24, 3) == day("2027-06-24"));
        check("a year after 29 February", DailyTime.later(day("2028-02-29"), 4) == day("2029-02-28"));
        check("as many words as choices", DailyTime.LATER.length == 5);
        System.out.println((checks - fails) + "/" + checks + " checks of the daily time pass");
        if (fails > 0) System.exit(1);
    }
}
