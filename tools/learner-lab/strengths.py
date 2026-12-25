#!/usr/bin/env python3
"""How many deletes the trained model would add at each strength (core/ModelLimits.ADD_OVER), and how many are right.

usage: strengths.py MODEL.tsv TEST.csv TRAIN.csv [TRAIN.csv ...]
  e.g. strengths.py models/dataset-model-5.tsv dataset/train/test.csv dataset/train/{v1,v2,phone}.csv

Counted like core/ModelLimits.adds: pictures the rules do not delete, in the places the model knows, without people,
favourites and ID documents (core/Protection, read from the tags). Right: the label says delete.
- The test labels with the model's own file.
- The training labels cross-validated: ten times five folds with the settings of model 5. Each training is counted by
  itself, because the phone has one model from one training; the lowest and highest of the ten show how much that matters.
"""
import collections, csv, multiprocessing, sys
import train_dataset_model as T, one_category

L2, TEMP, TRAININGS = 0.1, 1.3, 10                # model 5's (DATASET-MODEL-5.md)
OVER = [0.95, 0.90, 0.85]


def protected(tags):
    d = collections.defaultdict(list)
    for t in tags:
        k, v = t.split('=', 1)
        d[k].append(v)
    if 'yes' in d['favourite'] or 'yes' in d['id_document'] or {'id', 'people'} & set(d['category']): return True
    people = max([int(v.split('-')[0].rstrip('+')) for v in d['mirage_people'] if v[:1].isdigit()] or [0])
    return people >= 1 and not {'drawn', 'collage'} & set(d['mirage_style'])


def candidate(r, places):
    return r.get('rules_action') != 'delete' and r['place'] in places and not protected(one_category.convert(r['tags'].split()))


def read_model(path):
    w, b, places = {}, None, []
    for line in open(path, encoding='utf-8'):
        p = line.rstrip('\n').split('\t')
        if p[0] == 'bias': b = [float(x) for x in p[1:4]]
        elif p[0] == 'w': w[p[1]] = [float(x) for x in p[2:5]]
        elif p[0] == 'places': places = p[1].split(',')
    return w, b, places


def main():
    w, b, places = read_model(sys.argv[1])
    test = [r for r in csv.DictReader(open(sys.argv[2], encoding='utf-8'))]
    ids = {r['id'] for r in test}
    test = [r for r in test if r['label'] in ('delete', 'compress') and candidate(r, places)]
    p = [T.softmax(T.logits(w, b, one_category.convert(r['tags'].split())))[0] for r in test]
    print(f"test labels: {len(test)} such pictures, {sum(r['label'] == 'delete' for r in test)} of them labelled delete")
    for over in OVER:
        a = [r['label'] == 'delete' for r, q in zip(test, p) if q > over]
        print(f"  over {over:.0%}: adds {len(a)}, right {sum(a)}")

    rows, _ = T.load(sys.argv[3:], ids)
    X = [T.clean(r['tags'], T.is_owner(r)) for r in rows]
    G = [' '.join(sorted(t for t in x if not t.startswith('mirage_'))) for x in X]
    T.DATA = (X, [T.A.index(r['label']) for r in rows], [T.weight(r) for r in rows], G)
    with multiprocessing.get_context('fork').Pool() as pool:
        done = pool.map(T.fold_job, [(L2, rep, f) for rep in range(TRAININGS) for f in range(T.FOLDS)])
    for name, mine in (("the owner's training labels", True), ("the datasets", False)):
        ok = [T.is_owner(r) == mine and candidate(r, places) for r in rows]
        print(f"{name}: {sum(ok)} such pictures; {TRAININGS} trainings, each counted by itself")
        for over in OVER:
            per = []
            for rep in range(TRAININGS):
                a = [rows[i]['label'] == 'delete' for z, _ in done[rep * T.FOLDS:(rep + 1) * T.FOLDS] for q, i in z if ok[i] and T.softmax(q, TEMP)[0] > over]
                per.append((len(a), sum(a)))
            n, right = sum(x for x, _ in per), sum(y for _, y in per)
            print(f"  over {over:.0%}: right {right} of {n} ({T.pct(right, n)}); adds {min(x for x, _ in per)} to {max(x for x, _ in per)}, {n / TRAININGS:.0f} on average")


if __name__ == '__main__':
    main()
