# What Mirage can name, and why the app groups the names itself

Research notes for the "Mirage object groups" feature (search by group, concept and object; see the README and
`tools/mirage-groups`).

## Mirage has no fixed list of objects

- Mirage (Cactus Compute's on-device vision model, 22 MB, run through `cactus_describe`) writes object names as text. The
  engine's own blog says: "Names come from the language model, so they are not restricted to a detector's fixed class
  list." Its decoder vocabulary is 8,192 tokens, so there is no list of tags to look up, and no documentation of one.
- That is why the same thing comes out as "suv", "car" or "vehicle", "tree" or "trees", "wooden table" or "table". In the
  repository's own datasets (`mirage_objects=` in `dataset/**`, `models/dataset-model-*.tsv`) the names are about 2,000 distinct
  strings, most of them seen in very few pictures (earlier models saw about 194 distinct words, most rare; words in fewer than 5
  pictures are dropped from training).
- Along with the name Mirage gives, per object, a score, a box, an entity `id`, and a free-text `description` of attributes
  (colour, state). The scene section has fields: setting, surface, lighting, weather, time of day, sky, background, style,
  location (the app stores them as `key=value`, see `MirageScene`).

## Forms (choose from your own labels): exist, tested poorly

- The same `cactus_describe` call takes a `form` key in its options JSON. A form lists fields (enum, integer or string);
  the engine returns only the `form`, with the chosen value and the probabilities of the choices, including "-" for
  "abstain". It is a separate full pass, about as costly as a describe, so using it would double the time per picture.
- Tested on 8 pictures (also noted in `tools/mirage/README.md`): a dog, a kitten and a bus all came out as "person"; a receipt
  and a screenshot came out as "document"; yes/no fields answered "no" every time; and the answers depended on the order of
  the choices. Not usable for choosing from our labels.

## Decision: group Mirage's free names in the app

The app keeps Mirage's word and adds two layers on top, from a small shipped table (about 1,700 words, 28 KB):

- **object**: as Mirage said it; **concept**: the common noun (suv -> car, trees -> tree, wooden table -> table with the
  description "wooden"); **group**: one of 26 broad groups (vehicle, person, plant, furniture, ...). Words are never merged:
  man and woman stay two objects and two concepts in the group person.
- Search indexes all three (`obj:`, `concept:`, `group:`), so "vehicle" finds suv, car and bus, "car" finds suv, "people" finds
  man and woman and "man" only man. Pictures already analysed get the layers when they are loaded: nothing is stored again.
- The learner gets `mirage_concept` and `mirage_group` features. A test on the existing datasets did not show a gain on the
  owner's labels, so the published model still leaves Mirage's objects out
  ([tools/learner-lab/MIRAGE-GROUPS.md](../tools/learner-lab/MIRAGE-GROUPS.md)).

## Options considered and left for later

- **All of WordNet (about 120,000 nouns)** instead of the few thousand most common nouns plus every name Mirage has produced:
  a much bigger table (megabytes) for names Mirage almost never says. Unknown names are written to the Algorithm Lab's log on the
  phone, so the table can grow where it matters.
- **An embedding fallback** (`cactus_embed`, place an unknown name near the nearest known word) is untested; it would need the
  engine loaded for every search build and a measured threshold.
- **Downloadable table updates** (the app fetching a newer table without a new release): only worth it once the log shows how
  many names are missing.
