package com.storageplanner.test;

import com.storageplanner.core.*;

import java.io.File;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * Learns TasteMix from labels and answers pictures, each file like dataset/train/test.csv. usage: PRIOR.tsv TRAIN.csv OLDER.csv ASK.csv OUT.csv
 * Writes one line per asked picture: id, 1 for delete or 0, the chance of delete.
 */
public final class TasteMixRun {
    public static void main(String[] a) throws Exception {
        TasteMix m = TasteMix.learn(SoftVotes.parse(new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8")), PhoneTrainingLab.rows(new File(a[1])), PhoneTrainingLab.rows(new File(a[2])));
        try (PrintWriter w = new PrintWriter(a[4], "UTF-8")) {
            for (Dataset.Row r : PhoneTrainingLab.rows(new File(a[3]))) { double p = m.chance(r); w.printf(Locale.US, "%s,%d,%.4f%n", r.path, p > .5 ? 1 : 0, p); }
        }
    }
}
