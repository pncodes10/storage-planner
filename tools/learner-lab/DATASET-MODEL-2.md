# Dataset model 2: v1 + v2 + 165 more phone labels, tested on the owner's 333 (10 Dec 2026)

Same trainer and settings as [model 1](DATASET-MODEL-1.md) (`train_dataset_model.py`); not used by the app (format 2).

## Data
- New export `dataset/test-dataset/training-20261210-1332.csv` (3.10.0): 511 pictures. It holds all 339 earlier
  labels unchanged, plus 172 new ones (delete 100, compress 65, keep 7; WhatsApp received 64, WhatsApp Sent 55,
  camera 53; no extra_compress used).
- **Training:** v1 (282) + v2 (1,000) + `dataset/train/phone.csv`: the 165 new labels without keep (weight 1) = 1,447.
- **Test:** the same 333 (`dataset/train/test.csv`); none of the new pictures are in it.

## Results (model 1 → model 2)
| on the owner's 333 | model 1 | model 2 |
|---|---|---|
| delete or keep, right | 73.3% | 72.7% |
| balanced | 72.1% | 72.0% |
| model's deletes, right | 73 of 76 (96%) | 92 of 116 (79%) |
| finds the owner's deletes | 46% | **58%** |
| deletes the app would act on, right | 13 of 13 (P >= 0.96) | **23 of 24** (P >= 0.93) |
| calibration of P(delete), ECE | 0.22 | **0.13** |
| rules (for comparison) | 45.0% | 45.0% |

| place | pictures | model 1 | model 2 | rules |
|---|---|---|---|---|
| camera | 87 | 86% | 83% | 57% |
| pictures | 48 | 79% | 77% | 52% |
| screenshot | 26 | 100% | 100% | 0% |
| wa_image | 46 | 61% | 57% | 20% |
| download (no training data) | 52 | 65% | 73% | 63% |
| wa_sent (now trained on) | 74 | 58% | 58% | 45% |

Cross-validated on the training data: 76.6% (3 actions), 80.8% (delete or not); L2 0.03, temperature 1.4.

## Reading it
- The owner's labels moved the model toward deleting more: it finds 58% of the owner's deletes (was 46%) and its
  probabilities fit the owner better (ECE 0.13), but its plain deletes are right less often (79%, was 96%).
- At its threshold, the deletes the app would act on went from 13 to 24, still 96% right: the target precision held.
- WhatsApp is still the weak spot (57–58%): 165 phone labels against 1,282 from the labeller. Weighting the owner's
  labels more, or more WhatsApp labels from the phone, are the next steps.

## Model 3: the same data, the owner's labels counted twice (`PHONE_WEIGHT=2`)
| on the owner's 333 | model 2 (x1) | model 3 (x2) |
|---|---|---|
| delete or keep, right | 72.7% | 71.2% |
| finds the owner's deletes | 58% | 53% |
| model's deletes, right | 79% | 80% |
| deletes the app would act on, right | 23 of 24 | 22 of 23 (P >= 0.90) |
| ECE | 0.13 | 0.15 |
| wa_image / wa_sent | 57% / 58% | 50% / 57% |

No better: slightly worse on most measures, within noise (a few pictures of 333). With 165 phone labels, counting
them twice mostly makes the model less sure (temperature 1.4, cross-validated log-loss 0.530 against 0.485), not
closer to the owner. Model 2 stays the best; more phone labels would help more than weighting.
