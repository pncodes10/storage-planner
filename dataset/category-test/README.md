# v2 and v3 category test (December 24, 2026, app 4.6.1)

Which category should a picture have: v2's (`FileItem.category`), v3's (`v3Category`), or a mix? Investigation only, no app code changed.
The pictures, their labels and descriptions are private and are not in the repository.

Scripts: `sample.py` picks the pictures, `prep.py`, `ocr.js` and `Probe.java` run the app's own text reader and sorting classes on them,
`ways.py` holds the six ways, `score.py` scores them against blind labels, `phone.py` replays the delete rules on the 333 labelled phone
pictures, `model_ways.py` and `fixed.py` train the model with one or both category tags (they import `keep_weight_experiment.py` from
branch `claude/keep-weight-experiment` as `kw`). Paths inside are the ones of the machine it ran on.

## Results

Category right, 109 pictures labelled blind (many v2/v3 disagreements on purpose); the second figure is weighted to the 1,000-picture mix:

| Way | Right | Weighted |
|---|---|---|
| v3 alone | 92 | 92.4% |
| four-step order | 92 | 92.4% |
| one sorter, no meme step | 90 | 92.0% |
| v2 + people from Mirage | 88 | 91.5% |
| one sorter | 87 | 91.3% |
| v2 alone (today) | 82 | 90.3% |

Only one right: v3 20, v2 10. Pictures of people (46): v3 says people for 44, v2 for 29.

Delete rules replayed on dataset v2 (1,000 pictures, AI labels, v2 without text there):

| Way | Deletes | Right | Wrong | People | ID and papers |
|---|---|---|---|---|---|
| today | 128 | 66 | 62 | 15 | 11 |
| v3 | 140 | 74 | 66 | 13 | 11 |
| v3, people category protected | 127 | 73 | 54 | 0 | 10 |
| the same, reference rule only on photo and qr | 89 | 60 | 29 | 0 | 4 |

Trained model on the 333 labelled pictures: both tags 70.6% (6 wrong deletes), v2 only 70.3% (9), v3 only 66.7% (22);
v3 only with L2 0.1 71.2% (6). The 0.1 was found on the test pictures, so the retrain has to choose it properly.

Recommendation: v3's category everywhere, v2's only until Mirage has looked; People and ID never suggested for deletion.

## Hands and far-away people

v3 calls 14 of 20 pictures with only a hand or a far-away person People. Mirage names those only "person"; real people it mostly names man or woman.
People only when the face finder counts a face or Mirage names a man, woman, child...: 0 of 20, and 40 of 46 pictures of people kept (v3 alone 44);
category right on 95 of 109. The pattern was found on these pictures, so it needs new ones. Mirage's boxes (position, size) are not stored, so they are untested.
Scripts: `parts.py`, `person.py`, `person2.py`, `words333.py`, `Faces2.java`.

### On 50 new pictures (`sample2.py`, `new.py`, `protect.py`)

All unseen pictures v3 calls People with no face and no man or woman named, and random ones of the other kinds, labelled blind.
Hands, far-away people and pictures without people still called People: 5 of 19 (v3: 19; statues, printed faces, a screen). Real people found: 29 of 31.
In the 1,000 pictures the check changes 37: 29 hands, far-away people or nobody, 8 real people. All 8 stay protected by Mirage's person count,
and none is suggested for deletion. Without the count, one people picture (a captioned one sorted as a greeting) would be.
Mirage could not be run (its model file could not be downloaded there), so its boxes are still untested.
