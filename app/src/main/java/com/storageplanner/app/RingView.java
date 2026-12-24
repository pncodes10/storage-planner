package com.storageplanner.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;

/**
 * Circular usage ring: dark track, light-blue gradient arc with round caps starting at 12 o'clock, a dark inner disc and
 * centred text ("72" + "%" with a caption such as "Used" below). Call {@link #set}; the content description is set from
 * the spoken text you pass.
 */
public final class RingView extends View {
    private float fraction;
    private String big = "", unit = "", caption = "";
    private int c0 = 0xFF5B8CFF, c1 = 0xFF8FC1FF;
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG), track = new Paint(Paint.ANTI_ALIAS_FLAG),
            disc = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Matrix m = new Matrix();
    private final int sizePx, strokePx;

    /** @param sizeDp outer diameter */
    public RingView(Context c, float sizeDp) {
        super(c);
        sizePx = Ui.dp(c, sizeDp);
        strokePx = Math.round(sizePx * 0.12f);
        arc.setStyle(Paint.Style.STROKE); arc.setStrokeCap(Paint.Cap.ROUND); arc.setStrokeWidth(strokePx);
        track.setStyle(Paint.Style.STROKE); track.setStrokeWidth(strokePx); track.setColor(Ui.track);
        disc.setStyle(Paint.Style.FILL); disc.setColor(0xFF0E1230);
        tp.setTextAlign(Paint.Align.CENTER);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    /**
     * @param fraction filled share 0..1
     * @param big the large figure ("72"); unit the small suffix ("%"); caption the line below ("Used")
     * @param spoken what TalkBack says ("72 percent of storage used")
     */
    public void set(float fraction, String big, String unit, String caption, String spoken) {
        this.fraction = Math.max(0f, Math.min(1f, fraction));
        this.big = big; this.unit = unit; this.caption = caption;
        setContentDescription(spoken);
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(sizePx, sizePx); }

    private float sp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()); }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2;
        float rad = (Math.min(w, h) - strokePx) / 2f;
        oval.set(cx - rad, cy - rad, cx + rad, cy + rad);
        c.drawCircle(cx, cy, rad + strokePx / 2f - 1, disc);                    // inner dark disc fills the whole circle
        c.drawArc(oval, 0, 360, false, track);
        if (fraction > 0f) {
            float end = Math.max(0.02f, fraction);
            SweepGradient g = new SweepGradient(cx, cy, new int[]{c0, c1, c1}, new float[]{0f, end, 1f});
            m.reset(); m.postRotate(-90, cx, cy);
            g.setLocalMatrix(m);
            arc.setShader(g);
            c.drawArc(oval, -90, Math.max(1f, 360f * fraction), false, arc);
        }
        float inner = (rad - strokePx / 2f) * 2f;                                // diameter of the free inner disc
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
