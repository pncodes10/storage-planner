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


/** Settings: your rules, the analysis, notifications, learning, the trained model, app updates, about; and in debug builds the developer tools. */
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
    private void number(LinearLayout parent, String label, String help, String none, int value, final Num save) {
        TextView l = Ui.add(parent, Ui.text(a, label, 15, Ui.text, false), 16);
        Ui.add(parent, Ui.text(a, help, 13, Ui.text2, false), 2);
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
        LinearLayout ru = section("Rules", com.storageplanner.R.drawable.ic_rules, Ui.purple);
        Ui.add(ru, Ui.text(a, "Why files are suggested. Switch a rule off, change its numbers, or write your own.", 13, Ui.text2, false), 6);
        LinearLayout rules = Ui.pill(a, "Your rules", com.storageplanner.R.drawable.ic_rules, false);
        rules.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new RulesScreen(a)); } });
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2); rl.topMargin = dp(12);
        ru.addView(rules, rl);

        // ---- analysis
        LinearLayout an = section("Analysis", com.storageplanner.R.drawable.ic_chart, Ui.blue);
        number(an, "Pictures to analyse", "Only the newest this many pictures are analysed, so a run is quick when you want to try the "
                + "screens. Leave empty or 0 for all of them. Other files and apps are still checked.", "All", PlanStore.maxPictures(a), new Num() {
            public void set(int v) { PlanStore.setMaxPictures(a, v); }
        });
        number(an, "Skip pictures smaller than (KB)", "Pictures under this size are left out of the analysis: they free little space and "
                + "take time to check. For example 100 skips everything under 100 KB. Leave empty or 0 to check all.", "None skipped", PlanStore.minPictureKb(a), new Num() {
            public void set(int v) { PlanStore.setMinPictureKb(a, v); }
        });
        Ui.add(an, Ui.text(a, "These apply the next time you analyse.", 13, Ui.text2, false), 6);
        an.addView(check("Measure compression on a few of your photos (about a minute more, more accurate)", PlanStore.measure(a),
                new CompoundButton.OnCheckedChangeListener() { public void onCheckedChanged(CompoundButton b, boolean on) { PlanStore.setMeasure(a, on); } }));

        // ---- PDFs
        LinearLayout pd = section("PDFs", com.storageplanner.R.drawable.ic_pdf, Ui.pink);
        number(pd, "Skip PDFs smaller than (KB)", "PDFs under this size are not opened and read: their name alone decides what they are. "
                + "They free little space. Leave empty or 0 to read every PDF. Applies the next time you analyse.", "Read all", PlanStore.minPdfKb(a), new Num() {
            public void set(int v) { PlanStore.setMinPdfKb(a, v); }
        });

        // ---- the daily notifications
        if (NoticeStore.supported()) NoticeViews.settings(a, section("Notifications", com.storageplanner.R.drawable.ic_bulb, Ui.amber), new Runnable() { public void run() { refresh(); } });

        // ---- learning from your changes
        LinearLayout le = section("Learning", com.storageplanner.R.drawable.ic_chart, Ui.green);
        LinearLayout lrow = Ui.row(a);
        LinearLayout lcol = new LinearLayout(a);
        lcol.setOrientation(LinearLayout.VERTICAL);
        lcol.addView(Ui.text(a, "Learn from my changes", 16, Ui.text, true));
        lcol.addView(Ui.text(a, "When you change what the app suggests (for example keep photos it wanted to delete), it learns what you "
                + "prefer and suggests the same for files like them. It only ever makes a suggestion milder (keep or compress instead of "
                + "delete), and only after you made the same kind of change at least " + com.storageplanner.core.Learner.MIN_CORRECTIONS
                + " times. Everything stays on your phone.", 13, Ui.text2, false));
        lrow.addView(lcol, new LinearLayout.LayoutParams(0, -2, 1));
        Switch lsw = new Switch(a);
        lsw.setChecked(PlanStore.learning(a));
        lsw.setContentDescription("Learn from my changes");
        int[][] lst = {{android.R.attr.state_checked}, {}};
        lsw.setThumbTintList(new android.content.res.ColorStateList(lst, new int[]{Ui.accent, Ui.text2}));
        lsw.setTrackTintList(new android.content.res.ColorStateList(lst, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x44)}));
        lsw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { PlanStore.setLearning(a, on); refresh(); }
        });
        lrow.addView(lsw);
        LinearLayout.LayoutParams lrl = new LinearLayout.LayoutParams(-1, -2); lrl.topMargin = dp(8);
        le.addView(lrow, lrl);
        com.storageplanner.core.Learner learner = PlanStore.learner(a);
        int changes = learner.corrections();
        Ui.add(le, Ui.text(a, learner.size() == 0 ? "Nothing learned yet."
                : "Learned from " + PlanScreen.count(learner.size(), "file") + ", " + PlanScreen.count(changes, "change") + " of yours.", 13, Ui.text2, false), 8);
        if (learner.size() > 0) {
            LinearLayout forget = Ui.pill(a, "Forget what was learned", com.storageplanner.R.drawable.ic_chart, false);
            forget.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    new android.app.AlertDialog.Builder(a).setTitle("Forget what was learned?")
                            .setMessage("Suggestions go back to the rules alone. Your own choices in the plan stay.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Forget", new android.content.DialogInterface.OnClickListener() {
                                public void onClick(android.content.DialogInterface d, int w) { PlanStore.forgetLearned(a); refresh(); a.toast("Forgotten."); }
                            }).show();
                }
            });
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-2, -2); fl.topMargin = dp(12);
            le.addView(forget, fl);
        }

        // ---- the trained model (downloaded from GitHub, see TrainedModel)
        LinearLayout tm = section("Trained model", com.storageplanner.R.drawable.ic_sparkle, Ui.purple);
        LinearLayout trow = Ui.row(a);
        LinearLayout tcol = new LinearLayout(a);
        tcol.setOrientation(LinearLayout.VERTICAL);
        tcol.addView(Ui.text(a, "Use the trained model", 16, Ui.text, true));
        tcol.addView(Ui.text(a, "A model trained on labelled pictures (yours from Train the model among them), downloaded from this app's GitHub "
                + "page. Where it is sure, it changes a picture's suggestion (shown as \"suggested by the trained model\"); it never deletes "
                + "pictures with people, favourites or ID documents, never spares copies the rules delete (duplicates, extra burst shots, sent "
                + "copies), and never overrides your own choices. Nothing is deleted until you clean up.", 13, Ui.text2, false));
        trow.addView(tcol, new LinearLayout.LayoutParams(0, -2, 1));
        Switch tsw = new Switch(a);
        tsw.setChecked(TrainedModel.use(a));
        tsw.setContentDescription("Use the trained model");
        int[][] tst = {{android.R.attr.state_checked}, {}};
        tsw.setThumbTintList(new android.content.res.ColorStateList(tst, new int[]{Ui.accent, Ui.text2}));
        tsw.setTrackTintList(new android.content.res.ColorStateList(tst, new int[]{Ui.alpha(Ui.accent, 0x77), Ui.alpha(Ui.text2, 0x44)}));
        tsw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) { TrainedModel.setUse(a, on); }
        });
        trow.addView(tsw);
        LinearLayout.LayoutParams trl = new LinearLayout.LayoutParams(-1, -2); trl.topMargin = dp(8);
        tm.addView(trow, trl);
        com.storageplanner.core.TasteModel model = TrainedModel.get(a);
        Ui.add(tm, Ui.text(a, model == null ? "No model downloaded yet."
                : "Version " + model.version + (TrainedModel.onPhone(a) ? " + trained on this phone" : "") + " (" + model.trained + "), from " + model.examples
                + " labelled pictures." + (TrainedModel.onPhone(a) ? "" : " In testing, " + TrainedModel.accuracyText(model) + ".")
                + " It deletes only when at least " + Math.round(model.threshold * 100) + "% sure, and spares a picture the rules would delete only when at least "
                + Math.round(model.protectAt() * 100) + "% sure it is not one to delete.", 13, Ui.text2, false), 8);
        final TextView tstatus = Ui.add(tm, Ui.text(a, TrainedModel.status, 13, Ui.text2, false), 6);
        LinearLayout tcheck = Ui.pill(a, "Check for a new model", com.storageplanner.R.drawable.ic_download, false);
        tcheck.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                tstatus.setText("Checking for a new model…");
                TrainedModel.check(a, true, new TrainedModel.Done() { public void done(String m) { if (MainActivity.current != null) refresh(); a.toast(m); } });
            }
        });
        LinearLayout.LayoutParams tcl = new LinearLayout.LayoutParams(-2, -2); tcl.topMargin = dp(12);
        tm.addView(tcheck, tcl);
        final com.storageplanner.core.Decisions dec = PlanStore.decisions(a);
        Ui.add(tm, Ui.text(a, "Your plan decisions on pictures, to train the model: " + dec.yours() + " you set yourself, "
                + (dec.size() - dec.yours()) + " you looked at and left when you cleaned up (a picture counts as looked at when its "
                + "tile is on screen for a moment, or its card is shown). "
                + "Save them as a CSV and share it to retrain the model (no file names in it).", 13, Ui.text2, false), 12);
        // ---- training on this phone (TrainedModel.train, core/TasteTrainer)
        com.storageplanner.core.TasteModel pubm = TrainedModel.published(a);
        Ui.add(tm, Ui.text(a, "Train on this phone", 16, Ui.text, true), 16);
        Ui.add(tm, Ui.text(a, TrainedModel.onPhone(a)
                ? "In use: trained on this phone on " + model.phoneTrained + ", from the published model's " + (model.examples - model.phoneRows)
                  + " pictures and " + model.phoneRows + " pictures you reviewed. " + (model.accuracyOf > 0 ? "Tested on " + model.accuracyOf
                  + " pictures you decided yourself, it said delete or keep right " + Math.round(model.accuracy * 100) + "% of the time, the rules "
                  + Math.round(model.rulesAccuracy * 100) + "%." : "")
                : "Every picture you review in your plan (the ones you change, and the ones you look at and leave when you clean up) "
                  + "and every Train the model label trains the model again on this phone, after each clean-up. The new model is used "
                  + "only if, on the pictures you decided yourself, it does at least as well as the published one and its deletes are right. "
                  + "Nothing leaves the phone.", 13, Ui.text2, false), 4);
        if (!TrainedModel.trainStatus.isEmpty()) Ui.add(tm, Ui.text(a, TrainedModel.trainStatus, 13, Ui.text2, false), 6);
        LinearLayout ttrain = Ui.pill(a, TrainedModel.training() ? "Training…" : "Train now on my reviewed pictures", com.storageplanner.R.drawable.ic_sparkle, false);
        ttrain.setEnabled(!TrainedModel.training() && pubm != null);
        ttrain.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                TrainedModel.train(a, true, new TrainedModel.Done() { public void done(String m) { if (MainActivity.current != null) refresh(); if (!m.isEmpty()) a.toast(m); } });
                refresh();
            }
        });
        LinearLayout.LayoutParams ttl = new LinearLayout.LayoutParams(-2, -2); ttl.topMargin = dp(8);
        tm.addView(ttrain, ttl);
        if (TrainedModel.onPhone(a)) {
            LinearLayout tpub = Ui.pill(a, "Use the published model", com.storageplanner.R.drawable.ic_history, false);
            tpub.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { TrainedModel.usePublished(a); refresh(); a.toast("Using the published model again."); }
            });
            LinearLayout.LayoutParams tpl = new LinearLayout.LayoutParams(-2, -2); tpl.topMargin = dp(8);
            tm.addView(tpub, tpl);
        }

        LinearLayout texp = Ui.pill(a, "Export my plan decisions (CSV)", com.storageplanner.R.drawable.ic_download, false);
        texp.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { a.toast(PlanStore.exportDecisions(a)); }
        });
        LinearLayout.LayoutParams tel = new LinearLayout.LayoutParams(-2, -2); tel.topMargin = dp(8);
        tm.addView(texp, tel);

        // ---- app updates
        LinearLayout up = section("App updates", com.storageplanner.R.drawable.ic_download, Ui.accent);
        Ui.add(up, Ui.text(a, "Version " + Updater.installedVersion(a) + ". The app asks GitHub for the latest release; nothing about your phone or files is sent. "
                + "An update is checked against its checksum, and Android asks you before installing.", 13, Ui.text2, false), 6);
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
        LinearLayout ab = section("About", com.storageplanner.R.drawable.ic_info, Ui.green);
        String version = "";
        try { version = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; } catch (Throwable ignored) {}
        Ui.add(ab, Ui.text(a, "Storage Planner " + version, 16, Ui.text, true), 4);
        Ui.add(ab, Ui.text(a, "Everything runs on your phone. The app goes online only to check for updates and for a newer trained model, and to download the Mirage model if you use it"
                + (Dev.TOOLS ? ", and, if you sign in with Google on the Google Photos screen, to talk to Google" : "") + ". It never deletes a file by itself: files you choose to "
                + "delete go to your phone's Recycle bin, after you confirm, and stay there for 30 days.", 13, Ui.text2, false), 4);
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
        loadedModel(dev);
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
        action(dev, TestFiles.busy ? "Making test files…" : "Make test files", com.storageplanner.R.drawable.ic_download, new View.OnClickListener() {
            public void onClick(View v) {
                if (!AndroidPlatform.hasFilesAccess(a)) { a.toast("Allow access to files first."); return; }
                TestFiles.make(a, new TestFiles.Done() { public void done(String m) { a.toast(m); if (MainActivity.current == a) refresh(); } });
                refresh();
            }
        });
        action(dev, "Change a test file", com.storageplanner.R.drawable.ic_rules, new View.OnClickListener() { public void onClick(View v) { a.toast(TestMode.changeFile()); } });
        action(dev, "Remove a kept copy", com.storageplanner.R.drawable.ic_trash, new View.OnClickListener() { public void onClick(View v) { a.toast(TestMode.removeKeptCopy()); } });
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

    private LinearLayout section(String title, int icon, int tint) {
        Ui.addView(content, Ui.sectionHeader(a, icon, tint, title, 20, Ui.text, null, null), content.getChildCount() == 0 ? 0 : 24);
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
