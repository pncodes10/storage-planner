package com.storageplanner.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The app's design system: palette tokens, fonts, and reusable view builders. The app is always dark (deep navy);
 * every screen is built in code from these helpers so the look stays in one place. Risk is always shown as words as
 * well as colour. Icons are white vector drawables in res/drawable (ic_*), tinted at use: see {@link #icon}.
 *
 * <p>Quick guide: {@link #card} / {@link #heroCard} for containers, {@link #sectionHeader} for titles,
 * {@link #listRow} for "icon | title / subtitle | value ›" rows, {@link #pill} / {@link #button} for actions,
 * {@link #iconButton} for square icon buttons, {@link #progress} for bars, {@link #chip} for filters/tags,
 * {@link #tip} for dismissible hints, {@link #statusDisc} for round state icons.
 */
public final class Ui {
    private Ui() {}

    /** Always true: the app ignores the system light mode. Kept so existing code that reads it still compiles. */
    public static boolean night = true;

    // ------------------------------------------------------------------ palette
    /** Page background, card fill, raised fill, text, secondary text (>= 4.5:1 on cards), hairline, accent and its text. */
    public static int bg, surface, surface2, text, text2, divider, accent, onAccent, meterUsed;
    /** Card border, the dark ring/bar track, and the buttons' dark fill (settings gear, secondary pill). */
    public static int cardBorder, track, btnDark;
    /** Hero card gradient (left to right) and its border; accent gradient ends; tip banner gradient. */
    public static int hero1, hero2, heroBorder, blue, lightBlue, tip1, tip2;
    /** Status / category colours (bright, for icons and ink on dark). */
    public static int green, amber, pink, purple, lavender;
    /** The size strip of a reviewed tile: a green that white words can be read on. */
    public static int reviewed;
    /** Ready-made gradients for {@link #progress}: blue (storage), violet (free-up), green (done). */
    public static int[] gradBlue, gradViolet, gradGreen;

    /**
     * The clean-up screens: removed is orange, kept is blue, made smaller is purple (told apart by lightness and by the
     * words and icons next to them, not by hue alone). The solid colours carry white text; the "ink" ones are for text
     * on the background, and the "tint" ones are dark backgrounds for a banner.
     */
    public static final int REMOVE = 0xFFC2410C, KEEP = 0xFF1D4ED8, SMALLER = 0xFF6D28D9;
    public static int removeInk, keepInk, smallerInk, removeTint, keepTint, smallerTint;
    public static final int[] tier = new int[5], tierBg = new int[5];
    public static final String[] TIER_WORD = {"Safe", "No loss", "Looks identical", "Small quality loss", "Your call"};
    public static final String[] TIER_SPOKEN = {
        "Safe: rebuildable or junk", "No loss: nothing unique is removed", "Looks identical: quality-checked re-encode",
        "Small quality loss", "Your call: deletes something unique, review each item"};

    static { setPalette(); }

    /** Sets the (single, dark) palette. The context is unused; kept so callers need not change. */
    public static void init(Context c) { setPalette(); }

    private static void setPalette() {
        night = true;
        bg = 0xFF0B0F1F; surface = 0xFF161B33; surface2 = 0xFF1E2442; text = 0xFFF4F6FF; text2 = 0xFFA7AECB;
        divider = 0xFF262C4D; accent = 0xFF8AB4FF; onAccent = 0xFF0B1430; meterUsed = 0xFF6B7399;
        cardBorder = 0xFF252B4A; track = 0xFF121733; btnDark = 0xFF1A1F35;
        hero1 = 0xFF1A2250; hero2 = 0xFF2B3F8F; heroBorder = 0x553F5BD0; blue = 0xFF5B8CFF; lightBlue = 0xFF8FC1FF;
        tip1 = 0xFF3B2F8F; tip2 = 0xFF4B3BB0;
        reviewed = 0xFF15803D; green = 0xFF4ADE80; amber = 0xFFF5B544; pink = 0xFFFF5C8A; purple = 0xFF8B7BFF; lavender = 0xFFC9CCFF;
        gradBlue = new int[]{0xFF5B8CFF, 0xFF8FC1FF};
        gradViolet = new int[]{0xFF6D5BFF, 0xFF8AB8FF};
        gradGreen = new int[]{0xFF2E9E62, 0xFF4ADE80};
        int[] t = {0xFF7DD88F, 0xFF8AB4F8, 0xFFCDA5F5, 0xFFFFB86B, 0xFFF2B8B5};
        for (int i = 0; i < 5; i++) { tier[i] = t[i]; tierBg[i] = (t[i] & 0x00FFFFFF) | 0x33000000; }
        removeInk = 0xFFFFB68A; keepInk = 0xFF9DBBFF; smallerInk = 0xFFCDA5F5;
        removeTint = 0xFF3A2418; keepTint = 0xFF17244D; smallerTint = 0xFF2A2358;
    }

    // ------------------------------------------------------------------ basics
    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    /** {@code color} with its alpha set (0..255). */
    public static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    /** {@code a} mixed with {@code b} (t = 0 gives a, 1 gives b), opaque. */
    public static int blend(int a, int b, float t) {
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }

    /** Text view in sp (scales with the user's font size). bold = bold weight; see also {@link #medium}. */
    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    /** Medium weight ("sans-serif-medium"): for labels and buttons. Returns the view. */
    public static <T extends TextView> T medium(T t) {
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** Bold text that TalkBack treats as a heading. */
    public static TextView heading(Context c, String s, float sp) {
        TextView t = text(c, s, sp, text, true);
        if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        return t;
    }

    /** Adds {@code t} to a vertical layout, full width, with a top margin in dp. */
    public static TextView add(LinearLayout parent, TextView t, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(parent.getContext(), topDp);
        parent.addView(t, lp);
        return t;
    }

    /** Adds any view to a vertical layout, full width, with a top margin in dp. */
    public static <T extends View> T addView(LinearLayout parent, T v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(parent.getContext(), topDp);
        parent.addView(v, lp);
        return v;
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(radiusPx);
        return g;
    }

    /** Rounded rectangle with a 1dp border. */
    public static GradientDrawable bordered(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable g = round(fill, dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, 1)), stroke);
        return g;
    }

    /** Gradient-filled rounded rectangle. Orientation e.g. LEFT_RIGHT, TL_BR, TOP_BOTTOM. */
    public static GradientDrawable gradient(Context c, int[] colors, float radiusDp, GradientDrawable.Orientation o) {
        GradientDrawable g = new GradientDrawable(o, colors);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    /** Wraps a view's current background in a press ripple (call after setting the background). Returns the view. */
    public static <T extends View> T pressable(T v) {
        Drawable bgd = v.getBackground();
        Drawable mask = bgd instanceof GradientDrawable && bgd.getConstantState() != null
                ? bgd.getConstantState().newDrawable().mutate() : new android.graphics.drawable.ColorDrawable(0xFFFFFFFF);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bgd, mask));
        v.setClickable(true); v.setFocusable(true);
        return v;
    }

    // ------------------------------------------------------------------ icons
    /** An icon (res/drawable ic_*, white vector) tinted {@code color}, {@code sizeDp} square. Hidden from TalkBack. */
    public static ImageView icon(Context c, int res, int color, float sizeDp) {
        ImageView v = new ImageView(c);
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        v.setImageDrawable(d);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /** Rounded-square tile with a faint {@code tint} wash and the icon in {@code tint}. */
    public static FrameLayout iconTile(Context c, int res, int tint, float sizeDp) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(round(alpha(tint, 0x2E), dp(c, sizeDp * 0.3f)));
        ImageView i = icon(c, res, tint, sizeDp * 0.55f);
        f.addView(i, new FrameLayout.LayoutParams(dp(c, sizeDp * 0.55f), dp(c, sizeDp * 0.55f), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return f;
    }

    /** Round disc (state icon: paused, done ...): dark wash of {@code tint} with the icon in {@code tint}. */
    public static FrameLayout statusDisc(Context c, int res, int tint, float sizeDp) {
        FrameLayout f = new FrameLayout(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(blend(surface, tint, 0.2f));
        f.setBackground(g);
        f.addView(icon(c, res, tint, sizeDp * 0.5f), new FrameLayout.LayoutParams(dp(c, sizeDp * 0.5f), dp(c, sizeDp * 0.5f), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return f;
    }

    /** The app logo: blue gradient rounded square with a white database and a sparkle. */
    public static FrameLayout appTile(Context c, float sizeDp) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(gradient(c, new int[]{0xFF4F7BFF, 0xFF3A3FC4}, sizeDp * 0.28f, GradientDrawable.Orientation.TL_BR));
        int s = dp(c, sizeDp * 0.52f);
        f.addView(icon(c, com.storageplanner.R.drawable.ic_database, 0xFFFFFFFF, sizeDp * 0.52f), new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        int q = dp(c, sizeDp * 0.3f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(q, q, Gravity.BOTTOM | Gravity.RIGHT);
        lp.setMargins(0, 0, dp(c, sizeDp * 0.1f), dp(c, sizeDp * 0.1f));
        f.addView(icon(c, com.storageplanner.R.drawable.ic_sparkle, 0xFFBBD2FF, sizeDp * 0.3f), lp);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return f;
    }

    /** Rounded-square dark button holding one icon (settings gear, back). Needs a spoken description. */
    public static FrameLayout iconButton(Context c, int iconRes, String desc) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(bordered(c, btnDark, cardBorder, 14));
        f.addView(icon(c, iconRes, text, 24), new FrameLayout.LayoutParams(dp(c, 24), dp(c, 24), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        f.setContentDescription(desc);
        return pressable(f);
    }

    /** The info icon next to a title: a tap opens a popup with how it works. What matters for deleting never goes in here. */
    public static FrameLayout info(final Context c, final String title, final CharSequence text) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(round(0, dp(c, 24)));
        f.addView(icon(c, com.storageplanner.R.drawable.ic_info, text2, 20), new FrameLayout.LayoutParams(dp(c, 20), dp(c, 20), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        f.setContentDescription("More about " + title);
        f.setTooltipText("More about " + title);
        f.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            new android.app.AlertDialog.Builder(c).setTitle(title.substring(0, 1).toUpperCase(Locale.ROOT) + title.substring(1)).setMessage(text).setPositiveButton("OK", null).show();
        } });
        return pressable(f);
    }

    /** {@code head} (a title or a line) with its info icon at the right. */
    public static LinearLayout titled(View head, View info) {
        LinearLayout r = row(head.getContext());
        r.addView(head, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(info);
        return r;
    }

    // ------------------------------------------------------------------ containers
    /** The standard dark bordered card (vertical, 16dp padding, 20dp corners). */
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(bordered(c, surface, cardBorder, 20));
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        return l;
    }

    /** The big gradient card with a faint blue border (20dp padding, 24dp corners). Orientation is vertical; change it if needed. */
    public static LinearLayout heroCard(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = gradient(c, new int[]{hero1, hero2}, 24, GradientDrawable.Orientation.TL_BR);
        g.setStroke(Math.max(1, dp(c, 1)), heroBorder);
        l.setBackground(g);
        int p = dp(c, 20);
        l.setPadding(p, p, p, p);
        return l;
    }

    /** Risk badge: coloured pill with the tier word (never colour alone). */
    public static TextView badge(Context c, int r) {
        TextView t = text(c, TIER_WORD[r], 12, tier[r], true);
        t.setBackground(round(tierBg[r], dp(c, 12)));
        t.setPadding(dp(c, 10), dp(c, 3), dp(c, 10), dp(c, 3));
        t.setContentDescription("Risk: " + TIER_SPOKEN[r]);
        return t;
    }

    /** Dismissible hint banner: purple gradient, amber bulb, text, round close button (calls {@code onClose}). */
    public static LinearLayout tip(Context c, String message, final Runnable onClose) {
        LinearLayout l = row(c);
        GradientDrawable g = gradient(c, new int[]{tip1, tip2}, 20, GradientDrawable.Orientation.LEFT_RIGHT);
        g.setStroke(Math.max(1, dp(c, 1)), 0x44A99BFF);
        l.setBackground(g);
        l.setPadding(dp(c, 16), dp(c, 12), dp(c, 10), dp(c, 12));
        l.addView(icon(c, com.storageplanner.R.drawable.ic_bulb, amber, 32));
        TextView t = text(c, message, 14, 0xFFFFFFFF, false);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.leftMargin = dp(c, 14); tl.rightMargin = dp(c, 8);
        l.addView(t, tl);
        if (onClose != null) {
            FrameLayout x = new FrameLayout(c);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL); d.setColor(0x33FFFFFF);
            x.setBackground(d);
            x.addView(icon(c, com.storageplanner.R.drawable.ic_close, 0xFFFFFFFF, 18), new FrameLayout.LayoutParams(dp(c, 18), dp(c, 18), Gravity.CENTER));
            x.setContentDescription("Dismiss tip");
            x.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onClose.run(); } });
            pressable(x);
            l.addView(x, new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
        }
        l.setFocusable(true);
        return l;
    }

    // ------------------------------------------------------------------ buttons
    /** Standard text button: primary = light-blue pill, secondary = dark pill with a border. */
    public static Button button(Context c, String label, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        b.setMinHeight(dp(c, 48)); b.setMinimumHeight(dp(c, 48));
        b.setTextColor(primary ? onAccent : accent);
        b.setBackground(primary ? round(accent, dp(c, 24)) : bordered(c, btnDark, cardBorder, 24));
        b.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        if (Build.VERSION.SDK_INT >= 26) b.setStateListAnimator(null);
        return pressable(b);
    }

    /** Pill button with a leading icon (iconRes, or 0 for none). */
    public static LinearLayout pill(Context c, String label, int iconRes, boolean primary) { return pill(c, label, iconRes, 0, primary); }

    /** Pill button with a trailing arrow ("Clean Now →"). */
    public static LinearLayout pillArrow(Context c, String label, boolean primary) {
        return pill(c, label, 0, com.storageplanner.R.drawable.ic_arrow_right, primary);
    }

    /** Pill button: optional leading and trailing icon (0 = none). Primary = light blue with dark text; else dark with border. */
    public static LinearLayout pill(Context c, String label, int leadIcon, int trailIcon, boolean primary) {
        LinearLayout l = row(c);
        l.setGravity(Gravity.CENTER);
        int ink = primary ? onAccent : text;
        l.setBackground(primary ? round(accent, dp(c, 28)) : bordered(c, btnDark, cardBorder, 28));
        l.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        l.setMinimumHeight(dp(c, 44));
        if (leadIcon != 0) { ImageView i = icon(c, leadIcon, ink, 18); ((LinearLayout.LayoutParams) i.getLayoutParams()).rightMargin = dp(c, 6); l.addView(i); }
        TextView t = text(c, label, primary ? 16 : 14, ink, true);
        t.setGravity(Gravity.CENTER);
        l.addView(t, new LinearLayout.LayoutParams(-2, -2));
        if (trailIcon != 0) { ImageView i = icon(c, trailIcon, ink, 18); ((LinearLayout.LayoutParams) i.getLayoutParams()).leftMargin = dp(c, 6); l.addView(i); }
        l.setContentDescription(label);
        return pressable(l);
    }

    /** Small filter/tag chip. Selected = accent wash with accent text; else a dark chip. Set the click listener yourself. */
    public static TextView chip(Context c, String label, boolean selected) {
        TextView t = text(c, label, 13, selected ? accent : text2, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(selected ? bordered(c, alpha(accent, 0x2E), alpha(accent, 0x88), 16) : bordered(c, btnDark, cardBorder, 16));
        t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        t.setMinHeight(dp(c, 32));
        return pressable(t);
    }

    /** Text-style link row (accent, bold, 48dp tall). */
    public static TextView link(Context c, String s, View.OnClickListener l) {
        TextView t = text(c, s, 15, accent, true);
        t.setMinHeight(dp(c, 48));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setOnClickListener(l);
        return t;
    }

    // ------------------------------------------------------------------ headers and rows
    /** Section header with an accent icon, a 22sp bold title and an optional dark "action →" pill on the right. */
    public static LinearLayout sectionHeader(Context c, int iconRes, String title, String actionLabel, View.OnClickListener onAction) {
        return sectionHeader(c, iconRes, accent, title, 22, text, actionLabel, onAction);
    }

    /** Section header with all knobs: icon (0 = none) + its tint, title size/colour, optional action. */
    public static LinearLayout sectionHeader(Context c, int iconRes, int iconTint, String title, float titleSp, int titleColor,
                                             String actionLabel, View.OnClickListener onAction) {
        LinearLayout r = row(c);
        if (iconRes != 0) { ImageView i = icon(c, iconRes, iconTint, 24); ((LinearLayout.LayoutParams) i.getLayoutParams()).rightMargin = dp(c, 12); r.addView(i); }
        TextView t = text(c, title, titleSp, titleColor, true);
        if (Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (actionLabel != null && onAction != null) {
            LinearLayout p = pillArrow(c, actionLabel, false);
            p.setOnClickListener(onAction);
            r.addView(p, new LinearLayout.LayoutParams(-2, -2));
        }
        return r;
    }

    /** Small uppercase grey label above a group of rows. */
    public static TextView sectionLabel(Context c, String title) {
        TextView h = heading(c, title.toUpperCase(Locale.ROOT), 12);
        h.setTextColor(text2);
        h.setLetterSpacing(0.08f);
        return h;
    }

    /** List row: icon tile | title / subtitle | value ›. Pass null for value or onClick to leave them out. */
    public static LinearLayout listRow(Context c, int iconRes, int tint, String title, String subtitle, String value, View.OnClickListener onClick) {
        return listRow(c, iconTile(c, iconRes, tint, 44), title, subtitle, value, onClick);
    }

    /** List row with any leading view (icon tile, photo mosaic ...). A chevron shows when onClick is set. */
    public static LinearLayout listRow(Context c, View leading, String title, String subtitle, String value, View.OnClickListener onClick) {
        LinearLayout row = row(c);
        row.setBackground(bordered(c, surface, cardBorder, 18));
        row.setPadding(dp(c, 12), dp(c, 12), dp(c, 14), dp(c, 12));
        row.setMinimumHeight(dp(c, 72));
        if (leading != null) {
            ViewGroupParams.ensure(leading, dp(c, 52));
            row.addView(leading);
        }
        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(text(c, title, 16, text, true));
        if (subtitle != null && !subtitle.isEmpty()) mid.addView(text(c, subtitle, 13, text2, false));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1);
        ml.leftMargin = dp(c, leading != null ? 12 : 0); ml.rightMargin = dp(c, 8);
        row.addView(mid, ml);
        if (value != null) row.addView(text(c, value, 15, text, true));
        StringBuilder d = new StringBuilder(title);
        if (subtitle != null && !subtitle.isEmpty()) d.append(", ").append(subtitle);
        if (value != null) d.append(", ").append(value);
        if (onClick != null) {
            ImageView ch = icon(c, com.storageplanner.R.drawable.ic_chevron_right, text2, 22);
            ((LinearLayout.LayoutParams) ch.getLayoutParams()).leftMargin = dp(c, 4);
            row.addView(ch);
            row.setOnClickListener(onClick);
            pressable(row);
            d.append(". Double tap to open.");
        }
        row.setContentDescription(d.toString());
        row.setFocusable(true);
        return row;
    }

    /** Sizes a leading view to a square when it has no LinearLayout params yet. */
    private static final class ViewGroupParams {
        static void ensure(View v, int px) {
            if (!(v.getLayoutParams() instanceof LinearLayout.LayoutParams)) v.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        }
    }

    /** Thick rounded progress bar (gradient fill on the dark track); 10dp tall. fraction 0..1. Hidden from TalkBack. */
    public static BarView progress(Context c, float fraction, int[] gradient) {
        BarView b = new BarView(c);
        b.set(fraction, gradient);
        return b;
    }

    // ------------------------------------------------------------------ layout helpers
    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(divider);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 1) / 2)));
        return v;
    }

    /** Transparent rounded rectangle with a coloured border (selection frame). */
    public static GradientDrawable outlineDrawable(Context c, int color, float widthDp) {
        GradientDrawable g = round(0x00000000, dp(c, 8));
        g.setStroke(dp(c, widthDp), color);
        return g;
    }

    public static void ellipsizeMiddle(TextView t) { t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.MIDDLE); }

    public static String date(long ms) {
        return ms <= 0 ? "unknown" : new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(ms));
    }

    public static String ago(long ms, long now) {
        if (ms <= 0) return "no record";
        long d = (now - ms) / 86400000L;
        if (d < 1) return "today";
        if (d < 60) return d + (d == 1 ? " day ago" : " days ago");
        if (d < 730) return (d / 30) + " months ago";
        return (d / 365) + " years ago";
    }

    // ------------------------------------------------------------------ the three actions, everywhere
    // keep = blue tick, compress = purple arrow, delete = orange bin. Every place that shows what happens to a file uses these.

    /** The icon (res/drawable) of an action: keep ic_check_circle, compress ic_compress, delete ic_trash. */
    public static int actionIcon(String action) {
        return com.storageplanner.core.FinalPlan.DELETE.equals(action) ? com.storageplanner.R.drawable.ic_trash
                : com.storageplanner.core.FinalPlan.COMPRESS.equals(action) ? com.storageplanner.R.drawable.ic_compress
                : com.storageplanner.R.drawable.ic_check_circle;
    }

    /** The colour of an action on the dark background (text and icons): orange, purple, blue. */
    public static int actionInk(String action) {
        return com.storageplanner.core.FinalPlan.DELETE.equals(action) ? removeInk : com.storageplanner.core.FinalPlan.COMPRESS.equals(action) ? smallerInk : keepInk;
    }

    /** The solid fill of an action (white text or icon on it). */
    public static int actionFill(String action) {
        return com.storageplanner.core.FinalPlan.DELETE.equals(action) ? REMOVE : com.storageplanner.core.FinalPlan.COMPRESS.equals(action) ? SMALLER : KEEP;
    }

    /** "Delete", "Compress", "Keep". */
    public static String actionWord(String action) { return com.storageplanner.core.FinalPlan.actionLabel(action); }

    /** The action's icon tinted in its colour, {@code sizeDp} square. */
    public static ImageView actionIconView(Context c, String action, float sizeDp) { return icon(c, actionIcon(action), actionInk(action), sizeDp); }

    /** A text view's look for an action: icon and word in white on its solid fill (a badge over a picture). */
    public static TextView actionBadgeText(Context c, TextView t, String action, String word) {
        t.setText(word);
        t.setTextColor(0xFFFFFFFF);
        t.setBackground(round(blend(actionFill(action), 0xFF000000, 0.15f), dp(c, 12)));
        Drawable d = c.getDrawable(actionIcon(action)).mutate();
        d.setTint(0xFFFFFFFF);
        d.setBounds(0, 0, dp(c, 14), dp(c, 14));
        t.setCompoundDrawablesRelative(d, null, null, null);
        t.setCompoundDrawablePadding(dp(c, 4));
        t.setPadding(dp(c, 8), dp(c, 3), dp(c, 9), dp(c, 3));
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    /** A button for an action: its icon and word; {@code on} fills it with the action's colour, else a dark outline in it. */
    public static LinearLayout actionChip(Context c, String action, String word, boolean on) {
        LinearLayout l = row(c);
        l.setGravity(Gravity.CENTER);
        int ink = on ? 0xFFFFFFFF : actionInk(action);
        l.setBackground(on ? round(actionFill(action), dp(c, 24)) : bordered(c, btnDark, alpha(actionInk(action), 0x66), 24));
        l.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        l.setMinimumHeight(dp(c, 44));
        ImageView i = icon(c, actionIcon(action), ink, 18);
        ((LinearLayout.LayoutParams) i.getLayoutParams()).rightMargin = dp(c, 6);
        l.addView(i);
        l.addView(text(c, word, 14, ink, true), new LinearLayout.LayoutParams(-2, -2));
        l.setContentDescription(word + (on ? ", selected" : ""));
        return pressable(l);
    }
}
