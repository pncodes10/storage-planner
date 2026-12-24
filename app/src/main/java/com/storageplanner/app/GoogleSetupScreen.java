package com.storageplanner.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The one-time setup of Google sign-in: what to create in Google Cloud (with this copy's package name and signing key's
 * SHA-1, ready to copy) and the field for the OAuth client ID it gives. Full steps: docs/GOOGLE-PHOTOS.md.
 */
public final class GoogleSetupScreen extends Screen {
    public GoogleSetupScreen(MainActivity a) { super(a); }

    public String title() { return "Google sign-in setup"; }

    @Override public String descriptor() { return "gphotos-setup"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        LinearLayout L = new LinearLayout(a);
        L.setOrientation(LinearLayout.VERTICAL);
        L.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(L);

        LinearLayout c = Ui.card(a);
        c.addView(Ui.heading(a, "Set up once in Google Cloud", 18));
        Ui.add(c, Ui.text(a, "Only needed for the account features (your Google storage, checking photos you pick). Google lets an app ask for "
                + "these only through an OAuth client that its developer creates:", 14, Ui.text2, false), 6);
        String sha = GoogleAccount.signingSha1(a);
        String[] steps = {
            "1. console.cloud.google.com: create a project (any name).",
            "2. APIs & Services > Library: enable \"Photos Picker API\" and \"Google Drive API\".",
            "3. OAuth consent screen (Google Auth Platform): External, testing mode; add your Google account as a test user. "
                    + "Data access: add the scopes photospicker.mediaitems.readonly and drive.file.",
            "4. Clients > Create client > Android. Package name: " + a.getPackageName() + ". SHA-1: the one below. "
                    + "Then open the client, Advanced settings, and turn on \"Enable custom URI scheme\".",
            "5. Copy the client ID (…apps.googleusercontent.com) into the field below and save. Then Sign in with Google.",
        };
        for (String s : steps) Ui.add(c, Ui.text(a, s, 14, Ui.text, false), 8);
        Ui.add(c, Ui.text(a, "Testing mode signs you out after 7 days; just sign in again.", 13, Ui.text2, false), 8);
        add(L, c, 4);

        LinearLayout id = Ui.card(a);
        id.addView(Ui.heading(a, "This app", 16));
        copyRow(id, "Package name", a.getPackageName());
        copyRow(id, "SHA-1 of its signing key", sha);
        copyRow(id, "Redirect (set by Google for Android clients)", GoogleAccount.REDIRECT_APP);
        Ui.add(id, Ui.text(a, "Every copy installed from this project's releases has the same SHA-1. A copy built with another key needs its own.", 12, Ui.text2, false), 8);
        add(L, id, 16);

        LinearLayout f = Ui.card(a);
        f.addView(Ui.heading(a, "OAuth client", 16));
        final EditText cid = field(f, "Client ID", GoogleAccount.clientId(a), false);
        Ui.add(f, Ui.text(a, "Advanced: a \"Desktop app\" client works too (no SHA-1 needed; it signs in through a local address). For one, also "
                + "enter its client secret; leave it empty for an Android client.", 12, Ui.text2, false), 10);
        final EditText sec = field(f, "Client secret (Desktop app client only)", GoogleAccount.clientSecret(a), true);
        LinearLayout save = Ui.pill(a, "Save", com.storageplanner.R.drawable.ic_check_circle, true);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String s = cid.getText().toString().trim();
                if (!s.isEmpty() && !s.endsWith(".apps.googleusercontent.com")) { a.toast("A client ID ends with .apps.googleusercontent.com"); return; }
                GoogleAccount.setClient(a, s, sec.getText().toString());
                a.toast(s.isEmpty() ? "Google sign-in turned off." : "Saved. Go back and tap Sign in with Google.");
                a.onBackPressed();
            }
        });
        Ui.addView(f, save, 14);
        add(L, f, 16);
        return sv;
    }

    private void add(LinearLayout L, View v, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(top);
        L.addView(v, lp);
    }

    private EditText field(LinearLayout p, String label, String value, boolean secret) {
        Ui.add(p, Ui.text(a, label, 13, Ui.text2, false), 10);
        EditText e = new EditText(a);
        e.setText(value);
        e.setTextColor(Ui.text);
        e.setHintTextColor(Ui.text2);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : 0));
        e.setContentDescription(label);
        e.setMinHeight(dp(48));
        Ui.addView(p, e, 2);
        return e;
    }

    private void copyRow(LinearLayout p, final String label, final String value) {
        LinearLayout r = Ui.row(a);
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(Ui.text(a, label, 12, Ui.text2, false));
        TextView v = Ui.text(a, value, 14, Ui.text, true);
        v.setTextIsSelectable(true);
        t.addView(v);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView copy = Ui.chip(a, "Copy", false);
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, value));
                a.toast("Copied.");
            }
        });
        r.addView(copy);
        Ui.addView(p, r, 10);
    }
}
