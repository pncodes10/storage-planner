package com.storageplanner.core;

import java.util.ArrayList;
import java.util.List;

/**
 * "Would you delete this picture?" from two halves that count the same: SoftVotes (your labelled pictures vote, the more alike
 * the more) and TasteSignals (one logistic regression on everything the app knows). Learned on the phone from your own
 * labels only; the soft votes' base comes with the app. The answer is the mean of the two in log-odds.
 */
public final class TasteMix {
    private final SoftVotes votes;
    private final TasteSignals signals;

    private TasteMix(SoftVotes votes, TasteSignals signals) { this.votes = votes; this.signals = signals; }

    /** prior: the soft votes' file as it comes with the app. rows: Train the model's labels; older: more of your choices. Not on the main thread. */
    public static TasteMix learn(SoftVotes prior, List<Dataset.Row> rows, List<Dataset.Row> older) {
        List<SoftVotes.Row> all = new ArrayList<SoftVotes.Row>();
        for (Dataset.Row r : rows) all.add(new SoftVotes.Row(r.tags, r.delete()));
        for (Dataset.Row r : older) all.add(new SoftVotes.Row(r.tags, r.delete()));
        return new TasteMix(prior.learn(all), TasteSignals.train(rows, older));
    }

    /** How likely you would delete it, 0 to 1: over 0.5 is "delete". Only the soft votes' base without any label. */
    public double chance(Dataset.Row r) {
        double v = votes.chance(r.tags);
        return signals == null ? v : mix(v, signals.chance(r));
    }

    public static double mix(double a, double b) { return TasteSignals.sigmoid((odds(a) + odds(b)) / 2); }
    private static double odds(double p) { p = Math.max(1e-4, Math.min(1 - 1e-4, p)); return Math.log(p / (1 - p)); }
}
