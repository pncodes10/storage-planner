package com.storageplanner.app;

import android.app.Application;
import android.content.Context;

/**
 * The app itself: only makes sure that test mode (debug builds, see TestMode) is in place before anything reads or writes.
 * Its base Context is wrapped for that, so the app must have no receiver in the manifest: Android casts the app's base
 * Context to its own class before it calls one, and the app would crash. A job or a service does the same work (DailyJob).
 */
public final class App extends Application {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(TestMode.start(base)); }
}
