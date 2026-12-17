#!/usr/bin/env python3
"""Trains one model on the labelled Drive datasets (v1 + v2 combined, from prepare_datasets.py) and tests it on the
owner's own phone labels. Plain Python, no libraries.

usage: [MODEL_VERSION=N] [PHONE_WEIGHT=w] [MIRAGE_LAYERS=none|groups|both] train_dataset_model.py OUT.tsv TEST.csv TRAIN.csv [TRAIN.csv ...]
  e.g. train_dataset_model.py models/dataset-model-1.tsv dataset/train/test.csv dataset/train/v1.csv dataset/train/v2.csv

The model: multinomial logistic regression over one-hot tags (id=value, as core/Learner.features gives them), the same
kind as core/TasteModel, with three actions: delete, compress (same quality) and extra_compress (about 480p).

How it is trained (DATASET-MODEL-*.md report each model):
- Tags left out: age_days and taken_days (fixed per dataset: the Drive dates, not the phone's), text_read (always
  "no_text" in the datasets), mirage_scene (the whole scene used to be one value, so nearly every picture had its own; now it is one
  feature per Mirage field, "time_of_day:day", but datasets made before that still hold the truncated whole scene, which no
  longer fits and is unusable for this feature; kept out until a model is evaluated with it on new datasets),
  source (the same as area), favourite (only the owner's pictures have it, so it was a hidden "this is the owner" flag;
  the guard still reads it), mirage_objects (object words: no better with them, model 4), tags with one value in all
  training pictures, and tags seen in fewer than MIN_COUNT training pictures (counted inside each fold).
- The owner signal: the owner's own pictures (Train the model labels, plan decisions) get owner=yes and
  owner_area=<area>; on the phone every picture gets them (the file's "owner yes" line), so where the owner's taste
  differs from the labellers' the model can learn it openly.
- Each picture is weighted by the labeller's confidence: high 1.0, medium 0.7, low 0.3. Plan-decision exports
  (Settings > Trained model > Export my plan decisions) can be given as training files too: their own weight, and their
  "keep" counts as compress (see load).
- The L2 strength is picked by grouped 5-fold cross-validation (pictures with exactly the same tags, Mirage aside, stay
  in one fold), once, as on the phone; then a temperature is fitted on those predictions.
- Delete threshold: the lowest P(delete) at which the cross-validated deletes the app would allow (not with people,
  favourites or ID documents) are right at least TARGET of the time.
- Protect threshold: the lowest P(not delete) at which the model may spare a picture the rules would delete (see
  protect_threshold). Copies (exact duplicates, extra burst shots, sent copies) are never spared.
The test set is used once, at the end, for the report only: nothing is chosen on it.

The file (UTF-8, tab-separated): format 3 / actions delete,compress,extra_compress / version / trained / examples /
places / temperature / threshold (delete) / protect / owner yes / l2 / accuracy (on the owner's test labels, delete or
not: the model, the rules, how many) / bias d c x / w <tag> d c x / check p_d p_c p_x <tags, owner tags included> /
d <label> <weight> <tags> <id> (the training pictures, for core/TasteTrainer to train on again with the owner's reviewed
pictures). Format 3 is format 2 plus the owner and protect lines: apps before 3.13 refuse it and keep their model.
"""
import csv, os, sys, math, random, collections, datetime, re
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'mirage-groups'))
import mirage_groups as MG      # the app's rules for Mirage's names (core/MirageGroups), reading the table the app ships

A = ['delete', 'compress', 'extra_compress']
# mirage_scene is usable in the app now (one feature per field, see core/MirageScene); still dropped here until it is evaluated on datasets that carry it
DROP_IDS = {'age_days', 'taken_days', 'text_read', 'mirage_scene', 'source', 'favourite', 'mirage_objects', 'mirage_concept', 'mirage_group'}
# MIRAGE_LAYERS=none|groups|both (default none, as published model 4): add mirage_group=<g> (groups) and mirage_concept=<c> (both) for
# each Mirage object, worked out from mirage_objects with the app's table (tools/mirage-groups), one of each per picture.
# See MIRAGE-GROUPS.md: they did not beat model 4, so they stay out of the published model and of the phone's trainer.
LAYERS = os.environ.get('MIRAGE_LAYERS', 'none')
_TABLE = None
COPIES = ('duplicate=yes', 'burst_extra=yes', 'sent_copy=yes')   # never spared from a delete by the model
PROTECT_TARGET, PROTECT_MIN, PROTECT_FLOOR = 0.85, 10, 0.6
CONF = {'high': 1.0, 'medium': 0.7, 'low': 0.3}
MIN_COUNT, TARGET, EPOCHS, RATE, SEED, REPEATS = int(os.environ.get('MIN_COUNT', '5')), 0.95, 30, 0.2, 42, 1
PHONE_WEIGHT = float(os.environ.get('PHONE_WEIGHT', '1'))   # the owner's own labels (dataset=phone) count this many times
L2S = [0.002, 0.008, 0.03, 0.1, 0.3]
TEMPS = [0.5 + 0.1 * i for i in range(46)]


def is_decision(r):
    """A row of "Export my plan decisions" (Settings > Trained model): it has source (you / accepted) and weight."""
    return bool(r.get('source')) and bool(r.get('weight'))


def weight(r):
    """Plan decisions: their own weight (you 1.0; seen 1.0 or 0.3), times PHONE_WEIGHT; Drive datasets: the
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


def is_owner(r):
    """The owner's own pictures: Train the model labels (dataset=phone, and the test) and plan decisions."""
    return is_decision(r) or r.get('dataset') == 'phone'


def tag_id(t): return t.split('=', 1)[0]


def owner_tags(x):
    """The owner signal: owner=yes and owner_area=<area>, added to the owner's pictures in training and to every picture
    on the phone (the file's "owner" line), so the model can learn where the owner's taste differs from the labellers'."""
    if 'owner=yes' in x: return x
    area = next((t[5:] for t in x if t.startswith('area=')), '')
    return x + ['owner=yes'] + (['owner_area=' + area] if area else [])


def layers(tags):
    """The concept and group features of a picture's mirage_objects (the app's Learner adds the same two per picture)."""
    global _TABLE
    if LAYERS == 'none': return []
    if _TABLE is None: _TABLE = MG.Table.load()
    out = []
    for t in tags.split():
        if tag_id(t) != 'mirage_objects': continue
        for w in MG.object_words(t.split('=', 1)[1]):
            if w == 'none': continue
            _, concept, group, _ = _TABLE.of(w)
            for f in (['mirage_group=' + group] if group else []) + (['mirage_concept=' + concept] if LAYERS == 'both' and concept else []):
                f = f[:f.index('=') + 1] + re.sub(r'[\s|=]+', '_', f[f.index('=') + 1:].strip().lower())[:40]
                if f not in out: out.append(f)
    return out


def clean(tags, owner=False):
    x = [t for t in tags.split() if tag_id(t) not in DROP_IDS] + layers(tags)
    return owner_tags(x) if owner else x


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
    """(logits, label, weight, index) for every training picture from models that did not see its group (5 folds x
    REPEATS, 1 as on the phone)."""
    out = []
    groups = sorted(set(G))
    for rep in range(REPEATS):
        rnd = random.Random(100 + rep)
        order = groups[:]; rnd.shuffle(order)
        fold = {g: i % 5 for i, g in enumerate(order)}
        for f in range(5):
            tr = [i for i in range(len(X)) if fold[G[i]] != f]
            w, b = train([X[i] for i in tr], [Y[i] for i in tr], [W[i] for i in tr], l2)
            out += [(logits(w, b, X[i]), Y[i], W[i], i) for i in range(len(X)) if fold[G[i]] == f]
    return out


def nll(cv, temp):
    return sum(wt * -math.log(max(1e-12, softmax(z, temp)[y])) for z, y, wt, _ in cv) / sum(wt for _, _, wt, _ in cv)


def protect_threshold(preds, rules):
    """The lowest P(not delete) at which the model may spare a picture the rules would delete: among cross-validated
    pictures the rules delete (copies aside), the ones it spares are kept by the labeller at least PROTECT_TARGET of the
    time (and at least PROTECT_MIN of them); never below PROTECT_FLOOR. preds: (probs, true, raw tags)."""
    for t in [PROTECT_FLOOR + 0.01 * i for i in range(int(round((0.99 - PROTECT_FLOOR) * 100)) + 1)]:
        s = [y for (p, y, x), ru in zip(preds, rules) if ru == 'delete' and 1 - p[0] >= t and not any(c in x for c in COPIES)]
        if len(s) >= PROTECT_MIN and sum(y != 0 for y in s) / len(s) >= PROTECT_TARGET:
            return round(t, 2)
    return 0.99


def delete_threshold(preds):
    """preds: (probs, true, raw tags). Lowest P(delete) where allowed deletes are right >= TARGET (and at least 20 of them)."""
    for t in [0.40 + 0.01 * i for i in range(60)]:
        d = [y for p, y, x in preds if p[0] >= t and max(range(3), key=lambda k: p[k]) == 0 and not guarded(x)]
        if len(d) >= 20 and sum(y == 0 for y in d) / len(d) >= TARGET:
            return round(t, 2)
    return 0.99


def pct(a, b): return f"{100 * a / b:.1f}%" if b else "n/a"


def main():
    out, test_path, paths = sys.argv[1], sys.argv[2], sys.argv[3:]
    rows = load(paths)
    X = [clean(r['tags'], is_owner(r)) for r in rows]
    R = [r['tags'].split() for r in rows]                # raw tags: the guard and copies look at these (favourite too)
    Y = [A.index(r['label']) for r in rows]
    W = [weight(r) for r in rows]
    O = [is_owner(r) for r in rows]
    G = [' '.join(sorted(t for t in x if not t.startswith('mirage_'))) for x in X]
    n = len(rows)
    print(f"training: {n} pictures from {', '.join(paths)}; " + ", ".join(f"{a} {Y.count(i)}" for i, a in enumerate(A))
          + f"; {sum(O)} of them yours; {len(set(G))} groups of identical tags")

    # L2 and temperature are chosen on all pictures (cross-validated). Choosing them on yours alone was tried for model
    # 4 (DATASET-MODEL-4.md): no better on your test labels and less steady, with 172 of yours.
    def own(cv): return [c for c in cv if O[c[3]]] or cv
    best = None
    for l2 in L2S:
        cv = cross_validated(X, Y, W, G, l2)
        temp = min(TEMPS, key=lambda t: nll(cv, t))
        loss = nll(cv, temp)
        acc = sum(max(range(3), key=lambda k: z[k]) == y for z, y, _, _ in cv) / len(cv)
        mine = sum((max(range(3), key=lambda k: z[k]) == 0) == (y == 0) for z, y, _, _ in own(cv)) / len(own(cv))
        print(f"  L2 {l2}: cross-validated log-loss {loss:.3f} (temperature {temp:.1f}), accuracy {acc:.1%}; on yours, delete or not {mine:.1%}")
        if best is None or loss < best[0]: best = (loss, l2, temp, cv)
    _, l2, temp, cv = best
    preds = [(softmax(z, temp), y, R[i]) for z, y, _, i in cv]
    threshold = delete_threshold(preds)
    rules_cv = [rows[i].get('rules_action', '') for _, _, _, i in cv]
    protect = protect_threshold(preds, rules_cv)
    for t in (0.5, 0.6, 0.7, 0.8, 0.9):
        sp = [y for (p, y, x), ru in zip(preds, rules_cv) if ru == 'delete' and 1 - p[0] >= t and not any(c in x for c in COPIES)]
        print(f"  would spare at P(not delete) >= {t}: {len(sp)} of the rules' deletes (copies aside), kept by the labeller {pct(sum(y != 0 for y in sp), len(sp))}")
    acc3 = sum(max(range(3), key=lambda k: p[k]) == y for p, y, _ in preds) / len(preds)
    acc2 = sum((max(range(3), key=lambda k: p[k]) == 0) == (y == 0) for p, y, _ in preds) / len(preds)
    print(f"chosen L2 {l2}, temperature {temp:.1f}; cross-validated accuracy {acc3:.1%} (3 actions), "
          f"{acc2:.1%} (delete or not); delete threshold {threshold:.2f}; protect threshold {protect:.2f}")

    w, b = train(X, Y, W, l2)
    places = sorted(set(r['place'] for r in rows))

    # ---- the test: the owner's own labels (delete / compress; keep left out), with the owner tags as on the phone ----
    test = [r for r in csv.DictReader(open(test_path, encoding='utf-8')) if r['label'] in ('delete', 'compress')]
    res = []
    for r in test:
        x = clean(r['tags'], True)
        p = softmax(logits(w, b, x), temp)
        res.append(dict(r=r, p=p, said=A[max(range(3), key=lambda k: p[k])], x=r['tags'].split()))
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
    # what a plan would do: the rules' suggestion, changed where the model is sure and safe (the app's TasteModel.decides)
    def plan(e):
        ru = 'delete' if e['r']['rules_action'] == 'delete' else 'compress'
        if e['said'] == 'delete' and ru != 'delete' and e['p'][0] >= threshold and not guarded(e['x']): return 'delete'
        if e['said'] != 'delete' and ru == 'delete' and 1 - e['p'][0] >= protect and not any(c in e['x'] for c in COPIES): return 'compress'
        return ru
    plan_right = sum((plan(e) == 'delete') == (e['r']['label'] == 'delete') for e in res)
    plan_del = [e for e in res if plan(e) == 'delete']
    spared = [e for e in res if e['r']['rules_action'] == 'delete' and plan(e) != 'delete']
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
    rep.append(f"  a plan (rules, changed where the model is sure and safe; spares at P(not delete) >= {protect:.2f}, copies never): "
               f"right {plan_right}/{m} = {pct(plan_right, m)}; deletes {len(plan_del)}, right {sum(e['r']['label'] == 'delete' for e in plan_del)}; "
               f"rules' deletes spared {len(spared)}, you kept {sum(e['r']['label'] != 'delete' for e in spared)} of them")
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

    # accuracy line: delete-or-keep right on your own test labels, the model and the rules
    lines = ["format\t3", "actions\t" + ",".join(A), f"version\t{os.environ.get('MODEL_VERSION', '1')}", f"trained\t{datetime.date.today().isoformat()}",
             f"examples\t{n}", "places\t" + ",".join(places), f"temperature\t{temp:.3f}", f"threshold\t{threshold:.2f}",
             f"protect\t{protect:.2f}", "owner\tyes",
             f"l2\t{l2}", f"accuracy\t{right / max(1, m):.3f}\t{rules_right / max(1, m):.3f}\t{m}", "bias\t" + "\t".join(f"{v:.6f}" for v in b)]
    for t in sorted(w):
        if any(abs(v) > 1e-4 for v in w[t]):
            lines.append("w\t" + t + "\t" + "\t".join(f"{v:.6f}" for v in w[t]))
    rnd = random.Random(7)
    for i in rnd.sample(range(n), min(5, n)):
        x = owner_tags(X[i])                              # as the phone gives them: every picture there is yours
        p = softmax(logits(w, b, x), temp)
        lines.append("check\t" + "\t".join(f"{v:.6f}" for v in p) + "\t" + " ".join(x))
    # the training pictures (label, weight, tags, id), so the app can train again on them with your reviewed pictures
    for i in range(n):
        lines.append(f"d\t{A[Y[i]]}\t{W[i]:.2f}\t" + " ".join(X[i]) + "\t" + rows[i]['id'])
    open(out, 'w', encoding='utf-8').write("\n".join(lines) + "\n")
    top = sorted(w, key=lambda t: -(w[t][0] - max(w[t][1], w[t][2])))
    print("tags pushing most to delete: " + ", ".join(f"{t} ({w[t][0] - max(w[t][1], w[t][2]):+.1f})" for t in top[:8]))
    print("tags pushing most to keep:   " + ", ".join(f"{t} ({w[t][0] - max(w[t][1], w[t][2]):+.1f})" for t in top[-8:][::-1]))
    print(f"wrote {out}: {len(w)} tags")


if __name__ == '__main__':
    main()
