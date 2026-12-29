package com.storageplanner.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.Report;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * What Clean up changed, one file per row: a removed file (its picture from the Recycle bin), or a file made smaller with
 * the original on the left and the new copy on the right. Opened from the summary ("See what changed", one clean-up) or as
 * History (every clean-up, with a search box: paste a name from the Recycle bin to see what happened to it). Tap a row
 * for what happened and why, and to open the new copy or the original in the bin.
 */
public final class ChangesScreen extends Screen {
    private final String run;          // one clean-up, or null for the whole history (searchable)
    private final List<HistoryStore.Record> shown = new ArrayList<HistoryStore.Record>();
    private Adapter adapter;
    private TextView empty;
    private String query = "";

    private ChangesScreen(MainActivity a, String run) { super(a); this.run = run; }

    static ChangesScreen ofRun(MainActivity a, String run) { return new ChangesScreen(a, run); }
    static ChangesScreen history(MainActivity a) { return new ChangesScreen(a, null); }

    public String title() { return run == null ? "History" : "What changed"; }

    protected View build() {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), 0);
        if (run == null) {
            EditText q = new EditText(a);
            q.setHint("File name, e.g. IMG_2041.jpg");
            q.setSingleLine(true);
            q.setTextColor(Ui.text);
            q.setHintTextColor(Ui.text2);
            q.setContentDescription("Search the history by file name");
            q.setBackground(Ui.bordered(a, Ui.track, Ui.cardBorder, 26));
            q.setPadding(dp(48), 0, dp(16), 0);
            q.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
            q.setHighlightColor(Ui.alpha(Ui.accent, 0x55));
            q.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int i, int c, int af) {}
                public void onTextChanged(CharSequence s, int i, int b, int c) {}
                public void afterTextChanged(Editable e) { query = e.toString(); fill(); }
            });
            android.widget.FrameLayout box = new android.widget.FrameLayout(a);
            box.addView(q, new android.widget.FrameLayout.LayoutParams(-1, dp(52)));
            ImageView mag = Ui.icon(a, com.storageplanner.R.drawable.ic_search, Ui.text2, 22);
            android.widget.FrameLayout.LayoutParams ml0 = new android.widget.FrameLayout.LayoutParams(dp(22), dp(22), android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
            ml0.leftMargin = dp(16);
            box.addView(mag, ml0);
            root.addView(box, new LinearLayout.LayoutParams(-1, -2));
            TextView hint = Ui.text(a, "Paste a name from the Recycle bin to see what happened to that file.", 13, Ui.text2, false);
            hint.setPadding(dp(4), dp(8), dp(4), dp(4));
            root.addView(hint);
        }
        empty = Ui.text(a, "", 15, Ui.text2, false);
        empty.setPadding(dp(4), dp(10), dp(4), dp(10));
        root.addView(empty);
        ListView lv = new ListView(a);
        lv.setDividerHeight(0);
        lv.setClipToPadding(false);
        lv.setPadding(0, 0, 0, dp(16));
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0));
        lv.setVerticalScrollBarEnabled(false);
        adapter = new Adapter();
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) { details(a, shown.get(pos)); }
        });
        root.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1));
        fill();
        return root;
    }

    @Override public void refresh() { if (adapter != null) fill(); }

    private void fill() {
        shown.clear();
        shown.addAll(run != null ? HistoryStore.ofRun(a, run) : HistoryStore.search(a, query));
        adapter.notifyDataSetChanged();
        if (shown.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            empty.setTextColor(Ui.text2);
            empty.setText(run != null ? "Nothing was changed in this clean-up."
                    : query.trim().isEmpty() ? "No clean-up yet." : "No file named like \"" + query.trim() + "\" was in a clean-up.");
        } else {
            long freed = 0;
            for (HistoryStore.Record r : shown) freed += r.freed();
            empty.setVisibility(View.VISIBLE);
            empty.setText(count(shown.size()) + (freed > 0 ? " · freed " + Report.size(freed) : ""));
            empty.setTextColor(Ui.lightBlue);
        }
    }

    private static String count(int n) { return com.storageplanner.core.Piles.count(n, "file"); }

    static String status(HistoryStore.Record r) {
        if (HistoryStore.REMOVED.equals(r.status)) return "Removed: in the Recycle bin";
        if (HistoryStore.BACK.equals(r.status)) return "Removed, then put back where it was";
        if (HistoryStore.KEPT.equals(r.status)) return "Kept: not suggested again";
        if (HistoryStore.SMALLER.equals(r.status)) return "Made smaller: " + Report.size(r.size) + " → " + Report.size(r.copySize) + ", original in the Recycle bin";
        return "Smaller copy made (" + Report.size(r.copySize) + "); the original is still here";
    }

    /** A file at this path as a FileItem, for thumbnails and the viewer; null when it is not there. */
    static FileItem at(String path) {
        if (path == null || path.isEmpty()) return null;
        File f = new File(path);
        if (!f.isFile()) return null;
        return new FileItem(f.getName(), f.getAbsolutePath(), f.length(), f.lastModified());
    }

    /** The original: where it was, or in the bin. */
    static FileItem original(HistoryStore.Record r) {
        FileItem f = at(r.path);
        if (f != null) return f;
        f = at(r.binPath);
        if (f != null) return f;
        String bin = CleanupRun.binPath(r.path);
        if (bin != null) { r.binPath = bin; return at(bin); }
        return null;
    }

    /** What happened to this file and why, with the ways on; the screen on top is refreshed when it is put back. */
    static void details(final MainActivity a, final HistoryStore.Record r) {
        final FileItem orig = original(r), copy = at(r.copy);
        StringBuilder m = new StringBuilder();
        m.append(status(r)).append(".\n\n");
        if (r.why != null && !r.why.isEmpty()) m.append("Why: ").append(r.why).append('\n');
        if (r.pile != null && !r.pile.isEmpty()) m.append("Pile: ").append(r.pile).append('\n');
        m.append("When: ").append(Ui.date(r.time)).append('\n');
        final boolean kept = HistoryStore.KEPT.equals(r.status);
        m.append(kept ? "Is at: " : "Was at: ").append(r.path).append('\n');
        if (r.hasCopy()) m.append("New copy: ").append(r.copy).append(copy == null ? " (no longer there)" : "").append('\n');
        if (!kept && !HistoryStore.COPY.equals(r.status) && !HistoryStore.BACK.equals(r.status))
            m.append(orig != null ? "\nThe original is in the Recycle bin for 30 days. Put back moves it back where it was."
                    : "\nThe original is no longer in the Recycle bin (restored, or removed for good after 30 days).");
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle(r.name).setMessage(m.toString());
        if (copy != null) b.setPositiveButton("Open new copy", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { a.push(new ViewerScreen(a, copy)); }
        });
        if (orig != null) b.setNeutralButton(r.hasCopy() ? "Open original" : "Open file", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { a.push(new ViewerScreen(a, orig)); }
        });
        final boolean inBin = orig != null && !kept && !HistoryStore.COPY.equals(r.status) && !orig.abs.equals(r.path);
        if (inBin) b.setNegativeButton("Put back", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) { putBack(a, r, orig.abs); }
        });
        else {
            FileItem in = null;                               // still on the phone and in the plan: its page, with "Suggest it again"
            for (FileItem f : Session.fileByRel.values()) if (f.abs.equals(r.path)) in = f;
            final FileItem known = in;
            if (kept && known != null) b.setNegativeButton("In your plan", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) { a.push(new DetailScreen(a, Row.forFile(known))); }
            });
            else b.setNegativeButton("Close", null);
        }
        b.show();
    }

    /** Takes the original out of the bin, back where it was (the smaller copy, if any, stays). */
    private static void putBack(final MainActivity a, final HistoryStore.Record r, final String bin) {
        final android.content.Context app = a.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                final boolean ok = TrashAction.putBack(app, bin, r.path);
                AnalysisState.UI.post(new Runnable() {
                    public void run() {
                        if (ok) {
                            r.status = HistoryStore.COPY.equals(r.status) || r.hasCopy() ? HistoryStore.COPY : HistoryStore.BACK;
                            r.binPath = null;
                            HistoryStore.save(a);
                            CleanupRun.putBack(app, r.path);
                            MainActivity.planChanged();
                            a.toast(r.name + " is back where it was." + (r.hasCopy() ? " The smaller copy is still there too." : ""));
                        } else a.toast("Could not put it back from here. Restore it from the Files app's Recycle bin.");
                    }
                });
            }
        }, "put-back").start();
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int i, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                h = new Holder();
                LinearLayout row = Ui.row(a);
                row.setBackground(Ui.bordered(a, Ui.surface, Ui.cardBorder, 18));
                row.setPadding(dp(10), dp(10), dp(12), dp(10));
                row.setMinimumHeight(dp(92));
                h.left = thumb(); h.right = thumb();
                h.arrow = Ui.icon(a, com.storageplanner.R.drawable.ic_arrow_right, Ui.smallerInk, 18);
                row.addView(h.left, new LinearLayout.LayoutParams(dp(68), dp(68)));
                LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(18), dp(18)); al.leftMargin = dp(3); al.rightMargin = dp(3);
                row.addView(h.arrow, al);
                row.addView(h.right, new LinearLayout.LayoutParams(dp(68), dp(68)));
                LinearLayout mid = new LinearLayout(a);
                mid.setOrientation(LinearLayout.VERTICAL);
                h.name = Ui.text(a, "", 15, Ui.text, true);
                Ui.ellipsizeMiddle(h.name);
                h.what = Ui.text(a, "", 13, Ui.text2, false);
                h.why = Ui.text(a, "", 13, Ui.text2, false);
                h.why.setMaxLines(2);
                mid.addView(h.name); mid.addView(h.what); mid.addView(h.why);
                LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, -2, 1); ml.leftMargin = dp(12);
                row.addView(mid, ml);
                LinearLayout cell = new LinearLayout(a);
                cell.setPadding(0, dp(5), 0, dp(5));
                cell.addView(row, new LinearLayout.LayoutParams(-1, -2));
                cell.setTag(h);
                v = cell;
            } else h = (Holder) v.getTag();
            HistoryStore.Record r = shown.get(i);
            h.name.setText(r.name);
            h.what.setText(status(r));
            h.what.setTextColor(HistoryStore.REMOVED.equals(r.status) ? Ui.removeInk : HistoryStore.SMALLER.equals(r.status) ? Ui.smallerInk : Ui.text2);
            h.why.setText(r.why == null ? "" : r.why);
            FileItem o = original(r), c = at(r.copy);
            if (o != null) Thumbs.load(h.left, o, 160); else { h.left.setTag(null); h.left.setImageDrawable(null); }
            h.right.setVisibility(r.hasCopy() ? View.VISIBLE : View.GONE);
            h.arrow.setVisibility(r.hasCopy() ? View.VISIBLE : View.GONE);
            if (c != null) Thumbs.load(h.right, c, 160); else { h.right.setTag(null); h.right.setImageDrawable(null); }
            v.setContentDescription(r.name + ", " + status(r) + ". " + (r.why == null ? "" : r.why) + " Double tap for details.");
            return v;
        }

        private ImageView thumb() {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(Ui.track, dp(12)));
            iv.setClipToOutline(true);
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            return iv;
        }
    }

    private static final class Holder { ImageView left, right, arrow; TextView name, what, why; }
}
