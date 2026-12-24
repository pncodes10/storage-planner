# Plan: search pictures by tag (4.1.0, after the 4.0 redesign)

Status: planned, not started. Owner's answers so far are below; open questions are at the end.

## Owner's requirements (agreed)
- Search both ways: tag chips first (quick, and they only show tags that exist), plus typing with tag suggestions as you type.
- Search only the pictures that have been analysed. Show how many are analysed (e.g. "1,200 of 4,000 pictures analysed")
  with a button to analyse more, and a hint that analysing more gives better search.
- One shared tagging: search uses exactly the same tags as the storage review plan. Analysing from search feeds the plan
  and analysing for the plan feeds search; no separate tagging pass.

## Tags the app already has (all saved in `files/last_results.bin`, rebuilt each analysis)
- Category (15 fixed values, every sorted picture): `PhotoCategory.classify`.
- Text read in the picture (OCR): screenshots, downloads, chats, paper; most camera photos have none; ID documents never keep text.
- QR / barcode text.
- Scene (food, nature, pet, vehicle, sky, document, selfie) with a confidence share.
- Mirage objects / scene / style / people (free text, needs the 22 MB model, 20 min budget per scan; scores not kept).
- Faces: counts only, no recognition.
- Rule tags (duplicate, burst_extra, sent_copy, blurry, screenshot, favourite...): worked out on demand.

## Today's search
`OverviewScreen` -> `PicturesScreen.search` -> `Session.searchPictures`: substring match on OCR text, code and file name only;
linear scan; newest first; no Mirage/scene/category/flags; "car" matches "scarf". Its keep/delete actions bypass
`PlanStore.set`, so they don't teach the learner (existing bug).

## Design
- `core/PictureIndex`: term -> posting list, namespaced terms (`obj:dog`, `scene:pet`, `cat:receipt`, `flag:blurry`,
  `faces:2+`, `w:<ocr word>`), prefix search, built in the background after `Session.set()`, dropped on `Session.clear()`.
- `core/TagLexicon`: plurals and synonyms bridging sources (dog -> `scene:pet`, people -> faces).
- Several terms = AND; ranking by field weight x confidence + recency; filters for type, date, size, plan state.
- `SearchScreen` (from Home "done" state and Review plan header): autocomplete chips with counts, shared pinch-zoom grid,
  keep / compress / delete via `PlanStore.set` (so learning works), coverage line and "Download Mirage" / "Tag the rest".

## Steps (about 7 days)
1. TagLexicon + test (0.5 d). 2. PictureIndex + PictureQuery + tests incl. 100k-picture speed (1.5 d).
3. Index in Session, replace searchPictures (0.5 d). 4. Shared PictureGrid (0.5 d). 5. SearchScreen (2 d).
6. Entry points (0.5 d). 7. Optional: keep Mirage object scores, ResultStore v18 (1 d). 8. README, release 4.1.0.

## Related features to build on the same tags (owner: add to the list)
1. Smart albums: pictures grouped automatically by tag (receipts, screenshots, documents...) to clean up in one go.
2. Tag-based clean-up suggestions, e.g. "You have 300 screenshots, review them?".
3. Saved searches: a tag combination you use often becomes a one-tap shortcut.
4. Edit or add your own tags, which also teaches the app what you care about.

## Questions for the owner
1. Search videos and PDFs too, or pictures only?
2. "People" as face counts, or face recognition (a large new model)?
3. Should scrolling search results count as reviewed? (suggested: no)
4. "Tag the rest": a Mirage-only run, or the normal analysis?
5. Keep Mirage confidence scores in 4.1 (better ranking)?
