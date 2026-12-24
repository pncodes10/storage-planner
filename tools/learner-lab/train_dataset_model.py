#!/usr/bin/env python3
"""Trains the base model on the labelled Drive datasets (v1 + v2, from prepare_datasets.py) and the owner's phone labels,
and tests it on the owner's own test labels. Plain Python, no libraries.

usage: [MODEL_VERSION=N] [MIRAGE_LAYERS=none|groups|both] train_dataset_model.py OUT.tsv TEST.csv TRAIN.csv [TRAIN.csv ...]
  e.g. MODEL_VERSION=5 train_dataset_model.py models/taste-model.tsv dataset/train/test.csv dataset/train/v1.csv \\
       dataset/train/v2.csv dataset/train/phone.csv

The model: multinomial logistic regression over one-hot tags (id=value, as core/Features gives them), the same kind as
core/TasteModel, with three actions: delete, compress (same quality) and extra_compress (about 480p).

How it is trained (DATASET-MODEL-*.md report each model):
- One category per picture (since model 5): rows exported by 4.6.1 or earlier are converted by one_category.py.
- Tags left out: age_days and taken_days (fixed per dataset: the Drive dates, not the phone's), text_read (always
  "no_text" in the datasets), mirage_scene (datasets made before the app gave one feature per Mirage field still hold the
  truncated whole scene, unusable here), source (the same as area), favourite (only the owner's pictures have it, so it was
  a hidden "this is the owner" flag), mirage_objects (object words: no better with them, model 4), tags with one value in
  all training pictures, and tags seen in fewer than MIN_COUNT training pictures (counted inside each fold).
- The owner signal: the owner's own pictures get owner=yes and owner_area=<area> in training, so where the owner's taste
  differs from the labellers' the model can learn it openly. On the phone every picture is the owner's, so the file has
  these weights already added to the bias and to area=<area>, and the app knows nothing of them.
- Each Drive picture is weighted by the labeller's confidence: high 1.0, medium 0.7, low 0.3; each of the owner's
  counts 1. Exports of the app's dataset (Settings > Developer, debug builds) can be given as training files too; their
  "keep" counts as compress, the model's "leave it" answer.
- Pictures of the test set are never trained on, whatever file they come from (by id).
- The settings are chosen by a rule fixed beforehand, never on the test: grouped FOLDS-fold cross-validation (pictures
  with exactly the same tags, Mirage aside, stay in one fold), repeated REPEATS times; the strongest L2 of L2S whose mean
  log-loss (at temperature 1) is within one standard error of the lowest one (the error over all REPEATS x FOLDS folds of
  the lowest); then the temperature with the lowest log-loss at that L2 on the same predictions. The weights in the file
  are already divided by it.
The test set is used once, at the end, for the report only: nothing is chosen on it.

The file (UTF-8, tab-separated), format 4: actions delete,compress,extra_compress / version / trained / examples /
places / accuracy (on the owner's test labels, delete or not: the model, the rules, how many) / bias d c x /
w <tag> d c x / check p_d p_c p_x <tags>. How sure it must be before it changes anything is the app's (TasteModel.SURE),
not the file's. Apps up to 4.6.1 refuse format 4 and keep their model.
"""
import csv, os, sys, math, random, collections, datetime, re, multiprocessing
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'mirage-groups'))
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import one_category
import mirage_groups as MG      # the app's rules for Mirage's names (core/MirageGroups), reading the table the app ships

A = ['delete', 'compress', 'extra_compress']
# mirage_scene is usable in the app now (one feature per field, see core/MirageScene); still dropped here until it is evaluated on datasets that carry it
DROP_IDS = {'age_days', 'taken_days', 'text_read', 'mirage_scene', 'source', 'favourite', 'mirage_objects', 'mirage_concept', 'mirage_group'}
# MIRAGE_LAYERS=none|groups|both (default none, as published model 4): add mirage_group=<g> (groups) and mirage_concept=<c> (both) for
# each Mirage object, worked out from mirage_objects with the app's table (tools/mirage-groups), one of each per picture.
# See MIRAGE-GROUPS.md: they did not beat model 4, so they stay out of the published model and of the phone's trainer.
LAYERS = os.environ.get('MIRAGE_LAYERS', 'none')
_TABLE = None
SURE = 0.90       # as core/TasteModel.SURE: how sure (delete or not) before the app acts on an answer; for the report only
CONF = {'high': 1.0, 'medium': 0.7, 'low': 0.3}
MIN_COUNT, EPOCHS, RATE, SEED, FOLDS, REPEATS = 5, 30, 0.2, 42, 5, int(os.environ.get('REPEATS', '10'))
L2S = [0.01, 0.02, 0.05, 0.1, 0.2, 0.3, 0.5]
TEMPS = [0.5 + 0.1 * i for i in range(46)]


def is_owner(r):
    """The owner's own pictures: Train the model labels (dataset=phone, and the test) and exports of the app's dataset."""
    return r.get('dataset') == 'phone' or bool(r.get('source'))


def weight(r): return 1.0 if is_owner(r) else CONF.get(r.get('confidence'), 1.0)


def load(paths, leave_out):
    """Rows with a label the model has, one category each, without the pictures in leave_out. The owner's keep counts as
    compress, the model's "leave it" answer; a picture in several files keeps the owner's row, else the last one."""
    by, out = collections.OrderedDict(), 0
    for p in paths:
        for r in csv.DictReader(open(p, encoding='utf-8')):
            if r['id'] in leave_out: out += 1; continue
            if is_owner(r) and r['label'] == 'keep': r['label'] = 'compress'
            if r['label'] not in A: continue
            r['tags'] = ' '.join(one_category.convert(r['tags'].split()))
            old = by.get(r['id'])
            if old is not None and is_owner(old) and not is_owner(r): continue
            by.pop(r['id'], None)
            by[r['id']] = r
    return list(by.values()), out


def tag_id(t): return t.split('=', 1)[0]


def owner_tags(x):
    """The owner signal: owner=yes and owner_area=<area>, on the owner's pictures (see folded for how the file has it)."""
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


def fold_job(job):
    """One fold: ([(logits, picture)...], its log-loss at temperature 1). Data comes from DATA (set before the workers start)."""
    l2, rep, f = job
    X, Y, W, G = DATA
    order = sorted(set(G)); random.Random(100 + rep).shuffle(order)
    fold = {g: i % FOLDS for i, g in enumerate(order)}
    tr = [i for i in range(len(X)) if fold[G[i]] != f]
    w, b = train([X[i] for i in tr], [Y[i] for i in tr], [W[i] for i in tr], l2)
    z = [(logits(w, b, X[i]), i) for i in range(len(X)) if fold[G[i]] == f]
    return z, nll([(q, Y[i], W[i]) for q, i in z], 1.0)


DATA = None


def nll(cv, temp):
    return sum(wt * -math.log(max(1e-12, softmax(z, temp)[y])) for z, y, wt in cv) / sum(wt for _, _, wt in cv)


def choose(X, Y, W, G, say=print):
    """The rule for the settings (see the top of this file): (l2, temperature)."""
    global DATA
    DATA = (X, Y, W, G)
    jobs = [(l2, rep, f) for l2 in L2S for rep in range(REPEATS) for f in range(FOLDS)]
    with multiprocessing.get_context('fork').Pool() as pool: done = pool.map(fold_job, jobs, chunksize=1)
    loss, preds = collections.defaultdict(list), collections.defaultdict(list)
    for (l2, _, _), (z, l) in zip(jobs, done):
        loss[l2].append(l)
        preds[l2] += [(q, Y[i], W[i]) for q, i in z]
    mean = {l2: sum(v) / len(v) for l2, v in loss.items()}
    low = min(L2S, key=lambda l2: mean[l2])
    v = loss[low]
    error = math.sqrt(sum((x - mean[low]) ** 2 for x in v) / (len(v) - 1) / len(v))
    l2 = max(x for x in L2S if mean[x] <= mean[low] + error)
    for x in L2S:
        acc = sum((softmax(z)[0] > 0.5) == (y == 0) for z, y, _ in preds[x]) / len(preds[x])
        say(f"  L2 {x}: cross-validated log-loss {mean[x]:.4f}, delete or not {acc:.1%}" + (" (lowest)" if x == low else "") + (" <- chosen" if x == l2 else ""))
    temp = min(TEMPS, key=lambda t: nll(preds[l2], t))
    say(f"  one standard error of the lowest: {error:.4f} ({REPEATS} x {FOLDS} folds); L2 {l2}, temperature {temp:.1f}")
    return l2, temp


def folded(w, b, temp):
    """The weights as the app uses them: the owner tags' weights added to the bias and to area=<area> (every picture on the
    phone is the owner's), everything divided by the temperature."""
    w = {t: v[:] for t, v in w.items()}
    b = [b[k] + w.get('owner=yes', [0.0] * 3)[k] for k in range(3)]
    for t in [t for t in w if t.startswith('owner_area=')]:
        v = w.setdefault('area=' + t[len('owner_area='):], [0.0] * 3)
        for k in range(3): v[k] += w[t][k]
    return {t: [round(q / temp, 6) for q in v] for t, v in w.items() if tag_id(t) not in ('owner', 'owner_area') and any(abs(q / temp) > 1e-4 for q in v)}, \
        [round(q / temp, 6) for q in b]


def file_text(w, b, version, n, places, accuracy, checks):
    lines = ["format\t4", "actions\t" + ",".join(A), f"version\t{version}", f"trained\t{datetime.date.today().isoformat()}", f"examples\t{n}",
             "places\t" + ",".join(places), "accuracy\t%.3f\t%.3f\t%d" % accuracy, "bias\t" + "\t".join(f"{v:.6f}" for v in b)]
    lines += ["w\t" + t + "\t" + "\t".join(f"{v:.6f}" for v in w[t]) for t in sorted(w)]
    lines += ["check\t" + "\t".join(f"{v:.6f}" for v in softmax(logits(w, b, x))) + "\t" + " ".join(x) for x in checks]
    return "\n".join(lines) + "\n"


def report(name, says, test, places=None):
    """says: P(delete, compress, extra_compress) per test row. Delete or not, as the app counts it (Says.delete): a delete when
    that is likelier than the other two together."""
    m = len(test)
    said = [p[0] > 0.5 for p in says]
    true = [r['label'] == 'delete' for r in test]
    right = sum(a == b for a, b in zip(said, true))
    wrong_del = sum(a and not b for a, b in zip(said, true))
    sure = [i for i, p in enumerate(says) if max(p[0], 1 - p[0]) > SURE]
    sure_del = [i for i in sure if says[i][0] > SURE]
    rules_del = [i for i, r in enumerate(test) if r['rules_action'] == 'delete']
    spared = [i for i in rules_del if 1 - says[i][0] > SURE]
    print(f"{name}: right {right}/{m} = {pct(right, m)}; says delete {sum(said)}, wrong {wrong_del}; finds {pct(sum(a and b for a, b in zip(said, true)), sum(true))} of your deletes")
    print(f"  over {SURE:.0%} sure on {len(sure)}, wrong on {sum(said[i] != true[i] for i in sure)}; sure deletes {len(sure_del)}, wrong {sum(not true[i] for i in sure_del)}; "
          f"rules' deletes it would spare: {len(spared)} of {len(rules_del)}, you kept {sum(not true[i] for i in spared)} of them")
    if places is not None:
        for pl in sorted(set(r['place'] for r in test)):
            ii = [i for i in range(m) if test[i]['place'] == pl]
            print(f"    {pl:11s} {len(ii):3d} ({'trained on' if pl in places else 'NOT in training'}): right {pct(sum(said[i] == true[i] for i in ii), len(ii))}, "
                  f"rules {pct(sum((test[i]['rules_action'] == 'delete') == true[i] for i in ii), len(ii))}")
    return right


def pct(a, b): return f"{100 * a / b:.1f}%" if b else "n/a"


def main():
    out, test_path, paths = sys.argv[1], sys.argv[2], sys.argv[3:]
    test = [r for r in csv.DictReader(open(test_path, encoding='utf-8')) if r['label'] in ('delete', 'compress')]
    rows, left_out = load(paths, {r['id'] for r in csv.DictReader(open(test_path, encoding='utf-8'))})
    X = [clean(r['tags'], is_owner(r)) for r in rows]
    Y = [A.index(r['label']) for r in rows]
    W = [weight(r) for r in rows]
    G = [' '.join(sorted(t for t in x if not t.startswith('mirage_'))) for x in X]
    n = len(rows)
    print(f"training: {n} pictures from {', '.join(paths)}; " + ", ".join(f"{a} {Y.count(i)}" for i, a in enumerate(A))
          + f"; {sum(map(is_owner, rows))} of them yours; {left_out} left out because they are in the test; {len(set(G))} groups of identical tags")
    l2, temp = choose(X, Y, W, G)
    w, b = train(X, Y, W, l2)
    w, b = folded(w, b, temp)
    places = sorted(set(r['place'] for r in rows))

    # ---- the test, once: the owner's own labels (delete / compress; keep left out)
    says = [softmax(logits(w, b, clean(' '.join(one_category.convert(r['tags'].split()))))) for r in test]
    m, rules_right = len(test), sum((r['rules_action'] == 'delete') == (r['label'] == 'delete') for r in test)
    right = report(f"test, {m} of your labels (delete {sum(r['label'] == 'delete' for r in test)})", says, test, places)
    print(f"  the rules: {pct(rules_right, m)}; always keep: {pct(sum(r['label'] != 'delete' for r in test), m)}")

    checks = [clean(rows[i]['tags']) for i in random.Random(7).sample(range(n), min(5, n))]
    open(out, 'w', encoding='utf-8').write(file_text(w, b, os.environ.get('MODEL_VERSION', '1'), n, places, (right / max(1, m), rules_right / max(1, m), m), checks))
    top = sorted(w, key=lambda t: -(w[t][0] - max(w[t][1], w[t][2])))
    print("tags pushing most to delete: " + ", ".join(f"{t} ({w[t][0] - max(w[t][1], w[t][2]):+.1f})" for t in top[:8]))
    print("tags pushing most to keep:   " + ", ".join(f"{t} ({w[t][0] - max(w[t][1], w[t][2]):+.1f})" for t in top[-8:][::-1]))
    print(f"wrote {out}: {len(w)} tags")


if __name__ == '__main__':
    main()
