package com.storageplanner.app;

import android.content.Context;

import com.storageplanner.BuildConfig;

/**
 * The one gate for the developer tools (Algorithm Lab and its labs, Google Photos, test mode, loading a model file).
 * They exist only in the debug build (BuildConfig.DEV_TOOLS): in a release build nothing leads to them, whatever an
 * earlier version saved (the old Developer mode switch, an open Lab screen, test mode, a loaded model).
 */
final class Dev {
    private Dev() {}

    /** Debug build. */
    static final boolean TOOLS = BuildConfig.DEV_TOOLS;

    /** Whether the Algorithm Lab shows: a debug build, unless its Developer mode switch is off (it is on by default there). */
    static boolean on(Context c) { return TOOLS && c.getSharedPreferences("finalplan", 0).getBoolean("developer", true); }

    static void setOn(Context c, boolean on) { c.getSharedPreferences("finalplan", 0).edit().putBoolean("developer", on).apply(); }

    /** What the trained model may not do: all limits, always, in a release build; here each can be switched off (Settings > Developer). */
    static com.storageplanner.core.ModelLimits limits(Context c) {
        if (!TOOLS) return com.storageplanner.core.ModelLimits.ALL;
        return new com.storageplanner.core.ModelLimits(limit(c, LIMITS[0]), limit(c, LIMITS[1]), limit(c, LIMITS[2]),
                com.storageplanner.core.ModelLimits.ADD_OVER[strength(c)]);
    }

    /** How strong its delete suggestions are (ModelLimits.STRENGTHS), soft until you choose. The plan changes only while it may add deletes. */
    static int strength(Context c) { return Math.max(0, Math.min(2, c.getSharedPreferences("trained_model", 0).getInt("delete_strength", 0))); }
    static void setStrength(Context c, int s) {
        c.getSharedPreferences("trained_model", 0).edit().putInt("delete_strength", s).apply();
        if (!limit(c, LIMITS[0])) { PlanStore.invalidate(); MainActivity.planChanged(); }
    }

    static final String[] LIMITS = {"limit_added_delete", "limit_protected_delete", "limit_spared_copy"};
    static boolean limit(Context c, String id) { return !TOOLS || c.getSharedPreferences("trained_model", 0).getBoolean(id, true); }
    static void setLimit(Context c, String id, boolean on) { c.getSharedPreferences("trained_model", 0).edit().putBoolean(id, on).apply(); PlanStore.invalidate(); MainActivity.planChanged(); }

    /** Whether a saved screen (Screen.descriptor) is one of the developer tools: opened again only in a debug build. */
    static boolean screen(String d) {
        return d.equals("lab") || d.startsWith("lab:") || d.equals("sample") || d.equals("videolab") || d.equals("ziplab")
                || d.equals("motionlab") || d.startsWith("gphotos") || d.equals("modelrules") || d.equals("pairs");
    }
}
