# Dataset model 4

`models/dataset-model-4.tsv`, published as `models/taste-model.tsv` (version 4, format 3; apps before 3.13 refuse it).
Made with:

    python3 tools/learner-lab/prepare_datasets.py
    MODEL_VERSION=4 python3 tools/learner-lab/train_dataset_model.py models/dataset-model-4.tsv dataset/train/test.csv \
        dataset/train/v1.csv dataset/train/v2.csv dataset/train/phone.csv

## What changed from model 2 (after the validation review)

- **No hidden owner flag.** `favourite` was present only on your own pictures (phone and test rows), so `favourite=no`
  worked as a hidden "this is yours" flag (its weight pushed toward delete by 1.08). It is no longer a feature; the
  guard still reads it (a favourite is never deleted).
- **An open owner signal instead.** Your pictures (phone labels, plan decisions) get `owner=yes` and
  `owner_area=<place>`; on the phone every picture gets them (`owner yes` line). Without any owner signal the model
  drops to 58–67% on your test labels, so this is what carries your taste over the labellers'.
- **Mirage object words left out.** With them (at least 5 or 20 pictures per word) or without, the test was the same
  within noise; without is simpler and does not memorise rare words.
- **Your 7 "keep" phone labels count as compress** (172 phone rows, was 165), as in the app.
- **One cross-validation repeat**, as on the phone. L2 and temperature are still chosen on all pictures: choosing them
  on your 172 pictures alone was tried and was no better and less steady.
- **Protect threshold** (`protect` line) and **copies never spared** (see below).
- **`d` lines carry the picture's id**, so the phone keeps one row per picture and knows which of your pictures the
  published model already learned from.
- The `accuracy` line is now what Settings shows: delete-or-keep right on your test labels, the model and the rules,
  and how many pictures.

## Ablation (all on your 333 test labels, delete or keep right)

| owner tags | Mirage objects | L2 chosen on | right | acted-on deletes |
|---|---|---|---|---|
| yes | no | all | **70.6%** | 9 of 10 |
| yes | no | yours | 69.4% | 2 of 2 |
| yes | min 5 | all | 69.7% | 10 of 11 |
| yes | min 20 | all | 67.6% | 7 of 8 |
| no | no | all | 61.6% | 0 of 1 |
| no | min 5 | all | 64.3% | none |

One standard error on 333 pictures is about 2.5 points: differences under about 5 points are noise.
Model 2 (72.7%) had the hidden favourite flag; model 4 replaces it openly at about the same accuracy.

## Model 4 numbers

    training: 1454 pictures from dataset/train/v1.csv, dataset/train/v2.csv, dataset/train/phone.csv; delete 590, compress 759, extra_compress 105; 172 of them yours; 1308 groups of identical tags
      L2 0.002: cross-validated log-loss 0.537 (temperature 1.8), accuracy 74.4%; on yours, delete or not 70.3%
      L2 0.008: cross-validated log-loss 0.535 (temperature 1.6), accuracy 74.3%; on yours, delete or not 70.3%
      L2 0.03: cross-validated log-loss 0.528 (temperature 1.4), accuracy 75.0%; on yours, delete or not 70.9%
      L2 0.1: cross-validated log-loss 0.527 (temperature 1.1), accuracy 75.1%; on yours, delete or not 70.9%
      L2 0.3: cross-validated log-loss 0.547 (temperature 1.0), accuracy 74.9%; on yours, delete or not 70.9%
      would spare at P(not delete) >= 0.5: 15 of the rules' deletes (copies aside), kept by the labeller 53.3%
      would spare at P(not delete) >= 0.6: 13 of the rules' deletes (copies aside), kept by the labeller 61.5%
      would spare at P(not delete) >= 0.7: 9 of the rules' deletes (copies aside), kept by the labeller 66.7%
      would spare at P(not delete) >= 0.8: 3 of the rules' deletes (copies aside), kept by the labeller 100.0%
      would spare at P(not delete) >= 0.9: 0 of the rules' deletes (copies aside), kept by the labeller n/a
    chosen L2 0.1, temperature 1.1; cross-validated accuracy 75.1% (3 actions), 78.9% (delete or not); delete threshold 0.92; protect threshold 0.99
    test: your labels, 333 pictures (delete 159, compress 174)
      model says delete or keep (compress / extra_compress) right: 235/333 = 70.6%; balanced 69.3%
      strict (extra_compress counted wrong): 235/333 = 70.6%
      model's deletes: 73, right 67 (91.8%); finds 42.1% of your deletes
      deletes the app would act on (P >= 0.92, no people / favourites / IDs): 10, right 9 (90.0%)
      a plan (rules, changed where the model is sure and safe; spares at P(not delete) >= 0.99, copies never): right 158/333 = 47.4%; deletes 110, right 47; rules' deletes spared 0, you kept 0 of them
      model's answers: delete 73, compress 260, extra_compress 0
      calibration of P(delete): ECE 0.231
      baselines: always compress 52.3%; rules 150/333 = 45.0% (rules' deletes 102, right 39)
        camera       87 pictures (trained on): model 83.9%, rules 57.5%; your deletes 14, model's 2
        download     52 pictures (NOT in training): model 63.5%, rules 63.5%; your deletes 26, model's 7
        pictures     48 pictures (trained on): model 68.8%, rules 52.1%; your deletes 24, model's 11
        screenshot   26 pictures (trained on): model 100.0%, rules 0.0%; your deletes 26, model's 26
        wa_image     46 pictures (trained on): model 58.7%, rules 19.6%; your deletes 37, model's 18

- When it says delete it is right **91.8%** of the time (67 of 73; model 2: 79%, 92 of 116); it finds 42% of your
  deletes (model 2: 58%). It deletes less often and more precisely.
- Deletes a plan would act on (P ≥ 0.92, no people / favourites / IDs): 9 of 10 right.
- Calibration is worse than model 2 (ECE 0.23 against 0.13): its P(delete) is lower than how often you delete
  (it misses many of your deletes in Downloads, WhatsApp and Sent).
- Downloads is still not a trained place (no Drive pictures there). Phone training adds it once you have decided
  30 Downloads pictures yourself (your 52 test labels there would do it).

## Protect threshold and copies

The model may spare a picture the rules would delete only when P(not delete) ≥ `protect`. Among the cross-validated
pictures the rules delete, copies aside, it would spare 15 at 0.5 (the labeller kept 53%), 9 at 0.7 (67%), 3 at 0.8
(all kept) and none at 0.9: no point reaches 85% kept with at least 10 pictures, so `protect` is 0.99 and in practice
the model spares nothing. Copies (exact duplicates, extra burst shots, sent copies) are never spared: their original
stays. Earlier review: 60 of the 63 rule deletes you kept in the test are copies or bursts, so this keeps deleting
copies you labelled keep. That is a product choice still open (see the report to the owner).

## The phone's trainer (core/TasteTrainer) on these files

With your 333 test labels as your own decisions: trains in about 2.3 s on a desktop; new model 70.9% on them against
the published 70.6% and the rules 45%, but its acted-on deletes there were right 27 of 29 (93%), under 95%, so the
gate keeps the published model. (TasteTrainerTest checks the file it would write with a 90% bar.)
