#!/usr/bin/env python3
"""Writes the small file SoftVotes.java starts from: what is learned from the AI-labelled pictures (v1.csv, v2.csv) only.
usage: soft_votes_prior.py V1.csv V2.csv OUT.tsv      needs numpy and scikit-learn; old rows get one category first, as in the app
rows = how many pictures; word = in how many of them a word of the picture's objects or scene is; bias and w = the base's logistic model of delete or not."""
import csv, os, re, sys, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from one_category import convert
from sklearn.linear_model import LogisticRegression
STOP = set('setting background lighting surface atmosphere at with and of the a in on l li bl m no yes _whit text unspecified'.split())
SKIP = ('age_days', 'taken_days', 'mirage_scene')   # not in the base
def words(tags):
    return {z for t in tags for k, v in [t.split('=', 1)] if k in ('mirage_objects', 'mirage_scene') for z in re.split(r'[_;\-,]+', v.lower()) if len(z) > 2 and z not in STOP}
def main(v1, v2, out):
    R = [x for f in (v1, v2) for x in csv.DictReader(open(f))]; T = [convert(x['tags'].split()) for x in R]; y = np.array([float(x['label'] == 'delete') for x in R]); c, w = {}, {}
    for t in T:
        for k in set(t): c[k] = c.get(k, 0) + 1
        for k in words(t): w[k] = w.get(k, 0) + 1
    voc = sorted(k for k in c if c[k] >= 5 and not k.startswith(SKIP)); X = np.array([[k in s for k in voc] for s in map(set, T)], float)
    m = LogisticRegression(C=.05, max_iter=300).fit(X, y)
    L = ['format\t1', 'rows\t%d' % len(R), 'bias\t%.6f' % m.intercept_[0]] + ['w\t%s\t%.6f' % q for q in zip(voc, m.coef_[0])] + ['word\t%s\t%d' % (k, w[k]) for k in sorted(w)]
    open(out, 'w').write('\n'.join(L + ['end\t%d' % len(L)]) + '\n')
if __name__ == '__main__': main(*sys.argv[1:])
