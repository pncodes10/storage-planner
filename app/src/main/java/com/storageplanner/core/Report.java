package com.storageplanner.core;

import java.util.Locale;

/** Sizes and dates as the app writes them. Sizes in decimal GB, like Android Settings. */
public final class Report {
    private Report() {}

    /** "12 Nov 2026" for a date read in a picture (stored as UTC midnight). */
    public static String day(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d MMM yyyy", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(ms));
    }

    public static String gb(long b) { return String.format(Locale.US, "%.1f GB", b / 1e9); }
    public static String size(long b) {
        if (b >= 1e9) return String.format(Locale.US, "%.2f GB", b / 1e9);
        if (b >= 1e6) return String.format(Locale.US, "%.1f MB", b / 1e6);
        return String.format(Locale.US, "%.0f KB", b / 1e3);
    }
}
