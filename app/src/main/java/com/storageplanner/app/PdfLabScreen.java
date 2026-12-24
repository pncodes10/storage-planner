package com.storageplanner.app;

import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.PdfCheck;
import com.storageplanner.core.PhotoCategory;
import com.storageplanner.core.Report;
import com.storageplanner.core.TextRules;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Algorithm Lab: PDFs. Pick PDFs and see what the analysis makes of each one (PdfCheck): page 1 drawn, the text read from
 * it, the kind (ticket, receipt, bill, one-time code, important paper, document), the date found, what decided it (the
 * text or the name), and what the plan would do with it under your rules and today's date. Read-only: picked PDFs are
 * copied into the app's own folder first; nothing on the phone is changed. Everything goes to the Lab log, except the text
 * of an ID or important paper.
 */
final class PdfLabScreen extends Screen {
    private static final String[] AREAS = {"download", "document", "wa_doc"};
    private static final String[] AREA_LABEL = {"Download folder", "Documents folder", "WhatsApp documents"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout results;
    private ProgressBar spinner;
    private TextView status;
    private Button pick, areaBtn;
    private int area;
    private boolean busy;
    private AndroidPlatform platform;

    PdfLabScreen(MainActivity a) { super(a); }

    public String title() { return "PDF Lab"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(28));
        sv.addView(root);
        LinearLayout hero = Ui.heroCard(a);
        LinearLayout hr = Ui.row(a);
        hr.addView(Ui.iconTile(a, com.storageplanner.R.drawable.ic_pdf, Ui.lightBlue, 44));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, -2, 1); hl.leftMargin = dp(12);
        hr.addView(Ui.heading(a, "PDF Lab", 20), hl);
        hero.addView(hr);
        Ui.add(hero, Ui.text(a, "Pick PDFs to see what the analysis makes of each: page 1 is drawn and read, then its kind (ticket, receipt, bill, "
                + "one-time code, important paper) decides what the plan does, with your rules and today's date. "
                + "The PDFs are copied into the app first; nothing on the phone changes.", 14, Ui.text2, false), 12);
        pick = Ui.button(a, "Pick PDFs", true);
        pick.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (!busy) a.pickFiles(PdfLabScreen.this, "application/pdf"); } });
        add(hero, pick, 14);
        areaBtn = Ui.button(a, "Treat as: " + AREA_LABEL[area], false);
        areaBtn.setContentDescription("Where to treat the PDFs as coming from: " + AREA_LABEL[area] + ". Double tap to change.");
        areaBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                area = (area + 1) % AREAS.length;
                areaBtn.setText("Treat as: " + AREA_LABEL[area]);
                areaBtn.setContentDescription("Where to treat the PDFs as coming from: " + AREA_LABEL[area] + ". Double tap to change.");
            }
        });
        add(hero, areaBtn, 8);
        Ui.add(hero, Ui.text(a, "Where it came from matters only for an old download (Download folder, over 6 months, 1 MB or more).", 12, Ui.text2, false), 8);
        add(root, hero, 0);
        LinearLayout st = LabKit.section(a, root, com.storageplanner.R.drawable.ic_doc, Ui.amber, "What it found", 14);
        spinner = new ProgressBar(a);
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.accent));
        spinner.setVisibility(View.GONE);
        add(st, spinner, 10);
        status = Ui.text(a, "No PDFs picked yet.", 14, Ui.text2, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.add(st, status, 10);
        results = new LinearLayout(a);
        results.setOrientation(LinearLayout.VERTICAL);
        add(st, results, 4);
        return sv;
    }

    private void add(LinearLayout p, View v, int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(top);
        p.addView(v, l);
    }

    private AndroidPlatform pf() { if (platform == null) platform = new AndroidPlatform(a.getApplicationContext()); return platform; }

    /** Called by MainActivity with the picked PDFs: each is copied, drawn, read and judged, one at a time. */
    void picked(final List<Uri> uris) {
        if (busy) return;
        busy = true;
        pick.setEnabled(false); pick.setAlpha(0.5f);
        spinner.setVisibility(View.VISIBLE);
        results.removeAllViews();
        status.setText("Reading " + uris.size() + (uris.size() == 1 ? " PDF…" : " PDFs…"));
        a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final String areaNow = AREAS[area];
        worker.execute(new Runnable() {
            public void run() {
                LabLog.header(a);
                LabLog.line(a, "\n--- " + LabLog.now() + "  PDF lab: " + uris.size() + " PDFs, treated as " + areaNow);
                File dir = new File(a.getCacheDir(), "pdflab");
                dir.mkdirs();
                int k = 0;
                for (Uri u : uris) {
                    final int n = ++k;
                    ui.post(new Runnable() { public void run() { status.setText("Reading PDF " + n + " of " + uris.size() + "…"); } });
                    try { one(u, dir, n, areaNow); }
                    catch (Throwable t) {
                        LabLog.error(a, "PDF lab", t);
                        final String msg = "PDF " + n + ": failed: " + t;
                        ui.post(new Runnable() { public void run() { card(null, msg); } });
                    }
                }
                ui.post(new Runnable() {
                    public void run() {
                        busy = false; pick.setEnabled(true); pick.setAlpha(1f); spinner.setVisibility(View.GONE);
                        a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        status.setText(uris.size() + (uris.size() == 1 ? " PDF read." : " PDFs read.") + " Details are in the Lab log.");
                        status.announceForAccessibility("PDFs read");
                    }
                });
            }
        });
    }

    /** One PDF, on the worker thread. */
    private void one(Uri u, File dir, int n, String areaNow) throws Exception {
        String name = "file.pdf"; long size = -1, modified = 0;
        Cursor c = a.getContentResolver().query(u, null, null, null, null);
        if (c != null) try {
            if (c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME), si = c.getColumnIndex(OpenableColumns.SIZE),
                    mi = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
                if (mi >= 0 && !c.isNull(mi)) modified = c.getLong(mi);
            }
        } finally { c.close(); }
        // a copy in the app's own folder, one slot per position (overwritten by the next pick; the Lab removes nothing)
        File dst = new File(dir, "pdf" + n + ".pdf");
        InputStream in = a.getContentResolver().openInputStream(u);
        if (in == null) throw new Exception("cannot open " + name);
        FileOutputStream out = new FileOutputStream(dst, false);
        try { byte[] buf = new byte[1 << 16]; int r; while ((r = in.read(buf)) > 0) out.write(buf, 0, r); }
        finally { in.close(); out.close(); }
        if (size < 0) size = dst.length();
        long now = System.currentTimeMillis();
        if (modified <= 0) modified = now;

        StringBuilder s = new StringBuilder();
        s.append(name).append(" · ").append(Report.size(size)).append(" · changed ").append(Math.round((now - modified) / 86400000.0)).append(" days ago\n");
        // read as the analysis reads it: page 1, again in greyscale when it gives few words, page 2 when it is nearly empty
        PdfCheck.Read rd = PdfCheck.read(pf(), dst.getAbsolutePath());
        Bitmap thumb = null;
        TextRules.Words w = rd.drawn ? rd.chosen() : null;
        double aspect = rd.aspect();
        if (!rd.drawn) s.append("Page 1: could not be drawn (damaged or password-protected)\n");
        else {
            s.append(String.format(Locale.US, "Page 1 of %s: %d x %d pt, drawn at %d x %d in %d ms\n", rd.pages > 0 ? String.valueOf(rd.pages) : "?",
                    rd.width, rd.height, rd.w, rd.h, rd.drawMs));
            try {
                Bitmap full = Bitmap.createBitmap(rd.page1, rd.w, rd.h, Bitmap.Config.ARGB_8888);
                int tw = dp(96), th = Math.max(1, (int) (tw / aspect));
                thumb = Bitmap.createScaledBitmap(full, tw, th, true);
                if (thumb != full) full.recycle();
            } catch (Throwable ignored) {}
            rd.page1 = null;
            if (rd.p1 == null) s.append("Text: the text reader is not available on this phone (the name alone decides)\n");
            else {
                s.append(String.format(Locale.US, "Text: page 1 %d words (%d clear)", rd.p1.text.size(), TextRules.goodWords(rd.p1)));
                if (rd.grey != null) s.append(String.format(Locale.US, "; in greyscale %d clear", TextRules.goodWords(rd.grey)));
                if (rd.p2 != null) s.append(String.format(Locale.US, "; page 2 %d clear", TextRules.goodWords(rd.p2)));
                s.append(String.format(Locale.US, " (read in %d ms)\n", rd.readMs));
            }
        }
        TextRules.Verdict v = rd.drawn && rd.p1 == null ? PdfCheck.judge(name, null, aspect, now)
                : PdfCheck.judgeRead(name, rd.drawn, rd.p1, rd.grey, rd.p2, aspect, now);
        String byName = PdfCheck.fromName(name);
        FileItem f = new FileItem(name, dst.getAbsolutePath(), size, modified);
        f.area = areaNow; f.type = "pdf";
        f.pdfPages = Math.max(0, rd.pages);
        com.storageplanner.core.PdfScan.Info si = com.storageplanner.core.PdfScan.read(dst);
        f.pdfScan = si.kind();
        boolean large = size >= PdfCheck.largeBytes;
        f.category = v.kind; f.catDate = v.date; f.pdfVersion = PdfCheck.VERSION;
        boolean secret = PdfCheck.IMPORTANT.equals(v.kind) || PhotoCategory.ID.equals(v.kind) || PdfCheck.UNREAD.equals(v.kind);
        s.append("\nKind: ").append(PhotoCategory.label(v.kind)).append('\n');
        s.append("From the name alone: ").append(byName == null ? "nothing" : PhotoCategory.label(byName)).append('\n');
        if (v.why != null && !v.why.isEmpty()) s.append("Because of: ").append(v.why).append('\n');
        if (v.date > 0) s.append("Date found: ").append(Ui.date(v.date)).append(String.format(Locale.US, " (%d days ago)", Math.round((now - v.date) / 86400000.0))).append('\n');
        s.append("Scan: ").append(si.scanned() ? "yes, the pages are pictures" : si.pictureHeavy() ? "mostly pictures, with some text" : "no")
                .append(" (").append(si).append(")")
                .append(large ? "; large (" + PlanStore.largePdfMb(a) + " MB or more)" : "; not large").append('\n');
        PdfCheck.Decision d = PdfCheck.decide(f, RulesStore.get(a).copy(), now);
        s.append("\nThe plan: ");
        if (d.protectedPaper) s.append(PdfCheck.UNREAD.equals(v.kind) ? "KEEP: it could not be read, so it is never suggested for removal (only an identical copy may go)"
                : "KEEP: an important paper, never suggested for removal (only an identical copy may go)");
        else if (FinalPlan.DELETE.equals(d.action)) s.append("REMOVE").append(d.pile != null ? " (pile: " + d.pile + ")" : "").append(d.why.isEmpty() ? "" : ": " + d.why);
        else if (FinalPlan.COMPRESS.equals(d.action)) s.append("MAKE SMALLER").append(d.why.isEmpty() ? "" : ": " + d.why);
        else s.append("KEEP: nothing applies").append(limit(v.kind, v.date, now, modified));
        if (w != null) {
            String text = TextRules.clean(w);
            if (secret) s.append("\n\nText: not shown (an ID or important paper)");
            else if (!text.isEmpty()) s.append("\n\nText (start): ").append(text.length() > 300 ? text.substring(0, 300) + "…" : text);
        }
        // a scan: make a test smaller copy, as Clean up would (the original pick is untouched; the copy goes to Download/StoragePlanner/compressed)
        if (si.kind() >= 1) {
            File outDir = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
                    "StoragePlanner/compressed/pdf-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new java.util.Date()));
            outDir.mkdirs();
            String base = name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? name.substring(0, name.length() - 4) : name;
            com.storageplanner.tools.PdfShrinker.Outcome so = com.storageplanner.tools.PdfShrinker.shrink(dst, new File(outDir, base + CleanupRun.SUFFIX + ".pdf"));
            for (String line : so.trace) LabLog.line(a, "    shrink: " + line);
            if (so.ok) s.append(String.format(Locale.US, "\n\nTest smaller copy: %s -> %s (saves %.0f%%), worst page SSIM %.3f, %d ms\nSaved in Download/StoragePlanner/compressed",
                    Report.size(so.before), Report.size(so.after), 100.0 - 100.0 * so.after / Math.max(1, so.before), so.worstSsim, so.ms));
            else s.append("\n\nTest smaller copy: none (").append(so.skipped).append(")");
        }
        final String shown = s.toString();
        // the log: everything but the text of a sensitive paper
        LabLog.line(a, "PDF " + n + ": " + shown.replace("\n", "\n    "));
        if (!secret && w != null) LabLog.line(a, "    full text: " + TextRules.clean(w));
        final Bitmap fb = thumb;
        ui.post(new Runnable() { public void run() { card(fb, shown); } });
    }

    /** Why a kind with a time limit is not removed yet: when it will be. */
    private static String limit(String kind, long date, long now, long modified) {
        long day = 86400000L;
        if (PhotoCategory.TICKET.equals(kind)) {
            if (date > 0) return " (a ticket goes 7 days after its date: from " + Ui.date(date + 8 * day) + ")";
            return " (a ticket with no date goes 180 days after it was saved: from " + Ui.date(modified + 181 * day) + ")";
        }
        if (PhotoCategory.PAYMENT.equals(kind) || PhotoCategory.RECEIPT.equals(kind) || PhotoCategory.BILL.equals(kind))
            return " (receipts and bills go after 90 days: from " + Ui.date(modified + 91 * day) + ")";
        if (PhotoCategory.OTP.equals(kind)) return " (a one-time code goes after 1 day)";
        return "";
    }

    private void card(Bitmap thumb, String text) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.bordered(a, Ui.track, Ui.cardBorder, 16));
        c.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout row = Ui.row(a);
        if (thumb != null) {
            ImageView iv = new ImageView(a);
            iv.setImageBitmap(thumb);
            iv.setAdjustViewBounds(true);
            iv.setBackground(Ui.round(Ui.surface2, dp(8)));
            iv.setClipToOutline(true);
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(96), -2); il.rightMargin = dp(12);
            row.addView(iv, il);
        }
        TextView t = Ui.text(a, text, 13, Ui.text, false);
        t.setTextIsSelectable(true);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(row);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(10);
        results.addView(c, l);
    }

    @Override public void onHide() {
        if (!busy && platform != null) { platform.close(); platform = null; }     // the text reader's page goes with it
    }
}
