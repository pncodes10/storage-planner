package com.storageplanner.app;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** The small round icon in the corner of a picture: blue tick (keep), purple arrow (compress), orange bin (delete). */
final class ActionBadge extends FrameLayout {
    private final ImageView icon;
    private final GradientDrawable disc = new GradientDrawable();
    private final int px;

    ActionBadge(Context c, float sizeDp) {
        super(c);
        px = Ui.dp(c, sizeDp);
        disc.setShape(GradientDrawable.OVAL);
        setBackground(disc);
        icon = new ImageView(c);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int in = Ui.dp(c, sizeDp * 0.58f);
        addView(icon, new FrameLayout.LayoutParams(in, in, Gravity.CENTER));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onMeasure(int ws, int hs) { super.onMeasure(MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY)); }

    /** Shows this action's icon on its solid colour. */
    void set(String action) {
        disc.setColor(Ui.blend(Ui.actionFill(action), 0xFF000000, 0.1f));
        disc.setStroke(Ui.dp(getContext(), 1.5f), 0xFFFFFFFF);
        android.graphics.drawable.Drawable d = getContext().getDrawable(Ui.actionIcon(action)).mutate();
        d.setTint(0xFFFFFFFF);
        icon.setImageDrawable(d);
    }
}
