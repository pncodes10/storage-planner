package com.storageplanner.core;

/** One installed app, from PackageManager + StorageStatsManager + UsageStatsManager. */
public final class AppItem {
    public final String pkg;
    public final String label;
    public long codeBytes;        // APK + native libs (StorageStats.getAppBytes)
    public long dataBytes;        // data excluding cache
    public long cacheBytes;       // StorageStats.getCacheBytes
    public long lastUsed = -1;    // epoch ms, -1 = no usage record
    public long firstInstall;     // epoch ms
    public long versionCode;
    public boolean isGame;
    public boolean isSystem;      // preinstalled and not removable
    public boolean hasLauncher;   // appears in the app drawer
    public boolean isEssential;   // current keyboard, launcher, this app ...

    public AppItem(String pkg, String label) { this.pkg = pkg; this.label = label; }

    /** Phones that can run this app are newer: an earlier install date (often 2008 or 2009) is one the phone made up for its own apps. */
    private static final long REAL_DATES = 1262304000000L;          // 1 January 2010

    /** Android has no record that it was ever opened, and its install date says nothing either: "unused 6567 days" would be made up. */
    public boolean neverOpened() { return lastUsed <= 0 && firstInstall < REAL_DATES; }

    /** Days since last use; a recently installed app is never "idle". */
    public double idleDays(long now) {
        long ref = Math.max(lastUsed, firstInstall);
        if (ref <= 0) return 0;
        return (now - ref) / 86400000.0;
    }
}
