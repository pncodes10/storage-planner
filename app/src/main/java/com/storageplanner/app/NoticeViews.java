package com.storageplanner.app;

import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewTreeObserver;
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
     * The card on Home, once there is something to suggest, also while the analysis is paused: that these notifications are on, what they are, and where to change them.
     * None comes before this was on screen (Shown). Where Android blocks them it offers to turn them on; Android's own
     * question is asked once by itself. Null when there is nothing to say.
     */
    static LinearLayout home(final MainActivity a, final Runnable redraw) {
        if (!NoticeStore.supported() || !NoticeStore.anyOn(a)) return null;
        final boolean blocked = !allowed(a);
        if (NoticeStore.cardClosed(a, blocked)) return null;
        final boolean left = AnalysisRunner.paused(a) != null;
        if (left && !found(a)) return null;
        LinearLayout c = Ui.card(a);
        LinearLayout head = Ui.sectionHeader(a, R.drawable.ic_bulb, Ui.amber, blocked ? "Get one suggestion a day" : "One suggestion a day is on", 18, Ui.text, null, null);
        head.addView(Ui.info(a, "the daily suggestion", HOW));
        c.addView(head);
        boolean resume = NoticeStore.on(a, Notices.RESUME);
        Ui.add(c, Ui.text(a, "At " + time(a, NoticeStore.minute(a)) + " a notification shows the biggest file your plan would delete" + (left ? ", found so far" : "") + ". New blurry or blank photos"
                + (resume ? " and a paused analysis" : "") + " can bring one too.", 14, Ui.text, false), 4);
        Ui.add(c, Ui.text(a, "Nothing is deleted before you tap Delete and say yes in the app.", 14, Ui.text, false), 6);
        if (blocked) Ui.add(c, Ui.text(a, "Android doesn't let this app send notifications yet.", 13, Ui.amber, false), 6);
        LinearLayout r = Ui.row(a);
        LinearLayout yes = Ui.pill(a, blocked ? "Allow" : "OK", 0, true), other = Ui.pill(a, blocked ? "No thanks" : "Change", 0, false);
        yes.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (blocked) allow(a); else { NoticeStore.closeCard(a, false); redraw.run(); }
        } });
        other.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            NoticeStore.closeCard(a, blocked);
            if (blocked) { NoticeStore.setOn(a, Notices.BIG, false); NoticeStore.setOn(a, Notices.SHOTS, false); NoticeStore.setOn(a, Notices.RESUME, false); redraw.run(); a.toast("Off. You can turn them on in Settings."); }
            else a.push(new SettingsScreen(a));
        } });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1); l.rightMargin = Ui.dp(a, 10);
        r.addView(yes, l);
        r.addView(other, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.addView(c, r, 14);
        if (!NoticeStore.told(a) || asks(a)) new Shown(a, c);
        return c;
    }

    private static final String HOW = "The biggest file is one of 10 MB or more that your plan would delete. Until everything is analysed, it is the biggest found so far.\n\n"
            + "New blurry or blank photos come only on days when there are some. New camera photos are looked at on the phone.\n\n"
            + "The reminder to resume comes once a day while the analysis is paused.\n\n"
            + "People, favourites and ID documents never come in a notification.\n\n"
            + "Files you set to delete later are reminded of at the same time, also with these switched off.";

    private static Object foundIn;                 // the results in which a file was found that could come

    /** Whether the plan so far has a file that could come in the notification. */
    private static boolean found(MainActivity a) {
        if (Session.ub != null && foundIn == Session.ub) return true;
        int n = 0;
        for (com.storageplanner.core.FinalPlan.Entry e : NoticeStore.get(a).biggest(PlanStore.entries(a), DailyCheck.today()))
            if (Notices.refuse(e.file, e.file.favourite) == null) { foundIn = Session.ub; return true; }
            else if (++n == 200) break;                                       // it reads the start of some files: enough for one drawing of Home
        return false;
    }

    /** Whether Android's question is still to be asked by the app itself, once. */
    private static boolean asks(MainActivity a) { return !allowed(a) && canAsk(a) && !NoticeStore.asked(a); }

    /**
     * Waits until the card is really on the screen: the app open, Home on top, most of the card in view, for a moment. Home is
     * also drawn in the background and under other screens (an analysis usually ends there), and that tells nobody anything.
     * Only then the app counts as having told you, and Android's question follows, in one step.
     */
    private static final class Shown implements Runnable, View.OnAttachStateChangeListener, ViewTreeObserver.OnScrollChangedListener, ViewTreeObserver.OnWindowFocusChangeListener {
        private static final long MS = 700;
        private final MainActivity a;
        private final View card;
        private final Rect r = new Rect();
        private ViewTreeObserver on;
        private long since;                        // 0: not in view

        Shown(MainActivity a, View card) { this.a = a; this.card = card; card.addOnAttachStateChangeListener(this); }

        @Override public void onViewAttachedToWindow(View v) {
            on = v.getViewTreeObserver();
            on.addOnScrollChangedListener(this); on.addOnWindowFocusChangeListener(this);
            v.post(this);
        }

        @Override public void onViewDetachedFromWindow(View v) { off(); }

        private void off() {
            card.removeCallbacks(this);
            if (on != null && on.isAlive()) { on.removeOnScrollChangedListener(this); on.removeOnWindowFocusChangeListener(this); }
            on = null; since = 0;
        }

        @Override public void onScrollChanged() { if (since == 0 || !inView()) run(); }
        @Override public void onWindowFocusChanged(boolean has) { run(); }

        private boolean inView() {
            return a.homeOpen() && card.isShown() && card.hasWindowFocus() && card.getHeight() > 0 && card.getGlobalVisibleRect(r)
                    && r.height() >= Math.min(card.getHeight() * 3 / 4, a.getWindow().getDecorView().getHeight() / 2);      // a card with very large letters may never fit whole
        }

        @Override public void run() {
            card.removeCallbacks(this);
            if (on == null) return;
            if (!inView()) { since = 0; return; }                 // scrolling, coming back to Home or closing what lies on top looks again
            long now = SystemClock.uptimeMillis();
            if (since == 0) since = now;
            if (now - since < MS) { card.postDelayed(this, MS - (now - since)); return; }
            card.removeOnAttachStateChangeListener(this);
            off();
            NoticeStore.setTold(a);
            if (asks(a)) { NoticeStore.setAsked(a, true); a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_ONCE); }
        }
    }

    /** Android 13 and newer ask a question for it; before that, notifications are switched off only by hand. */
    private static boolean canAsk(MainActivity a) {
        return Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /** Android's question, or its settings page where it does not ask any more. */
    static void allow(MainActivity a) {
        if (canAsk(a)) { NoticeStore.setAsked(a, true); a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_TAPPED); }
        else androidSettings(a);
    }

    static void androidSettings(MainActivity a) {
        try { a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())); }
        catch (Throwable t) { a.toast("Open Android's settings for this app and allow notifications."); }
    }

    /** From MainActivity: what you answered; not answered: Android did not show its question, so it may come another time. */
    static void answered(MainActivity a, int code, boolean yes, boolean answered) {
        if (code == REQ_ONCE && !answered) { NoticeStore.setAsked(a, false); return; }
        if (code == REQ_TAPPED && !yes) androidSettings(a);                       // Android refuses without asking after two times no
        DailyJob.sync(a);
    }

    /** For the section's info icon in Settings. */
    static String how() { return NoticeStore.supported() ? HOW : "The reminder to resume comes once a day while the analysis is paused, with the number of files left and a button to carry on."; }

    // ------------------------------------------------------------------ Settings
    static void settings(final MainActivity a, LinearLayout c, final Runnable redraw) {
        boolean files = NoticeStore.supported();
        if (files) toggle(a, c, Notices.BIG, "Biggest file, once a day", "One your plan would delete.", redraw);
        if (files) toggle(a, c, Notices.SHOTS, "New blurry or blank photos", "On days when there are some.", redraw);
        toggle(a, c, Notices.RESUME, "Reminder to resume", "Once a day while the analysis is paused.", redraw);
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
        if (files) Ui.add(c, Ui.text(a, "Nothing is deleted before you say yes in the app.", 13, Ui.text2, false), 8);
        if (NoticeStore.allowed(a, Notices.BIG) && NoticeStore.allowed(a, Notices.LATER) && NoticeStore.allowed(a, Notices.RESUME)) return;
        Ui.add(c, Ui.text(a, "Android blocks notifications of this app, or some of these, so they can't come.", 14, Ui.amber, true), 10);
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
