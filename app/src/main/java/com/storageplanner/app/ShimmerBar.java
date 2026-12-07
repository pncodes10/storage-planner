package com.storageplanner.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * Slim rounded progress bar for the analysis: dark track, blue fill that glides to each value, and a soft highlight that
 * keeps travelling along the whole bar while {@link #setActive} is on (even when the fill stands still). The highlight
 * runs only while the view is on screen and the system allows animations. Decorative: hidden from TalkBack (the ring
 * and the texts carry the numbers).
 */
public final class ShimmerBar extends View {
    private float target, shown, pos;
    private boolean active;
    private ValueAnimator glide, sweep;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), shine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path clip = new Path();
    private final Matrix m = new Matrix();
    private LinearGradient shineShader;
    private float bandW;
    private final int heightPx;

    /** @param heightDp thickness of the bar */
    public ShimmerBar(Context c, float heightDp) {
        super(c);
        heightPx = Ui.dp(c, heightDp);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Sets the filled share (0..1). */
    public void set(float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        if (f == target) return;
        target = f;
        if (glide != null) glide.cancel();
        if (!ValueAnimator.areAnimatorsEnabled() || !isShown() || f < shown) { shown = f; invalidate(); return; }
        glide = ValueAnimator.ofFloat(shown, f);
        glide.setDuration(400);
        glide.setInterpolator(new DecelerateInterpolator());
        glide.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator va) { shown = (Float) va.getAnimatedValue(); invalidate(); }
        });
        glide.start();
    }

    /** True while the analysis runs: the highlight travels along the bar. */
    public void setActive(boolean on) {
        if (active == on) return;
        active = on;
        update();
    }

    private void update() {
        boolean want = active && ValueAnimator.areAnimatorsEnabled() && isAttachedToWindow() && isShown()
                && getWindowVisibility() == VISIBLE;
        if (want) {
            if (sweep != null && sweep.isRunning()) return;
            sweep = ValueAnimator.ofFloat(0f, 1f);
            sweep.setDuration(1500);
            sweep.setInterpolator(new LinearInterpolator());
            sweep.setRepeatCount(ValueAnimator.INFINITE);
            sweep.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                public void onAnimationUpdate(ValueAnimator va) { pos = (Float) va.getAnimatedValue(); invalidate(); }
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

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w), heightPx);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float rad = h / 2f;
        clip.reset();
        clip.addRoundRect(new RectF(0, 0, w, h), rad, rad, Path.Direction.CW);
        bandW = Math.max(h * 4f, w * 0.3f);
        int hi = Ui.alpha(0xFFFFFFFF, 0x99);
        shineShader = new LinearGradient(0, 0, bandW, 0, new int[]{Ui.alpha(hi, 0), hi, Ui.alpha(hi, 0)},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), rad = h / 2f;
        p.setShader(null);
        p.setColor(Ui.track);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, rad, rad, p);
        if (shown > 0f) {
            float fw = Math.max(h, w * shown);                 // at least a round dot
            p.setShader(new LinearGradient(0, 0, fw, 0, Ui.gradBlue[0], Ui.gradBlue[1], Shader.TileMode.CLAMP));
            r.set(0, 0, fw, h);
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
        }
        if (sweep != null && shineShader != null) {
            int save = c.save();
            c.clipPath(clip);
            m.setTranslate(-bandW + pos * (w + bandW), 0);
            shineShader.setLocalMatrix(m);
            shine.setShader(shineShader);
            c.drawRect(0, 0, w, h, shine);
            c.restoreToCount(save);
        }
    }
}
