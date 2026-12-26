package com.storageplanner.test;

import com.storageplanner.core.Cleanup;
import com.storageplanner.core.Cleanup.Item;
import com.storageplanner.core.Cleanup.State;
import com.storageplanner.core.Cleanup.Step;
import com.storageplanner.core.Lasting;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** The clean-up that is kept on the phone (core/Cleanup): saved and read back, cut anywhere, and compared with the phone after the app was closed. */
public class CleanupTest {
    static int n;
    static void ok(String what, boolean b) { n++; if (!b) throw new AssertionError(what); }
    static void eq(String what, Object a, Object b) { ok(what + ": " + a + ", not " + b, a == null ? b == null : a.equals(b)); }

    static final long DAY = 1700000000000L;

    static Item del(String rel, long size) { return new Item(rel, "/s/" + rel, "zip", size, DAY, "delete", "old_download", "Old download.", "Downloads"); }
    static Item small(String rel, long size) { return new Item(rel, "/s/" + rel, "mp4", size, DAY, "compress", "videos", "A big video.", "Big videos"); }
    static Item keep(String rel) { return new Item(rel, "/s/" + rel, "jpeg", 5, DAY, "keep", "", "You keep it.", ""); }

    /** The phone: path -> {size, date}. */
    static class Phone extends HashMap<String, long[]> implements Cleanup.Phone {
        public long[] stat(String abs) { return get(abs); }
        public String[] list(String dir) {
            TreeSet<String> l = new TreeSet<String>();
            for (String p : keySet()) if (p.startsWith(dir + "/") && p.indexOf('/', dir.length() + 1) < 0) l.add(p.substring(dir.length() + 1));
            return l.isEmpty() ? null : l.toArray(new String[0]);
        }
        void at(String p, long size) { put(p, new long[]{size, DAY}); }
        void there(Cleanup c) { for (Item i : c.items) at(i.abs, i.size); }
        void bin(Item i, long secs) { long[] s = remove(i.abs); int k = i.abs.lastIndexOf('/') + 1; put(i.abs.substring(0, k) + ".trashed-" + secs + "-" + i.abs.substring(k), s != null ? s : new long[]{i.size, i.mtime}); }
    }

    static Cleanup of(Step s, Item... l) { Cleanup c = new Cleanup("17", s, "", 0); c.items.addAll(Arrays.asList(l)); return c; }

    static String state(Item i) { return i.rel + "|" + i.abs + "|" + i.type + "|" + i.size + "|" + i.mtime + "|" + i.action + "|" + i.technique + "|" + i.why + "|" + i.pile + "|" + i.state + "|" + i.note + "|" + i.copy + "|" + i.copySize + "|" + i.reused + i.handed + i.learned + "|" + i.lasting + "|" + i.may; }
    static String all(Cleanup c) { StringBuilder b = new StringBuilder(c.id + c.step + c.stopped + c.owed + c.declined + c.closed + c.error + c.kind + c.noticeAt); for (Item i : c.items) b.append('\n').append(state(i)); return b.toString(); }

    /** One of each state, with every field set. */
    static Cleanup every() {
        Cleanup c = new Cleanup("1700", Step.MOVING, "big", 99);
        c.stopped = c.owed = true; c.error = "Android\tsaid\nno \\ and why";
        for (State s : State.values()) {
            Item i = s.ordinal() % 2 == 0 ? small("a/" + s + ".mp4", 1000) : del("b/" + s + ".zip", 2000);
            i.state = s; i.note = "note " + s;
            c.items.add(i);
        }
        c.items.get(1).may.add("/s/a_sp.heic"); c.items.get(1).may.add("/s/a_sp.webp");
        c.items.get(2).ready("/s/a_sp.mp4", 300, true);
        c.items.get(4).handed = true; c.items.get(5).learned = true;
        c.items.get(3).notSmaller("why", Lasting.LOOKS);
        return c;
    }

    public static void main(String[] a) {
        saved(); cut(); phone(); counts(); words(); big();
        System.out.println("CleanupTest: " + n + " checks ok");
    }

    static void saved() {
        Cleanup c = every();
        eq("read back", all(Cleanup.read(c.toText(), "")), all(c));
        eq("twice", all(Cleanup.read(Cleanup.read(c.toText(), null).toText(), null)), all(c));
        Cleanup over = of(Step.DONE, del("a.zip", 1)); over.owed = over.declined = over.reset = true;
        Cleanup back = Cleanup.read(over.toText(), null);
        eq("Start over ended it", back.owed + " " + back.declined + " " + back.reset + " " + back.closed, "true true true false");
        eq("four flags, as builds before it read them", over.toText().split("\n")[1].split("\t")[3].length(), 4);
        over.reset = false;
        eq("only a no", Cleanup.read(over.toText(), null).declined + " " + Cleanup.read(over.toText(), null).reset, "true false");
        String[] odd = {"tab\there.mp4", "line\nbreak.mp4", "back\\slash\\n.mp4", "ret\rurn.mp4", "end\\", "ünï 日本 \uD83D\uDE00.mp4", " space .mp4", "\\t.mp4", "end 1"};
        for (String o : odd) {
            Item i = new Item("d/" + o, "/s/d/" + o, "mp4", 5, DAY, "compress", "t" + o, "why " + o, "pile " + o);
            i.state = State.MAKING; i.may.add("/s/d/" + o + "_sp.mp4"); i.note = o;
            Cleanup k = of(Step.COPIES, i, del("x", 1));
            eq("name " + o, all(Cleanup.read(k.toText(), "")), all(k));
            String whole = k.toText();
            i.ready("/s/d/" + o + "_sp.mp4", 3, false);
            eq("line " + o, all(Cleanup.read(whole, k.lines(Collections.singletonList(i)))), all(k));
        }
        ok("no file: a version without it", Cleanup.read("", "") == null && Cleanup.read(null, null) == null);
        ok("a newer format", Cleanup.read(c.toText().replace("clean-up 1\n", "clean-up 2\n"), "") == null);
        ok("something else", Cleanup.read("removed\tfile\n", "") == null);
        Cleanup none = of(Step.DONE);
        eq("no files in it", all(Cleanup.read(none.toText(), "")), all(none));
    }

    static void cut() {
        Cleanup c = every();
        String t = c.toText();
        for (int i = 0; i < t.length(); i++) ok("cut at " + i, Cleanup.read(t.substring(0, i), "") == null);
        // the second file: every state one after the other, cut at each letter of its last line
        Item v = small("v.mp4", 1000);
        Cleanup k = of(Step.COPIES, v, del("x.zip", 5));
        String whole = k.toText(), lines = "";
        List<String> was = new ArrayList<String>();
        was.add(all(k));
        for (State s : State.values()) {
            v.state = s; v.note = "n" + s; v.may.clear(); if (s == State.MAKING) v.may.add("/s/v_sp.mp4");
            String l = k.lines(Collections.singletonList(v));
            for (int i = 0; i < l.length(); i++) eq(s + " cut at " + i, all(Cleanup.read(whole, lines + l.substring(0, i))), was.get(was.size() - 1));
            lines += l;
            eq("whole line " + s, all(Cleanup.read(whole, lines)), all(k));
            was.add(all(k));
        }
        // a cut line in the middle (the next one starts on a line of its own) loses only itself
        v.state = State.READY; v.copy = "/s/v_sp.mp4"; v.copySize = 9; v.note = ""; v.may.clear();
        String good = k.lines(Collections.singletonList(v));
        eq("after a cut line", all(Cleanup.read(whole, "1\t0\tMAK\n" + good)), all(k));
        // lines of an older whole text say nothing about the newer one
        String newer = k.toText();
        eq("old lines", all(Cleanup.read(newer, lines)), all(k));
        v.state = State.BIN; v.note = "/s/.trashed-1-v.mp4";
        eq("new line after old ones", all(Cleanup.read(newer, lines + k.lines(Collections.singletonList(v)))), all(k));
        eq("a line for a file it does not have", all(Cleanup.read(newer, "2\t7\tBIN\t000\t0\t\t\t\t0\n")), all(Cleanup.read(newer, "")));
        List<Item> both = new ArrayList<Item>(k.items);
        for (Item i : both) i.stay("no");
        eq("several lines at once", all(Cleanup.read(newer, k.lines(both))), all(k));
    }

    static void phone() {
        // a copy was being made
        Phone p = new Phone();
        Item v = small("v.mp4", 1000);
        v.state = State.MAKING; v.may.add("/s/v_sp.mp4");
        Cleanup c = of(Step.COPIES, v, small("w.mp4", 900), del("x.zip", 5));
        p.there(c);
        List<Item> cut = c.reconcile(p, new ArrayList<Item>());
        ok("nothing came of it", v.state == State.WAITING && cut.equals(Collections.singletonList(v)) && c.step == Step.COPIES && c.left() == 2 && v.may.isEmpty());
        v.state = State.MAKING; v.may.add("/s/v_sp.heic"); v.may.add("/s/v_sp.webp");
        p.at("/s/v_sp.webp", 400);
        ok("it was finished", c.reconcile(p, new ArrayList<Item>()).isEmpty() && v.state == State.READY && v.copy.equals("/s/v_sp.webp") && v.copySize == 400 && !v.reused && c.left() == 1);
        String once = all(c);
        ok("twice the same", c.reconcile(p, new ArrayList<Item>()).isEmpty() && all(c).equals(once));
        Item u = small("u.mp4", 7); u.state = State.MAKING;                                      // u_sp.mp4 was there before: it is not in "may"
        Cleanup before = of(Step.COPIES, u); p.there(before); p.at("/s/u_sp.mp4", 3);
        ok("a file that was there before is not the copy", before.reconcile(p, new ArrayList<Item>()).size() == 1 && u.state == State.WAITING && !u.hasCopy());
        Item e = small("e.mp4", 7); e.state = State.MAKING; e.may.add("/s/e_sp.mp4"); Cleanup empty = of(Step.COPIES, e); p.there(empty); p.at("/s/e_sp.mp4", 0);
        ok("an empty file is not a copy", empty.reconcile(p, new ArrayList<Item>()).size() == 1 && e.state == State.WAITING);
        // copies done or stopped: the question comes next
        c.items.get(1).ready("/s/w_sp.mp4", 5, false); p.at("/s/w_sp.mp4", 5);
        c.reconcile(p, new ArrayList<Item>()); eq("all are made", c.step, Step.ASK);
        Cleanup st = of(Step.COPIES, small("v.mp4", 1000)); st.stopped = true; st.reconcile(p, new ArrayList<Item>()); ok("your stop: the question", st.step == Step.ASK && st.left() == 1);
        // the copy is gone or another one
        p.remove("/s/w_sp.mp4"); c.reconcile(p, new ArrayList<Item>());
        ok("a copy you removed can be made again", c.items.get(1).state == State.WAITING && !c.items.get(1).hasCopy() && c.left() == 1 && c.step == Step.ASK);
        p.at("/s/v_sp.webp", 1); c.reconcile(p, new ArrayList<Item>()); ok("a copy that changed is left to the last check", v.state == State.READY && v.copySize == 400);

        // the move was cut
        Item bin = del("d/bin.zip", 10), gone = del("d/gone.zip", 11), still = del("d/still.zip", 12), later = small("d/m.mp4", 100), not = del("d/not.zip", 13), old = del("d/old.zip", 14), noted = del("d/noted.zip", 15);
        later.ready("/s/d/m_sp.mp4", 40, false);
        Cleanup m = of(Step.MOVING, bin, gone, still, later, not, old, noted, keep("d/k.jpg"));
        p = new Phone(); p.there(m); p.at("/s/d/m_sp.mp4", 40);
        for (Item i : Arrays.asList(bin, gone, still, later, old)) { i.state = State.HANDED; i.handed = true; }
        noted.inBin(""); noted.handed = true;
        p.bin(bin, 1712345678L); p.bin(later, 1712345679L); p.remove(gone.abs); p.remove(not.abs); p.bin(noted, 5);
        p.remove(old.abs); p.put("/s/d/.trashed-1600000000-old.zip", new long[]{14, DAY - 86400000L});              // an older file of that name
        m = Cleanup.read(m.toText(), "");
        m.reconcile(p, new ArrayList<Item>());
        List<Item> l = m.items;
        ok("in the bin", l.get(0).state == State.BIN && l.get(0).note.equals("/s/d/.trashed-1712345678-bin.zip"));
        ok("gone, and not claimed", l.get(1).state == State.GONE);
        ok("still there: asked again", l.get(2).state == State.WAITING && m.step == Step.ASK);
        ok("the original of a copy", l.get(3).state == State.BIN && l.get(3).hasCopy() && m.madeSmaller() == 1);
        ok("not given to Android: not looked for", l.get(4).state == State.WAITING);
        ok("another file of that name in the bin", l.get(5).state == State.GONE);
        ok("its place in the bin is found later", l.get(6).state == State.BIN && l.get(6).note.equals("/s/d/.trashed-5-noted.zip"));
        ok("what you keep", l.get(7).state == State.WAITING);
        eq("freed", m.freed(), 10L + 60 + 15); eq("to move", m.toMove(), 2);
        once = all(m); m.reconcile(p, new ArrayList<Item>()); eq("again", all(m), once);
        m = Cleanup.read(m.toText(), ""); m.reconcile(p, new ArrayList<Item>()); eq("after another restart", all(m), once);
        // cut after the last file had moved: nothing to ask, but not over either: the files you keep have to get their end
        Item lastOne = del("f/x.zip", 3), k1 = keep("f/k.jpg"); Cleanup z = of(Step.MOVING, lastOne, k1); z.owed = true; lastOne.state = State.HANDED; lastOne.handed = true;
        Phone zp = new Phone(); zp.there(z); zp.bin(lastOne, 9);
        z = Cleanup.read(z.toText(), ""); z.reconcile(zp, new ArrayList<Item>());
        ok("all have moved", z.open() && z.allMoved() && z.current() == 3 && z.says(2, false).equals("you said yes") && z.items.get(1).state == State.WAITING);
        z = Cleanup.read(z.toText(), ""); z.reconcile(zp, new ArrayList<Item>()); ok("still after another restart", z.allMoved());
        ok("not while one is in its place", !m.allMoved()); Cleanup asks = of(Step.ASK, keep("k")); ok("not a clean-up that never moved", !asks.allMoved());
        // which copies were finished as the app closed
        Item f1 = small("g/1.mp4", 9), f2 = small("g/2.mp4", 9); f1.ready("/s/g/1_sp.mp4", 3, false); f2.state = State.MAKING; f2.may.add("/s/g/2_sp.mp4"); Cleanup g = of(Step.COPIES, f1, f2);
        Phone gp = new Phone(); gp.there(g); gp.at("/s/g/1_sp.mp4", 3); gp.at("/s/g/2_sp.mp4", 3); List<Item> fin = new ArrayList<Item>(); g.reconcile(gp, fin); eq("only the one that was being made", fin, Collections.singletonList(f2));
        // names that look alike
        Phone q = new Phone(); Item s1 = del("e/1-b.zip", 3), s2 = del("e/b.zip", 3); s1.state = s2.state = State.HANDED; s1.handed = s2.handed = true;
        q.at("/s/e/.trashed-77-1-b.zip", 3);
        Cleanup k = of(Step.MOVING, s1, s2); k.reconcile(q, new ArrayList<Item>());
        ok("1-b.zip is not b.zip", s1.state == State.BIN && s2.state == State.GONE);
        q.at("/s/e/.trashed-99-b.zip", 3); q.at("/s/e/.trashed-1712345678-b.zip", 3);
        s2.state = State.HANDED; k.reconcile(q, new ArrayList<Item>()); eq("the newest of two", s2.note, "/s/e/.trashed-1712345678-b.zip");
        // put back from History after it: no longer looked at
        s1.stay(Cleanup.BACK); q.at(s1.abs, 3); k.reconcile(q, new ArrayList<Item>()); ok("put back", s1.state == State.STAYED);
    }

    static void counts() {
        Item r = small("r.mp4", 100), v = small("v.mp4", 100), w = small("w.mp4", 100), x = small("x.jpg", 100);
        r.ready("/s/r_sp.mp4", 30, true); v.ready("/s/v_sp.mp4", 20, false); x.notSmaller("why", Lasting.SMALL);
        Cleanup c = of(Step.COPIES, r, v, w, x, del("a.zip", 7), del("b.zip", 8), keep("k"));
        eq("copies", c.copies(), 4); eq("made", c.made(), 2); eq("reused", c.reused(), 1); eq("left", c.left(), 1); eq("tried", c.tried(), 3); eq("saves", c.saves(), 150L);
        eq("to move", c.toMove(), 4); eq("freed", c.freed(), 0L); eq("both", c.bothThere(), 2); eq("smaller", x.lastingReason(), Lasting.SMALL);
        c.close(Cleanup.NO, Cleanup.STOPPED);
        ok("closed", c.step == Step.DONE && c.toMove() == 0 && c.left() == 0 && w.state == State.NOT_SMALLER && w.note.equals(Cleanup.STOPPED) && v.state == State.STAYED && v.hasCopy());
        eq("stayed", c.stayed(), 4); eq("both after a no", c.bothThere(), 2);
        eq("reasons", c.notes(State.STAYED).toString(), "{" + Cleanup.NO + "=4}");
        ok("what you keep is not closed", c.items.get(6).state == State.WAITING);
    }

    static void words() {
        Item v = small("v.mp4", 412000000), w = small("w.mp4", 100);
        Cleanup c = of(Step.COPIES, v, w, del("a.zip", 5));
        eq("1", c.says(1, true), "0 of 2 made"); eq("1 cut", c.says(1, false), "0 of 2 made, interrupted, 2 left"); eq("2", c.says(2, false), "comes next"); eq("3", c.says(3, false), "nothing moved yet"); eq("now", c.current(), 1);
        eq("safe", c.safe(), "Your originals are all still here.");
        v.ready("/s/v_sp.mp4", 96000000, false); c.step = Step.ASK; c.stopped = true;
        eq("1 stopped", c.says(1, false), "1 of 2 made, 316.0 MB can be saved, 1 left"); eq("2 asks", c.says(2, false), "waiting for you");
        eq("file", c.says(v), "Smaller copy ready: 412.0 MB \u2192 96.0 MB, the original is still here");
        eq("ends", c.ends(), "Your clean-up ends with this. Its smaller copy and all originals stay on the phone.");
        c.step = Step.MOVING; for (Item i : new Item[]{v, c.items.get(2)}) i.state = State.HANDED; ok("moving", c.safe() == null); eq("3 moving", c.says(3, false), "0 of 2 moved");
        v.inBin(""); eq("3 half", c.says(3, false), "1 of 2 moved"); eq("file in the bin", c.says(v), "Made smaller: 412.0 MB \u2192 96.0 MB, the original is in the Recycle bin");
        c.step = Step.ASK; c.items.get(2).again(); eq("3 cut", c.says(3, false), "1 moved, 1 still in their place"); ok("not all here", c.safe() == null);
        eq("ends after a cut", c.ends(), "Your clean-up ends with this. All other files stay on the phone. The 1 file already moved stays in the Recycle bin.");
        c.close(Cleanup.NO, Cleanup.STOPPED);
        eq("last", c.last(), "1 made smaller, 2 stayed");
        Cleanup d = of(Step.ASK, small("a.mp4", 9), small("b.mp4", 9), del("x", 1)); for (int i = 0; i < 2; i++) d.items.get(i).ready("/s/c" + i, 1, false);
        d.close(Cleanup.ENDED, Cleanup.ENDED); eq("last after an end", d.last(), "2 smaller copies made, originals still here, 1 stayed");
        Cleanup e = of(Step.ASK, del("x", 1)); eq("none needed", e.says(1, false), "none needed"); eq("files", e.safe(), "Your files are all still here."); e.items.clear(); eq("nothing", e.last(), "nothing was changed");
        eq("ends without copies", of(Step.ASK, del("x", 1)).ends(), "Your clean-up ends with this. All files stay on the phone.");
        for (State s : State.values()) for (Item i : new Item[]{small("s", 5), del("d", 5), keep("k")}) { i.state = s; ok("words for " + s, !c.says(i).isEmpty()); }
    }

    /** 10,000 files in one folder: saved, read, compared with a bin that has as many. */
    static void big() {
        Cleanup c = of(Step.MOVING);
        Phone p = new Phone();
        for (int i = 0; i < 10000; i++) { Item d = del("DCIM/Camera/IMG_" + i + ".jpg", i + 1); d.state = State.HANDED; d.handed = true; c.items.add(d); if (i % 2 == 0) p.at(d.abs, d.size); else p.bin(d, 1712345678L); }
        long t = System.currentTimeMillis();
        Cleanup r = Cleanup.read(c.toText(), c.lines(c.items));
        r.reconcile(p, new ArrayList<Item>());
        t = System.currentTimeMillis() - t;
        ok("halves", r.moved() == 5000 && r.toMove() == 5000);
        ok("10,000 files in " + t + " ms", t < 3000);
    }
}
