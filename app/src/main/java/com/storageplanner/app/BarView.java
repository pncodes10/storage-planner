package com.storageplanner.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Thick rounded progress bar: a dark track with a gradient fill (round ends). Decorative: put the numbers in the text
 * next to it (it is hidden from TalkBack). Create with {@link Ui#progress}; give it width in its layout params.
 */
public final class BarView extends View {
    private float fraction;
    private int[] colors = {0xFF5B8CFF, 0xFF8FC1FF};
    private int trackColor = Ui.track;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final int heightPx;

    public BarView(Context c) { this(c, 10); }

    /** @param heightDp thickness of the bar */
    public BarView(Context c, float heightDp) {
        super(c);
        heightPx = Ui.dp(c, heightDp);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Sets the filled share (0..1) and the fill gradient (left colour first; one colour = solid). */
    public void set(float fraction, int[] gradient) {
        this.fraction = Math.max(0f, Math.min(1f, fraction));
        if (gradient != null && gradient.length > 0) colors = gradient;
        invalidate();
    }

    public void setTrack(int color) { trackColor = color; invalidate(); }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w), heightPx);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), rad = h / 2f;
        p.setShader(null);
        p.setColor(trackColor);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, rad, rad, p);
        if (fraction <= 0f) return;
        float fw = Math.max(h, w * fraction);                 // at least a round dot
        int c0 = colors[0], c1 = colors[colors.length - 1];
        p.setShader(new LinearGradient(0, 0, fw, 0, c0, c1, Shader.TileMode.CLAMP));
        r.set(0, 0, fw, h);
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(null);
    }
}
