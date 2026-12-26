# Dataset model 5

`models/dataset-model-5.tsv`, the same file as `models/taste-model.tsv` (version 5, format 4; apps before 4.6 refuse it and keep
theirs). Not published yet. Made with:

    MODEL_VERSION=5 python3 tools/learner-lab/train_dataset_model.py models/dataset-model-5.tsv dataset/train/test.csv \
        dataset/train/v1.csv dataset/train/v2.csv dataset/train/phone.csv

## What changed from model 4

- **One category per picture** (4.6): `one_category.py` turns the two categories of the exported rows into one, exactly as
  the app does (`core/OneCategory`; `OneCategoryTest` compares both on all 1,787 rows). Same 1,454 training pictures.
- **The settings follow a rule fixed before the test was looked at**: grouped 5-fold cross-validation, 10 times; the
  strongest L2 of 0.01, 0.02, 0.05, 0.1, 0.2, 0.3, 0.5 within one standard error of the lowest log-loss; then the temperature with
  the lowest log-loss. That gave L2 0.1 (lowest: 0.05) and temperature 1.3.
- **Format 4**: the owner tags and the temperature are worked into the weights; no thresholds (over 90% sure is the app's
  rule) and no training pictures (the phone learns from the owner's own rows only). 10 KB instead of 1 MB.

## On the owner's 333 test labels (delete or not), once

| | right | wrong deletes | over 90% sure | right among those |
|---|---|---|---|---|
| model 5 | **237 (71.2%)** | 6 of 75 | 160 | 122 (76.2%) |
| model 4 | 236 (70.9%) | 5 of 72 | 188 | 140 (74.5%) |
| the rules | 150 (45.0%) | | | |

"Delete" here is a chance of more than half, as the app counts it everywhere since the code review. Before, the report took
the likeliest of the three columns, which can be a delete with less than half; that way model 5 had 243 (73.0%, 7 of 83 wrong)
and model 4 235 (70.6%, as published). The weights are the same.

One standard error on 333 pictures is about 2.5 points, so model 5 is as good as model 4, not better.

## "Over 90% sure" is right for the labellers, not yet for the owner

In the cross-validation those answers are right 95.0% of the time over all pictures, but 87.0% on the owner's 172, and 76.2%
on the 333. The owner deletes more than the labellers (58% and 48% of the pictures against 38%), and 88% of the training
pictures are the labellers'. 37 of the 38 wrong sure answers say "not a delete". In a release build a sure answer can only take
a delete away, and never from a copy: of the rules' 102 deletes on the 333, 97 are copies; of the other 5 the model takes away
1, which the owner kept.

Two corrections were tried in the cross-validation, fitted on the owner's rows of four folds and judged on the fifth: a
temperature of their own (85.7% right when sure) and a temperature with a shift toward delete (86.9%). Neither helps; 172 rows
are too few. What does help is the training on the phone: from a base without the owner's rows, 138 of them take "right when
sure" from 74.2% to 93.6%, and right on delete or not from 64.0% to 76.9% (`PhoneTrainingLab`, cross-validated).

## Deletes of its own, by strength (debug builds)

A release build never adds a delete. A debug build can (Settings > Developer > *Model and rules*), at one of three strengths
the owner chose: over 95% (soft), 90% (mild) or 85% (aggressive) sure (`core/ModelLimits.ADD_OVER`). Counted here: pictures the
rules leave, in the places the model knows, without people, favourites and ID documents; right means the label says delete
(`strengths.py`).

| over | the owner's 333 test labels, this model | the owner's 172 training labels, ten trainings | the 1,282 of the datasets, ten trainings |
|---|---|---|---|
| 95%, soft | 1 of 1 | 50 of 51 (98%), 1 to 12 a training | 271 of 279 (97%), 7 to 58 a training |
| 90%, mild | 3 of 3 | 118 of 121 (98%), 3 to 22 | 668 of 713 (94%), 29 to 141 |
| 85%, aggressive | 16 of 16 | 179 of 186 (96%), 8 to 27 | 1,052 of 1,183 (89%), 67 to 207 |

The last two columns are cross-validated, ten times five folds, each training counted by itself: the phone has one model from
one training, and an average of ten looks better than any of them.

- There are few such pictures: 69 in the test (61 labelled delete), 48 in the training labels, 616 in the datasets. The owner
  deletes nearly all of theirs, so the first two columns say little about a whole phone; the third is the better guess.
- The strength changes how many come more than how good they are.
- The same bar lets several times as many through from one training to the next. After a training on the phone the counts can
  jump without the strength having been touched. The app shows the real counts.
