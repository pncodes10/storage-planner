package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One clean-up as data: its files, what has happened to each, and the step it is at. The app keeps it on the phone while
 * it goes on (app/CleanupRun), so what was done is known after the app was closed. Everything shown is counted from here.
 *
 * Two texts belong together. {@link #toText} is the whole clean-up, written at every step. {@link #line} is what became of
 * one file since, added at the end of a second file: a copy is made every few seconds and there can be thousands. Each
 * whole text has a number, and a line counts only for the text with its number, so an old one can't undo anything.
 *
 * Your yes is never part of it: after a cut in the middle of the move, {@link #reconcile} looks what is in the Recycle bin,
 * and what is still in its place waits for the question again. Pure Java.
 */
public final class Cleanup {
    /** COPIES: smaller copies are made (or were, until the app was closed); ASK: the question waits; MOVING: after your yes; DONE. */
    public enum Step { COPIES, ASK, MOVING, DONE }

    public enum State {
        /** Nothing has happened to it. */
        WAITING,
        /** Its smaller copy is being made. */
        MAKING,
        /** Its smaller copy is there, and the original too. */
        READY,
        /** It was not made smaller; note: why. */
        NOT_SMALLER,
        /** Given to Android to move, after your yes. */
        HANDED,
        /** The file (or the original of a copy) is in the Recycle bin; note: its path there. */
        BIN,
        /** It stays; note: why. */
        STAYED,
        /** This app gave it to Android, and now it is neither in its place nor in the bin. */
        GONE,
        /** A notification's clean-up moved it meanwhile. */
        OTHER,
        /** A file you keep: it left the plan. */
        KEPT
    }

    /** Why a file stayed or was not made smaller, where the app says it in more than one place. */
    public static final String NO = "you said no", ANDROID_NO = "you said no to Android's own question", NOT_LISTED = "Android could not find it in its file list, even after looking again",
            REFUSED = "Android could not move it", STOPPED = "you stopped before its turn", ENDED = "you ended the clean-up before its turn",
            CLOSED = "the app was closed before its turn", BACK = "you put it back", OTHER_PLAN = "your plan has another action for it now", YOU_KEEP = "you keep it", NOT_REVIEWED = "not reviewed as it is in your plan now",
            NO_PLAN = "there is no plan to check it against: analyse again";

    /** One file of the clean-up. */
    public static final class Item {
        public final String rel, abs, type, action, technique, why, pile;
        public final long size, mtime;
        public State state = State.WAITING;
        /** Why it stayed or was not made smaller; its path in the bin. */
        public String note = "";
        /** Its smaller copy. */
        public String copy = "";
        public long copySize;
        /** The copy is from an earlier clean-up. */
        public boolean reused;
        /** Set once it was given to Android: only such a file may be found in the bin later as moved by the app. */
        public boolean handed;
        /** The trained model has learned from it, or was about to: never twice. */
        public boolean learned;
        /** The {@link Lasting} reason it never will be smaller. */
        public String lasting = "";
        /** While its copy is made: the paths the copy may get that were free before. */
        public final List<String> may = new ArrayList<String>();

        public Item(String rel, String abs, String type, long size, long mtime, String action, String technique, String why, String pile) {
            this.rel = rel; this.abs = abs; this.type = nn(type); this.size = size; this.mtime = mtime; this.action = action;
            this.technique = nn(technique); this.why = nn(why); this.pile = nn(pile);
        }

        public static Item of(FinalPlan.Entry e) {
            String p = Piles.of(e);
            return new Item(e.file.rel, e.file.abs, e.file.type, e.file.size, e.file.mtime, e.action, e.option != null ? e.option.technique : e.reason(), Piles.why(e), p == null ? "" : Piles.title(p));
        }

        public String name() { return rel.substring(rel.lastIndexOf('/') + 1); }
        public boolean smaller() { return FinalPlan.COMPRESS.equals(action); }
        public boolean keep() { return FinalPlan.KEEP.equals(action); }
        public boolean hasCopy() { return !copy.isEmpty(); }
        /** Still to be dealt with: it may go to the bin, or its copy is to be made. */
        public boolean open() { return state == State.WAITING || state == State.MAKING || state == State.READY || state == State.HANDED; }
        /** Its smaller copy is still to be made. */
        public boolean toMake() { return smaller() && (state == State.WAITING || state == State.MAKING); }
        /** The file by itself, for what needs no analysis. */
        public FileItem file() { FileItem f = new FileItem(rel, abs, size, mtime); f.type = type; return f; }
        /** Whether this is the file as it was when the clean-up began. */
        public boolean same(FileItem f) { return f.size == size && Math.abs(f.mtime - mtime) <= Settled.SAME_MS; }
        public Lasting lastingReason() { for (Lasting l : Lasting.values()) if (l.name().equals(lasting)) return l; return null; }

        public void ready(String path, long bytes, boolean earlier) { state = State.READY; copy = path; copySize = bytes; reused = earlier; note = ""; lasting = ""; may.clear(); }
        public void notSmaller(String why, Lasting l) { state = State.NOT_SMALLER; note = nn(why); lasting = l == null ? "" : l.name(); may.clear(); }
        public void stay(String why) { state = State.STAYED; note = nn(why); may.clear(); }
        public void inBin(String path) { state = State.BIN; note = nn(path); }
        /** Back to where it was before it was given to Android, or before its copy was begun. */
        public void again() { state = hasCopy() ? State.READY : State.WAITING; note = ""; may.clear(); }
    }

    public final String id;                              // its start time; the "run" of its history lines
    public Step step;
    /** You tapped Stop: no more copies unless you ask for them. */
    public boolean stopped;
    /** Files were given to Android, and not everything that follows from it is done and written. */
    public boolean owed;
    /** You said no, to the app or to Android. */
    public boolean declined;
    /** Start over ended it: the plan went back to the suggestions at that moment, so nothing it only kept is done with. */
    public boolean reset;
    /** You closed the note about it on Home. */
    public boolean closed;
    /** What Android said when it refused something. */
    public String error = "";
    /** The notification it came from; "" for the plan's own. */
    public final String kind;
    public final long noticeAt;
    public final List<Item> items = new ArrayList<Item>();
    /** The number of the whole text as last made. */
    private long number;

    public Cleanup(String id, Step step, String kind, long noticeAt) { this.id = id; this.step = step; this.kind = nn(kind); this.noticeAt = noticeAt; }

    private static String nn(String s) { return s == null ? "" : s; }

    // ------------------------------------------------------------------ counted from the files
    public int count(State s) { int n = 0; for (Item i : items) if (i.state == s) n++; return n; }
    public boolean open() { return step != Step.DONE; }
    /** Files to make smaller, however that went. */
    public int copies() { int n = 0; for (Item i : items) if (i.smaller()) n++; return n; }
    /** Copies that are there, also after the originals went to the bin. */
    public int made() { int n = 0; for (Item i : items) if (i.hasCopy()) n++; return n; }
    public int reused() { int n = 0; for (Item i : items) if (i.hasCopy() && i.reused) n++; return n; }
    /** Copies still to be made. */
    public int left() { int n = 0; for (Item i : items) if (i.toMake()) n++; return n; }
    public int tried() { return copies() - left(); }
    /** What the copies made save once their originals go. */
    public long saves() { long b = 0; for (Item i : items) if (i.hasCopy()) b += Math.max(0, i.size - i.copySize); return b; }
    public int removed() { int n = 0; for (Item i : items) if (i.state == State.BIN && !i.smaller()) n++; return n; }
    public int madeSmaller() { int n = 0; for (Item i : items) if (i.state == State.BIN && i.smaller()) n++; return n; }
    public int moved() { return count(State.BIN); }
    /** Files left as they were: no copy came of them and they are in their place (not the ones you keep). */
    public int stayed() { int n = 0; for (Item i : items) if (!i.keep() && !i.hasCopy() && (i.state == State.STAYED || i.state == State.NOT_SMALLER)) n++; return n; }
    /** Files that may still go to the bin: to be removed, or with a copy ready. */
    public int toMove() { int n = 0; for (Item i : items) if (i.open() && !i.keep() && (!i.smaller() || i.hasCopy())) n++; return n; }
    /** Copies made whose originals are still there. */
    public int bothThere() { int n = 0; for (Item i : items) if (i.hasCopy() && i.state != State.BIN && i.state != State.GONE) n++; return n; }
    public long freed() {
        long b = 0;
        for (Item i : items) if (i.state == State.BIN) b += i.smaller() ? Math.max(0, i.size - i.copySize) : i.size;
        return b;
    }

    /** How many files have each of these notes, the first note first; only: this state. */
    public Map<String, Integer> notes(State only) {
        Map<String, Integer> m = new LinkedHashMap<String, Integer>();
        for (Item i : items) if (i.state == only) { Integer n = m.get(i.note); m.put(i.note, n == null ? 1 : n + 1); }
        return m;
    }

    /** The clean-up is over: what is still open stays, with this reason; copies: the one for smaller copies nobody will make now. */
    public void close(String why, String copies) {
        for (Item i : items) {
            if (i.keep() || !i.open()) continue;
            if (i.toMake()) i.notSmaller(copies, null); else i.stay(why);
        }
        step = Step.DONE;
    }

    // ------------------------------------------------------------------ in words
    private static String n(int v) { return String.format(java.util.Locale.US, "%,d", v); }

    /** The app was closed as (or just after) the last file moved: there is nothing left to ask, only the end is still to be written. */
    public boolean allMoved() { return step == Step.ASK && owed && toMove() == 0; }

    /** The step that is on: 1 smaller copies, 2 your answer, 3 the Recycle bin; 0 when it is over. */
    public int current() { return step == Step.COPIES ? 1 : allMoved() ? 3 : step == Step.ASK ? 2 : step == Step.MOVING ? 3 : 0; }

    /** What to say of step 1, 2 or 3 after its name; making: copies are being made at this moment. */
    public String says(int k, boolean making) {
        if (k == 1) {
            int all = copies(), made = made(), left = left();
            if (all == 0) return "none needed";
            String s = n(made) + " of " + n(all) + " made" + (made > 0 ? ", " + Report.size(saves()) + " can be saved" : "");
            return left > 0 && !making ? s + (step == Step.COPIES ? ", interrupted, " : ", ") + n(left) + " left" : s;
        }
        if (k == 2) return step == Step.COPIES ? "comes next" : step == Step.ASK && !allMoved() ? "waiting for you" : "you said yes";
        int moved = moved(), rest = toMove();
        if (step == Step.MOVING) return n(moved) + " of " + n(moved + count(State.HANDED)) + " moved";
        return moved == 0 ? "nothing moved yet" : n(moved) + " moved" + (rest > 0 ? ", " + n(rest) + " still in their place" : "");
    }

    /** "Smaller copies", "Your answer", "Recycle bin". */
    public static String name(int k) { return k == 1 ? "Smaller copies" : k == 2 ? "Your answer" : "Recycle bin"; }

    /** The line for who fears for their files: true as long as nothing left its place; else null. */
    public String safe() {
        return moved() > 0 || count(State.GONE) > 0 || count(State.OTHER) > 0 || step == Step.MOVING ? null : copies() > 0 ? "Your originals are all still here." : "Your files are all still here.";
    }

    /** After the end, on Home: "5 made smaller, 12 removed, 2 stayed". */
    public String last() {
        List<String> l = new ArrayList<String>();
        int smaller = madeSmaller(), removed = removed(), both = bothThere(), stayed = stayed(), kept = count(State.KEPT), gone = count(State.GONE);
        if (smaller > 0) l.add(n(smaller) + " made smaller");
        if (removed > 0) l.add(n(removed) + " removed");
        if (both > 0) l.add(both == 1 ? "1 smaller copy made, the original is still here" : n(both) + " smaller copies made, originals still here");
        if (kept > 0) l.add(n(kept) + " kept");
        if (stayed > 0) l.add(n(stayed) + " stayed");
        if (gone > 0) l.add(n(gone) + " no longer where " + (gone == 1 ? "it was" : "they were"));
        if (l.isEmpty()) return "nothing was changed";
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(b.length() == 0 ? "" : ", ").append(s);
        return b.toString();
    }

    /** Asked before something else ends a clean-up that waits: what stays. */
    public String ends() {
        int both = bothThere(), moved = moved();
        String s = "Your clean-up ends with this. ";
        if (both > 0) s += "Its " + (both == 1 ? "smaller copy" : n(both) + " smaller copies") + " and " + (moved > 0 ? "the" : "all") + " originals stay on the phone.";
        else s += moved > 0 ? "All other files stay on the phone." : "All files stay on the phone.";
        return moved == 0 ? s : s + " The " + Piles.count(moved, "file") + " already moved " + (moved == 1 ? "stays" : "stay") + " in the Recycle bin.";
    }

    /** One file's state in words. */
    public String says(Item i) {
        String sizes = Report.size(i.size) + " \u2192 " + Report.size(i.copySize);
        switch (i.state) {
            case MAKING: return "Now: its smaller copy is being made";
            case READY: return "Smaller copy ready: " + sizes + ", the original is still here";
            case NOT_SMALLER: return "Not made smaller: " + i.note;
            case HANDED: return "On its way to the Recycle bin";
            case BIN: return i.smaller() ? "Made smaller: " + sizes + ", the original is in the Recycle bin" : "In the Recycle bin";
            case STAYED: return i.keep() ? "You keep it. It is still in your plan" : i.hasCopy() ? "The original stayed: " + i.note + ". Its smaller copy is here too" : "Stayed: " + i.note;
            case GONE: return "No longer where it was, and not in the Recycle bin";
            case OTHER: return "Moved to the Recycle bin from a notification";
            case KEPT: return "Kept: it left the plan";
            default: return i.keep() ? "You keep it" : i.smaller() ? "Waiting: its smaller copy is not made yet" : "Waiting: nothing has happened to it";
        }
    }

    // ------------------------------------------------------------------ after the app was closed
    /** What is on the phone now. */
    public interface Phone {
        /** {size, date} of a file, null when it is not there. */
        long[] stat(String abs);
        /** The names in a folder; null when it can't be read. */
        String[] list(String dir);
    }

    /** What is in the Recycle bin, by folder: each folder is read once. */
    public static final class Bin {
        private final Phone phone;
        private final Map<String, Map<String, List<String>>> dirs = new HashMap<String, Map<String, List<String>>>();
        public Bin(Phone p) { phone = p; }

        /** Where Android put this file: ".trashed-NUMBER-NAME" in its folder, with its size and date (an older file of that name is another one); null when it is not there. */
        public String find(String abs, long size, long mtime) {
            int s = abs.lastIndexOf('/');
            if (s < 0) return null;
            String dir = abs.substring(0, s), best = null;
            Map<String, List<String>> m = dirs.get(dir);
            if (m == null) {
                m = new HashMap<String, List<String>>();
                String[] names = phone.list(dir);
                if (names != null) for (String n : names) {
                    String name = original(n);
                    if (name == null) continue;
                    List<String> l = m.get(name);
                    if (l == null) m.put(name, l = new ArrayList<String>());
                    l.add(n);
                }
                dirs.put(dir, m);
            }
            List<String> l = m.get(abs.substring(s + 1));
            if (l != null) for (String n : l) {
                long[] st = phone.stat(dir + "/" + n);
                if (st != null && st[0] == size && Math.abs(st[1] - mtime) <= Settled.SAME_MS && (best == null || n.length() > best.length() || n.length() == best.length() && n.compareTo(best) > 0)) best = n;
            }
            return best == null ? null : dir + "/" + best;
        }

        /** "IMG_1.jpg" for ".trashed-1712345678-IMG_1.jpg", else null. */
        static String original(String n) {
            if (!n.startsWith(".trashed-")) return null;
            int i = 9;
            while (i < n.length() && Character.isDigit(n.charAt(i))) i++;
            return i > 9 && i + 1 < n.length() && n.charAt(i) == '-' ? n.substring(i + 1) : null;
        }
    }

    /**
     * Compares with the phone: a copy that was being made is there or not, and a file given to Android is in the bin, still
     * in its place (then the question has to come again: Android may even be moving it now), or gone. Changes nothing on the
     * phone. Returns the files whose copy was being made and is not there: what the tool left of it can go. finished: gets
     * those whose copy was being made and is there.
     */
    public List<Item> reconcile(Phone p, List<Item> finished) {
        List<Item> cut = new ArrayList<Item>();
        Bin bin = new Bin(p);
        for (Item i : items) {
            if (i.state == State.MAKING) {
                String there = null; long bytes = 0;
                for (String m : i.may) { long[] st = p.stat(m); if (st != null && st[0] > 0) { there = m; bytes = st[0]; break; } }
                if (there != null) { i.ready(there, bytes, false); finished.add(i); } else { cut.add(i); i.again(); }
            }
            if (i.handed && i.open()) look(i, p, bin);
            if (i.state == State.BIN && i.note.isEmpty()) i.note = nn(bin.find(i.abs, i.size, i.mtime));
            if (i.state == State.READY && p.stat(i.copy) == null && p.stat(i.abs) != null) { i.copy = ""; i.copySize = 0; i.reused = false; i.again(); }     // you removed the copy: it can be made again
        }
        if (step == Step.MOVING) step = Step.ASK;
        if (step == Step.COPIES && (stopped || left() == 0)) step = Step.ASK;
        return cut;
    }

    /** Where a file is that was given to Android once and whose end is not known. */
    public static void look(Item i, Phone p, Bin bin) {
        if (p.stat(i.abs) != null) { if (i.state == State.HANDED) i.again(); return; }
        String there = bin.find(i.abs, i.size, i.mtime);
        if (there != null) i.inBin(there); else { i.state = State.GONE; i.note = ""; }
    }

    // ------------------------------------------------------------------ text
    private static final String HEAD = "clean-up 1", END = "end ";

    private static String esc(String s) { return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r"); }

    private static String unesc(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '\\' || i + 1 == s.length()) { b.append(ch); continue; }
            char n = s.charAt(++i);
            b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n == 'r' ? '\r' : n);
        }
        return b.toString();
    }

    private static String yes(boolean b) { return b ? "1" : "0"; }

    /** The part of a file's line that changes. */
    private static void state(StringBuilder b, Item i) {
        b.append(i.state.name()).append('\t').append(yes(i.reused)).append(yes(i.handed)).append(yes(i.learned)).append('\t').append(i.copySize).append('\t')
                .append(esc(i.copy)).append('\t').append(esc(i.note)).append('\t').append(i.lasting).append('\t').append(i.may.size());
        for (String m : i.may) b.append('\t').append(esc(m));
    }

    private static void state(Item i, String[] p, int at) {
        State s = State.valueOf(p[at]);
        String flags = p[at + 1];
        long bytes = Long.parseLong(p[at + 2]);
        int n = Integer.parseInt(p[at + 6]);
        if (flags.length() != 3 || p.length != at + 7 + n) throw new IllegalArgumentException("a line with other fields");
        i.state = s; i.copySize = bytes;
        i.reused = flags.charAt(0) == '1'; i.handed = flags.charAt(1) == '1'; i.learned = flags.charAt(2) == '1';
        i.copy = unesc(p[at + 3]); i.note = unesc(p[at + 4]); i.lasting = p[at + 5];
        i.may.clear();
        for (int k = 0; k < n; k++) i.may.add(unesc(p[at + 7 + k]));
    }

    /** The whole clean-up, with the next number: lines made before no longer count. */
    public String toText() {
        number++;
        StringBuilder b = new StringBuilder(200 + items.size() * 240);
        b.append(HEAD).append('\n').append(number).append('\t').append(esc(id)).append('\t').append(step.name()).append('\t')
                .append(yes(stopped)).append(yes(owed)).append(reset ? "2" : yes(declined)).append(yes(closed)).append('\t').append(esc(error)).append('\t').append(esc(kind)).append('\t').append(noticeAt).append('\n');
        for (Item i : items) {
            b.append(i.size).append('\t').append(i.mtime).append('\t').append(esc(i.action)).append('\t').append(esc(i.rel)).append('\t').append(esc(i.abs)).append('\t')
                    .append(esc(i.technique)).append('\t').append(esc(i.why)).append('\t').append(esc(i.pile)).append('\t').append(esc(i.type)).append('\t');
            state(b, i);
            b.append('\n');
        }
        return b.append(END).append(items.size()).append('\n').toString();
    }

    /** What these files are at now, a line each, to add to the second file. */
    public String lines(Collection<Item> l) {
        Map<Item, Integer> at = new java.util.IdentityHashMap<Item, Integer>();
        if (l.size() > 1) for (int i = 0; i < items.size(); i++) at.put(items.get(i), i);
        StringBuilder b = new StringBuilder();
        for (Item i : l) {
            Integer k = l.size() > 1 ? at.get(i) : (Integer) items.indexOf(i);
            if (k == null || k < 0) continue;
            b.append(number).append('\t').append(k).append('\t');
            state(b, i);
            b.append('\n');
        }
        return b.toString();
    }

    /**
     * The clean-up from both texts; null when there is none, or when the first can't be read whole (a newer version's, or
     * cut). Of the second, a line that is cut or belongs to another whole text is left out.
     */
    public static Cleanup read(String whole, String lines) {
        if (whole == null || !whole.startsWith(HEAD + "\n")) return null;
        try {
            String[] l = whole.split("\n", -1);
            int n = l.length - 4;                                         // the head, its own line, the files, the end, and "" after it
            if (n < 0 || !l[l.length - 1].isEmpty() || !l[l.length - 2].equals(END + n)) return null;
            String[] h = l[1].split("\t", -1);
            if (h.length != 7 || h[3].length() != 4) return null;
            Cleanup c = new Cleanup(unesc(h[1]), Step.valueOf(h[2]), unesc(h[5]), Long.parseLong(h[6]));
            c.number = Long.parseLong(h[0]);
            c.stopped = h[3].charAt(0) == '1'; c.owed = h[3].charAt(1) == '1'; c.declined = h[3].charAt(2) != '0'; c.closed = h[3].charAt(3) == '1';
            c.reset = h[3].charAt(2) == '2';                              // builds before it read such a text too
            c.error = unesc(h[4]);
            for (int i = 0; i < n; i++) {
                String[] p = l[i + 2].split("\t", -1);
                Item x = new Item(unesc(p[3]), unesc(p[4]), unesc(p[8]), Long.parseLong(p[0]), Long.parseLong(p[1]), unesc(p[2]), unesc(p[5]), unesc(p[6]), unesc(p[7]));
                state(x, p, 9);
                c.items.add(x);
            }
            if (lines != null) for (int from = 0, to; (to = lines.indexOf('\n', from)) >= 0; from = to + 1) {
                String[] p = lines.substring(from, to).split("\t", -1);
                try {
                    if (p.length < 9 || Long.parseLong(p[0]) != c.number) continue;
                    state(c.items.get(Integer.parseInt(p[1])), p, 2);
                } catch (RuntimeException e) { /* this line can't be read: the file stays as the whole text has it */ }
            }
            return c;
        } catch (RuntimeException e) { return null; }
    }
}
