package com.storageplanner.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * Progress ring for the analysis: dark track, blue arc with round caps from 12 o'clock that glides to each new value
 * (about 400 ms), the percentage in the middle, and a soft glow that keeps sweeping round the ring while
 * {@link #setActive} is on, so it is clear work goes on even when the percentage stands still. The sweep runs only when
 * the view is on screen and the system allows animations; otherwise the ring is static. TalkBack reads the text given to
 * {@link #set} (the description changes only when the text does, so nothing is announced every frame).
 */
public final class ProgressRing extends View {
    private float target, shown;
    private String big = "", unit = "", caption = "", spoken = "";
    private boolean active;
    private ValueAnimator glide, sweep;
    private float sweepAngle;
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG), track = new Paint(Paint.ANTI_ALIAS_FLAG),
            glow = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Matrix m = new Matrix();
    private SweepGradient glowShader, arcShader;
    private float arcEnd = -1f;
    private final int sizePx, strokePx;

    /** @param sizeDp outer diameter */
    public ProgressRing(Context c, float sizeDp) {
        super(c);
        sizePx = Ui.dp(c, sizeDp);
        strokePx = Math.round(sizePx * 0.12f);
        arc.setStyle(Paint.Style.STROKE); arc.setStrokeCap(Paint.Cap.ROUND); arc.setStrokeWidth(strokePx);
        track.setStyle(Paint.Style.STROKE); track.setStrokeWidth(strokePx); track.setColor(Ui.track);
        glow.setStyle(Paint.Style.STROKE); glow.setStrokeCap(Paint.Cap.ROUND); glow.setStrokeWidth(strokePx);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    /**
     * @param fraction filled share 0..1
     * @param big the large figure ("72"); unit the small suffix ("%"); caption the line below ("Looked at")
     * @param spoken what TalkBack says ("Analysis 72 percent")
     */
    public void set(float fraction, String big, String unit, String caption, String spoken) {
        float f = Math.max(0f, Math.min(1f, fraction));
        this.big = big; this.unit = unit; this.caption = caption;
        if (!spoken.equals(this.spoken)) { this.spoken = spoken; setContentDescription(spoken); }
        if (f != target) {
            target = f;
            if (glide != null) glide.cancel();
            if (!animOn() || !isShown() || f < shown) { shown = f; }   // a real reset jumps, it does not run backwards
            else {
                glide = ValueAnimator.ofFloat(shown, f);
                glide.setDuration(400);
                glide.setInterpolator(new DecelerateInterpolator());
                glide.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(ValueAnimator va) { shown = (Float) va.getAnimatedValue(); invalidate(); }
                });
                glide.start();
            }
        }
        invalidate();
    }

    /** True while the analysis runs: the glow sweeps round. Off when it finishes, pauses or stops. */
    public void setActive(boolean on) {
        if (active == on) return;
        active = on;
        update();
    }

    private static boolean animOn() { return ValueAnimator.areAnimatorsEnabled(); }

    private void update() {
        boolean want = active && animOn() && isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE;
        if (want) {
            if (sweep != null && sweep.isRunning()) return;
            sweep = ValueAnimator.ofFloat(0f, 360f);
            sweep.setDuration(1800);
            sweep.setInterpolator(new LinearInterpolator());
            sweep.setRepeatCount(ValueAnimator.INFINITE);
            sweep.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator va) { sweepAngle = (Float) va.getAnimatedValue(); invalidate(); }
            });
            sweep.start();
        } else {
            if (sweep != null) { sweep.cancel(); sweep = null; }
            if (glide != null) { glide.cancel(); glide = null; shown = target; }
            invalidate();
        }
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); update(); }
    @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); update(); }
    @Override protected void onVisibilityChanged(View v, int vis) { super.onVisibilityChanged(v, vis); update(); }
    @Override protected void onWindowVisibilityChanged(int vis) { super.onWindowVisibilityChanged(vis); update(); }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(sizePx, sizePx); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float cx = w / 2f, cy = h / 2f;
        int g = Ui.gradBlue[1];
        // a bright head with a fading tail behind it (the last ~110 degrees of the sweep)
        glowShader = new SweepGradient(cx, cy, new int[]{Ui.alpha(g, 0), Ui.alpha(g, 0), Ui.alpha(0xFFFFFFFF, 0xB0)},
                new float[]{0f, 0.7f, 1f});
        arcEnd = -1f;
    }

    private float sp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()); }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2;
        float rad = (Math.min(w, h) - strokePx) / 2f;
        oval.set(cx - rad, cy - rad, cx + rad, cy + rad);
        c.drawArc(oval, 0, 360, false, track);
        if (shown > 0f) {
            float end = Math.max(0.02f, shown);
            if (arcShader == null || Math.abs(end - arcEnd) > 0.001f) {
                arcShader = new SweepGradient(cx, cy, new int[]{Ui.gradBlue[0], Ui.gradBlue[1], Ui.gradBlue[1]}, new float[]{0f, end, 1f});
                arcEnd = end;
            }
            m.reset(); m.postRotate(-90, cx, cy);
            arcShader.setLocalMatrix(m);
            arc.setShader(arcShader);
            c.drawArc(oval, -90, Math.max(1f, 360f * shown), false, arc);
        }
        if (sweep != null && glowShader != null) {
            m.reset(); m.postRotate(sweepAngle - 90, cx, cy);
            glowShader.setLocalMatrix(m);
            glow.setShader(glowShader);
            c.drawArc(oval, 0, 360, false, glow);
        }
        float inner = (rad - strokePx / 2f) * 2f;
        tp.setColor(Ui.text); tp.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        float bigSp = 34, unitSp = 20;
        tp.setTextSize(sp(bigSp));
        float wBig = tp.measureText(big);
        tp.setTextSize(sp(unitSp));
        float wUnit = tp.measureText(unit);
        float k = Math.min(1f, inner * 0.86f / Math.max(1, wBig + wUnit));       // shrink for big fonts
        tp.setTextSize(sp(bigSp) * k);
        wBig = tp.measureText(big);
        float baseBig = cy + sp(bigSp) * k * 0.12f;
        float tx = cx - (wBig + wUnit * k) / 2f;
        tp.setTextAlign(Paint.Align.LEFT);
        c.drawText(big, tx, baseBig, tp);
        tp.setTextSize(sp(unitSp) * k);
        c.drawText(unit, tx + wBig + 1, baseBig, tp);
        tp.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL)); tp.setColor(Ui.text2);
        tp.setTextSize(sp(13) * k); tp.setTextAlign(Paint.Align.CENTER);
        c.drawText(caption, cx, baseBig + sp(15) * k + 4, tp);
    }
}
