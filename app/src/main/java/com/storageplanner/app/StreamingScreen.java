package com.storageplanner.app;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.storageplanner.R;
import com.storageplanner.core.AppItem;
import com.storageplanner.core.Report;
import com.storageplanner.core.Streaming;

import java.util.List;

/** Video and music apps whose data is probably offline downloads; tap one to open it (only the app can delete them). */
public final class StreamingScreen extends Screen {
    public StreamingScreen(MainActivity a) { super(a); }

    public String title() { return "Downloads in apps"; }

    @Override public String descriptor() { return "streaming"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(28));
        sv.addView(content);
        Ui.addView(content, Ui.titled(Ui.text(a, "Tap an app to open it and delete its downloads there.", 15, Ui.text2, false),
                Ui.info(a, "downloads in apps", "These apps hold more than " + Report.size(Streaming.MIN_DATA_BYTES) + " of data. For video and music apps that is almost always offline downloads.\n\n"
                        + "Android lets only the app itself delete its downloads, so this app can't do it for you.")), 0);
        List<AppItem> apps = Streaming.withDownloads(Session.result != null ? Session.result.apps : null);
        if (apps.isEmpty())
            Ui.add(content, Ui.text(a, "No video or music app holds more than " + Report.size(Streaming.MIN_DATA_BYTES) + " of downloads.", 16, Ui.text, false), 16);
        for (final AppItem app : apps) {
            String where = Streaming.where(app.pkg);
            LinearLayout row = Ui.listRow(a, R.drawable.ic_video, Ui.accent, app.label,
                    "Probably downloads" + (where != null ? " · in the app: " + where : ""), Report.size(app.dataBytes),
                    new View.OnClickListener() { public void onClick(View v) { AppSpace.downloadsDialog(a, app); } });
            row.setContentDescription(app.label + ", about " + Report.size(app.dataBytes) + " of downloads. Double tap to open it and delete them.");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            content.addView(row, lp);
        }
        return sv;
    }
}
