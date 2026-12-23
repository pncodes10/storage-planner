#!/usr/bin/env python3
"""Offline experiment: should the model's training count "kept" decisions (compress / extra_compress, which includes the
owner's "keep") more than deletes? Trains the same model as train_dataset_model.py (and core/TasteTrainer: L2 and
temperature picked by grouped 5-fold cross-validation, SGD 30 epochs) with every non-delete row's weight multiplied by
1 (equal), 2 or 3, and compares them on held-out pictures. Changes nothing in the app or the published model.

usage: python3 tools/learner-lab/keep_weight_experiment.py [SEEDS] [OUT.md]     (default 10 seeds)

Two tests:
  A. Your own labels: train on dataset/train/v1.csv, v2.csv, phone.csv; test on dataset/train/test.csv (333 pictures
     you labelled, not used in training) - the test the published models are reported on.
  B. Repeated 80:20 split: all 1,787 labelled pictures (the four files) shuffled with SEEDS seeds, trained on 80%,
     scored on the 20% (about 357 each), averaged.
Costs (plain counts of pictures, not labeller weights): a wrong delete (model says delete, label is compress or
extra_compress) costs 3, any other mistake (a missed delete, compress vs extra_compress) costs 1.
The 90% gate: only answers where the model's top probability is above 0.9 count.
"""
import csv, os, sys, random, collections, statistics, math
from multiprocessing import Pool
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import train_dataset_model as T

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
TRAIN = [os.path.join(ROOT, 'dataset/train', f) for f in ('v1.csv', 'v2.csv', 'phone.csv')]
TEST = os.path.join(ROOT, 'dataset/train/test.csv')
KEEP_WEIGHTS = [1.0, 2.0, 3.0]
GATE = 0.9


def rows_of(paths, owner_all=False):
    out = []
    for r in T.load(paths):
        own = owner_all or T.is_owner(r)
        out.append(dict(x=T.clean(r['tags'], own), y=T.A.index(r['label']),
                        w=T.CONF.get(r.get('confidence'), 1.0) if not T.is_decision(r) else T.weight(r), own=own))
    return out


def fit(train_rows, kw):
    """As train_dataset_model.main: L2 and temperature by grouped 5-fold CV (weights included), then a final fit."""
    X = [r['x'] for r in train_rows]
    Y = [r['y'] for r in train_rows]
    W = [r['w'] * (kw if r['y'] != 0 else 1.0) for r in train_rows]
    G = [' '.join(sorted(t for t in x if not t.startswith('mirage_'))) for x in X]
    best = None
    for l2 in T.L2S:
        cv = T.cross_validated(X, Y, W, G, l2)
        temp = min(T.TEMPS, key=lambda t: T.nll(cv, t))
        loss = T.nll(cv, temp)
        if best is None or loss < best[0]: best = (loss, l2, temp)
    _, l2, temp = best
    w, b = T.train(X, Y, W, l2)
    return w, b, temp, l2


def score(model, test_rows):
    w, b, temp, l2 = model
    conf = [[0] * 3 for _ in range(3)]          # conf[label][said]
    g = dict(n=0, right=0, wrong_del=0, cost=0)
    for r in test_rows:
        p = T.softmax(T.logits(w, b, r['x']), temp)
        s = max(range(3), key=lambda k: p[k])
        conf[r['y']][s] += 1
        if max(p) > GATE:
            g['n'] += 1
            g['right'] += s == r['y']
            if s == 0 and r['y'] != 0: g['wrong_del'] += 1; g['cost'] += 3
            elif s != r['y']: g['cost'] += 1
    n = len(test_rows)
    right = sum(conf[k][k] for k in range(3))
    wrong_del = conf[1][0] + conf[2][0]
    missed_del = conf[0][1] + conf[0][2]
    cost = 3 * wrong_del + (n - right - wrong_del)
    d_or_not = sum(conf[a][s] for a in range(3) for s in range(3) if (a == 0) == (s == 0))
    return dict(n=n, acc=right / n, acc2=d_or_not / n, conf=conf, wrong_del=wrong_del, missed_del=missed_del,
                said_del=conf[0][0] + wrong_del, cost=cost, gate=g, l2=l2, temp=temp)


def job(args):
    kind, seed, kw = args
    if kind == 'own':
        return (kind, seed, kw, score(fit(rows_of(TRAIN), kw), rows_of([TEST], owner_all=True)))
    pool = rows_of(TRAIN) + rows_of([TEST], owner_all=True)
    idx = list(range(len(pool))); random.Random(seed).shuffle(idx)
    cut = int(0.8 * len(pool))
    tr, te = [pool[i] for i in idx[:cut]], [pool[i] for i in idx[cut:]]
    return (kind, seed, kw, score(fit(tr, kw), te))


def mean_sd(v): return (statistics.mean(v), statistics.stdev(v) if len(v) > 1 else 0.0)


def table(res, title):
    L = [f"### {title}", "", "| kept weight | accuracy (3 actions) | delete or not | wrong deletes | missed deletes | cost (wrong delete 3, other 1) | over 90% sure: pictures | over 90%: right | over 90%: wrong deletes | over 90%: cost |",
         "|---|---|---|---|---|---|---|---|---|---|"]
    for kw in KEEP_WEIGHTS:
        rs = [r for k, r in res if k == kw]
        f = lambda key: mean_sd([r[key] for r in rs])
        gf = lambda key: mean_sd([r['gate'][key] for r in rs])
        acc, acc2, wd, md, c = f('acc'), f('acc2'), f('wrong_del'), f('missed_del'), f('cost')
        gn, gw, gc = gf('n'), gf('wrong_del'), gf('cost')
        gr = mean_sd([r['gate']['right'] / max(1, r['gate']['n']) for r in rs])
        pm = lambda m, pc=False: (f"{100*m[0]:.1f}%" if pc else f"{m[0]:.1f}") + (f" ± {100*m[1]:.1f}" if pc and len(rs) > 1 else (f" ± {m[1]:.1f}" if len(rs) > 1 else ""))
        L.append(f"| {kw:g}x | {pm(acc, True)} | {pm(acc2, True)} | {pm(wd)} | {pm(md)} | {pm(c)} | {pm(gn)} | {pm(gr, True)} | {pm(gw)} | {pm(gc)} |")
    return L


def confusion(res, title):
    L = [f"### {title}: confusion (rows = label, columns = model's answer; summed over runs)", ""]
    for kw in KEEP_WEIGHTS:
        m = [[0] * 3 for _ in range(3)]
        for k, r in res:
            if k == kw:
                for a in range(3):
                    for s in range(3): m[a][s] += r['conf'][a][s]
        L += [f"{kw:g}x:", "", "| label \\ said | delete | compress | extra_compress |", "|---|---|---|---|"]
        L += [f"| {T.A[a]} | {m[a][0]} | {m[a][1]} | {m[a][2]} |" for a in range(3)] + [""]
    return L


def paired(res, a, b, key):
    """Per-seed difference b - a in key (cost etc.), mean and standard error, to judge noise."""
    da = {s: r for s, k, r in res if k == a}; db = {s: r for s, k, r in res if k == b}
    d = [db[s][key] - da[s][key] for s in da if s in db]
    m, sd = mean_sd(d)
    return m, sd / math.sqrt(len(d)) if len(d) > 1 else 0.0


def main():
    seeds = int(sys.argv[1]) if len(sys.argv) > 1 else 10
    out = sys.argv[2] if len(sys.argv) > 2 else None
    jobs = [('own', 0, kw) for kw in KEEP_WEIGHTS] + [('split', s, kw) for s in range(seeds) for kw in KEEP_WEIGHTS]
    with Pool(min(4, os.cpu_count() or 1)) as p:
        done = p.map(job, jobs)
    own = [(kw, r) for kind, s, kw, r, *_ in done if kind == 'own']
    spl = [(kw, r) for kind, s, kw, r, *_ in done if kind == 'split']
    spl_s = [(s, kw, r) for kind, s, kw, r, *_ in done if kind == 'split']
    tr, te = rows_of(TRAIN), rows_of([TEST], owner_all=True)
    L = ["# Kept-decision weight experiment", "",
         f"Training pictures: {len(tr)} ({', '.join(f'{T.A[k]} {sum(r['y'] == k for r in tr)}' for k in range(3))}); "
         f"your test labels: {len(te)} ({', '.join(f'{T.A[k]} {sum(r['y'] == k for r in te)}' for k in range(3))}).", ""]
    L += table(own, "A. Your 333 test labels (trained on v1 + v2 + phone)") + [""]
    L += [f"Chosen L2 / temperature: " + "; ".join(f"{kw:g}x {r['l2']} / {r['temp']:.1f}" for kw, r in own), ""]
    L += table(spl, f"B. Random 80:20 splits of all {len(tr) + len(te)} pictures, {seeds} seeds (mean ± standard deviation)") + [""]
    for a, b in ((1.0, 2.0), (1.0, 3.0)):
        for key in ('cost', 'wrong_del', 'missed_del'):
            m, se = paired(spl_s, a, b, key)
            L.append(f"- B, {b:g}x minus {a:g}x, {key}: {m:+.1f} per split (standard error {se:.1f})")
    L += [""] + confusion(own, "A") + confusion(spl, "B")
    text = "\n".join(L)
    print(text)
    if out: open(out, 'w', encoding='utf-8').write(text + "\n")


if __name__ == '__main__':
    main()
