package com.storageplanner.app;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.PictureIndex;
import com.storageplanner.core.PictureQuery;
import com.storageplanner.core.Report;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Search your pictures by tag: tags that exist as chips (with how many pictures have each) and typing with suggestions as you
 * type. Only analysed pictures are searched; the coverage line says how many that is and offers to analyse more (the
 * normal analysis, which skips pictures it already did) and to download Mirage. Results are a grid; pick pictures to keep,
 * compress or delete them (through PlanStore, like the Review plan). Scrolling the results does not count as reviewing.
 */
public final class SearchScreen extends Screen implements PictureGrid.Host {
    private static final String[] AGE_LABEL = {"Any time", "Last 30 days", "Last year", "Older than a year"};
    private static final String[] SIZE_LABEL = {"Any size", "Over 1 MB", "Over 5 MB", "Under 1 MB"};

    private String initialText = "";
    private final List<String> terms = new ArrayList<String>();
    private EditText field;
    private LinearLayout pickedRow, results, emptyBox, suggRow, actions, coverageSmall;
    private HorizontalScrollView pickedScroll;
    private ScrollView emptyScroll;
    private TextView summary, noResults;
    private LinearLayout ageBtn, sizeBtn, selectBtn, undoBtn;
    private LinearLayout keepChip, compressChip, deleteChip;
    private TextView status;
    private PictureGrid grid;
    private List<FileItem> shown = new ArrayList<FileItem>();
    private int age, size;
    private boolean selecting, confirmId;
    private final Set<String> picked = new HashSet<String>();
    private PictureActions.Result lastUndo;
    private String lastKey = "";
    private final Runnable later = new Runnable() { public void run() { update(); } };

    public SearchScreen(MainActivity a) { super(a); }

    /** Opens with this text already typed. */
    public SearchScreen(MainActivity a, String text) { super(a); initialText = text == null ? "" : text; }

    /** From a descriptor: the typed text, then picked tags, separated by tabs. */
    static SearchScreen restore(MainActivity a, String d) {
        String[] p = d.split("\t", -1);
        SearchScreen s = new SearchScreen(a, p.length > 0 ? p[0] : "");
        for (int i = 1; i < p.length; i++) if (!p[i].isEmpty()) s.terms.add(p[i]);
        return s;
    }

    public String title() { return "Search pictures"; }

    @Override public String descriptor() {
        StringBuilder b = new StringBuilder("search:").append(field == null ? initialText : field.getText().toString().replace('\t', ' '));
        for (String t : terms) b.append('\t').append(t);
        return b.toString();
    }

    private boolean locked() { return PlanStore.finalized(a) != 0; }

    private PictureIndex ix() { return Session.index; }

    // ------------------------------------------------------------------ build
    protected View build() {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(10));

        field = new EditText(a);
        field.setHint("Search pictures: dog, receipt, beach, swiggy");
        field.setSingleLine(true);
        field.setTextColor(Ui.text);
        field.setHintTextColor(Ui.text2);
        field.setMinHeight(dp(48));
        field.setBackground(Ui.bordered(a, Ui.track, Ui.cardBorder, 24));
        field.setPadding(dp(16), 0, dp(16), 0);
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        field.setHighlightColor(Ui.alpha(Ui.accent, 0x55));
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setContentDescription("Search your pictures by tag or by text read in them");
        field.setText(initialText);
        field.setSelection(field.getText().length());
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            public void onTextChanged(CharSequence s, int st, int b, int c) {}
            public void afterTextChanged(Editable e) { field.removeCallbacks(later); field.postDelayed(later, 150); }
        });
        field.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int id, android.view.KeyEvent e) {
                field.removeCallbacks(later); update();
                InputMethodManager im = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (im != null) im.hideSoftInputFromWindow(field.getWindowToken(), 0);
                return true;
            }
        });
        root.addView(field, new LinearLayout.LayoutParams(-1, -2));

        pickedScroll = new HorizontalScrollView(a);
        pickedScroll.setHorizontalScrollBarEnabled(false);
        pickedRow = Ui.row(a);
        pickedScroll.addView(pickedRow);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2); pl.topMargin = dp(8);
        root.addView(pickedScroll, pl);

        // nothing typed or picked: the tags that exist, and how much is analysed
        emptyScroll = new ScrollView(a);
        emptyBox = new LinearLayout(a);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyScroll.addView(emptyBox);
        root.addView(emptyScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        // typed or picked: suggestions, filters, results
        results = new LinearLayout(a);
        results.setOrientation(LinearLayout.VERTICAL);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        suggRow = Ui.row(a);
        hs.addView(suggRow);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2); hl.topMargin = dp(8);
        results.addView(hs, hl);

        LinearLayout bar = Ui.row(a);
        ageBtn = Ui.pill(a, AGE_LABEL[0], 0, false);
        ageBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { age = (age + 1) % AGE_LABEL.length; setLabel(ageBtn, AGE_LABEL[age], "Filter by date"); update(); }
        });
        sizeBtn = Ui.pill(a, SIZE_LABEL[0], 0, false);
        sizeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { size = (size + 1) % SIZE_LABEL.length; setLabel(sizeBtn, SIZE_LABEL[size], "Filter by size"); update(); }
        });
        selectBtn = Ui.pill(a, "Select", 0, false);
        selectBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setSelecting(!selecting); } });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, -2, 1); b1.rightMargin = dp(6);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, -2, 1); b2.rightMargin = dp(6);
        bar.addView(ageBtn, b1); bar.addView(sizeBtn, b2); bar.addView(selectBtn, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(8);
        results.addView(bar, bl);

        summary = Ui.text(a, "", 14, Ui.text2, false);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.add(results, summary, 8);

        android.widget.FrameLayout body = new android.widget.FrameLayout(a);
        grid = new PictureGrid(a, this, a.getSharedPreferences("review", 0).getInt("search_zoom", 1));
        body.addView(grid.view(), new android.widget.FrameLayout.LayoutParams(-1, -1));
        noResults = Ui.text(a, "", 15, Ui.text2, false);
        noResults.setGravity(android.view.Gravity.CENTER);
        noResults.setPadding(dp(12), dp(12), dp(12), dp(12));
        body.addView(noResults, new android.widget.FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, 0, 1); gl.topMargin = dp(6);
        results.addView(body, gl);

        status = Ui.text(a, "", 13, Ui.text2, false);
        Ui.add(results, status, 6);
        actions = Ui.row(a);
        keepChip = Ui.actionChip(a, FinalPlan.KEEP, "Keep", false);
        compressChip = Ui.actionChip(a, FinalPlan.COMPRESS, "Compress", false);
        deleteChip = Ui.actionChip(a, FinalPlan.DELETE, "Delete", false);
        keepChip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { act(FinalPlan.KEEP); } });
        compressChip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { act(FinalPlan.COMPRESS); } });
        deleteChip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { act(FinalPlan.DELETE); } });
        undoBtn = Ui.pill(a, "Undo", 0, false);
        undoBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { undo(); } });
        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0, -2, 1); c1.rightMargin = dp(6);
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0, -2, 1); c2.rightMargin = dp(6);
        LinearLayout.LayoutParams c3 = new LinearLayout.LayoutParams(0, -2, 1); c3.rightMargin = dp(6);
        actions.addView(keepChip, c1); actions.addView(compressChip, c2); actions.addView(deleteChip, c3);
        actions.addView(undoBtn, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2); al.topMargin = dp(6);
        results.addView(actions, al);
        coverageSmall = new LinearLayout(a);
        coverageSmall.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(8);
        results.addView(coverageSmall, cl);
        root.addView(results, new LinearLayout.LayoutParams(-1, 0, 1));

        field.post(new Runnable() {
            public void run() {
                if (!initialText.isEmpty() || !terms.isEmpty() || field.getWindowToken() == null) return;
                field.requestFocus();
                InputMethodManager im = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (im != null) im.showSoftInput(field, 0);
            }
        });
        update();
        return root;
    }

    private void setLabel(LinearLayout pill, String label, String what) {
        TextView t = (TextView) pill.getChildAt(pill.getChildCount() - 1);
        t.setText(label);
        pill.setContentDescription(what + ": " + label + ". Double tap to change.");
    }

    @Override public void refresh() {
        if (field == null) return;
        // an analysis finished, the index was built, or a choice was made elsewhere: look again without losing the field
        lastKey = "";
        update();
    }

    @Override public void onHide() { if (field != null) field.removeCallbacks(later); }

    // ------------------------------------------------------------------ state
    private PictureQuery query() {
        PictureQuery q = PictureQuery.parse(field.getText().toString());
        for (String t : terms) q.withTerm(t);
        long now = Session.result != null ? Session.result.now : System.currentTimeMillis();
        long day = 86400000L;
        if (age == 1) q.dates(now - 30 * day, Long.MAX_VALUE);
        else if (age == 2) q.dates(now - 365 * day, Long.MAX_VALUE);
        else if (age == 3) q.dates(Long.MIN_VALUE, now - 365 * day);
        if (size == 1) q.sizes(1000000L, Long.MAX_VALUE);
        else if (size == 2) q.sizes(5000000L, Long.MAX_VALUE);
        else if (size == 3) q.sizes(0, 999999L);
        return q;
    }

    private boolean ready() { return Session.hasResults() && ix() != null && ix().coverage().analysed > 0; }

    /** Looks at the field, the picked tags and the filters, and shows the matching view. */
    private void update() {
        if (field == null) return;
        // picked tags row
        pickedRow.removeAllViews();
        for (final String t : terms) {
            TextView c = Ui.chip(a, PictureIndex.label(t) + "  ×", true);
            c.setContentDescription(PictureIndex.label(t) + ", picked. Double tap to remove.");
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { terms.remove(t); update(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6);
            pickedRow.addView(c, lp);
        }
        pickedScroll.setVisibility(terms.isEmpty() ? View.GONE : View.VISIBLE);

        PictureQuery q = query();
        boolean searching = ready() && q.hasText();
        if (!searching) {
            results.setVisibility(View.GONE);
            emptyScroll.setVisibility(View.VISIBLE);
            if (selecting) { selecting = false; picked.clear(); }
            showEmpty();
            return;
        }
        emptyScroll.setVisibility(View.GONE);
        results.setVisibility(View.VISIBLE);
        showSuggestions();
        showCoverage(coverageSmall, false);

        shown = ix().search(q);
        picked.retainAll(rels(shown));
        long bytes = 0; for (FileItem f : shown) bytes += f.size;
        summary.setText(shown.isEmpty() ? "No match" : num(shown.size()) + (shown.size() == 1 ? " picture" : " pictures") + " · " + Report.size(bytes) + " · best matches first");
        if (shown.isEmpty()) {
            PictureIndex.Coverage cv = ix().coverage();
            String what = field.getText().toString().trim();
            noResults.setText("No analysed picture matches " + (what.isEmpty() ? "these tags" : "“" + what + "”") + (terms.isEmpty() || what.isEmpty() ? "" : " with those tags") + "."
                    + (cv.pending() > 0 ? "\n\n" + num(cv.pending()) + " pictures are not analysed yet. Analysing more may find it." : "")
                    + (age != 0 || size != 0 ? "\n\nTry “Any time” and “Any size”." : ""));
            noResults.setVisibility(View.VISIBLE);
        } else noResults.setVisibility(View.GONE);
        String key = q + "|" + age + "|" + size + "|" + shown.size();
        grid.setItems(shown);
        if (!key.equals(lastKey)) grid.scrollToTop();
        lastKey = key;
        updateActions();
    }

    private static Set<String> rels(List<FileItem> l) { Set<String> s = new HashSet<String>(); for (FileItem f : l) s.add(f.rel); return s; }

    private static String num(long n) { return String.format(Locale.US, "%,d", n); }

    private void showSuggestions() {
        suggRow.removeAllViews();
        String t = field.getText().toString();
        List<PictureIndex.Suggestion> l = ix().suggest(t, 14);
        int n = 0;
        for (PictureIndex.Suggestion s : l) {
            if (terms.contains(s.term)) continue;
            suggRow.addView(tagChip(s), chipParams());
            n++;
        }
        suggRow.setVisibility(View.VISIBLE);
        ((View) suggRow.getParent()).setVisibility(n == 0 ? View.GONE : View.VISIBLE);
    }

    private LinearLayout.LayoutParams chipParams() { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = dp(6); return lp; }

    private TextView tagChip(final PictureIndex.Suggestion s) {
        TextView c = Ui.chip(a, s.label + " · " + num(s.count), false);
        c.setContentDescription(s.label + ", " + s.count + (s.count == 1 ? " picture" : " pictures") + ". Double tap to search for it.");
        c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pick(s.term); } });
        return c;
    }

    /** A tag chip was tapped: it joins the search, and the word being typed (the one it completes) goes. */
    private void pick(String term) {
        if (!terms.contains(term)) terms.add(term);
        String t = field.getText().toString();
        if (!t.isEmpty() && !t.endsWith(" ")) {
            int sp = t.lastIndexOf(' ');
            field.setText(sp < 0 ? "" : t.substring(0, sp + 1));
            field.setSelection(field.getText().length());
        }
        field.removeCallbacks(later);
        update();
    }

    // ------------------------------------------------------------------ nothing typed yet
    private void showEmpty() {
        emptyBox.removeAllViews();
        if (!Session.hasResults()) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.heading(a, "No analysis yet", 18));
            Ui.add(c, Ui.text(a, "Search works on pictures the analysis has looked at. Go back to Home and tap Start analysing.", 15, Ui.text2, false), 6);
            Ui.addView(emptyBox, c, 12);
            return;
        }
        if (ix() == null) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.heading(a, Session.indexBuilding() ? "Getting your pictures ready…" : "Search is not available", 18));
            Ui.add(c, Ui.text(a, Session.indexBuilding() ? "Reading the tags of your analysed pictures. This takes a moment." : "The tags could not be read. Analyse again from Home.", 15, Ui.text2, false), 6);
            Ui.addView(emptyBox, c, 12);
            return;
        }
        PictureIndex.Coverage cv = ix().coverage();
        if (cv.analysed == 0) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.heading(a, "No pictures are analysed yet", 18));
            Ui.add(c, Ui.text(a, AnalysisRunner.sortPictures(a)
                    ? "Search finds pictures by what the analysis learned about them: kind of picture, text, scene, faces and what Mirage sees. Analyse your pictures to start."
                    : "Sorting pictures is turned off in Settings (“Sort pictures into categories and read the text in them”). Turn it on and analyse to use search.", 15, Ui.text2, false), 6);
            Ui.addView(emptyBox, c, 12);
            addCoverageButtons(c, cv);
            return;
        }
        Ui.addView(emptyBox, Ui.heading(a, "Tags in your pictures", 18), 12);
        Ui.add(emptyBox, Ui.text(a, "Tap a tag, or type what you are looking for. Only tags that exist are listed.", 13, Ui.text2, false), 2);
        List<PictureIndex.Suggestion> top = ix().topTags(30);
        FlowLayout flow = new FlowLayout(a, dp(8));
        for (PictureIndex.Suggestion s : top) flow.addView(tagChip(s));
        if (top.isEmpty()) Ui.add(emptyBox, Ui.text(a, "The analysed pictures have no tags yet. Words read in them can still be searched by typing.", 14, Ui.text2, false), 10);
        else { LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2); fp.topMargin = dp(10); emptyBox.addView(flow, fp); }
        LinearLayout box = Ui.card(a);
        Ui.addView(emptyBox, box, 20);
        showCoverage(box, true);
    }

    // ------------------------------------------------------------------ how much is analysed
    private void showCoverage(LinearLayout box, boolean big) {
        box.removeAllViews();
        if (ix() == null) return;
        PictureIndex.Coverage cv = ix().coverage();
        box.addView(Ui.text(a, num(cv.analysed) + " of " + num(cv.total) + (cv.total == 1 ? " picture" : " pictures") + " analysed", big ? 16 : 13, big ? Ui.text : Ui.text2, big));
        if (cv.pending() > 0)
            Ui.add(box, Ui.text(a, "Only analysed pictures can be found. Analysing more gives better search.", big ? 14 : 12, Ui.text2, false), 2);
        if (cv.analysed > 0) {
            boolean installed = MirageModel.installed(a);
            if (installed || cv.mirage > 0)
                Ui.add(box, Ui.text(a, "Mirage has tagged " + num(cv.mirage) + " of them (it names what is in a photo)."
                        + (cv.mirage < cv.analysed ? " Analysing more lets it tag the rest." : ""), big ? 14 : 12, Ui.text2, false), 2);
        }
        if (big || cv.pending() > 0 || needsMirageRun(cv)) addCoverageButtons(box, cv);
        else addMirageButton(box);
    }

    private boolean needsMirageRun(PictureIndex.Coverage cv) { return MirageModel.installed(a) && cv.mirage < cv.analysed; }

    private void addCoverageButtons(LinearLayout box, PictureIndex.Coverage cv) {
        if (AnalysisState.running) {
            Ui.add(box, Ui.text(a, "An analysis is running. Search gets the new tags when it finishes.", 13, Ui.keepInk, false), 6);
        } else if (cv.pending() > 0 || cv.analysed == 0 || needsMirageRun(cv)) {
            LinearLayout go = Ui.pill(a, cv.analysed == 0 ? "Analyse pictures" : "Analyse more", com.storageplanner.R.drawable.ic_search, true);
            go.setContentDescription("Analyse more pictures. Pictures that are already analysed and have not changed are skipped.");
            go.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (!AndroidPlatform.hasFilesAccess(a)) { a.toast("Allow access to files first (Home)."); return; }
                    a.startAnalysis(PlanStore.targetGb(a), PlanStore.measure(a));
                }
            });
            Ui.addView(box, go, 8);
        }
        addMirageButton(box);
    }

    /** "Download Mirage (22 MB) to tag what's in your photos", while the model is not on the phone. */
    private void addMirageButton(final LinearLayout box) {
        if (MirageModel.installed(a) || !MirageEngine.supported()) return;
        final LinearLayout dl = Ui.pill(a, MirageModel.busy() ? "Downloading Mirage…" : "Download Mirage (22 MB) to tag what's in your photos",
                com.storageplanner.R.drawable.ic_download, false);
        dl.setEnabled(!MirageModel.busy());
        dl.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (MirageModel.busy()) return;
                final TextView t = (TextView) dl.getChildAt(dl.getChildCount() - 1);
                dl.setEnabled(false);
                t.setText("Downloading Mirage…");
                MirageModel.download(a, new MirageModel.Listener() {
                    public void progress(long done, long total) { t.setText(String.format(Locale.US, "Downloading Mirage… %.1f of %.1f MB", done / 1e6, total / 1e6)); }
                    public void done(String error) {
                        if (error != null) a.toast("Mirage: " + error + ". Try again.");
                        else a.toast("Mirage is ready. Analyse more pictures to let it tag them.");
                        refresh();
                    }
                });
            }
        });
        Ui.addView(box, dl, 8);
    }

    // ------------------------------------------------------------------ picking and acting
    private void setSelecting(boolean on) {
        selecting = on;
        if (!on) picked.clear();
        confirmId = false;
        TextView t = (TextView) selectBtn.getChildAt(selectBtn.getChildCount() - 1);
        t.setText(on ? "Done" : "Select");
        selectBtn.setContentDescription(on ? "Stop selecting" : "Select pictures to keep, compress or delete");
        grid.changed();
        updateActions();
    }

    private List<FileItem> pickedFiles() {
        List<FileItem> l = new ArrayList<FileItem>();
        for (FileItem f : shown) if (picked.contains(f.rel)) l.add(f);
        return l;
    }

    private void updateActions() {
        int n = picked.size(); long b = 0;
        List<FileItem> pf = pickedFiles();
        for (FileItem f : pf) b += f.size;
        int can = PictureActions.compressible(a, pf);
        actions.setVisibility(selecting || lastUndo != null ? View.VISIBLE : View.GONE);
        boolean any = n > 0;
        for (LinearLayout c : new LinearLayout[]{keepChip, deleteChip}) { c.setEnabled(any); c.setAlpha(any ? 1f : 0.4f); c.setVisibility(selecting ? View.VISIBLE : View.GONE); }
        compressChip.setEnabled(can > 0); compressChip.setAlpha(can > 0 ? 1f : 0.4f); compressChip.setVisibility(selecting ? View.VISIBLE : View.GONE);
        setChipWord(keepChip, "Keep" + (any ? " (" + n + ")" : ""));
        setChipWord(compressChip, "Compress" + (can > 0 ? " (" + can + ")" : ""));
        setChipWord(deleteChip, confirmId ? "Tap again" : "Delete" + (any ? " (" + n + ")" : ""));
        undoBtn.setVisibility(lastUndo != null ? View.VISIBLE : View.GONE);
        status.setText(selecting ? (n == 0 ? "Tap pictures to pick them." : n + " picked · " + Report.size(b) + (n > can ? ". " + (n - can) + " cannot be made smaller." : "") + " Long-press a picture to view it.") : "");
    }

    private void setChipWord(LinearLayout chip, String s) {
        TextView t = (TextView) chip.getChildAt(chip.getChildCount() - 1);
        t.setText(s);
        chip.setContentDescription(s);
    }

    private void act(String action) {
        List<FileItem> l = pickedFiles();
        if (l.isEmpty()) return;
        if (locked()) { a.toast("The plan is final. Tap Edit plan on the Review plan screen to change it."); return; }
        if (FinalPlan.DELETE.equals(action) && PictureActions.hasId(l) && !confirmId) {     // sensitive: a second tap, no dialog
            confirmId = true; updateActions();
            a.toast("Some of these look like ID documents. Tap Delete again to delete them anyway.");
            return;
        }
        PictureActions.Result r = PictureActions.apply(a, l, action);
        lastUndo = r.changed > 0 ? r : null;
        String word = FinalPlan.DELETE.equals(action) ? "set to delete" : FinalPlan.COMPRESS.equals(action) ? "set to compress" : "kept";
        a.toast(r.changed + (r.changed == 1 ? " picture " : " pictures ") + "(" + Report.size(r.bytes) + ") " + word + ". The Review plan shows it."
                + (r.noCompress > 0 ? " " + r.noCompress + " could not be made smaller." : "")
                + (r.lastCopy > 0 ? " One copy stays of each set of copies." : ""));
        picked.clear(); confirmId = false;
        grid.changed();
        updateActions();
    }

    private void undo() {
        if (lastUndo == null) return;
        PictureActions.undo(a, lastUndo);
        lastUndo = null;
        a.toast("Undone.");
        grid.changed();
        updateActions();
    }

    private void toggle(FileItem f) {
        if (!picked.remove(f.rel)) picked.add(f.rel);
        confirmId = false;
        grid.changed();
        updateActions();
    }

    // ------------------------------------------------------------------ PictureGrid.Host
    public boolean selecting() { return selecting; }
    public boolean picked(FileItem f) { return picked.contains(f.rel); }
    public void tap(FileItem f) { if (selecting) toggle(f); else a.push(viewer(f)); }

    /** The viewer for a found picture: its tags panel highlights what this search matched and can add a tag to it. */
    private ViewerScreen viewer(FileItem f) {
        return new ViewerScreen(a, f, field == null ? null : query(), new TagsSheet.Searcher() {
            public void search(String term) {
                if (!terms.contains(term)) terms.add(term);
                lastKey = "";
                update();
            }
        });
    }

    public void longPress(FileItem f) {
        if (selecting) a.push(viewer(f));
        else { setSelecting(true); toggle(f); }
    }
    public void select(FileItem f) { setSelecting(true); toggle(f); }
    public void zoomed(int dir) {
        grid.setZoom(grid.zoom() + dir);
        a.getSharedPreferences("review", 0).edit().putInt("search_zoom", grid.zoom()).apply();
    }
    public String stateOf(FileItem f) { return Session.pictureState(a, f); }
}
