# Learner lab: pre-training on a fake dataset (experiment, not in the app)

**Goal:** a model that takes a file's tags and says keep, compress or delete with a confidence. Later its confident
answers will be compared with the rules' actions to see which does better. This is the first step: a fake dataset and a
trained model.

**Kind of model:** supervised classification. It's multinomial logistic regression (the same kind as `core/Learner`),
but it uses the tags only, without the rules' suggestion mixed in. It's not reinforcement learning, because every
example comes with its answer, so there is no reward to learn from over time.

## Files
- `jvmtest/com/storageplanner/test/PretrainLab.java` makes the dataset, trains the model and prints the results.
- `fake_dataset.tsv` holds 4,120 rows: archetype, true action, rules' action, rule reason, tags (`id=value`, as the
  app computes them).

Run it:
```
S=/tmp/pl; T=app/src/main/java/com/storageplanner/tools
javac -encoding UTF-8 -nowarn -d $S $(find app/src/main/java/com/storageplanner/core app/src/main/java/com/google -name "*.java") \
  $T/MotionPhoto.java $T/CopyPaths.java $T/PdfWriter.java jvmtest/com/storageplanner/test/JvmPlatform.java \
  jvmtest/com/storageplanner/test/CategoryTest.java jvmtest/com/storageplanner/test/PretrainLab.java
java -cp $S com.storageplanner.test.PretrainLab 4000 tools/learner-lab/fake_dataset.tsv 7   # files, output, seed
```

## How the dataset is made
1. **Fake files from 14 archetypes**, with random sizes, ages and measurements:
   - camera photos with people, camera scenery, accidental shots, reference photos (signs, price tags);
   - screenshots (plain, chat, payment, OTP);
   - chat memes and greetings, chat photos of people, forwarded chat videos;
   - camera videos (some accidental clips);
   - receipts and bills, tickets, PDFs, installed-app installers, music.

   About 4% of the pictures also get an exact copy somewhere else.
2. **They go through the app's real code:**
   - `UnitBuilder` and `FinalPlan` give the rules' suggested action;
   - `Tags.of` and `Learner.features` give the tags.

   The tags are exactly what the app would compute on a phone with these files.
3. **I gave the "true" action myself**, as a typical-user policy:
   - people photos: kept (big ones older than a year compressed);
   - scenery: nice ones kept, dull old ones compressed, blurry and ugly ones deleted;
   - accidental shots: deleted;
   - reference photos: deleted after 60 days;
   - screenshots: OTP deleted, payments kept a year, chat screenshots a month, the rest 3 months;
   - memes: deleted after 2 weeks; chat photos of people: kept;
   - forwarded videos: deleted after a month;
   - camera videos: big ones compressed, accidental clips deleted;
   - receipts: kept 6 months; tickets: deleted 7 days after their date;
   - PDFs and music: kept; installers of installed apps: deleted; exact copies: deleted.

   Then 5% of the labels were picked at random, to imitate people not being consistent.

## Results (seed 7; 3,296 files to train, 824 to test)

| | agrees with the true action |
|---|---|
| model (tags only) | **85.0%** |
| rules | 49.5% |

Using the model only when it's confident and the rules otherwise:

| model at least | files it decides | model right on those | model + rules overall |
|---|---|---|---|
| 0.5 | 98% | 86% | 85.6% |
| 0.8 | 79% | 92% | 79.6% |
| 0.9 | 70% | 94% | 75.4% |

Learning curve (test agreement by number of training files):

| training files | 50 | 100 | 200 | 500 | 1,000 | 2,000 | 3,296 |
|---|---|---|---|---|---|---|---|
| agreement | 65% | 75% | 76% | 81% | 84% | 85% | 85% |

Training takes 0.2 s on a desktop.

## How to read this (important)
- **The model only learned my policy.** The true actions are my rules written another way. 85% shows the model can
  pick up a policy like that from tags. It doesn't show it knows what people want.
- **"Rules 49.5%" is unfair to the rules.** The rules suggest *compress* for most camera photos and chat images,
  because saving space is what the app is for. My policy says *keep* for those. Most of the gap is that difference in
  goals (269 kept files that the rules compress), not mistakes by the rules. The comparison only means something once
  the true actions come from real people (the Teach screen).
- **It's overconfident in the middle.** When it says 0.73–0.87 it's right 68% of the time. At 0.87 and above it's
  right 94%. Calibration needs fixing before its confidence is used to override the rules.
- **It learns shortcuts in the fake data.** For example `taken_days=2-4` counts toward delete, and
  `category=otp` counts toward compress (noise in rare cases). Real data, more varied fake data and a held-out check
  per archetype would expose these.
- **About 500–1,000 labelled files** reach most of the accuracy. That's a target for the Teach screen.

## Next steps
1. A Teach screen in the app: label your own files keep/compress/delete, saving the tags and your answer only, with
   an export.
2. Pre-train on real labels (with this fake set as a prior, or replaced by it), check calibration, then run the
   comparison with the rules on real data.
3. Decide how the model and the rules combine (threshold, milder-only, labels) before anything changes in the app.
