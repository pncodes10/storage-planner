"""The runtime rules of core/MirageGroups.java in Python, reading the same table (app/src/main/assets/mirage/mirage_groups.tsv).

of(name) -> (object, concept, group, descriptions): the same steps as the app: lower case and letters/digits only; the whole
phrase in the table, then shorter endings ("wooden table" -> "table"), the last word made singular; what is left in front
is descriptions. A name the table does not know keeps only its own words (concept = the cleaned name, group None).
Used by build_groups.py (to check the table) and tools/learner-lab (to add the same features as the app).
"""
import os, re

DEFAULT_TABLE = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'assets', 'mirage',
                             'mirage_groups.tsv')

# --- port of core/TagLexicon (normalize, singular): keep the two in step
IRREGULAR = {}
_p = ["people", "person", "men", "man", "women", "woman", "children", "child", "feet", "foot", "teeth", "tooth", "mice", "mouse",
      "geese", "goose", "leaves", "leaf", "knives", "knife", "wolves", "wolf", "shelves", "shelf", "buses", "bus", "gases", "gas",
      "lenses", "lens", "babies", "baby", "wives", "wife", "lives", "life", "halves", "half", "sheep", "sheep", "fish", "fish"]
for _i in range(0, len(_p), 2): IRREGULAR[_p[_i]] = _p[_i + 1]
KEEP = set("news series species lens bus gas canvas iris atlas bias chassis always this his its yes plus focus campus cactus virus "
           "bonus status stadium glass class grass dress mess boss cross moss pass kiss swiss chess press success address access "
           "business princess".split())
IE = set("movies selfies cookies zombies hoodies smoothies brownies veggies birdies pies ties lies calories".split())


def normalize(s):
    if s is None: return ''
    out, gap = [], True
    for c in s.lower():
        if c.isalnum(): out.append(c); gap = False
        elif not gap: out.append(' '); gap = True
    r = ''.join(out)
    return r[:-1] if r.endswith(' ') else r


def singular(w):
    if w in IRREGULAR: return IRREGULAR[w]
    if len(w) <= 3 or w in KEEP: return w
    n = len(w)
    if w.endswith('ies'): return w[:-1] if w in IE else (w[:-3] + 'y' if n > 4 else w[:-1])
    if w.endswith(('sses', 'shes', 'ches', 'xes')): return w[:-2]
    if w.endswith(('ss', 'us', 'is')): return w
    if w.endswith('s'): return w[:-1]
    return w


class Table:
    def __init__(self, rows): self.rows = rows            # word -> (concept, group or None)

    @staticmethod
    def load(path=None):
        rows = {}
        for line in open(path or DEFAULT_TABLE, encoding='utf-8'):
            line = line.rstrip('\n')
            if not line or line.startswith('#'): continue
            p = line.split('\t')
            word = p[0]
            concept = p[1] if len(p) > 1 and p[1] else word
            group = p[2] if len(p) > 2 and p[2] else None
            rows[word] = (concept, group)
        return Table(rows)

    def _find(self, toks):
        phrase = ' '.join(toks)
        r = self.rows.get(phrase)
        if r is None and toks:
            r = self.rows.get(' '.join(toks[:-1] + [singular(toks[-1])]))
        return r

    def of(self, name):
        obj = normalize(name)
        toks = obj.split(' ') if obj else []
        for i in range(len(toks)):
            r = self._find(toks[i:])
            if r: return obj, r[0], r[1], toks[:i]
        if not toks: return obj, '', None, []
        return obj, ' '.join(toks[:-1] + [singular(toks[-1])]), None, []


def object_words(tagvalue):
    """The object names in a dataset's mirage_objects tag value ("man,palm_tree,ceiling_light"): underscores were spaces."""
    out = []
    for w in tagvalue.strip('"').split(','):
        w = w.strip('"').replace('_', ' ').strip()
        if w: out.append(w)
    return out
