package com.storageplanner.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.Swipe;

/**
 * One review card that follows the finger: sideways it tilts, and a word shows what letting go will do. Let go far enough
 * or with a flick and it leaves the screen, then says which way (core/Swipe); else it springs back. Inside it a tall card
 * can still scroll: up is a swipe only when there is nothing left to scroll that way, or when it starts on one file's picture.
 */
abstract class SwipeCard extends FrameLayout {
    private final View card;
    private final ScrollView scroll;
    private final TextView word;
    private final int slop;
    private float downX, downY;
    private boolean dragging, gone, onPicture;
    private VelocityTracker speed;

    /** content: the card; scroll: what in it scrolls up and down (may be null). */
    SwipeCard(Context c, View content, ScrollView scroll) {
        super(c);
        this.card = content; this.scroll = scroll;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClipChildren(false);
        addView(content, new LayoutParams(-1, -1));
        word = Ui.text(c, "", 20, 0xFFFFFFFF, true);
        word.setGravity(Gravity.CENTER);
        word.setPadding(Ui.dp(c, 18), Ui.dp(c, 8), Ui.dp(c, 18), Ui.dp(c, 8));
        word.setAlpha(0f);
        word.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams wl = new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        wl.topMargin = Ui.dp(c, 48);
        addView(word, wl);
    }

    /** What this way does, in a word or two, and its colour's action; null when the card can't go that way. */
    abstract String word(Swipe.Way way);
    abstract int color(Swipe.Way way);
    /** The card left the screen that way. */
    abstract void went(Swipe.Way way);
    /** You swiped a way the card can't go: it is back in its place. */
    abstract void refused(Swipe.Way way);

    /** Whether the touched view (or one around it) scrolls sideways itself, as the strip of copies does. */
    private boolean overStrip(MotionEvent ev, int dir) {
        View s = card.findViewById(STRIP);
        return s != null && s.canScrollHorizontally(dir) && over(ev, s);
    }

    private static boolean over(MotionEvent ev, View s) {
        int[] at = new int[2];
        s.getLocationOnScreen(at);
        return ev.getRawX() >= at[0] && ev.getRawX() <= at[0] + s.getWidth() && ev.getRawY() >= at[1] && ev.getRawY() <= at[1] + s.getHeight();
    }
    /** STRIP: the copies next to the best one. PICTURE: one file's picture; a finger that starts on it always swipes, never scrolls. */
    static final int STRIP = 0x5701, PICTURE = 0x5702;

    @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (gone) return true;
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            downX = ev.getRawX(); downY = ev.getRawY(); dragging = false;
            View p = card.findViewById(PICTURE);
            onPicture = p != null && over(ev, p);
            if (speed != null) speed.recycle();
            speed = VelocityTracker.obtain();
        }
        track(ev);
        if (act == MotionEvent.ACTION_MOVE && !dragging) {
            float dx = ev.getRawX() - downX, dy = ev.getRawY() - downY;
            if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) && !overStrip(ev, dx < 0 ? 1 : -1)) return begin(ev);
            if (dy < -slop && -dy > Math.abs(dx) && (scroll == null || !scroll.canScrollVertically(1) || onPicture)) return begin(ev);
        }
        return false;
    }

    private boolean begin(MotionEvent ev) {
        dragging = true;
        downX = ev.getRawX(); downY = ev.getRawY();                     // from here, so the card does not jump
        getParent().requestDisallowInterceptTouchEvent(true);
        return true;
    }

    /** Raw positions: the card moves under the finger, so positions inside it would tremble. */
    private void track(MotionEvent ev) {
        if (speed == null) return;
        MotionEvent raw = MotionEvent.obtain(ev);
        raw.setLocation(ev.getRawX(), ev.getRawY());
        speed.addMovement(raw);
        raw.recycle();
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (gone) return true;
        int act = ev.getActionMasked();
        if (act != MotionEvent.ACTION_DOWN) track(ev);
        float dx = ev.getRawX() - downX, dy = ev.getRawY() - downY;
        if (act == MotionEvent.ACTION_MOVE) {
            if (!dragging) {                                              // began on an empty part of the card
                if (Math.max(Math.abs(dx), -dy) <= slop) return true;
                begin(ev);
                return true;
            }
            follow(dx, dy);
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            Swipe.Way way = Swipe.Way.NONE;
            if (dragging && act == MotionEvent.ACTION_UP && speed != null) {
                speed.computeCurrentVelocity(1000);
                way = Swipe.end(dx, dy, speed.getXVelocity(), speed.getYVelocity(), getWidth(), getHeight());
            }
            if (speed != null) { speed.recycle(); speed = null; }
            boolean was = dragging;
            dragging = false;
            if (!was) return true;
            if (way != Swipe.Way.NONE && word(way) != null) leave(way);
            else { back(); if (way != Swipe.Way.NONE) refused(way); }
        }
        return true;
    }

    private void follow(float dx, float dy) {
        Swipe.Way way = Swipe.leaning(dx, dy);
        String w = way == Swipe.Way.NONE ? null : word(way);
        float hold = w == null ? 0.25f : 1f;                              // it resists where it can't go
        card.setTranslationX(dx * (way == Swipe.Way.UP ? 0.25f : hold));
        card.setTranslationY(Math.min(0, dy) * (way == Swipe.Way.UP ? hold : 0.25f));
        card.setRotation(getWidth() == 0 ? 0 : 7f * card.getTranslationX() / getWidth());
        show(way, w == null ? 0 : Swipe.progress(dx, dy, getWidth(), getHeight()));
    }

    private void show(Swipe.Way way, float p) {
        String w = p <= 0 ? null : word(way);
        if (w == null) { word.setAlpha(0f); return; }
        word.setText(w);
        word.setBackground(Ui.round(color(way), Ui.dp(getContext(), 22)));
        word.setAlpha(0.25f + 0.75f * p);
        word.setScaleX(0.85f + 0.15f * p); word.setScaleY(0.85f + 0.15f * p);
    }

    private void back() {
        word.animate().alpha(0f).setDuration(150).start();
        card.animate().translationX(0).translationY(0).rotation(0).setDuration(180).setListener(null).start();
    }

    /** The card leaves that way (a swipe, or its button), then went() is told. Once per card. */
    void leave(final Swipe.Way way) {
        if (gone) return;
        gone = true;
        show(way, 1f);
        float w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        card.animate().translationX(way == Swipe.Way.LEFT ? -1.2f * w : way == Swipe.Way.RIGHT ? 1.2f * w : 0)
                .translationY(way == Swipe.Way.UP ? -1.1f * h : card.getTranslationY())
                .rotation(way == Swipe.Way.LEFT ? -9 : way == Swipe.Way.RIGHT ? 9 : 0).setDuration(190)
                .setListener(new AnimatorListenerAdapter() {
                    private boolean told;
                    @Override public void onAnimationEnd(Animator an) { if (!told) { told = true; went(way); } }
                }).start();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (speed != null) { speed.recycle(); speed = null; }
    }
}
