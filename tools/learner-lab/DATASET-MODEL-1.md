# Dataset model 1: trained on v1 + v2, tested on the owner's labels (10 Dec 2026)

Not used by the app: the app reads only `models/taste-model.tsv` (keep / compress / delete). This model has three
actions, **delete, compress (same quality), extra_compress (about 480p)**, so putting it on the phone needs an app
change (format 2) and a release.

## Data
- **Training:** `dataset/train/v1.csv` + `v2.csv` (from `prepare_datasets.py`): 1,282 pictures (delete 490, compress
  687, extra_compress 105). v1's 718 webcam frames left out; 569 camera-named pictures moved from "pictures" to camera.
- **Test:** `dataset/train/test.csv`: the owner's 339 phone labels without the 6 keeps (333: delete 159, compress 174).
  Used once, for this report; nothing was tuned on it.

## How (`train_dataset_model.py`)
Multinomial logistic regression over one-hot tags (as `core/TasteModel`). Left out: age_days, taken_days (Drive dates),
text_read (always no_text), mirage_scene (not split into words), source (same as area), constant and rare tags.
Labels weighted by confidence (1 / 0.7 / 0.3). L2 picked by grouped 5-fold cross-validation x2 (0.1), temperature
1.0, delete threshold 0.96 (lowest where cross-validated allowed deletes are right 95% of the time).

## Results
| | |
|---|---|
| cross-validated on the datasets | 79.5% (3 actions), 83.7% (delete or not) |
| **test: delete or keep, right** | **73.3%** (balanced 72.1%); always compress 52.3%; rules 45.0% |
| model's deletes on the test | 76, right 73 (**96%**); finds 46% of the owner's 159 deletes |
| deletes the app would act on (P >= 0.96, no people / favourites / IDs) | 13, all right |
| extra_compress said on the test | 0 |
| calibration of P(delete) on the test (ECE) | 0.22: too cautious; the owner deletes more than the labeller |

| place | pictures | model | rules |
|---|---|---|---|
| camera | 87 | 86% | 57% |
| pictures | 48 | 79% | 52% |
| screenshot | 26 | 100% | 0% |
| wa_image (received) | 46 | 61% | 20% |
| download (not in training) | 52 | 65% | 63% |
| wa_sent (not in training) | 74 | 58% | 45% |

## Reading it
- When it says delete it is nearly always right (96%), but it finds under half of the owner's deletes: the labeller
  kept more than the owner would, mostly received WhatsApp pictures, downloads and sent copies.
- Downloads and WhatsApp Sent were never in the training data; the app would not let it act there.
- Most top weights are Mirage object words (road, label, spoon → delete; bush, field, puppy → keep).
