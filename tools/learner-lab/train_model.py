#!/usr/bin/env python3
"""The trainer of model 1 (3.5), kept for the record: it writes format 1, which the app no longer reads. The base model
comes from train_dataset_model.py.

Trains the trained model (keep / compress / delete from a picture's tags) from "Train the model" CSV exports and
writes the model file the app downloads (models/taste-model.tsv). Plain Python, no libraries.

usage: train_model.py OUT.tsv VERSION CSV [CSV ...]

The model is multinomial logistic regression over the tags (id=value, as core/Learner.features gives them). Tags seen
in fewer than MIN_COUNT pictures are dropped (they are memorised, not learned). Its confidence is calibrated with a
temperature fitted on cross-validated predictions, and the threshold is the lowest confidence at which the
cross-validated predictions are right at least TARGET of the time. A later export of the same picture (same id)
replaces the earlier one, except that a picture you only left as suggested (source "accepted", from "Export my plan
decisions", weight 0.3) never replaces one labelled or decided by you. Rows are weighted by their weight column (1 when
there is none); accuracy, the temperature and the threshold are measured on your own labels only.

The file (UTF-8, tab-separated) is read by core/TasteModel:
  format 1 / version N / trained date / examples n / places a,b,.. / temperature T / threshold P / accuracy cv,rules
  bias k c d
  w <tag> k c d          (one per tag)
  check <p_keep> <p_compress> <p_delete> <tags separated by spaces>   (the app recomputes these on load)
"""
import csv, sys, math, random, collections, datetime

A = ['keep', 'compress', 'delete']
MIN_COUNT, TARGET, EPOCHS, RATE, L2, SEED = 5, 0.90, 30, 0.2, 0.002, 42


def weight(r):
    try:
        return float(r.get('weight') or 1)
    except ValueError:
        return 1.0


def load(paths):
    by = collections.OrderedDict()
    for p in paths:
        for r in csv.DictReader(open(p, encoding='utf-8')):
            if r.get('label') in A and r.get('tags'):
                old = by.get(r['id'])
                if old is not None and weight(r) < weight(old):
                    continue
                by.pop(r['id'], None)
                by[r['id']] = r
    return list(by.values())


def logits(w, b, x):
    z = b[:]
    for t in x:
        v = w.get(t)
        if v:
            z = [z[k] + v[k] for k in range(3)]
    return z


def softmax(z, temp=1.0):
    z = [q / temp for q in z]
    m = max(z)
    e = [math.exp(q - m) for q in z]
    s = sum(e)
    return [q / s for q in e]


def train(xs, ys, ws=None):
    ws = ws or [1.0] * len(xs)
    w, b = {}, [0.0] * 3
    idx = list(range(len(xs)))
    rnd = random.Random(SEED)
    for e in range(EPOCHS):
        rnd.shuffle(idx)
        lr = RATE / (1 + 0.1 * e)
        for i in idx:
            p = softmax(logits(w, b, xs[i]))
            for k in range(3):
                g = ws[i] * (p[k] - (1 if k == ys[i] else 0))
                b[k] -= lr * g
                for t in xs[i]:
                    v = w.setdefault(t, [0.0] * 3)
                    v[k] -= lr * (g + L2 * v[k])
    return w, b


def main():
    out, version, paths = sys.argv[1], int(sys.argv[2]), sys.argv[3:]
    rows = load(paths)
    count = collections.Counter(t for r in rows for t in set(r['tags'].split()))
    X = [[t for t in r['tags'].split() if count[t] >= MIN_COUNT] for r in rows]
    Y = [A.index(r['label']) for r in rows]
    R = [A.index(r['rules_action']) if r['rules_action'] in A else 0 for r in rows]
    W = [weight(r) for r in rows]
    n = len(rows)
    mine = sum(1 for x in W if x >= 1)
    print(f"{n} labelled pictures ({mine} yours, {n - mine} left as suggested): " + ", ".join(f"{a} {Y.count(i)}" for i, a in enumerate(A)))

    # cross-validated logits (5 folds x 4 repeats)
    cv = []  # (logits, true, rules)
    for rep in range(4):
        order = list(range(n)); random.Random(100 + rep).shuffle(order)
        for f in range(5):
            test = set(order[f::5]); tr = [i for i in order if i not in test]
            w, b = train([X[i] for i in tr], [Y[i] for i in tr], [W[i] for i in tr])
            cv += [(logits(w, b, X[i]), Y[i], R[i]) for i in test if W[i] >= 1]

    def nll(t): return -sum(math.log(max(1e-12, softmax(z, t)[y])) for z, y, _ in cv) / len(cv)
    temp = min([0.5 + 0.1 * i for i in range(46)], key=nll)
    preds = [(softmax(z, temp), y, r) for z, y, r in cv]
    acc = sum(max(range(3), key=lambda k: p[k]) == y for p, y, _ in preds) / len(preds)
    rules = sum(r == y for _, y, r in preds) / len(preds)
    print(f"cross-validated: model {acc:.1%}, rules {rules:.1%}; temperature {temp:.1f}")
    threshold = 0.99
    for t in [0.5 + 0.01 * i for i in range(50)]:
        cov = [(p, y) for p, y, _ in preds if max(p) >= t]
        if len(cov) >= 0.1 * len(preds) and sum(max(range(3), key=lambda k: p[k]) == y for p, y in cov) / len(cov) >= TARGET:
            threshold = t; break
    cov = [(p, y, r) for p, y, r in preds if max(p) >= threshold]
    right = sum(max(range(3), key=lambda k: p[k]) == y for p, y, _ in cov) / max(1, len(cov))
    print(f"threshold {threshold:.2f}: decides {len(cov) / len(preds):.0%} of pictures, right {right:.0%} of those")
    for lo, hi in [(0.33, 0.5), (0.5, 0.7), (0.7, 0.85), (0.85, 1.01)]:
        bk = [(p, y) for p, y, _ in preds if lo <= max(p) < hi]
        if bk: print(f"  says {lo:.2f}-{min(hi, 1):.2f}: {len(bk)}, right {sum(max(range(3), key=lambda k: p[k]) == y for p, y in bk) / len(bk):.0%}")

    w, b = train(X, Y, W)
    places = sorted(set(r['place'] for r in rows))
    lines = ["format\t1", f"version\t{version}", f"trained\t{datetime.date.today().isoformat()}", f"examples\t{n}",
             "places\t" + ",".join(places), f"temperature\t{temp:.3f}", f"threshold\t{threshold:.2f}",
             f"accuracy\t{acc:.3f}\t{rules:.3f}", "bias\t" + "\t".join(f"{v:.6f}" for v in b)]
    for t in sorted(w):
        if any(abs(v) > 1e-4 for v in w[t]):
            lines.append("w\t" + t + "\t" + "\t".join(f"{v:.6f}" for v in w[t]))
    rnd = random.Random(7)
    for i in rnd.sample(range(n), min(5, n)):
        p = softmax(logits(w, b, [t for t in X[i] if t in w]), temp)
        lines.append("check\t" + "\t".join(f"{v:.6f}" for v in p) + "\t" + " ".join(rows[i]['tags'].split()))
    open(out, 'w', encoding='utf-8').write("\n".join(lines) + "\n")
    print(f"wrote {out}: {len(w)} tags")


if __name__ == '__main__':
    main()
