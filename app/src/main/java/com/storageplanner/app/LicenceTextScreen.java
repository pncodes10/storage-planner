package com.storageplanner.app;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.storageplanner.core.Licences;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** The full licence text (and notice, where there is one) of one component, read from the app's assets. */
public final class LicenceTextScreen extends Screen {
    private final String id;

    public LicenceTextScreen(MainActivity a, String id) { super(a); this.id = id; }

    private Licences.Entry entry() { return Licences.find(id); }

    public String title() { Licences.Entry e = entry(); return e == null ? "Licence" : e.name; }

    @Override public String descriptor() { return "licence:" + id; }

    private String read(String path) {
        InputStream in = null;
        try {
            in = a.getAssets().open(path);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return out.toString("UTF-8");
        } catch (Throwable t) {
            return "This licence text could not be read from the app (" + path + ").";
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
    }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(32));
        sv.addView(content);
        Licences.Entry e = entry();
        if (e == null) { Ui.add(content, Ui.text(a, "Unknown component.", 14, Ui.text2, false), 0); return sv; }
        Ui.add(content, Ui.heading(a, e.name, 20), 0);
        Ui.add(content, Ui.text(a, e.licence + " - " + e.copyright, 13, Ui.text2, false), 2);
        Ui.add(content, Ui.text(a, e.url, 13, Ui.text2, false), 2);
        for (String[] f : e.files) {
            if (e.files.length > 1) Ui.add(content, Ui.heading(a, f[0], 16), 20);
            android.widget.TextView t = Ui.text(a, read(f[1]), 12, Ui.text, false);
            t.setTypeface(android.graphics.Typeface.MONOSPACE);
            t.setTextIsSelectable(true);
            Ui.add(content, t, 12);
        }
        return sv;
    }
}
