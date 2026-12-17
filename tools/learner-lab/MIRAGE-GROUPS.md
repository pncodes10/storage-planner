# Mirage groups as training features: tested, left out

Mirage names the same thing in different words ("suv", "car", "vehicle"), so a model that learns from `mirage_objects` sees
many rare words. The app now also works out, for every object name, a **concept** (suv -> car) and a **group** (car -> vehicle)
from a small table (`tools/mirage-groups`, `core/MirageGroups`). `core/Learner.features` adds `mirage_concept=<c>` and
`mirage_group=<g>` (one of each per picture, however many objects share them) and keeps `mirage_objects` as it was.

This tests whether those features help the taste model, the same way model 4 tested the object words
([DATASET-MODEL-4.md](DATASET-MODEL-4.md)).

## How

`train_dataset_model.py` reads `MIRAGE_LAYERS=none|groups|both` and, for each picture, works the concept and group out of its
`mirage_objects` tag with the app's table (`tools/mirage-groups/mirage_groups.py`: the same lookup as the app). Everything else
is model 4: tags seen in fewer than 5 pictures are dropped (`MIN_COUNT`, counted inside each fold), the owner tags, grouped
5-fold cross-validation, L2 and temperature chosen on all pictures, test on the owner's 333 labels in `dataset/train/test.csv`,
training on `v1.csv`, `v2.csv` and `phone.csv`. The models were written to a scratch directory; `models/` was not touched.

    for v in none groups both; do
      MIRAGE_LAYERS=$v MODEL_VERSION=4 python3 tools/learner-lab/train_dataset_model.py /tmp/model-$v.tsv dataset/train/test.csv \
          dataset/train/v1.csv dataset/train/v2.csv dataset/train/phone.csv
    done

## Result

All three on the same 1,454 training pictures and the owner's 333 test labels (delete or keep right; one standard error is about
2.5 points, so differences under about 5 points are noise):

| variant | features added | chosen L2 | cross-validated (training pictures) | **test: right** | model's deletes, right | acted-on deletes (P >= threshold, no people / favourites / IDs) |
|---|---|---|---|---|---|---|
| (a) model 4 setup | none | 0.1 | 75.1% (3 actions), log-loss 0.527 | **70.6%** (235/333) | 73, right 67 (91.8%) | 10, right 9 (90.0%), threshold 0.92 |
| (b) + groups | `mirage_group` | 0.03 | 77.0%, log-loss 0.510 | **69.7%** (232/333) | 86, right 72 (83.7%) | 14, right 13 (92.9%), threshold 0.95 |
| (c) + groups + concepts | `mirage_group`, `mirage_concept` | 0.03 | 76.3%, log-loss 0.509 | **70.6%** (235/333) | 81, right 71 (87.7%) | 3, right 3 (100%), threshold 0.97 |

(a) reproduces model 4 exactly (70.6%, 9 of 10).

## Decision

**Neither variant beats 70.6% by anything near 5 points (2 SE): (b) is 0.9 points lower, (c) is the same.** So the published
model (`models/taste-model.tsv`, model 4) and the `DROP_IDS` defaults are unchanged: `mirage_objects`, `mirage_concept` and
`mirage_group` stay left out, in Python (`train_dataset_model.py`) and in the phone's trainer (`core/TasteTrainer.DROP_IDS`), which
stay consistent. The features are computed and exported (the training files the app writes now carry them) so a later model can
be tested again on more of the owner's labels.

Things worth knowing from the numbers:

- On the training pictures (cross-validated, the labellers' labels mostly) groups help a little: log-loss 0.527 -> 0.510 and
  accuracy 75.1% -> 77.0%. On the owner's own 333 labels they do not. 333 labels cannot see a 1-2 point change.
- With concepts the weights are spread over 200 more words ("mirage_concept=cap +2.6", "=flag -2.9"): these are rare words
  that the labellers' pictures happen to share, not a taste. Groups alone are the safer of the two if they are ever used.
- The acted-on delete counts (3 to 14) are too few to compare.

To try again: re-run the loop above after the owner has labelled more pictures (or exported plan decisions), and publish a
variant only if it wins by more than about 5 points on the owner's labels.
