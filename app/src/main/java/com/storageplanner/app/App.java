package com.storageplanner.app;

import android.app.Application;
import android.content.Context;

/** The app itself: only makes sure that test mode (debug builds, see TestMode) is in place before anything reads or writes. */
public final class App extends Application {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(TestMode.start(base)); }
}
