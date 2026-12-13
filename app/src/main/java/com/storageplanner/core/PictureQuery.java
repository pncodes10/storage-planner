package com.storageplanner.core;

import java.util.ArrayList;
import java.util.List;

/**
 * What to search for in PictureIndex: typed words (all must match; the last one may still be being typed), tags picked as
 * chips (exact index terms), and optional limits on date and size. Immutable once built; the with... methods copy.
 */
public final class PictureQuery {
    /** Normalised typed words, without filler words ("pictures of the dog" is just "dog"). */
    public final List<String> words = new ArrayList<String>();
    /** True when the last word may be unfinished ("do" matches dog, donut): the text did not end with a space. */
    public boolean lastPartial;
    /** Tags picked as chips: exact index terms such as "obj:dog" or "cat:receipt". */
    public final List<String> terms = new ArrayList<String>();
    public long dateFrom = Long.MIN_VALUE, dateTo = Long.MAX_VALUE;     // when the picture was taken (or last changed), ms
    public long minSize = 0, maxSize = Long.MAX_VALUE;                  // bytes

    public PictureQuery() {}

    /** The query for what a person typed. */
    public static PictureQuery parse(String text) {
        PictureQuery q = new PictureQuery();
        q.setText(text);
        return q;
    }

    public PictureQuery setText(String text) {
        words.clear();
        List<String> all = TagLexicon.words(text);
        for (String w : all) if (!TagLexicon.stopword(w)) words.add(w);
        // still typing the last word: the text does not end with a space or a sign (a filler word is never searched for)
        lastPartial = !all.isEmpty() && Character.isLetterOrDigit(text.charAt(text.length() - 1)) && !TagLexicon.stopword(all.get(all.size() - 1));
        return this;
    }

    public PictureQuery withTerm(String term) { if (!terms.contains(term)) terms.add(term); return this; }
    public PictureQuery withoutTerm(String term) { terms.remove(term); return this; }
    public PictureQuery dates(long from, long to) { dateFrom = from; dateTo = to; return this; }
    public PictureQuery sizes(long min, long max) { minSize = min; maxSize = max; return this; }

    /** Typed words or picked tags exist (limits alone are not a search). */
    public boolean hasText() { return !words.isEmpty() || !terms.isEmpty(); }

    public boolean hasLimits() { return dateFrom != Long.MIN_VALUE || dateTo != Long.MAX_VALUE || minSize > 0 || maxSize != Long.MAX_VALUE; }

    public PictureQuery copy() {
        PictureQuery q = new PictureQuery();
        q.words.addAll(words); q.terms.addAll(terms); q.lastPartial = lastPartial;
        q.dateFrom = dateFrom; q.dateTo = dateTo; q.minSize = minSize; q.maxSize = maxSize;
        return q;
    }

    @Override public String toString() { return "words " + words + (lastPartial ? "…" : "") + ", terms " + terms; }
}
