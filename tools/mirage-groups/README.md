# Mirage groups: the word -> concept -> group table

Mirage names what it sees in free text, so the same thing comes as "suv", "car" or "vehicle", and "tree" or "trees". The app
keeps Mirage's word and adds two layers on top (never merging words):

| layer | example for "wooden tables" | what it is |
|---|---|---|
| object | `wooden tables` | Mirage's word as it said it |
| concept | `table` | the common noun: singular, shorter ending ("wooden" is a description, not the thing); `suv` is a `car` |
| group | `furniture` | one of 26 broad groups |

`man` and `woman` stay two objects and two concepts; both are in the group `person`.

## Files

| file | what |
|---|---|
| `build_groups.py` | desktop builder (needs `pip install nltk wordfreq` and the WordNet data) |
| `overrides.tsv` | hand decisions for ambiguous or missing words (mouse, glasses, glass, bat, plant, screen, monitor, tablet, mark, license plate, smartphone...) |
| `seen_extra.txt` | Mirage names seen in the Algorithm Lab but not in the datasets |
| `mirage_groups.py` | the app's lookup rules in Python (used by the builder to check the table, and by `tools/learner-lab`) |
| `mirage_groups_review.txt` | **for you to read**: word -> concept -> group, sorted by group, then the names Mirage produced that have no group |
| `../../app/src/main/assets/mirage/mirage_groups.tsv` | the table the app ships (`word TAB concept TAB group`; empty concept = the word itself) |

## How the table is made

1. **Words.** The 4,500 most common English nouns (WordNet lemmas ordered by the `wordfreq` package; a word counts as a noun
   when its noun senses are not much rarer than its verb/adjective ones), plus every object name Mirage produced that the
   repository holds (`mirage_objects=` in `dataset/**`, `models/dataset-model-*.tsv`, `tools/learner-lab/fake_dataset.tsv`) and
   `seen_extra.txt`.
2. **Group.** Walk the WordNet hypernyms of the word's first sense that lands in a group (rarer senses only count for
   non-person things) and take the nearest ancestor on the group list in `build_groups.py` (`SYN`); a made thing no group
   knows is `other`. Words with no physical meaning (time, idea...) get no group and are not in the table.
3. **Concept.** The word itself when it is a common noun (or Mirage said it in 20+ pictures); otherwise, for kinds of
   things (vehicle, animal, food, plant, clothing...), a common word two steps up the same group (suv -> car, sofa -> couch..).
4. **Phrases.** The whole phrase is tried in WordNet first (`license plate`, `stop sign`, `wine glass` are their own things, via
   overrides where WordNet lacks them); a phrase that is only a kind of its last word (`sports car`) is left to the shorter
   ending. A phrase row that says what its ending already says is dropped, so the front words stay descriptions.
5. **Overrides** win over all of that. Format: `word TAB concept (= itself) TAB group (- none) TAB note`. A group of `-` leaves
   the word out of the table (shapes, backgrounds, a few words that would be wrong).

The app (`core/MirageGroups.java`) and `mirage_groups.py` apply the same lookup: lower case, letters and digits only; the whole
phrase, then shorter endings; the last word made singular (`TagLexicon.singular`); what is left in front are descriptions.
A name the table does not know keeps its own words (concept = cleaned name, no group) and is written to the Algorithm Lab log
on the phone so a later table can cover it. Nothing is sent anywhere.

## Run

    pip install nltk wordfreq
    python3 -c "import nltk; nltk.download('wordnet')"     # or unpack https://raw.githubusercontent.com/nltk/nltk_data/gh-pages/packages/corpora/wordnet.zip into $NLTK_DATA/corpora
    python3 tools/mirage-groups/build_groups.py             # writes the app's table and mirage_groups_review.txt

Then read `mirage_groups_review.txt`; to change a word, add a line to `overrides.tsv` and run again. The APK audit
(`tools/audit_apk.py`) checks the table in the APK is the one in the repository.

## The groups

person, body part, animal, food, drink, plant, vehicle, clothing, accessory, electronics, appliance, kitchenware, furniture,
lighting, decor, document, sign, toy, sport, music, tool, container, building, landscape, sky, other.

(`building` also holds the parts of a room and other structures: wall, door, floor, fence. `decor` holds pictures, curtains,
rugs, cushions. `sign` holds logos, text, labels, arrows. `document` holds paper, books, receipts, cards. `other` is a made thing
no group fits.)

## Size

See the numbers in the main README section "Mirage object groups" and the top of `mirage_groups_review.txt`.
