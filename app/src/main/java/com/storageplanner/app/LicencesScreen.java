package com.storageplanner.app;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.Licences;

/**
 * Settings > About > Open-source licences: the app's own licence (MIT) and every third-party component with what it is used
 * for, its licence, copyright, source link and the full licence text (core/Licences is the list, the texts are assets).
 */
public final class LicencesScreen extends Screen {
    public LicencesScreen(MainActivity a) { super(a); }

    public String title() { return "Open-source licences"; }

    @Override public String descriptor() { return "licences"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(32));
        sv.addView(content);

        Ui.add(content, Ui.text(a, "Storage Planner is free, open-source software. Its own code is under the MIT licence. The parts below "
                + "come from other people and keep their own licences. Tap one to read its full licence text.", 14, Ui.text2, false), 0);

        Ui.addView(content, Ui.sectionLabel(a, "This app"), 16);
        Ui.addView(content, entryCard(Licences.APP), 8);

        Ui.addView(content, Ui.sectionLabel(a, "Parts made by others"), 20);
        for (Licences.Entry e : Licences.thirdParty()) Ui.addView(content, entryCard(e), 8);

        Ui.add(content, Ui.text(a, "The eyes-open and smile checks are small networks trained for this app on public face collections "
                + "(Closed Eyes In The Wild, SMILEs from Labeled Faces in the Wild). No pictures from those collections are in the app.", 12, Ui.text2, false), 20);
        return sv;
    }

    private View entryCard(final Licences.Entry e) {
        LinearLayout c = Ui.card(a);
        Ui.add(c, Ui.heading(a, e.name, 16), 0);
        Ui.add(c, Ui.text(a, e.use, 13, Ui.text2, false), 2);
        Ui.add(c, Ui.text(a, "Licence: " + e.licence, 14, Ui.text, false), 8);
        Ui.add(c, Ui.text(a, e.copyright, 13, Ui.text2, false), 2);
        Ui.add(c, Ui.text(a, e.url, 13, Ui.text2, false), 2);
        LinearLayout row = Ui.row(a);
        row.addView(Ui.link(a, e.files.length > 1 ? "Read the licence and notice" : "Read the licence", new View.OnClickListener() {
            public void onClick(View v) { a.push(new LicenceTextScreen(a, e.id)); }
        }));
        TextView src = Ui.link(a, "Open source page", new View.OnClickListener() {
            public void onClick(View v) {
                try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(e.url))); }
                catch (Throwable t) { a.toast("No app can open " + e.url); }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(24);
        row.addView(src, lp);
        Ui.addView(c, row, 4);
        return c;
    }
}
