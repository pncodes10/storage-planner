package com.storageplanner.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * Where the browser comes back after "Sign in with Google" (com.storageplanner:/oauth2redirect?code=...): hands the
 * answer to {@link GoogleAccount} and brings the app back to the front. Shows nothing itself.
 */
public final class OAuthActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(TestMode.wrap(base)); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri u = getIntent() != null ? getIntent().getData() : null;
        if (Dev.TOOLS && u != null && "/oauth2redirect".equals(u.getPath())) GoogleAccount.onRedirect(this, u);
        Intent i = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startActivity(i); } catch (Throwable ignored) {}
        finish();
    }
}
