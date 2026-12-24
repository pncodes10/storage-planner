package com.storageplanner.app;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.DialogInterface;
import android.widget.DatePicker;

import com.storageplanner.core.DailyTime;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Notices;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** "Delete later": a day, a week, a month, six months, a year, or a date from the calendar. On that day the app asks; nothing is deleted by itself. */
final class LaterPicker {
    private LaterPicker() {}

    static long ms(long day) { return LocalDate.ofEpochDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(); }
    /** "24 Jan 2027". */
    static String date(long day) { return Ui.date(ms(day)); }

    /** Why this file can't get a day: it could never come in the reminder. Null when it can. */
    static String refuse(FinalPlan.Entry e) { return Notices.refuse(e.file, e.file.favourite); }

    /** Asks for the day; after runs when it was set or forgotten. */
    static void open(final MainActivity a, final FinalPlan.Entry e, final Runnable after) {
        String why = refuse(e);
        if (why != null) { a.toast("Delete later isn't offered for this file: " + why + "."); return; }
        final long today = DailyCheck.today();
        final List<String> l = new ArrayList<String>();
        for (int i = 0; i < DailyTime.LATER.length; i++) l.add(DailyTime.LATER[i] + " · " + date(DailyTime.later(today, i)));
        l.add("Pick a date…");
        if (e.later != 0) l.add("Forget the date (" + date(e.later) + ")");
        new AlertDialog.Builder(a).setTitle("Delete later").setItems(l.toArray(new String[0]), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int i) {
                if (i < DailyTime.LATER.length) set(a, e, DailyTime.later(today, i), after);
                else if (i == DailyTime.LATER.length) calendar(a, e, today, after);
                else { PlanStore.forgetLater(a, e.file.rel); a.toast("Date forgotten."); after.run(); }
            }
        }).setNegativeButton("Cancel", null).show();
    }

    private static void calendar(final MainActivity a, final FinalPlan.Entry e, long today, final Runnable after) {
        LocalDate d = LocalDate.ofEpochDay(e.later > today ? e.later : DailyTime.later(today, 1));
        DatePickerDialog p = new DatePickerDialog(a, new DatePickerDialog.OnDateSetListener() {
            public void onDateSet(DatePicker v, int y, int m, int day) { set(a, e, LocalDate.of(y, m + 1, day).toEpochDay(), after); }
        }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth());
        p.getDatePicker().setMinDate(ms(today + 1));
        p.show();
    }

    private static void set(MainActivity a, FinalPlan.Entry e, long day, Runnable after) {
        if (PlanStore.locked()) { a.toast(PlanStore.lockedText()); return; }
        FinalPlan.Entry now = PlanStore.entry(a, e.file.rel);                     // the plan may have been made again meanwhile
        if (now == null || !PlanStore.setLater(a, now, day)) { a.toast("This file can't get a date."); return; }
        a.toast("The app asks you on " + date(day) + ". Until then a clean-up leaves it alone.");
        after.run();
        if (!NoticeStore.allowed(a, Notices.LATER)) NoticeViews.allow(a);
    }
}
