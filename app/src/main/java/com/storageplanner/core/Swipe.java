package com.storageplanner.core;

/**
 * What a drag on a review card means: left, right, up, or nothing (the card springs back). The way it moved most decides;
 * it counts from a quarter of the card's width (a fifth of its height for up), or on a clear flick in that direction.
 * Pure Java; the card (app/SwipeCard) tells it how far the finger went and how fast.
 */
public final class Swipe {
    private Swipe() {}

    public enum Way { NONE, LEFT, RIGHT, UP }

    /** Share of the card's width (left, right) and height (up) from which a drag counts. */
    public static final float SIDE = 0.25f, UP = 0.2f;
    /** A flick: this many card widths (heights) a second, after at least this share of the card. */
    public static final float FLICK = 1.2f, FLICK_MIN = 0.06f;

    /** The way the finger went so far, before it is far enough: what the card shows while it follows. NONE for down. */
    public static Way leaning(float dx, float dy) {
        if (dx == 0 && dy == 0) return Way.NONE;
        if (Math.abs(dx) >= Math.abs(dy)) return dx < 0 ? Way.LEFT : Way.RIGHT;
        return dy < 0 ? Way.UP : Way.NONE;
    }

    /** How sure the drag is, 0 to 1 (1: letting go now counts). */
    public static float progress(float dx, float dy, float w, float h) {
        Way way = leaning(dx, dy);
        if (way == Way.NONE || w <= 0 || h <= 0) return 0;
        return Math.min(1f, way == Way.UP ? -dy / (h * UP) : Math.abs(dx) / (w * SIDE));
    }

    /** The finger is lifted at dx, dy (px from where it began) with this speed (px a second), on a card of w x h px. */
    public static Way end(float dx, float dy, float vx, float vy, float w, float h) {
        Way way = leaning(dx, dy);
        if (way == Way.NONE || w <= 0 || h <= 0) return Way.NONE;
        // along the way it went: how far, and how fast it still goes (below 0: on its way back)
        float far = way == Way.UP ? -dy / h : Math.abs(dx) / w;
        float speed = way == Way.UP ? -vy / h : (way == Way.LEFT ? -vx : vx) / w;
        if (speed < -FLICK) return Way.NONE;                          // thrown back: you changed your mind
        return far >= (way == Way.UP ? UP : SIDE) || far >= FLICK_MIN && speed >= FLICK ? way : Way.NONE;
    }
}
