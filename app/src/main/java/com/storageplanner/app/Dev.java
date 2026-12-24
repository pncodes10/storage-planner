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

    /** Whether a saved screen (Screen.descriptor) is one of the developer tools: opened again only in a debug build. */
    static boolean screen(String d) {
        return d.equals("lab") || d.startsWith("lab:") || d.equals("sample") || d.equals("videolab") || d.equals("ziplab")
                || d.equals("motionlab") || d.startsWith("gphotos");
    }
}
