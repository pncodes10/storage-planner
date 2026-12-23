# Kept-decision weight experiment

Training pictures: 1454 (delete 590, compress 759, extra_compress 105); your test labels: 333 (delete 159, compress 174, extra_compress 0).

### A. Your 333 test labels (trained on v1 + v2 + phone)

| kept weight | accuracy (3 actions) | delete or not | wrong deletes | missed deletes | cost (wrong delete 3, other 1) | over 90% sure: pictures | over 90%: right | over 90%: wrong deletes | over 90%: cost |
|---|---|---|---|---|---|---|---|---|---|
| 1x | 70.6% | 70.6% | 6.0 | 92.0 | 110.0 | 184.0 | 75.5% | 1.0 | 47.0 |
| 2x | 67.3% | 67.3% | 6.0 | 103.0 | 121.0 | 180.0 | 73.3% | 1.0 | 50.0 |
| 3x | 66.4% | 66.4% | 11.0 | 101.0 | 134.0 | 148.0 | 79.1% | 1.0 | 33.0 |

Chosen L2 / temperature: 1x 0.1 / 1.1; 2x 0.03 / 1.8; 3x 0.002 / 3.2

### B. Random 80:20 splits of all 1787 pictures, 10 seeds (mean ± standard deviation)

| kept weight | accuracy (3 actions) | delete or not | wrong deletes | missed deletes | cost (wrong delete 3, other 1) | over 90% sure: pictures | over 90%: right | over 90%: wrong deletes | over 90%: cost |
|---|---|---|---|---|---|---|---|---|---|
| 1x | 75.5% ± 2.3 | 79.4% ± 1.8 | 38.3 ± 17.0 | 35.5 ± 14.4 | 164.3 ± 34.1 | 111.5 ± 27.5 | 95.7% ± 3.2 | 2.1 ± 3.4 | 9.6 ± 10.6 |
| 2x | 73.5% ± 3.6 | 78.6% ± 2.4 | 22.3 ± 13.5 | 54.3 ± 15.6 | 139.4 ± 25.9 | 101.3 ± 28.3 | 95.0% ± 3.5 | 0.9 ± 1.1 | 6.8 ± 3.6 |
| 3x | 72.0% ± 4.2 | 77.5% ± 2.5 | 18.4 ± 12.4 | 62.1 ± 17.4 | 137.1 ± 21.0 | 102.8 ± 30.2 | 93.6% ± 3.7 | 0.7 ± 0.8 | 7.8 ± 4.3 |

- B, 2x minus 1x, cost: -24.9 per split (standard error 8.4)
- B, 2x minus 1x, wrong_del: -16.0 per split (standard error 3.4)
- B, 2x minus 1x, missed_del: +18.8 per split (standard error 2.8)
- B, 3x minus 1x, cost: -27.2 per split (standard error 10.3)
- B, 3x minus 1x, wrong_del: -19.9 per split (standard error 4.4)
- B, 3x minus 1x, missed_del: +26.6 per split (standard error 4.2)

### A: confusion (rows = label, columns = model's answer; summed over runs)

1x:

| label \ said | delete | compress | extra_compress |
|---|---|---|---|
| delete | 67 | 92 | 0 |
| compress | 6 | 168 | 0 |
| extra_compress | 0 | 0 | 0 |

2x:

| label \ said | delete | compress | extra_compress |
|---|---|---|---|
| delete | 56 | 103 | 0 |
| compress | 6 | 168 | 0 |
| extra_compress | 0 | 0 | 0 |

3x:

| label \ said | delete | compress | extra_compress |
|---|---|---|---|
| delete | 58 | 101 | 0 |
| compress | 11 | 163 | 0 |
| extra_compress | 0 | 0 | 0 |

### B: confusion (rows = label, columns = model's answer; summed over runs)

1x:

| label \ said | delete | compress | extra_compress |
|---|---|---|---|
| delete | 1165 | 324 | 31 |
| compress | 296 | 1493 | 54 |
| extra_compress | 87 | 85 | 45 |

2x:

| label \ said | delete | compress | extra_compress |
|---|---|---|---|
| delete | 977 | 444 | 99 |
| compress | 174 | 1590 | 79 |
| extra_compress | 49 | 103 | 65 |

3x:

| label \ said | delete | compress | extra_compress |
|---|---|---|---|
| delete | 899 | 499 | 122 |
| compress | 141 | 1610 | 92 |
| extra_compress | 43 | 106 | 68 |


### A: is the gap noise? (paired bootstrap over your 333 labels, 2,000 resamples; keep_weight_bootstrap.py)

- 2x minus 1x, cost: +11 (95% interval -6 to +26): within noise
- 3x minus 1x, cost: +24 (95% interval +6 to +43): 3x is worse than equal weights
- 2x minus 1x, cost over the 90% gate: +3 (-4 to +10): within noise
- 3x minus 1x, cost over the 90% gate: -14 (-23 to -5), but only because 36 fewer pictures pass the gate (148 vs 184), not because its answers are better

## Reading

- Equal weights (1x) had the lowest cost on your own labels; 2x was no better within noise and 3x was clearly worse
  (11 wrong deletes vs 6). 3x also pushed the trainer to a different L2 (0.002) and temperature (3.2), so its
  confidences are less sharp.
- On the mixed 80:20 splits (mostly the Drive labellers' pictures) 2x and 3x cut wrong deletes by 16-20 per split but
  missed 19-27 more real deletes, a net cost saving of about 25 that 2x and 3x share.
- Over the 90% gate, wrong deletes are already about 1-2 per 357 pictures with any weighting: the gate, not the
  weighting, is what keeps wrong deletes rare.
