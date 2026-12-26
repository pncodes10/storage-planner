package com.storageplanner.app;

import android.app.AlertDialog;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.storageplanner.core.Dwell;
import com.storageplanner.core.Explain;
import com.storageplanner.core.FileItem;
import com.storageplanner.core.FinalPlan;
import com.storageplanner.core.Piles;
import com.storageplanner.core.Report;
import com.storageplanner.core.ReviewMarks;
import com.storageplanner.core.ReviewPlan;
import com.storageplanner.core.Sureness;
import com.storageplanner.core.Swipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A section's files as cards, one file or one group of copies at a time, in the order the section gives them.
 * One file: swipe left to delete it, right to keep it, up to make it smaller (photos and videos; another card springs back).
 * Copies: the best copy is big, the others are in a strip; a tap on a copy switches it between keep and delete at once, right
 * keeps them all, left goes with the card as it stands. Buttons under the card do the same without swiping, and Undo takes
 * back the last step, its choices and its marks. A card counts as reviewed for what it shows once it was on screen for a
 * quarter of a second (core/Dwell). The card the section opens on also waits for your first touch: opening a section marks
 * nothing.
 */
final class CardDeck {
    private static final int GOLD = 0xFFFFC83D;

    /** The section around the cards. */
    interface Host {
        List<SectionScreen.Unit> units();
        /** "Everything else, kept": nothing is planned for these files. */
        boolean rest();
        /** Sets the action of these files (a group keeps one copy); false when the plan can't be changed now (and it said so). */
        boolean change(List<FinalPlan.Entry> l, String action);
        /** Choices or marks changed: the counts are drawn again. */
        void counted();
        /** The plan was put back: the files are read again. */
        void reload();
        /** The long-press menu of one file. */
        void menu(FinalPlan.Entry e);
        /** Asks for a day to delete this file on. */
        void later(FinalPlan.Entry e);
    }

    /** One step you took: where the deck was, and the choices and marks of its files before. */
    private static final class Step {
        String at;                                                    // the card's first file
        final Map<String, String> choices = new HashMap<String, String>();
        final Map<String, Long> days = new HashMap<String, Long>();   // of the files with a day to delete them on
        ReviewMarks marks;                                            // null: only went on to the next card
    }

    private final MainActivity a;
    private final Host host;
    private final FrameLayout body;
    private final String type;
    private final List<Step> steps = new ArrayList<Step>();
    private final Dwell<Integer> dwell = new Dwell<Integer>();
    private int at;
    private SwipeCard card;
    private final Runnable look = new Runnable() { public void run() { look(); } };

    CardDeck(MainActivity a, String type, FrameLayout body, Host host) { this.a = a; this.type = type; this.body = body; this.host = host; }

    private int dp(float v) { return Ui.dp(a, v); }

    // ------------------------------------------------------------------ where it is
    int at() { return at; }
    void go(int i) { at = Math.max(0, i); }

    void stop() { body.removeCallbacks(look); dwell.stop(); }

    private void look() {
        if (card == null || card.getParent() == null || at >= host.units().size()) return;
        SectionScreen.Unit u = host.units().get(at);
        boolean open = false;
        for (FinalPlan.Entry e : u.members) open |= !Reviews.is(a, e);
        if (!open || host.rest()) { waits = false; return; }
        if (!body.isShown() || !body.hasWindowFocus()) { dwell.stop(); if (body.isShown()) body.postDelayed(look, 400); return; }
        if (dwell.look(SystemClock.uptimeMillis(), Collections.singletonList(at), 0, HERE).isEmpty()) {
            waits = !dwell.waiting();                                 // it has its time: only your touch is missing
            if (!waits) body.postDelayed(look, 50);
            return;
        }
        count(u);
    }

    private void count(SectionScreen.Unit u) {
        waits = false;
        Reviews.mark(a, u.members);
        host.counted();
    }

    private static final Dwell.Above<Integer> HERE = new Dwell.Above<Integer>() { public boolean is(Integer card) { return true; } };
    private boolean waits;

    /** You touched the card or what is around it (called when the finger is up, after what it tapped was done). */
    void touched() {
        dwell.moved();
        if (waits && at < host.units().size()) count(host.units().get(at));       // also when the tap opened its picture and covers it now
    }

    // ------------------------------------------------------------------ steps
    private Step step(SectionScreen.Unit u, boolean changes) {
        Step s = new Step();
        s.at = u.members.get(0).file.rel;
        if (changes) {
            for (FinalPlan.Entry e : u.members) {
                s.choices.put(e.file.rel, PlanStore.choices(a).get(e.file.rel));
                if (e.later != 0) s.days.put(e.file.rel, e.later);
            }
            s.marks = Reviews.some(a, s.choices.keySet());
        }
        return s;
    }

    private void next(Step s) { steps.add(s); at++; turn(); }

    /** Another card, because you said so: it counts after its time, without a touch of its own. */
    private void turn() { show(); dwell.moved(); }

    private void undo() {
        if (steps.isEmpty()) return;
        if (PlanStore.locked()) { a.toast(PlanStore.lockedText()); return; }
        Step s = steps.remove(steps.size() - 1);
        if (index(s.at) < 0) { a.toast("That file is not in this section any more."); turn(); return; }
        if (s.marks != null) {
            PlanStore.restoreChoices(a, s.choices);
            Reviews.restore(a, s.choices.keySet(), s.marks);
            for (Map.Entry<String, Long> d : s.days.entrySet()) { FinalPlan.Entry e = PlanStore.entry(a, d.getKey()); if (e != null && e.later == 0) PlanStore.setLater(a, e, d.getValue()); }
            host.reload();
        }
        at = Math.max(0, index(s.at));
        turn();
        body.announceForAccessibility("Undone");
    }

    private int index(String rel) {
        List<SectionScreen.Unit> l = host.units();
        for (int i = 0; i < l.size(); i++) for (FinalPlan.Entry e : l.get(i).members) if (e.file.rel.equals(rel)) return i;
        return -1;
    }

    /** What a swipe that way does to this card, as an action; null: it can't go that way. For copies left is DELETE (the card as it stands). */
    private String action(SectionScreen.Unit u, Swipe.Way way) {
        if (way == Swipe.Way.LEFT) return FinalPlan.DELETE;
        if (way == Swipe.Way.RIGHT) return FinalPlan.KEEP;
        if (way != Swipe.Way.UP || u.g != null) return null;
        FinalPlan.Entry e = u.members.get(0);
        int k = FileKind.of(e.file);
        return (k == FileKind.IMAGE || k == FileKind.VIDEO) && FinalPlan.possible(e, FinalPlan.COMPRESS) ? FinalPlan.COMPRESS : null;
    }

    private void went(SectionScreen.Unit u, Swipe.Way way) {
        Step s = step(u, true);
        if (PlanStore.locked()) { a.toast(PlanStore.lockedText()); turn(); return; }
        // copies, left: the card as it stands, taps included; no new choice, so each copy keeps its reason, but decided on purpose
        if (u.g != null && way == Swipe.Way.LEFT) Reviews.decide(a, u.members);
        else if (!host.change(u.members, action(u, way))) { turn(); return; }
        host.counted();
        next(s);
    }

    private void toggle(SectionScreen.Unit u, FinalPlan.Entry e) {
        Step s = step(u, true);
        if (host.change(Collections.singletonList(e), FinalPlan.DELETE.equals(e.action) ? FinalPlan.KEEP : FinalPlan.DELETE)) steps.add(s);
        host.counted();
        turn();
    }

    // ------------------------------------------------------------------ drawing
    /** Draws the card. It counts from your first touch (see {@link #turn} for one you went to yourself). */
    void show() {
        stop();
        dwell.again();
        waits = false;
        body.removeAllViews();
        card = null;
        List<SectionScreen.Unit> units = host.units();
        if (at >= units.size()) { done(units); return; }
        final SectionScreen.Unit u = units.get(at);
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);
        String where = u.g != null ? String.format(Locale.US, "Group %,d of %,d · %d copies", at + 1, units.size(), u.members.size())
                : String.format(Locale.US, "%,d of %,d", at + 1, units.size());
        page.addView(Ui.text(a, where, 13, Ui.text2, false), new LinearLayout.LayoutParams(-1, -2));

        // the picture takes the height the lines leave it; what the card does and its links stay below, also when the rest has to scroll
        LinearLayout whole = Ui.card(a), col = new LinearLayout(a), foot = new LinearLayout(a);
        whole.setPadding(dp(12), dp(12), dp(12), dp(12));
        col.setOrientation(LinearLayout.VERTICAL);
        foot.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        whole.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        whole.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        if (u.g != null) copies(col, foot, u); else single(col, foot, u.members.get(0));
        card = new SwipeCard(a, whole, sv) {
            String word(Swipe.Way way) {
                String act = action(u, way);
                return act == null ? null : u.g != null ? (way == Swipe.Way.LEFT ? "Go with this" : "Keep all") : FinalPlan.COMPRESS.equals(act) ? "Make smaller" : FinalPlan.actionLabel(act);
            }
            int color(Swipe.Way way) {
                String act = action(u, way);
                return u.g != null && way == Swipe.Way.LEFT && deletes(u) == 0 ? Ui.KEEP : act == null ? Ui.KEEP : Ui.actionFill(act);
            }
            void went(Swipe.Way way) { CardDeck.this.went(u, way); }
            void refused(Swipe.Way way) {
                if (u.g != null) { a.toast("Copies: left goes with the card, right keeps them all."); return; }
                int k = FileKind.of(u.members.get(0).file);
                a.toast(k == FileKind.IMAGE || k == FileKind.VIDEO ? "This one can't be made smaller." : "Only photos and videos can be made smaller here.");
            }
        };
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, 0, 1); cl.topMargin = dp(6);
        page.addView(card, cl);
        buttons(page, u);
        body.addView(page, new FrameLayout.LayoutParams(-1, -1));
        body.post(look);
    }

    private void done(List<SectionScreen.Unit> units) {
        boolean copies = !units.isEmpty() && units.get(0).g != null;
        LinearLayout done = new LinearLayout(a);
        done.setOrientation(LinearLayout.VERTICAL);
        done.setGravity(Gravity.CENTER);
        done.addView(Ui.statusDisc(a, com.storageplanner.R.drawable.ic_check_circle, Ui.green, 64));
        TextView t = Ui.text(a, "You've gone through all " + PlanScreen.count(units.size(), copies ? "group" : "file") + " here.", 16, Ui.text, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(12), 0, dp(12));
        done.addView(t);
        if (!steps.isEmpty()) done.addView(undoButton(), new LinearLayout.LayoutParams(-2, -2));
        LinearLayout again = Ui.pill(a, "Start again", 0, false);
        again.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { at = 0; turn(); } });
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2); al.topMargin = dp(12);
        done.addView(again, al);
        body.addView(done, new FrameLayout.LayoutParams(-1, -1));
    }

    private LinearLayout undoButton() {
        LinearLayout b = Ui.pill(a, "Undo", com.storageplanner.R.drawable.ic_history, false);
        boolean can = !steps.isEmpty();
        b.setEnabled(can); b.setAlpha(can ? 1f : 0.4f);
        b.setContentDescription("Undo the last card");
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { undo(); } });
        return b;
    }

    /** The same as the swipes, for whoever would rather tap, and Undo and Skip. */
    private void buttons(LinearLayout page, final SectionScreen.Unit u) {
        LinearLayout r = Ui.row(a);
        boolean copies = u.g != null;
        r.addView(wayButton(u, Swipe.Way.LEFT, copies ? "← Go with this" : "← Delete", copies && deletes(u) == 0 ? FinalPlan.KEEP : FinalPlan.DELETE), weight(8));
        if (!copies) r.addView(wayButton(u, Swipe.Way.UP, "↑ Smaller", FinalPlan.COMPRESS), weight(8));
        r.addView(wayButton(u, Swipe.Way.RIGHT, copies ? "Keep all →" : "Keep →", FinalPlan.KEEP), weight(0));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(10);
        page.addView(r, rl);
        LinearLayout n = Ui.row(a);
        n.addView(undoButton(), new LinearLayout.LayoutParams(-2, -2));
        n.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout skip = Ui.pill(a, "Skip", 0, com.storageplanner.R.drawable.ic_arrow_right, false);
        skip.setContentDescription("Next card, leave this one as it is shown");
        skip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            Step s = step(u, false);
            touched();                                                // you saw this one
            next(s);
        } });
        n.addView(skip, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2); nl.topMargin = dp(8);
        page.addView(n, nl);
    }

    private LinearLayout.LayoutParams weight(int right) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1); l.rightMargin = dp(right);
        return l;
    }

    private LinearLayout wayButton(SectionScreen.Unit u, final Swipe.Way way, String label, String act) {
        LinearLayout b = Ui.actionChip(a, act, label, true);
        b.setContentDescription(label.replace("←", "").replace("↑", "").replace("→", "").trim());       // filled for its colour, not because it is selected
        b.setMinimumHeight(dp(52));
        boolean ok = action(u, way) != null;
        b.setEnabled(ok); b.setAlpha(ok ? 1f : 0.4f);
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (card != null) card.leave(way); } });
        return b;
    }

    private static int deletes(SectionScreen.Unit u) {
        int n = 0;
        for (FinalPlan.Entry e : u.members) if (FinalPlan.DELETE.equals(e.action)) n++;
        return n;
    }

    // ------------------------------------------------------------------ one file
    private void single(LinearLayout col, LinearLayout foot, final FinalPlan.Entry e) {
        FrameLayout pv = picture(e, false, dp(260));
        pv.setId(SwipeCard.PICTURE);
        pv.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.push(new ViewerScreen(a, e.file)); } });
        pv.setContentDescription(e.file.name() + ", " + FinalPlan.actionLabel(e.action) + ". Double tap to look closer, long press for more.");
        col.addView(pv, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView name = Ui.text(a, e.file.name(), 16, Ui.text, true);
        Ui.ellipsizeMiddle(name);
        Ui.add(col, name, 10);
        Ui.add(col, Ui.text(a, status(e), 13, Ui.text2, false), 2);
        String why = Piles.why(e);
        if (FinalPlan.DELETE.equals(e.suggestedAction)) why = (why == null ? "" : why + " ") + Sureness.label(Sureness.of(e)) + ".";
        Ui.add(col, Ui.text(a, host.rest() || why == null || why.isEmpty() ? "Nothing is planned for this file." : why, 15, Ui.text, false), 8);
        links(foot, e, null);
    }

    // ------------------------------------------------------------------ copies
    private void copies(LinearLayout col, LinearLayout foot, final SectionScreen.Unit u) {
        FinalPlan.Entry best = u.members.get(0);
        for (FinalPlan.Entry m : u.members) if (m.file == u.best) best = m;
        View big = copy(u, best, true, 0);
        col.addView(big, new LinearLayout.LayoutParams(-1, 0, 1));
        Ui.add(col, Ui.text(a, status(best), 13, Ui.text2, false), 8);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setId(SwipeCard.STRIP);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = Ui.row(a);
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();       // smaller where a low screen or large letters leave less height
        int tile = Math.min((dm.widthPixels - dp(64)) / 3, Math.max(dp(72), (int) (0.12f * dm.heightPixels / a.getResources().getConfiguration().fontScale)));
        for (FinalPlan.Entry m : u.members) {
            if (m == best) continue;
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(tile, tile); tl.rightMargin = dp(6);
            strip.addView(copy(u, m, false, tile), tl);
        }
        hs.addView(strip);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2); hl.topMargin = dp(8);
        col.addView(hs, hl);
        long frees = 0;
        for (FinalPlan.Entry m : u.members) if (FinalPlan.DELETE.equals(m.action)) frees += m.saved();
        int del = deletes(u);
        Ui.add(foot, Ui.text(a, del == 0 ? "All copies stay" : "Deletes " + Piles.count(del, "copy").replace("copys", "copies") + ", frees " + Report.size(frees), 16, Ui.text, true), 10);
        Ui.add(foot, Ui.text(a, "Tap a copy to switch it between keep and delete.", 13, Ui.text2, false), 2);
        links(foot, best, u.g);
    }

    /** One copy: its picture, what happens to it, and where it is; a tap switches it. */
    private FrameLayout copy(final SectionScreen.Unit u, final FinalPlan.Entry m, boolean big, int px) {
        boolean best = m.file == u.best;
        FrameLayout t = picture(m, best, big ? 0 : px);
        String label = copyLabel(u, m) + (best ? " · best" : "") + " · " + Report.size(m.file.size);
        TextView cap = Ui.text(a, label, big ? 13 : 11, 0xFFFFFFFF, false);
        cap.setBackgroundColor(Ui.alpha(Ui.bg, 0xB0));
        cap.setPadding(dp(5), dp(2), dp(5), dp(2));
        cap.setSingleLine(true);
        cap.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(cap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        t.setContentDescription(label + ", " + FinalPlan.actionLabel(m.action) + ". Double tap to switch between keep and delete, long press for more.");
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { toggle(u, m); } });
        return t;
    }

    private static String copyLabel(SectionScreen.Unit u, FinalPlan.Entry m) {
        if (u.g.isBurst()) { String n = u.g.note(m.file); int i = n.indexOf(" · "); return (i > 0 ? n.substring(0, i) : n).replace("★ ", ""); }
        String f = Group.folder(m.file);
        int s = f.lastIndexOf('/');
        return s >= 0 ? f.substring(s + 1) : f;
    }

    // ------------------------------------------------------------------ parts
    /** A picture's frame. Where its height is open (the card's big picture) it asks for no more than this, and grows into what is left. */
    private static final class Frame extends FrameLayout {
        private final int least;
        Frame(android.content.Context c) { super(c); least = Ui.dp(c, 72); }
        @Override protected void onMeasure(int w, int h) {
            super.onMeasure(w, MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? MeasureSpec.makeMeasureSpec(least, MeasureSpec.EXACTLY) : h);
        }
    }

    /** px: the size to load the picture at; 0 = the screen's width. */
    private FrameLayout picture(final FinalPlan.Entry e, boolean best, int px) {
        FrameLayout pv = new Frame(a);
        pv.setBackground(Ui.round(Ui.track, dp(12)));
        pv.setClipToOutline(true);
        if (best) pv.setForeground(Ui.outlineDrawable(a, GOLD, 3));
        ImageView iv = new ImageView(a);
        boolean small = px > 0 && px < dp(200);
        iv.setScaleType(small ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        pv.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        int kind = FileKind.of(e.file);
        if (kind == FileKind.IMAGE || kind == FileKind.VIDEO) Thumbs.load(iv, e.file, small ? px : Math.min(1080, a.getResources().getDisplayMetrics().widthPixels));
        else {
            String n = e.file.name(); int dot = n.lastIndexOf('.');
            LinearLayout xc = new LinearLayout(a);
            xc.setOrientation(LinearLayout.VERTICAL);
            xc.setGravity(Gravity.CENTER);
            xc.addView(Ui.icon(a, PlanScreen.iconRes(type), PlanScreen.tint(type), small ? 32 : 64));
            TextView x = Ui.text(a, dot > 0 ? n.substring(dot + 1).toUpperCase(Locale.ROOT) : "FILE", small ? 13 : 22, Ui.text, true);
            x.setGravity(Gravity.CENTER);
            xc.addView(x);
            pv.addView(xc, new FrameLayout.LayoutParams(-1, -1));
        }
        float bs = small ? 24 : 34;
        ActionBadge badge = new ActionBadge(a, bs);
        badge.set(e.action);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(bs), dp(bs), Gravity.TOP | Gravity.END);
        bl.setMargins(0, dp(6), dp(6), 0);
        pv.addView(badge, bl);
        if (best) {
            TextView st = Ui.text(a, "★", small ? 16 : 22, GOLD, true);
            st.setShadowLayer(5f, 0f, 0f, 0xFF000000);
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            sl.setMargins(dp(8), dp(3), 0, 0);
            pv.addView(st, sl);
        }
        pv.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) { host.menu(e); return true; } });
        return pv;
    }

    private String status(FinalPlan.Entry e) {
        String s = Report.size(e.file.size);
        if (FinalPlan.COMPRESS.equals(e.action) && e.saved() > 0) s += " → about " + Report.size(Math.max(0, e.file.size - e.saved()));
        s += " · " + com.storageplanner.core.Tags.source(e.file);
        if (e.file.width > 0 && e.file.height > 0) s += " · " + e.file.width + "×" + e.file.height;
        return s + " · " + Ui.date(e.file.mtime) + (e.later != 0 ? " · to delete on " + LaterPicker.date(e.later) : "");
    }

    private void links(LinearLayout col, final FinalPlan.Entry e, final Group g) {
        LinearLayout r = Ui.row(a);
        TextView why = Ui.link(a, "Why?", new View.OnClickListener() { public void onClick(View v) { why(e); } });
        why.setContentDescription("Why the plan says this");
        r.addView(why, new LinearLayout.LayoutParams(-2, -2));
        int pics = 0;
        if (g != null) for (FileItem m : g.members) if (FileKind.of(m) == FileKind.IMAGE && Thumbs.canPreview(m)) pics++;
        if (pics >= 2) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2); l.leftMargin = dp(24);
            r.addView(Ui.link(a, "Compare", new View.OnClickListener() { public void onClick(View v) { a.push(new CompareScreen(a, g, null, null)); } }), l);
        }
        if (g == null && NoticeStore.supported() && LaterPicker.refuse(e) == null) {
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2); ll.leftMargin = dp(24);
            r.addView(Ui.link(a, "Delete later", new View.OnClickListener() { public void onClick(View v) { host.later(e); } }), ll);
        }
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2); l.leftMargin = dp(24);
        r.addView(Ui.link(a, "More", new View.OnClickListener() { public void onClick(View v) { host.menu(e); } }), l);
        Ui.addView(col, r, 6);
    }

    /** core/Explain in a popup: the verdict, the options, the rules that match, what the app found. */
    private void why(FinalPlan.Entry e) {
        if (!Session.hasResults() || Session.tags() == null) return;
        LinearLayout v = new LinearLayout(a);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(18), dp(12), dp(18), dp(12));
        for (Explain.Section s : Explain.of(e, Session.tags(), RulesStore.get(a), Session.result.now)) {
            Ui.add(v, Ui.text(a, s.title, 15, Ui.text, true), 12);
            for (String[] ln : s.lines) Ui.add(v, Ui.text(a, ln[0] + ": " + ln[1], 13, Ui.text2, false), 4);
        }
        ScrollView sv = new ScrollView(a);
        sv.setBackgroundColor(Ui.surface);
        sv.addView(v);
        new AlertDialog.Builder(a).setTitle("Why this suggestion").setView(sv).setPositiveButton("Close", null).show();
    }
}
