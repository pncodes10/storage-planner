#!/usr/bin/env python3
"""Trains one model on the labelled Drive datasets (v1 + v2 combined, from prepare_datasets.py) and tests it on the
owner's own phone labels. Plain Python, no libraries.

usage: [MODEL_VERSION=N] [PHONE_WEIGHT=w] train_dataset_model.py OUT.tsv TEST.csv TRAIN.csv [TRAIN.csv ...]
  e.g. train_dataset_model.py models/dataset-model-1.tsv dataset/train/test.csv dataset/train/v1.csv dataset/train/v2.csv

The model: multinomial logistic regression over one-hot tags (id=value, as core/Learner.features gives them), the same
kind as core/TasteModel, with three actions: delete, compress (same quality) and extra_compress (about 480p).

How it is trained (see dataset/TRAINING-PLAN notes in the report):
- Tags left out: age_days and taken_days (fixed per dataset: the Drive dates, not the phone's), text_read (always
  "no_text" in the datasets), mirage_scene (not split into words by the app, so nearly every picture has its own),
  source (the same as area), tags with one value in all training pictures, and tags seen in fewer than MIN_COUNT
  training pictures (counted inside each cross-validation fold).
- Each picture is weighted by the labeller's confidence: high 1.0, medium 0.7, low 0.3. Plan-decision exports
  (Settings > Trained model > Export my plan decisions) can be given as training files too: their own weight (your
  changes 1.0, pictures you left as suggested 0.3), and their "keep" counts as compress (see load).
- The L2 strength is picked by grouped 5-fold cross-validation (pictures with exactly the same tags, Mirage aside, stay
  in one fold), repeated twice; then a temperature is fitted on those predictions.
- Delete threshold: the lowest P(delete) at which the cross-validated deletes the app would allow (not with people,
  favourites or ID documents) are right at least TARGET of the time.
The test set is used once, at the end, for the report only: nothing is chosen on it.

The file (UTF-8, tab-separated): format 2 / actions delete,compress,extra_compress / version / trained / examples /
places / temperature / threshold (delete) / bias d c x / w <tag> d c x / check p_d p_c p_x <tags> / d <label> <weight> <tags>
(the training pictures, tags only, for core/TasteTrainer to train on again with the owner's reviewed pictures). The app reads only
format 1 today (keep, compress, delete): using this model on the phone needs an app change.
"""
import csv, os, sys, math, random, collections, datetime

A = ['delete', 'compress', 'extra_compress']
DROP_IDS = {'age_days', 'taken_days', 'text_read', 'mirage_scene', 'source'}
CONF = {'high': 1.0, 'medium': 0.7, 'low': 0.3}
MIN_COUNT, TARGET, EPOCHS, RATE, SEED = 5, 0.95, 30, 0.2, 42
PHONE_WEIGHT = float(os.environ.get('PHONE_WEIGHT', '1'))   # the owner's own labels (dataset=phone) count this many times
L2S = [0.002, 0.008, 0.03, 0.1, 0.3]
TEMPS = [0.5 + 0.1 * i for i in range(46)]


def is_decision(r):
    """A row of "Export my plan decisions" (Settings > Trained model): it has source (you / accepted) and weight."""
    return bool(r.get('source')) and bool(r.get('weight'))


def weight(r):
    """Plan decisions: their own weight (you 1.0, left as suggested 0.3), times PHONE_WEIGHT; Drive datasets: the
    labeller's confidence; the owner's Train the model labels (dataset=phone): PHONE_WEIGHT."""
    if is_decision(r):
        try: return float(r['weight']) * PHONE_WEIGHT
        except ValueError: return 0.3
    return CONF.get(r.get('confidence'), 1.0) * (PHONE_WEIGHT if r.get('dataset') == 'phone' else 1.0)


def load(paths):
    """Rows with a label the model has. In plan decisions, keep (you untick a delete or a compress: "leave it as it
    is") counts as compress, the model's "keep it" answer; a picture in several files keeps its last, strongest row."""
    by = collections.OrderedDict()
    for p in paths:
        for r in csv.DictReader(open(p, encoding='utf-8')):
            if is_decision(r) and r['label'] == 'keep': r['label'] = 'compress'
            if r['label'] not in A: continue
            old = by.get(r['id'])
            if old is not None and weight(r) < weight(old): continue
            by.pop(r['id'], None)
            by[r['id']] = r
    return list(by.values())


def tag_id(t): return t.split('=', 1)[0]


def clean(tags): return [t for t in tags.split() if tag_id(t) not in DROP_IDS]


def guarded(tags):
    """True when the app would never let a model delete this picture."""
    return any(t in ('favourite=yes', 'id_document=yes') or (t.startswith('faces=') and t != 'faces=0')
               or (t.startswith('mirage_people=') and t != 'mirage_people=0') for t in tags)


def vocab(xs):
    """Tags seen in at least MIN_COUNT of these pictures, minus ids with a single value in all of them."""
    count = collections.Counter(t for x in xs for t in set(x))
    values = collections.defaultdict(set)
    for t in count: values[tag_id(t)].add(t)
    single = {i for i, v in values.items() if len(v) == 1 and count[next(iter(v))] == len(xs)}
    return {t for t, c in count.items() if c >= MIN_COUNT and tag_id(t) not in single}


def logits(w, b, x):
    z = b[:]
    for t in x:
        v = w.get(t)
        if v: z = [z[k] + v[k] for k in range(3)]
    return z


def softmax(z, temp=1.0):
    z = [q / temp for q in z]
    m = max(z)
    e = [math.exp(q - m) for q in z]
    s = sum(e)
    return [q / s for q in e]


def train(xs, ys, ws, l2):
    voc = vocab(xs)
    xs = [[t for t in x if t in voc] for x in xs]
    w, b = {t: [0.0] * 3 for t in voc}, [0.0] * 3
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
                    w[t][k] -= lr * (g + l2 * w[t][k])
    return w, b


def cross_validated(X, Y, W, G, l2):
    """Logits for every training picture from models that did not see its group (5 folds x 2 repeats)."""
    out = []
    groups = sorted(set(G))
    for rep in range(2):
        rnd = random.Random(100 + rep)
        order = groups[:]; rnd.shuffle(order)
        fold = {g: i % 5 for i, g in enumerate(order)}
        for f in range(5):
            tr = [i for i in range(len(X)) if fold[G[i]] != f]
            w, b = train([X[i] for i in tr], [Y[i] for i in tr], [W[i] for i in tr], l2)
            out += [(logits(w, b, X[i]), Y[i], W[i], X[i]) for i in range(len(X)) if fold[G[i]] == f]
    return out


def nll(cv, temp):
    return sum(wt * -math.log(max(1e-12, softmax(z, temp)[y])) for z, y, wt, _ in cv) / sum(wt for _, _, wt, _ in cv)


def delete_threshold(preds):
    """preds: (probs, true, tags). Lowest P(delete) where allowed deletes are right >= TARGET (and at least 20 of them)."""
    for t in [0.40 + 0.01 * i for i in range(60)]:
        d = [y for p, y, x in preds if p[0] >= t and max(range(3), key=lambda k: p[k]) == 0 and not guarded(x)]
        if len(d) >= 20 and sum(y == 0 for y in d) / len(d) >= TARGET:
            return t
    return 0.99


def pct(a, b): return f"{100 * a / b:.1f}%" if b else "n/a"


def main():
    out, test_path, paths = sys.argv[1], sys.argv[2], sys.argv[3:]
    rows = load(paths)
    X = [clean(r['tags']) for r in rows]
    Y = [A.index(r['label']) for r in rows]
    W = [weight(r) for r in rows]
    G = [' '.join(sorted(t for t in x if not t.startswith('mirage_'))) for x in X]
    n = len(rows)
    print(f"training: {n} pictures from {', '.join(paths)}; " + ", ".join(f"{a} {Y.count(i)}" for i, a in enumerate(A))
          + f"; {len(set(G))} groups of identical tags")

    best = None
    for l2 in L2S:
        cv = cross_validated(X, Y, W, G, l2)
        temp = min(TEMPS, key=lambda t: nll(cv, t))
        loss = nll(cv, temp)
        acc = sum(max(range(3), key=lambda k: z[k]) == y for z, y, _, _ in cv) / len(cv)
        print(f"  L2 {l2}: cross-validated log-loss {loss:.3f} (temperature {temp:.1f}), accuracy {acc:.1%}")
        if best is None or loss < best[0]: best = (loss, l2, temp, cv)
    _, l2, temp, cv = best
    preds = [(softmax(z, temp), y, x) for z, y, _, x in cv]
    threshold = delete_threshold(preds)
    acc3 = sum(max(range(3), key=lambda k: p[k]) == y for p, y, _ in preds) / len(preds)
    acc2 = sum((max(range(3), key=lambda k: p[k]) == 0) == (y == 0) for p, y, _ in preds) / len(preds)
    print(f"chosen L2 {l2}, temperature {temp:.1f}; cross-validated accuracy {acc3:.1%} (3 actions), "
          f"{acc2:.1%} (delete or not); delete threshold {threshold:.2f}")

    w, b = train(X, Y, W, l2)
    places = sorted(set(r['place'] for r in rows))

    # ---- the test: the owner's own labels (delete / compress; keep left out) ----
    test = [r for r in csv.DictReader(open(test_path, encoding='utf-8')) if r['label'] in ('delete', 'compress')]
    res = []
    for r in test:
        x = clean(r['tags'])
        p = softmax(logits(w, b, x), temp)
        res.append(dict(r=r, p=p, said=A[max(range(3), key=lambda k: p[k])], x=x))
    m = len(res)
    true_del = [e for e in res if e['r']['label'] == 'delete']
    said_del = [e for e in res if e['said'] == 'delete']
    hit = sum(e['r']['label'] == 'delete' for e in said_del)
    right = sum((e['said'] == 'delete') == (e['r']['label'] == 'delete') for e in res)
    rec_keep = sum(e['said'] != 'delete' for e in res if e['r']['label'] == 'compress') / max(1, m - len(true_del))
    bal = (hit / max(1, len(true_del)) + rec_keep) / 2
    strict = sum(e['said'] == e['r']['label'] for e in res)
    acts = [e for e in said_del if e['p'][0] >= threshold and not guarded(e['x'])]
    acts_hit = sum(e['r']['label'] == 'delete' for e in acts)
    rules_right = sum((e['r']['rules_action'] == 'delete') == (e['r']['label'] == 'delete') for e in res)
    rules_del = [e for e in res if e['r']['rules_action'] == 'delete']
    majority = max(len(true_del), m - len(true_del))
    # calibration of P(delete): expected calibration error over 5 bins
    ece = 0.0
    for lo in [0, 0.2, 0.4, 0.6, 0.8]:
        bk = [e for e in res if lo <= e['p'][0] < lo + 0.2 or (lo == 0.8 and e['p'][0] == 1)]
        if bk: ece += len(bk) / m * abs(sum(e['p'][0] for e in bk) / len(bk) - sum(e['r']['label'] == 'delete' for e in bk) / len(bk))

    rep = []
    rep.append(f"test: your labels, {m} pictures (delete {len(true_del)}, compress {m - len(true_del)})")
    rep.append(f"  model says delete or keep (compress / extra_compress) right: {right}/{m} = {pct(right, m)}; balanced {bal:.1%}")
    rep.append(f"  strict (extra_compress counted wrong): {strict}/{m} = {pct(strict, m)}")
    rep.append(f"  model's deletes: {len(said_del)}, right {hit} ({pct(hit, len(said_del))}); finds {pct(hit, len(true_del))} of your deletes")
    rep.append(f"  deletes the app would act on (P >= {threshold:.2f}, no people / favourites / IDs): {len(acts)}, right {acts_hit} ({pct(acts_hit, len(acts))})")
    rep.append(f"  model's answers: " + ", ".join(f"{a} {sum(e['said'] == a for e in res)}" for a in A))
    rep.append(f"  calibration of P(delete): ECE {ece:.3f}")
    rep.append(f"  baselines: always compress {pct(majority, m)}; rules {rules_right}/{m} = {pct(rules_right, m)} "
               f"(rules' deletes {len(rules_del)}, right {sum(e['r']['label'] == 'delete' for e in rules_del)})")
    for pl in sorted(set(e['r']['place'] for e in res)):
        sub = [e for e in res if e['r']['place'] == pl]
        ok = sum((e['said'] == 'delete') == (e['r']['label'] == 'delete') for e in sub)
        rk = sum((e['r']['rules_action'] == 'delete') == (e['r']['label'] == 'delete') for e in sub)
        seen = 'trained on' if pl in places else 'NOT in training'
        rep.append(f"    {pl:11s} {len(sub):3d} pictures ({seen}): model {pct(ok, len(sub))}, rules {pct(rk, len(sub))}; "
                   f"your deletes {sum(e['r']['label'] == 'delete' for e in sub)}, model's {sum(e['said'] == 'delete' for e in sub)}")
    print("\n".join(rep))

    lines = ["format\t2", "actions\t" + ",".join(A), f"version\t{os.environ.get('MODEL_VERSION', '1')}", f"trained\t{datetime.date.today().isoformat()}",
             f"examples\t{n}", "places\t" + ",".join(places), f"temperature\t{temp:.3f}", f"threshold\t{threshold:.2f}",
             f"l2\t{l2}", f"accuracy\t{acc3:.3f}\t{acc2:.3f}", "bias\t" + "\t".join(f"{v:.6f}" for v in b)]
    for t in sorted(w):
        if any(abs(v) > 1e-4 for v in w[t]):
            lines.append("w\t" + t + "\t" + "\t".join(f"{v:.6f}" for v in w[t]))
    rnd = random.Random(7)
    for i in rnd.sample(range(n), min(5, n)):
        p = softmax(logits(w, b, X[i]), temp)
        lines.append("check\t" + "\t".join(f"{v:.6f}" for v in p) + "\t" + " ".join(rows[i]['tags'].split()))
    # the training pictures (tags and labels only), so the app can train again on them with your reviewed pictures
    for i in range(n):
        lines.append(f"d\t{A[Y[i]]}\t{W[i]:.2f}\t" + " ".join(X[i]))
    open(out, 'w', encoding='utf-8').write("\n".join(lines) + "\n")
    top = sorted(w, key=lambda t: -(w[t][0] - max(w[t][1], w[t][2])))
    print("tags pushing most to delete: " + ", ".join(f"{t} ({w[t][0] - max(w[t][1], w[t][2]):+.1f})" for t in top[:8]))
    print("tags pushing most to keep:   " + ", ".join(f"{t} ({w[t][0] - max(w[t][1], w[t][2]):+.1f})" for t in top[-8:][::-1]))
    print(f"wrote {out}: {len(w)} tags")


if __name__ == '__main__':
    main()
