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
        Ui.add(content, Ui.text(a, "These apps hold more than " + Report.size(Streaming.MIN_DATA_BYTES) + " of data, which for video and music "
                + "apps is almost all offline downloads. Android lets only each app delete its own downloads: tap one to open it.", 15, Ui.text2, false), 8);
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
