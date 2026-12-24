package com.storageplanner.app;

import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TimePicker;

import com.storageplanner.R;
import com.storageplanner.core.Notices;

import java.util.Calendar;
import java.util.Date;

/** What the app says about the daily notifications: the card on Home that explains them once, and their part of Settings. */
final class NoticeViews {
    private NoticeViews() {}

    /** Permission request codes: the one time the app asks by itself, and after you tapped "Allow". */
    static final int REQ_ONCE = 5, REQ_TAPPED = 6;

    static String time(MainActivity a, int minute) {
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, minute / 60); t.set(Calendar.MINUTE, minute % 60);
        return DateFormat.getTimeFormat(a).format(t.getTime());
    }

    private static boolean allowed(MainActivity a) { return NoticeStore.allowed(a, Notices.BIG) || NoticeStore.allowed(a, Notices.SHOTS); }

    /**
     * The card on Home, after a finished analysis: that these notifications are on, what they are, and where to change them.
     * None comes before this was on screen. Where Android blocks them it offers to turn them on; Android's own question is
     * asked once by itself. Null when there is nothing to say.
     */
    static LinearLayout home(final MainActivity a, final Runnable redraw) {
        if (!NoticeStore.supported() || !NoticeStore.anyOn(a)) return null;
        final boolean blocked = !allowed(a);
        if (NoticeStore.cardClosed(a, blocked)) return null;
        LinearLayout c = Ui.card(a);
        c.addView(Ui.sectionHeader(a, R.drawable.ic_bulb, Ui.amber, blocked ? "Get one suggestion a day" : "One suggestion a day is on", 18, Ui.text, null, null));
        Ui.add(c, Ui.text(a, "At " + time(a, NoticeStore.minute(a)) + " a notification shows the biggest file your plan would delete, from 10 MB. On days with new blurry or blank shots, a second one shows those.", 14, Ui.text, false), 8);
        Ui.add(c, Ui.text(a, "People, favourites and ID documents never come in one. Nothing is deleted before you tap Delete and say yes in the app.", 13, Ui.text2, false), 6);
        if (blocked) Ui.add(c, Ui.text(a, "Android doesn't let this app send notifications yet.", 13, Ui.amber, false), 6);
        LinearLayout r = Ui.row(a);
        LinearLayout yes = Ui.pill(a, blocked ? "Allow" : "OK", 0, true), other = Ui.pill(a, blocked ? "No thanks" : "Change", 0, false);
        yes.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (blocked) allow(a); else { NoticeStore.closeCard(a, false); redraw.run(); }
        } });
        other.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            NoticeStore.closeCard(a, blocked);
            if (blocked) { NoticeStore.setOn(a, Notices.BIG, false); NoticeStore.setOn(a, Notices.SHOTS, false); redraw.run(); a.toast("Off. You can turn them on in Settings."); }
            else a.push(new SettingsScreen(a));
        } });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1); l.rightMargin = Ui.dp(a, 10);
        r.addView(yes, l);
        r.addView(other, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.addView(c, r, 14);
        NoticeStore.setTold(a);
        if (blocked && canAsk(a) && !NoticeStore.asked(a)) {
            NoticeStore.setAsked(a);
            c.postDelayed(new Runnable() { public void run() { if (MainActivity.current == a) a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_ONCE); } }, 700);
        }
        return c;
    }

    /** Android 13 and newer ask a question for it; before that, notifications are switched off only by hand. */
    private static boolean canAsk(MainActivity a) {
        return Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /** Android's question, or its settings page where it does not ask any more. */
    static void allow(MainActivity a) {
        if (canAsk(a)) { NoticeStore.setAsked(a); a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_TAPPED); }
        else androidSettings(a);
    }

    static void androidSettings(MainActivity a) {
        try { a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())); }
        catch (Throwable t) { a.toast("Open Android's settings for this app and allow notifications."); }
    }

    /** From MainActivity: what you answered. */
    static void answered(MainActivity a, int code, boolean yes) {
        if (code == REQ_TAPPED && !yes) androidSettings(a);                       // Android refuses without asking after two times no
        DailyJob.sync(a);
    }

    // ------------------------------------------------------------------ Settings
    static void settings(final MainActivity a, LinearLayout c, final Runnable redraw) {
        toggle(a, c, Notices.BIG, "Biggest file, once a day", "The biggest file your plan would delete, from 10 MB.", redraw);
        toggle(a, c, Notices.SHOTS, "New blurry or blank shots", "Only on days when there are some. New photos and screenshots are looked at on the phone.", redraw);
        final int m = NoticeStore.minute(a);
        LinearLayout when = Ui.pill(a, "At " + time(a, m) + " · change", 0, false);
        when.setContentDescription("Time of the notifications: " + time(a, m) + ". Double tap to change.");
        when.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            new TimePickerDialog(a, new TimePickerDialog.OnTimeSetListener() {
                public void onTimeSet(TimePicker p, int h, int min) { NoticeStore.setMinute(a, h * 60 + min); redraw.run(); }
            }, m / 60, m % 60, DateFormat.is24HourFormat(a)).show();
        } });
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2); wl.topMargin = Ui.dp(a, 14);
        c.addView(when, wl);
        long next = DailyJob.planned(a);
        if (next > 0) Ui.add(c, Ui.text(a, "Next look: " + Ui.date(next) + ", " + DateFormat.getTimeFormat(a).format(new Date(next)) + ". Android may be some minutes late.", 13, Ui.text2, false), 8);
        Ui.add(c, Ui.text(a, "Files you set to delete later are reminded of at the same time, also with both switches off. "
                + "People, favourites and ID documents never come in a notification, and nothing is deleted before you say yes in the app.", 13, Ui.text2, false), 8);
        if (NoticeStore.allowed(a, Notices.BIG) && NoticeStore.allowed(a, Notices.LATER)) return;
        Ui.add(c, Ui.text(a, "Android blocks these notifications, so none can come.", 14, Ui.amber, true), 10);
        LinearLayout ok = Ui.pill(a, "Allow notifications", 0, true);
        ok.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { allow(a); } });
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(-2, -2); ol.topMargin = Ui.dp(a, 10);
        c.addView(ok, ol);
    }

    private static void toggle(final MainActivity a, LinearLayout c, final String kind, String title, String sub, final Runnable redraw) {
        LinearLayout row = Ui.row(a), col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(a, title, 16, Ui.text, true));
        col.addView(Ui.text(a, sub, 13, Ui.text2, false));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        Switch s = new Switch(a);
        s.setChecked(NoticeStore.on(a, kind));
        s.setContentDescription(title);
        int[][] st = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(st, new int[]{Ui.accent, Ui.text2}));
        s.setTrackTintList(new ColorStateList(st, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x44)}));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() { public void onCheckedChanged(CompoundButton b, boolean on) {
            NoticeStore.setOn(a, kind, on);
            if (on && !NoticeStore.allowed(a, kind)) allow(a);
            redraw.run();
        } });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2); sl.leftMargin = Ui.dp(a, 12);
        row.addView(s, sl);
        Ui.addView(c, row, 12);
    }
}
