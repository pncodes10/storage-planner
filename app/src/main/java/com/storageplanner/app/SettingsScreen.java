package com.storageplanner.app;

import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;


/** Settings: your rules, the analysis, notifications, the trained model, app updates, about; and in debug builds the developer tools. */
public final class SettingsScreen extends Screen {
    private LinearLayout content;
    private TextView updateLine;

    public SettingsScreen(MainActivity a) { super(a); }

    public String title() { return "Settings"; }

    @Override public String descriptor() { return "settings"; }

    protected View build() {
        ScrollView sv = new ScrollView(a);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(32));
        sv.addView(content);
        refresh();
        return sv;
    }

    /** Dark rounded field with a border, accent cursor-free text colours. */
    private void style(EditText e) {
        e.setBackground(Ui.bordered(a, Ui.track, Ui.cardBorder, 14));
        e.setPadding(dp(14), dp(8), dp(14), dp(8));
        e.setMinHeight(dp(48));
        e.setTextColor(Ui.text);
        e.setHintTextColor(Ui.text2);
        e.setHighlightColor(Ui.alpha(Ui.accent, 0x55));
    }

    private interface Num { void set(int v); }

    /** A labelled whole-number field that saves as you type (empty = 0). */
    private void number(LinearLayout parent, String label, String help, String more, String none, int value, final Num save) {
        TextView l = Ui.text(a, label, 15, Ui.text, false);
        Ui.addView(parent, Ui.titled(l, Ui.info(a, label, more)), 8);
        Ui.add(parent, Ui.text(a, help, 13, Ui.text2, false), 0);
        final EditText e = new EditText(a);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setTextColor(Ui.text);
        e.setHint(none);
        e.setText(value > 0 ? String.valueOf(value) : "");
        e.setId(View.generateViewId());
        l.setLabelFor(e.getId());
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            public void onTextChanged(CharSequence s, int st, int b, int c) {}
            public void afterTextChanged(Editable s) {
                String t = s.toString().trim();
                if (t.isEmpty()) { save.set(0); return; }
                try { save.set(Integer.parseInt(t)); } catch (NumberFormatException ignored) {}
            }
        });
        style(e);
        Ui.addView(parent, e, 8);
    }

    @Override public void refresh() {
        if (content == null) return;
        content.removeAllViews();

        // ---- rules
        LinearLayout ru = section("Rules", com.storageplanner.R.drawable.ic_rules, Ui.purple, "You can switch a rule off, change its numbers, or write your own.\n\n"
                + "The page also counts which suggestions you changed, and says when another number would fit you better.");
        Ui.add(ru, Ui.text(a, "Why files are suggested.", 13, Ui.text2, false), 0);
        if (Advice.of(a, Advice.changes(a)) != null) Ui.add(ru, Ui.text(a, "One rule has suggestions you changed.", 14, Ui.lightBlue, true), 8);
        LinearLayout rules = Ui.pill(a, "Your rules", com.storageplanner.R.drawable.ic_rules, false);
        rules.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new RulesScreen(a)); } });
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2); rl.topMargin = dp(12);
        ru.addView(rules, rl);

        // ---- analysis
        LinearLayout an = section("Analysis", com.storageplanner.R.drawable.ic_chart, Ui.blue);
        number(an, "Pictures to analyse", "Empty means all.", "Only the newest this many pictures are analysed, so a run is quick when you want to try the "
                + "screens. Leave it empty or 0 for all of them. Other files and apps are still checked.", "All", PlanStore.maxPictures(a), new Num() {
            public void set(int v) { PlanStore.setMaxPictures(a, v); }
        });
        number(an, "Skip pictures smaller than (KB)", "Empty means none are skipped.", "Pictures under this size are left out of the analysis: they free little space and "
                + "take time to check. For example, 100 skips everything under 100 KB. Leave it empty or 0 to check all.", "None skipped", PlanStore.minPictureKb(a), new Num() {
            public void set(int v) { PlanStore.setMinPictureKb(a, v); }
        });
        Ui.add(an, Ui.text(a, "These apply the next time you analyse.", 13, Ui.text2, false), 6);
        an.addView(check("Measure compression on a few of your photos (up to about a minute and a half at the start, more accurate)", PlanStore.measure(a),
                new CompoundButton.OnCheckedChangeListener() { public void onCheckedChanged(CompoundButton b, boolean on) { PlanStore.setMeasure(a, on); } }));

        // ---- PDFs
        LinearLayout pd = section("PDFs", com.storageplanner.R.drawable.ic_pdf, Ui.pink);
        number(pd, "Skip PDFs smaller than (KB)", "Empty means every PDF is read. This applies the next time you analyse.", "PDFs under this size are not opened and read: their name alone decides what they are. "
                + "They free little space.\n\nLeave it empty or 0 to read every PDF.", "Read all", PlanStore.minPdfKb(a), new Num() {
            public void set(int v) { PlanStore.setMinPdfKb(a, v); }
        });

        // ---- the daily notifications
        NoticeViews.settings(a, section("Notifications", com.storageplanner.R.drawable.ic_bulb, Ui.amber, NoticeViews.how()), new Runnable() { public void run() { refresh(); } });

        // ---- the trained model (TrainedModel) and what it learns from (DatasetStore)
        LinearLayout tm = section("Trained model", com.storageplanner.R.drawable.ic_sparkle, Ui.purple);
        onOff(tm, "Use it in my plan", "Takes a picture off the delete list when it is quite sure you wouldn't delete it.",
                "It does this where it is more than " + Math.round(100 * com.storageplanner.core.TasteModel.SURE) + "% sure. The picture is then made smaller or kept, and says \u201c" + com.storageplanner.core.FinalPlan.MODEL + "\u201d.\n\n"
                + "It never adds a delete, never spares an extra copy, and never changes what you chose yourself.",
                TrainedModel.use(a), new CompoundButton.OnCheckedChangeListener() { public void onCheckedChanged(CompoundButton b, boolean on) { TrainedModel.setUse(a, on); refresh(); } });
        onOff(tm, "Learn from my choices", "Learns what you delete and what you leave. It stays on your phone.",
                "It learns after a clean-up, and when you label pictures in Train the model.\n\n"
                + "After " + com.storageplanner.core.Dataset.ROUND + " new choices it trains itself again. From " + com.storageplanner.core.Dataset.HAND + " you can start it yourself, once before that. The new one is used if it did better on some of your choices that it hadn't seen. If not, it waits for "
                + com.storageplanner.core.Dataset.LAST + " new choices, and is then used.\n\n"
                + "The advice on your rules (Settings, Your rules) counts the same choices. With this off, neither gets new ones. What it has learned stays.",
                PlanStore.learning(a), new CompoundButton.OnCheckedChangeListener() { public void onCheckedChanged(CompoundButton b, boolean on) { PlanStore.setLearning(a, on); refresh(); } });
        com.storageplanner.core.TasteModel model = TrainedModel.get(a);
        final com.storageplanner.core.Dataset data = DatasetStore.get(a);
        line(tm, TrainedModel.inUse(a), "the model in use", TrainedModel.details(a), 14);
        int fresh = data.count(com.storageplanner.core.Dataset.State.NEW);
        line(tm, TrainedModel.training() ? "Training now…" : model == null ? PlanScreen.count(fresh, "new choice") + ", kept until there is a model to train."
                : String.format(java.util.Locale.US, "%,d of %d new choices", fresh, data.needed()) + (TrainedModel.use(a) && PlanStore.learning(a) ? " until it trains again." : ". It doesn't train while a switch above is off.")
                + (TrainedModel.use(a) && PlanStore.learning(a) && data.handLeft() && fresh < com.storageplanner.core.Dataset.HAND ? " You can start it yourself from " + com.storageplanner.core.Dataset.HAND + "." : ""), "your choices",
                "The app keeps " + PlanScreen.count(data.size(), "choice") + " of yours in all, also pictures you only scrolled past. New are the ones it hasn't learned from yet. " + newOnes(), 6);
        String last = TrainedModel.lastTraining(a), numbers = TrainedModel.lastNumbers(a);
        if (!last.isEmpty()) line(tm, "Last training: " + last, "the last training", numbers.isEmpty() ? null : numbers, 6);
        if (model != null && !TrainedModel.training() && TrainedModel.use(a) && PlanStore.learning(a) && data.byHand())
            action(tm, "Train it now", com.storageplanner.R.drawable.ic_sparkle, new View.OnClickListener() { public void onClick(View v) {
                TrainedModel.byHand(a, new TrainedModel.Done() { public void done(String m) { if (MainActivity.current != null) refresh(); if (!m.isEmpty()) a.toast(m); } });
                refresh();
            } });
        final TextView tstatus = Ui.add(tm, Ui.text(a, TrainedModel.status, 13, Ui.text2, false), 6);
        tstatus.setVisibility(TrainedModel.status.isEmpty() ? View.GONE : View.VISIBLE);
        action(tm, "Check for a new model", com.storageplanner.R.drawable.ic_download, new View.OnClickListener() {
            public void onClick(View v) {
                tstatus.setText("Checking for a new model…");
                tstatus.setVisibility(View.VISIBLE);
                TrainedModel.check(a, true, new TrainedModel.Done() { public void done(String m) { if (MainActivity.current != null) refresh(); a.toast(m); } });
            }
        });
        if (data.size() > 0) action(tm, "Forget what it learned", com.storageplanner.R.drawable.ic_history, new View.OnClickListener() {
            public void onClick(View v) {
                new android.app.AlertDialog.Builder(a).setTitle("Forget what it learned?")
                        .setMessage("This forgets the " + PlanScreen.count(data.size(), "choice") + " the app keeps to learn from, your answers in Train the model among them, and what the model learned from them on this phone. "
                                + "The advice on your rules starts again from nothing. It can't be undone. Your plan, your rules and what you marked as reviewed stay.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Forget", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int w) { TrainedModel.forget(a); refresh(); a.toast("Forgotten."); }
                        }).show();
            }
        });

        // ---- app updates
        LinearLayout up = section("App updates", com.storageplanner.R.drawable.ic_download, Ui.accent, "The app asks GitHub, where it is published, for the latest version. Nothing about your phone or files is sent.\n\n"
                + "An update is checked against its checksum, so a damaged or changed download is refused. Android asks you before it installs.");
        Ui.add(up, Ui.text(a, "You have version " + Updater.installedVersion(a) + ".", 13, Ui.text2, false), 0);
        updateLine = Ui.add(up, Ui.text(a, "", 15, Ui.text, false), 8);
        updateLine.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        showUpdateStatus();
        up.addView(check("Check for updates every time the app starts", Updater.autoCheck(a),
                new CompoundButton.OnCheckedChangeListener() { public void onCheckedChanged(CompoundButton b, boolean on) { Updater.setAutoCheck(a, on); } }));
        action(up, "Check for updates", com.storageplanner.R.drawable.ic_download, new View.OnClickListener() { public void onClick(View v) { a.checkForUpdates(true); } });

        // ---- developer (debug builds only)
        if (Dev.TOOLS) developer();

        // ---- Google Photos: its screens are in debug builds only, but whoever signed in before can still sign out here
        if (!Dev.TOOLS && GoogleAccount.signedIn(a)) {
            LinearLayout go = section("Google Photos", com.storageplanner.R.drawable.ic_photo, Ui.amber);
            Ui.add(go, Ui.text(a, "This version doesn't use Google Photos. You are still signed in from an earlier one. Signing out removes this app's access to your Google account.", 13, Ui.text2, false), 6);
            LinearLayout out = Ui.pill(a, "Sign out of Google", com.storageplanner.R.drawable.ic_photo, false);
            out.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { GoogleAccount.signOut(a); a.toast("Signed out."); refresh(); } });
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(-2, -2); ol.topMargin = dp(12);
            go.addView(out, ol);
        }

        // ---- about
        LinearLayout ab = section("About", com.storageplanner.R.drawable.ic_info, Ui.green, "The app goes online only to check for updates and for a newer trained model, and to download the Mirage model if you use it"
                + (Dev.TOOLS ? ", and, if you sign in with Google on the Google Photos screen, to talk to Google" : "") + ".\n\nIt never deletes a file by itself. In the Recycle bin, your files can be put back for 30 days.");
        String version = "";
        try { version = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; } catch (Throwable ignored) {}
        Ui.add(ab, Ui.text(a, "Storage Planner " + version, 16, Ui.text, true), 4);
        Ui.add(ab, Ui.text(a, "Everything runs on your phone. The app goes online only for updates and its models. Files you delete go to the Recycle bin for 30 days, after you confirm.", 13, Ui.text2, false), 4);
        Ui.add(ab, Ui.text(a, "Free and open source, under the MIT licence.", 13, Ui.text2, false), 8);
        Ui.add(ab, Ui.link(a, "Open-source licences", new View.OnClickListener() { public void onClick(View v) { a.push(new LicencesScreen(a)); } }), 0);
    }

    /** Debug builds: the Developer mode switch and the way into the Algorithm Lab. */
    private void developer() {
        LinearLayout dev = section("Developer", com.storageplanner.R.drawable.ic_lab, Ui.amber);
        LinearLayout row = Ui.row(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(a, "Developer mode", 16, Ui.text, true));
        col.addView(Ui.text(a, "Shows the Algorithm Lab: debug tools and model tests.", 13, Ui.text2, false));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(a);
        sw.setChecked(Dev.on(a));
        sw.setContentDescription("Developer mode");
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(st, new int[]{Ui.accent, Ui.text2}));
        sw.setTrackTintList(new android.content.res.ColorStateList(st, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x44)}));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { Dev.setOn(a, on); refresh(); }
        });
        row.addView(sw);
        LinearLayout.LayoutParams rwl = new LinearLayout.LayoutParams(-1, -2); rwl.topMargin = dp(8);
        dev.addView(row, rwl);
        if (Dev.on(a)) {
            LinearLayout lab = Ui.pill(a, "Open Algorithm Lab", com.storageplanner.R.drawable.ic_lab, false);
            lab.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new LabScreen(a)); } });
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2); ll.topMargin = dp(12);
            dev.addView(lab, ll);
        }
        testMode(dev);
        modelTools(dev);
        loadedModel(dev);
    }

    /** Debug builds: the trained model's limits one by one, training at once, and the export of your choices. */
    private void modelTools(LinearLayout dev) {
        Ui.add(dev, Ui.text(a, "Limits on the trained model", 16, Ui.text, true), 20);
        Ui.add(dev, Ui.text(a, "All three are always on in the release build. Switched off here, they change this phone's real plan" + (TestMode.on() ? " (now: the test plan)." : "."), 13, Ui.text2, false), 2);
        String[][] l = {{"Never add a delete", "Only the rules and you can put a file under delete. How sure it must be is set under Model and rules."}, {"Never delete people, favourites and ID documents", "Matters only while it may add deletes."},
                {"Never spare a copy", "An extra copy the rules delete stays a delete."}};
        for (int i = 0; i < l.length; i++) {
            final String id = Dev.LIMITS[i];
            onOff(dev, l[i][0], l[i][1], Dev.limit(a, id), new CompoundButton.OnCheckedChangeListener() { public void onCheckedChanged(CompoundButton b, boolean on) { Dev.setLimit(a, id, on); } });
        }
        action(dev, "Model and rules: where they disagree", com.storageplanner.R.drawable.ic_rules, new View.OnClickListener() { public void onClick(View v) { a.push(new ModelRulesScreen(a)); } });
        com.storageplanner.core.SureCount sure = TrainedModel.sureCount(a);
        Ui.add(dev, Ui.text(a, sure.size() == 0 ? "How often it is right when over 90% sure: counted at each clean-up, nothing yet for the model in use." : sure.words() + ".", 13, Ui.text2, false), 12);
        action(dev, TrainedModel.training() ? "Training…" : "Train now (from " + TrainedModel.TRY_NOW + " new choices)", com.storageplanner.R.drawable.ic_sparkle, new View.OnClickListener() {
            public void onClick(View v) {
                TrainedModel.train(a, true, new TrainedModel.Done() { public void done(String m) { trained = m; if (MainActivity.current != null) refresh(); } });
                refresh();
            }
        });
        result(dev, trained);
        action(dev, "Export my choices (CSV)", com.storageplanner.R.drawable.ic_download, new View.OnClickListener() { public void onClick(View v) { exported = DatasetStore.export(a); refresh(); } });
        result(dev, exported);
    }

    /** What the last Train now and Export came to, until the app is closed: a message on the screen cuts them. */
    private static String trained = "", exported = "";

    private void result(LinearLayout dev, String said) {
        if (said.isEmpty()) return;
        TextView t = Ui.add(dev, Ui.text(a, said, 13, Ui.text, false), 8);
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        t.setTextIsSelectable(true);
    }

    /** Debug builds: test mode (see TestMode) and its test files. */
    private void testMode(LinearLayout dev) {
        Ui.add(dev, Ui.text(a, "Test mode", 16, Ui.text, true), 20);
        Ui.add(dev, Ui.text(a, TestMode.on()
                ? "On. The app sees only the folder " + com.storageplanner.core.TestFolder.NAME + " and keeps its own data for it. Your real plan, choices and files are not touched."
                : "Off. Turning it on restarts the app on the folder " + com.storageplanner.core.TestFolder.NAME + ", with its own separate data. Your real plan, choices and files stay as they are.",
                13, Ui.text2, false), 2);
        action(dev, TestMode.on() ? "Turn test mode off" : "Turn test mode on", com.storageplanner.R.drawable.ic_lab, new View.OnClickListener() {
            public void onClick(View v) { String why = TestFiles.busy ? "The test files are still being made." : TestMode.set(a, !TestMode.on()); if (why != null) a.toast(why); }
        });
        if (!TestMode.on()) return;
        final String[] sets = {"Make test files", "Make many test files (500 photos)", "Make files for rule advice", "Make files for a long clean-up"};
        for (int i = 0; i < sets.length; i++) {
            final int set = i;
            action(dev, TestFiles.busy ? "Making test files…" : sets[i], com.storageplanner.R.drawable.ic_download, new View.OnClickListener() {
                public void onClick(View v) {
                    if (!AndroidPlatform.hasFilesAccess(a)) { a.toast("Allow access to files first."); return; }
                    TestFiles.make(a, set, new TestFiles.Done() { public void done(String m) { a.toast(m); if (MainActivity.current == a) refresh(); } });
                    refresh();
                }
            });
        }
        action(dev, "Change a test file", com.storageplanner.R.drawable.ic_rules, new View.OnClickListener() { public void onClick(View v) { a.toast(TestMode.changeFile()); } });
        action(dev, "Remove a kept copy", com.storageplanner.R.drawable.ic_trash, new View.OnClickListener() { public void onClick(View v) { a.toast(TestMode.removeKeptCopy()); } });
        if (Dev.TOOLS) {
            action(dev, "End the app during the next copy", com.storageplanner.R.drawable.ic_close, new View.OnClickListener() { public void onClick(View v) { a.toast(TestMode.endLater(true)); } });
            action(dev, "End the app after the first moved files", com.storageplanner.R.drawable.ic_close, new View.OnClickListener() { public void onClick(View v) { a.toast(TestMode.endLater(false)); } });
        }
        if (NoticeStore.supported()) TestNotices.buttons(a, dev);
        action(dev, "Clear test data", com.storageplanner.R.drawable.ic_history, new View.OnClickListener() {
            public void onClick(View v) {
                new android.app.AlertDialog.Builder(a).setTitle("Clear test data?")
                        .setMessage("Forgets test mode's own plan, choices, history and settings, and restarts the app. The test files and your real data stay.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Clear", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int w) { String why = TestFiles.busy ? "The test files are still being made." : TestMode.clear(a); if (why != null) a.toast(why); }
                        }).show();
            }
        });
    }

    /** Debug builds: try a trained model from a file before it is published. */
    private void loadedModel(LinearLayout dev) {
        final boolean from = TrainedModel.fromFile(a);
        com.storageplanner.core.TasteModel m = from ? TrainedModel.published(a) : null;
        Ui.add(dev, Ui.text(a, "Model file", 16, Ui.text, true), 20);
        Ui.add(dev, Ui.text(a, !from ? "Try a trained model from a file on this phone. The published model is kept."
                : "In use from a file: " + (m == null ? "it cannot be read" : "version " + m.version + ", from " + m.examples + " labelled pictures") + ". The published model is kept.",
                13, Ui.text2, false), 2);
        final Screen self = this;
        action(dev, "Load a model file", com.storageplanner.R.drawable.ic_sparkle, new View.OnClickListener() { public void onClick(View v) { a.pickFiles(self, "*/*"); } });
        if (from) action(dev, "Remove the loaded model", com.storageplanner.R.drawable.ic_history, new View.OnClickListener() {
            public void onClick(View v) { a.toast(TrainedModel.unload(a)); refresh(); }
        });
    }

    /** Debug builds, from MainActivity: the model file picked in Android's file picker. */
    void pickedModel(android.net.Uri u) {
        if (!Dev.TOOLS) return;
        String msg;
        try {
            java.io.InputStream in = a.getContentResolver().openInputStream(u);
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            try {
                byte[] buf = new byte[1 << 16]; int n;
                while ((n = in.read(buf)) > 0) { o.write(buf, 0, n); if (o.size() > 16 << 20) throw new Exception("too large for a model"); }
            } finally { in.close(); }
            msg = TrainedModel.load(a, new String(o.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) { msg = "Could not read the file (" + e.getMessage() + ")."; }
        a.toast(msg);
        refresh();
    }

    /** A line of text, with an info icon when there is more to say. */
    private void line(LinearLayout parent, String text, String title, String more, int top) {
        TextView t = Ui.text(a, text, 14, Ui.text, false);
        Ui.addView(parent, more == null ? t : Ui.titled(t, Ui.info(a, title, more)), more == null ? top : Math.max(0, top - 6));
    }

    /** Which choices count as new (Dataset.learns). */
    private static String newOnes() {
        switch (com.storageplanner.core.Dataset.learns) {
            case PURPOSE: return "Only choices you made on purpose count: a swipe or a button on a card, a tap or a long press on a picture, Keep, your answer to a notification, and labels in Train the model.";
            case ALL: return "Every picture you reviewed counts.";
            case MISSED: return "A choice counts as new when the model wasn't sure about that picture and was wrong.";
            case UNSURE_PURPOSE: return "Only choices you made on purpose count, and only where the model wasn't sure about that picture, or was wrong.";
            case MISSED_PURPOSE: return "Only choices you made on purpose count, and only where the model wasn't sure about that picture and was wrong.";
            default: return "A choice counts as new when it can teach the model something: the model wasn't sure about that picture, or was wrong.";
        }
    }

    /** A switch with its name and what it does; more: behind its info icon, or null. */
    private void onOff(LinearLayout parent, String name, String what, boolean on, CompoundButton.OnCheckedChangeListener l) { onOff(parent, name, what, null, on, l); }

    private void onOff(LinearLayout parent, String name, String what, String more, boolean on, CompoundButton.OnCheckedChangeListener l) {
        LinearLayout row = Ui.row(a), col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(a, name, 16, Ui.text, true));
        col.addView(Ui.text(a, what, 13, Ui.text2, false));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (more != null) row.addView(Ui.info(a, name, more));
        Switch sw = new Switch(a);
        sw.setChecked(on);
        sw.setContentDescription(name);
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new android.content.res.ColorStateList(st, new int[]{Ui.accent, Ui.text2}));
        sw.setTrackTintList(new android.content.res.ColorStateList(st, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x44)}));
        sw.setOnCheckedChangeListener(l);
        row.addView(sw);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(12);
        parent.addView(row, rl);
    }

    private void action(LinearLayout parent, String label, int icon, View.OnClickListener l) {
        LinearLayout b = Ui.pill(a, label, icon, false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.topMargin = dp(10);
        parent.addView(b, lp);
    }

    /** The update check's state: only this line changes, so a field being typed in keeps its text and focus. */
    void showUpdateStatus() {
        if (updateLine == null) return;
        updateLine.setText(MainActivity.updateStatus);
        updateLine.setVisibility(MainActivity.updateStatus.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private LinearLayout section(String title, int icon, int tint) { return section(title, icon, tint, null); }

    /** more: behind an info icon next to the title, or null. */
    private LinearLayout section(String title, int icon, int tint, String more) {
        LinearLayout h = Ui.sectionHeader(a, icon, tint, title, 20, Ui.text, null, null);
        if (more != null) h.addView(Ui.info(a, title, more));
        Ui.addView(content, h, content.getChildCount() == 0 ? 0 : 24);
        LinearLayout c = Ui.card(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(10);
        content.addView(c, lp);
        return c;
    }

    private CheckBox check(String text, boolean on, CompoundButton.OnCheckedChangeListener l) {
        CheckBox b = new CheckBox(a);
        b.setText(text);
        b.setTextColor(Ui.text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setButtonTintList(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.accent, Ui.text2}));
        b.setChecked(on);
        b.setMinHeight(dp(48));
        b.setOnCheckedChangeListener(l);
        return b;
    }
}
