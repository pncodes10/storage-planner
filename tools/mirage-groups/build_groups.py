#!/usr/bin/env python3
"""Builds the word -> concept -> group table the app ships (app/src/main/assets/mirage/mirage_groups.tsv) and a review file.

Mirage names things in free text ("suv", "car", "trees", "wooden table"); this table lets the app also know the concept
("car") and a broad group ("vehicle") of each name, without ever replacing Mirage's own word. See README.md.

usage: build_groups.py [--nouns N] [--table OUT.tsv] [--review OUT.txt]
needs: pip install nltk wordfreq; WordNet data (nltk.download('wordnet'), or its zip from raw.githubusercontent.com/nltk/nltk_data
       unpacked under $NLTK_DATA/corpora). Run from anywhere; the paths below are relative to the repository.
"""
import argparse, collections, glob, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, '..', '..'))
sys.path.insert(0, HERE)
import mirage_groups as MG
from nltk.corpus import wordnet as wn
from wordfreq import top_n_list, zipf_frequency

# ---- the groups, in priority order (a tie between two groups at the same WordNet distance goes to the earlier one)
GROUPS = ['person', 'body part', 'animal', 'food', 'drink', 'plant', 'vehicle', 'clothing', 'accessory', 'electronics', 'appliance',
          'kitchenware', 'furniture', 'lighting', 'decor', 'document', 'sign', 'toy', 'sport', 'music', 'tool', 'container',
          'building', 'landscape', 'sky', 'other']

# WordNet synset -> group. A word gets the group of its nearest ancestor on this list.
SYN = {
    'person': ['person.n.01', 'crowd.n.01'],
    'body part': ['body_part.n.01', 'hair.n.01', 'hair.n.02', 'skin.n.01'],
    'animal': ['animal.n.01'],
    'food': ['food.n.01', 'food.n.02', 'produce.n.01', 'edible_fruit.n.01', 'dish.n.02', 'baked_goods.n.01', 'meal.n.01', 'dessert.n.01'],
    'drink': ['beverage.n.01', 'drinking_water.n.01'],
    'plant': ['plant.n.02', 'plant_part.n.01', 'vegetation.n.01', 'flower.n.01', 'woody_plant.n.01'],
    'vehicle': ['vehicle.n.01', 'craft.n.02', 'conveyance.n.03', 'wheeled_vehicle.n.01'],
    'clothing': ['clothing.n.01', 'garment.n.01', 'footwear.n.02', 'headdress.n.01', 'hat.n.01'],
    'accessory': ['jewelry.n.01', 'bag.n.01', 'bag.n.04', 'timepiece.n.01', 'eyeglasses.n.01', 'sunglasses.n.01', 'wallet.n.01', 'necktie.n.01', 'belt.n.02'],
    'electronics': ['electronic_equipment.n.01', 'computer.n.01', 'telephone.n.01', 'display.n.06', 'electronic_device.n.01', 'camera.n.01',
                    'television_receiver.n.01', 'computer_peripheral.n.01'],
    'appliance': ['home_appliance.n.01', 'appliance.n.02', 'cooker.n.01'],
    'kitchenware': ['kitchen_utensil.n.01', 'tableware.n.01', 'cutlery.n.02', 'cookware.n.01', 'crockery.n.01', 'kitchenware.n.01', 'drinking_vessel.n.01'],
    'furniture': ['furniture.n.01', 'furnishing.n.02'],
    'lighting': ['lamp.n.01', 'source_of_illumination.n.01'],
    'decor': ['decoration.n.01', 'curtain.n.01', 'floor_cover.n.01', 'mirror.n.01', 'vase.n.01', 'painting.n.01'],
    'document': ['document.n.01', 'written_communication.n.01', 'publication.n.01', 'paper.n.01', 'card.n.01', 'ticket.n.01', 'receipt.n.02'],
    'sign': ['sign.n.02', 'signboard.n.01', 'trademark.n.02', 'emblem.n.01', 'symbol.n.01', 'poster.n.01', 'label.n.01', 'text.n.01'],
    'toy': ['toy.n.01', 'plaything.n.01'],
    'sport': ['sports_equipment.n.01', 'game_equipment.n.01', 'ball.n.01'],
    'music': ['musical_instrument.n.01'],
    'tool': ['tool.n.01', 'implement.n.01', 'hand_tool.n.01', 'power_tool.n.01', 'machine.n.01', 'hardware.n.02'],
    'container': ['container.n.01'],
    'building': ['building.n.01', 'structure.n.01', 'room.n.01', 'housing.n.01'],
    'landscape': ['natural_elevation.n.01', 'geological_formation.n.01', 'body_of_water.n.01', 'land.n.04', 'rock.n.01', 'mineral.n.01',
                  'water.n.01', 'beach.n.01', 'shore.n.01', 'snow.n.01', 'ice.n.01'],
    'sky': ['sky.n.01', 'cloud.n.02', 'celestial_body.n.01', 'atmospheric_phenomenon.n.01'],
}
OTHER_ROOT = 'artifact.n.01'        # a made thing no group knows: "other"
# ancestors too general to be a concept
GENERIC = set('thing object entity item stuff artifact instrumentality device equipment structure covering material substance matter '
              'part whole unit system container implement organism being body area region place location form shape piece '
              'article commodity machine appliance utensil fixture feature product instrument representation collection process quantity '
              'composition spot design decoration shade surface fixing entrance construction mechanism presentation marker band '
              'support protection facility passage sheet holder vessel glass'.split())


def synset_group():
    m = {}
    for gi, g in enumerate(GROUPS):
        for n in SYN.get(g, []):
            try: m[wn.synset(n)] = gi
            except Exception: print('  (unknown synset ' + n + ')', file=sys.stderr)
    return m


SG = synset_group()


def group_of_synset(s):
    """The group of the nearest ancestor of s that is on the list (ties: the earlier group); 'other' for a made thing; None."""
    best = None
    for anc, d in s.hypernym_distances():
        gi = SG.get(anc)
        if gi is not None and (best is None or (d, gi) < best): best = (d, gi)
    if best: return GROUPS[best[1]]
    if any(a.name() == OTHER_ROOT for a, _ in s.hypernym_distances()): return 'other'
    return None


def lemma_key(w): return w.replace(' ', '_')


def senses(w):
    return wn.synsets(lemma_key(w), 'n')


def best_sense(w, n=4):
    """(synset, group): the first of the word's first n noun senses that lands in a group (abstract senses are skipped).
    A sense counts only when WordNet spells the word in lower case (a capital letter is a name: Aaron, Alabama)."""
    for i, s in enumerate(senses(w)[:n]):
        if not any(l.name() == lemma_key(w) for l in s.lemmas()): continue
        g = group_of_synset(s)
        if g and i > 0 and g in ('person', 'body part', 'animal', 'other'): continue      # a rarer sense that far away: a figure of speech
        if g: return s, g
    return None, None


def load_overrides(path):
    """word<TAB>concept<TAB>group[<TAB>note]; concept "=" means the word itself, group "-" means no group."""
    out = collections.OrderedDict()
    for line in open(path, encoding='utf-8'):
        if not line.strip() or line.startswith('#'): continue
        p = line.rstrip('\n').split('\t')
        if len(p) < 3: raise SystemExit('bad overrides line: ' + line)
        if p[2] != '-' and p[2] not in GROUPS: raise SystemExit('unknown group in overrides: ' + line)
        out[p[0]] = (p[0] if p[1] == '=' else p[1], None if p[2] == '-' else p[2])
    return out


def observed_words():
    """Every object name Mirage produced that the repository holds: dataset tags, models, fake dataset, seen_extra.txt."""
    files = subprocess.run(['git', '-C', ROOT, 'ls-files'], capture_output=True, text=True).stdout.split()
    cnt = collections.Counter()
    for f in files:
        if not re.search(r'\.(csv|tsv)$', f) or not (f.startswith('dataset/') or f.startswith('models/') or f.startswith('tools/learner-lab/')): continue
        for line in open(os.path.join(ROOT, f), encoding='utf-8', errors='ignore'):
            for m in re.finditer(r'mirage_objects=(\S+)', line):
                for w in MG.object_words(m.group(1)): cnt[MG.normalize(w)] += 1
    for line in open(os.path.join(HERE, 'seen_extra.txt'), encoding='utf-8'):
        if line.strip() and not line.startswith('#'): cnt[MG.normalize(line)] += 1
    cnt.pop('', None)
    return cnt


def common_nouns(n):
    """The n most common English nouns (WordNet lemmas, by wordfreq), single words."""
    out, seen = [], set()
    for w in top_n_list('en', 60000):
        if len(out) >= n: break
        if not re.fullmatch(r'[a-z]{3,}', w): continue
        lem = wn.morphy(w, 'n')
        if not lem or lem in seen: continue
        ss = wn.synsets(lem, 'n')
        noun = sum(l.count() for s in ss for l in s.lemmas() if l.name().lower() == lem) + len(ss) * 0.1
        other = sum(l.count() for p in 'vars' for s in wn.synsets(lem, p) for l in s.lemmas() if l.name().lower() == lem)
        if noun < 0.3 * other: continue
        seen.add(lem); out.append(lem)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--nouns', type=int, default=4500)
    ap.add_argument('--table', default=os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'mirage', 'mirage_groups.tsv'))
    ap.add_argument('--review', default=os.path.join(HERE, 'mirage_groups_review.txt'))
    a = ap.parse_args()

    over = load_overrides(os.path.join(HERE, 'overrides.tsv'))
    seen = observed_words()
    common = common_nouns(a.nouns)
    common_top = set(common[:2500])
    common_set = set(common) | {w for w in over if ' ' not in w}

    def concept_of(w, syn, group):
        """The word itself when it is a common noun, else the nearest common (not too general) word above it in WordNet."""
        if w in common_set or seen.get(w, 0) >= 20: return w
        if group in (None, 'person', 'body part', 'other', 'sign', 'decor', 'landscape', 'sky'): return w      # only kinds of things fold into a common word
        path = max(syn.hypernym_paths(), key=len)[::-1][1:3] if syn else []        # the two nearest ancestors
        for anc in path:
            if group_of_synset(anc) != group: continue
            for l in anc.lemmas():
                c = l.name().lower()
                if '_' not in c and c in common_top and c not in GENERIC: return c
        return w

    rows = {}          # word -> (concept, group)
    how = {}           # word -> where the row came from

    def add(w, concept, group, src):
        if w in rows: return
        rows[w] = (concept, group); how[w] = src

    for w, (c, g) in over.items(): add(w, c, g, 'override')

    def single(w, src, n=4):
        if w in rows or ' ' in w: return
        syn, g = best_sense(w, n)
        if not g: return
        add(w, concept_of(w, syn, g), g, src)

    for w in common: single(w, 'common', 1)       # a common word: its most usual meaning only
    for w in seen:
        toks = w.split(' ')
        if len(toks) == 1:
            single(w if senses(w) and (w.endswith('s') and MG.singular(w) != w) else MG.singular(w), 'seen')
            if w.endswith('s') and w not in rows and MG.singular(w) != w: single(w, 'seen')
            continue
        # a phrase: its own thing when WordNet has it and it is not just a kind of its last word ("sports car" is a car)
        full = [MG.singular(toks[-1])]
        phrase = ' '.join(toks[:-1] + full)
        if phrase in rows or phrase in over: continue
        syn, g = best_sense(phrase)
        if syn is not None:
            head = senses(MG.singular(toks[-1]))
            hyper = {a for a, _ in syn.hypernym_distances()}
            if any(h in hyper for h in head[:3]): g = None        # a kind of the head word: leave it to the shorter ending
            else: add(phrase, phrase, g, 'phrase')
        single(MG.singular(toks[-1]), 'seen ending')
    # ending words of phrases ("outcrop" in "rocky outcrop") are rows too
    table = {w: (c, g) for w, (c, g) in rows.items() if g is not None or c != w}
    # a phrase row that says what its shorter ending already says is left out, so the front words stay descriptions
    # ("ceiling light" is a light with the description "ceiling")
    for w in sorted(t for t in table if ' ' in t):
        rest = MG.Table({k: v for k, v in table.items() if k != w})
        o = rest.of(w)
        if o[1] == table[w][0] and o[2] == table[w][1] and o[3]: del table[w]
    os.makedirs(os.path.dirname(a.table), exist_ok=True)
    with open(a.table, 'w', encoding='utf-8', newline='\n') as f:
        f.write('# word<TAB>concept (empty: the word itself)<TAB>group; made by tools/mirage-groups/build_groups.py, see its README\n')
        for w in sorted(table):
            c, g = table[w]
            f.write(w + '\t' + ('' if c == w else c) + '\t' + (g or '') + '\n')
    size = os.path.getsize(a.table)

    # ---- check: what the runtime rules (the same as core/MirageGroups) make of every name Mirage produced
    T = MG.Table.load(a.table)
    nogroup = collections.Counter()
    for w, n in seen.items():
        if T.of(w)[2] is None: nogroup[w] = n
    byg = collections.defaultdict(list)
    for w in sorted(table):
        c, g = table[w]
        byg[g or '(no group)'].append((w, c))
    with open(a.review, 'w', encoding='utf-8', newline='\n') as f:
        f.write('# Mirage groups: word -> concept -> group (sorted by group). Made by build_groups.py; change words in overrides.tsv.\n')
        f.write('# %d words, %d bytes; %d distinct names Mirage produced in the repository datasets, %d without a group\n\n'
                % (len(table), size, len(seen), len(nogroup)))
        for g in GROUPS + ['(no group)']:
            if g not in byg: continue
            f.write('== %s (%d)\n' % (g, len(byg[g])))
            for w, c in byg[g]:
                f.write('%-28s -> %-22s%s\n' % (w, c, '   [%d pictures]' % seen[w] if w in seen else ''))
            f.write('\n')
        f.write('== names Mirage produced that end up without a group (by number of pictures)\n')
        for w, n in nogroup.most_common():
            o = T.of(w)
            f.write('%-34s %5d   -> concept %s\n' % (w, n, o[1]))
    print('table: %d words, %d bytes -> %s' % (len(table), size, a.table))
    print('common nouns taken: %d; names Mirage produced: %d, without a group: %d' % (len(common), len(seen), len(nogroup)))
    print('review ->', a.review)


if __name__ == '__main__':
    main()
