# Storage Planner

An Android app that scans your phone and builds a plan of what to delete, make smaller or keep. You review the plan and confirm; files you delete go to the phone's Recycle bin for 30 days. The analysis only **reads**, and nothing about your files leaves the phone: the app goes online only for the update check and the trained model (see **App updates**) and to download the Mirage model once.

## Install

1. Copy the APK of the [latest release](https://github.com/pncodes10/storage-planner/releases/latest) (`StoragePlanner-X.Y.Z.apk`) to the phone and open it. Allow "Install unknown apps" for your file manager or browser if asked. Play Protect may warn about an unknown developer; choose **Install anyway**. It installs over an older version as an update (same signing key); your Keep decisions are kept.
2. Open **Storage Planner**. Then:
   - **Grant all files access.** This is needed to read photos, videos, downloads and WhatsApp media.
   - **Grant usage access** (optional). This adds app sizes, caches, and apps you haven't opened in months. If the toggle is greyed out, go to Settings → Apps → Storage Planner → ⋮ → **Allow restricted settings**, then try again.
3. Tap **Start analysing**. With tens of thousands of photos this takes a few minutes. You can switch to other apps meanwhile (see below). On Android 13+ the app asks once whether it may show notifications; the scan runs either way.
4. **Home** then shows what your plan frees, the biggest wins, what uses space and what is inside your apps. Tap **Review plan** (see **One way in to review your plan**).
5. **Installed apps** (Home > Inside your apps > *Apps you don't use*) lists every app, biggest saving first (or longest unused), with what the plan suggests for it and why. **Keep** leaves an app out, also in later analyses; a tap opens the app's details, where you can approve the suggestion or open its Android settings (to clear its cache, archive or uninstall it).
6. **File details** show a large preview, everything known about the file, why it is flagged, what your plan does with it, and for duplicates, bursts and Sent copies **the copy that is kept**, with **Compare side by side**. *Keep this file* and *Undo my choice* change the plan.

Accessibility:
- TalkBack labels on every row, card and button.
- Headings for navigation.
- Touch targets of at least 48 dp.
- Text that follows your font-size setting.
- Risk always shown in words, not colour alone.
- All text meets the 4.5:1 contrast guideline.
- Always dark.

Requirements: Android 8.0 or later (API 26+). Archiving apps while keeping their data needs Android 15. On older versions, idle apps can only be suggested for uninstall, which needs your confirmation.

## Google Photos (debug builds only)

This screen is only in debug builds (see **Debug and release builds**); if you signed in with an earlier version, a release build lets you sign out in Settings. Home > **Google Photos** finds what to delete in your Google Photos library. Google doesn't let any app delete from
Google Photos (and since March 2025 apps can't even read a whole library), so each finding opens in Google Photos with
**Open in Google Photos** and you delete it there; a **Done** tick tracks what you have dealt with, and the list
"Delete these N in Google Photos (X MB)", with a link to each item, can be shared or saved. This screen never touches
the phone's own files.

- **Free up space on this phone** opens Google Photos' own Free up space (it removes the phone's copies of photos and
  videos already backed up; Google Photos asks first). Without Google Photos it opens the Play Store.
- **Check a Google Takeout export** (no setup, nothing sent): export Google Photos as .zip on takeout.google.com,
  download the parts to the phone and pick them (or an extracted folder). The app reads them as a stream (nothing is
  unpacked, so tens of GB are fine), matches each photo with Takeout's `.json` (its date and photos.google.com address,
  with Takeout's shortened names and moved "(1)" handled), counts album copies once, and shows **Exact copies**,
  **Similar shots**, **Blurry photos**, **Big videos** and **Screenshots** with small pictures, like the review of the
  phone's files. It runs in the background with a notification.
- **Your Google account (optional)**: after a one-time setup by whoever builds the app (a Google Cloud OAuth client;
  until then it says "Needs setup"), **Sign in with Google** shows your Google storage (used of your 15 GB or more,
  Drive vs Photos and Gmail) and **Check photos you pick**: pick photos in Google Photos, the app downloads them,
  checks them on the phone the same way, and forgets them. Requests go only to Google, only after you sign in; the
  sign-in stays on the phone and Sign out revokes it.

Setup steps, what is sent where, and how the matching works: [docs/GOOGLE-PHOTOS.md](docs/GOOGLE-PHOTOS.md).

## Search by tag (new in 4.2)

Search finds pictures by what the analysis already learned about them. Open it from **Home** (the "Search your pictures"
card, once there is a plan) or from the **search icon on Review plan**.

- **Both ways.** With the field empty you see **tag chips** with counts ("dog · 312", "receipt · 40"); only tags that exist
  are offered. Typing shows suggestions as you type ("do" offers dog, with its count). Tap a chip to pick it; several
  tags and words must all match. A word matches the start of a tag word, so "car" finds car and card, not scarf; plurals
  work (dogs, babies, boxes); "puppy" also finds dogs and the pet scene.
- **One shared tagging.** Search uses exactly the tags the analysis stores in `last_results.bin`: the picture's category,
  the words read in it (and in a QR code), the scene (food, nature, pet, vehicle, sky, document, selfie), what Mirage
  named in it, faces, the rule tags (duplicate, blurry, screenshot, favourite, sent copy, extra burst shot) and the file
  name. There is no separate tagging pass: analysing for the plan feeds search, and analysing from search feeds the plan.
  Several sources can say the same thing (the scene network's "pet", Mirage's "dog", the word "dog" in a chat); the
  best-scoring source ranks the picture.
- **Only analysed pictures.** The coverage line says "1,200 of 4,000 pictures analysed", and how many Mirage tagged when
  it matters, with **Analyse more** (the normal analysis, which skips unchanged pictures) and a hint that analysing more
  gives better search. Without the Mirage model it offers **Download Mirage (22 MB) to tag what's in your photos** (the
  same download as the Algorithm Lab's).
- **Results** are a grid with the count and size, best match first, with filters for date and size and the same pinch
  zoom as the review. **Select** a few pictures to **Keep**, **Compress** (greyed where the picture cannot be made smaller)
  or **Delete** them. These go through the same call as the Review plan, so they are saved in the plan and, after a
  clean-up, **teach the trained model**. ID documents ask for a second tap before a delete, a delete never
  takes the last copy of a picture that has copies, nothing can be changed while a clean-up makes copies or moves files, and **Undo** puts the last choice back.
- **Ranking:** field weight (Mirage object 1.0, category 0.9, words read in the picture 0.8, scene and faces 0.7, rule
  tags 0.6, file name 0.5) times the confidence (the share the scene network gave, Mirage's score for the thing), plus a
  small bonus for newer pictures. Mirage object **scores are now kept** (saved results format 18, which still reads format
  17); pictures analysed before this version rank their Mirage objects at 0.9 until they are analysed again.
- **Tags of a found picture.** Tap a found picture, then **Show tags** opens a panel at the bottom with everything known about it
  (kind, scene, what Mirage saw with scores, people, text read, plan tags and the terms search holds for it); the tags your
  search matched are highlighted, and tapping a tag adds it to the search. It sits next to Open with and Show in folder. In debug builds,
  **Open in Algorithm Lab** there opens that picture in the Lab to run the algorithms on it.
- **Mirage's scene is stored as named fields.** Mirage describes a picture's scene as fields (setting, surface, lighting, weather,
  time of day, sky, background, style). They are now saved as `key=value` pairs, so search, the tags panel and the trained model can
  tell a field name from what was seen: only the values are searchable ("night" finds night photos, "day" no longer finds them,
  and "time", "weather" or "surface" find nothing), empty values ("none", "not visible", "unknown") are skipped, and the tags
  panel lists each word once with its field. The model gets one feature per field (`mirage_scene=time_of_day:day`). Results
  saved earlier are read as they are (the old "time of day day" form is recognised), nothing needs analysing again. Training files
  exported earlier hold the old whole-scene value; the trainers still leave `mirage_scene` out until a model is tested with it.
- The search index is built on a background thread after each analysis loads (about 0.7 s for 100,000 pictures on a desktop;
  tested) and dropped when the results are thrown away.

Decisions on the open questions (kept simple for now): **pictures only** (no videos or PDFs); **"people" means face
counts** (people, group, two people; no face recognition); **scrolling search results does not count as reviewed**, only a
choice you make does; **Analyse more** runs the normal analysis (which also continues Mirage's pass), not a Mirage-only run.
Ideas that build on the same tags (smart albums, clean-up suggestions, saved searches, your own tags) are in
[docs/PLAN-tag-search.md](docs/PLAN-tag-search.md).

## Mirage object groups (new)

Mirage names things in free text, so one thing comes as "suv", "car" or "vehicle", and "tree" or "trees". The app keeps
Mirage's word and adds two layers (never merging words):

| layer | "suv" | "wooden tables" | "man" |
|---|---|---|---|
| object (as Mirage said it) | suv | wooden tables | man |
| concept (the common noun) | car | table (description "wooden") | man |
| group (26 broad groups) | vehicle | furniture | person |

- **Search** indexes `obj:`, `concept:` and `group:` terms: "vehicle" finds suv, car and bus; "car" finds the suv too;
  "people" or "person" finds man and woman; "man" finds only man; "suv" only the suv. A group is as sure as its best object
  (Mirage's score), and an exact word ranks above its group. Pictures analysed before get the layers when they are loaded; no
  new analysis, nothing new stored.
- **Tags panel** ("Show tags"): under "Seen by Mirage" each object as said (with its score), then its concept only when that is
  another word ("car · same as suv"), then its groups; the search terms list does not repeat a concept that equals the object.
- **The table** is `app/src/main/assets/mirage/mirage_groups.tsv` (1,730 words, 28,237 bytes, 8.6 KB compressed), made on a
  desktop by `tools/mirage-groups/build_groups.py` from the ~4,500 most common English nouns (WordNet and `wordfreq`) plus
  every object name Mirage produced in the repository's datasets, with hand decisions in `overrides.tsv` (mouse, glasses,
  glass, bat, plant, screen, monitor, tablet, mark, license plate, ...). Read `tools/mirage-groups/mirage_groups_review.txt`
  (word -> concept -> group, sorted by group, and the names left without a group) and change words in `overrides.tsv`.
- **Unknown names** keep their own words (no group) and are written to the Algorithm Lab log ("Mirage names without a group"),
  nothing is sent anywhere.
- **Groups:** person, body part, animal, food, drink, plant, vehicle, clothing, accessory, electronics, appliance, kitchenware,
  furniture, lighting, decor, document, sign, toy, sport, music, tool, container, building, landscape, sky, other.
- **Training:** the trained model gets `mirage_concept` and `mirage_group` features. On the existing datasets they did not beat the
  published model (70.6% on the owner's 333 labels; with groups 69.7%, with groups and concepts 70.6%), so they stay left out
  of the published model and the phone's trainer: [tools/learner-lab/MIRAGE-GROUPS.md](tools/learner-lab/MIRAGE-GROUPS.md).
- Background, what Mirage can and cannot name, and the options left for later: [docs/MIRAGE-TAGS-RESEARCH.md](docs/MIRAGE-TAGS-RESEARCH.md).

## Hidden space and space inside apps (new in 3.1)

- **More hidden junk is found** and offered in *Leftovers and old backups*: recycle bins of Samsung, Oppo/OnePlus and
  Xiaomi file managers and galleries, a computer's trash (`.Trash-1000`), files a computer leaves when copying
  (`.DS_Store`, `Thumbs.db`, `desktop.ini`, `._*`, `__MACOSX`), log files and crash reports, downloaded system updates
  (`ota/`, `fota/`, `update.zip`), hidden `.cache` / `.tmp` / `.temp` folders (video editors and others), `LOST.DIR`
  fragments and copies made by phone-transfer tools (`SmartSwitch`, `MIUI/backup`, `Huawei/Backup`). The last two are
  *Your call*: look before removing.
- **Inside your apps** (Home): *Clear all app caches* opens Android's own screen that clears every app's cache at
  once (Android 11+, you confirm in Android's dialog). *Downloads in video and music apps* lists YouTube, Netflix,
  Prime Video, Hotstar, Spotify and similar apps holding more than 500 MB of data, which is almost all offline
  downloads; Android lets only each app delete them, so a tap opens the app (or its Android settings).

## One way in to review your plan (new in 4.0)

All reviewing happens in one flow: **Home, then Review plan, then a file type, then a section, then the pictures.** The
design is in `docs/REDESIGN-4.0.md` (mockups: `docs/review-flow-mockup.html`, `docs/copies-cards-mockup.html`).

- **Home** has three states. Idle: your storage, a Start analysing card, what the analysis looks for, what you freed so
  far and a tip. Running: progress with Pause and Stop, what is found so far, and a Review plan button (see **Reviewing
  while the analysis runs**). Done: the plan card (the big number is what is suggested; a small line says how much is reviewed
  and what that frees), Resume when the analysis is paused, the biggest wins (each opens its section), what uses space, space
  inside your apps and what you freed so far.
- **Review plan**: what the plan frees split into delete / compress / keep, "Reviewed X of Y" with a bar, Continue
  reviewing (opens the first type and section not fully reviewed), a card per file type with a tick once reviewed, and
  Finalize and clean up. A type card leads with the planned figures ("4 to delete, 12 MB"), then the type's total size
  ("65 MB of music in all"), then what you reviewed in it. Installed apps have their own "Reviewed X of Y".
- **"Frees" always means what you reviewed**: on a section, a group, a type and the biggest wins. Deletes and files made
  smaller are counted together there and listed apart (the second is an estimate). Only the big number is what is suggested.
- **Type screen**: its counts and progress, then one card per section (exact copies, shots of the same moment, sent copies,
  blurry and accidental, memes and forwards, old screenshots and tickets, make smaller, ...), each with a tick when all its
  planned files are reviewed. "Everything else, kept" lists the files nothing is planned for.
- **Section screen**: Grid or Cards. In the grid, pinch (or the - and + buttons) to zoom between small, medium and large
  tiles; copies stay together in a group with the best copy (star) first and a tick per group once seen; tap switches a file
  between the suggestion and keep; long-press opens Keep / Compress / Delete. A tile counts as reviewed, and its size strip
  turns green, once you scrolled it above the centre of the screen after a quarter of a second in view (at least half of it,
  not while the list flies past; one you looked at still counts when a flick carries it off the top). Opening a section marks
  nothing, and neither does the app when it builds the list again: only your scrolling after that. The tiles at the end of a
  list can't pass the centre: they count when they were wholly on screen for two seconds with the list still. A section too
  short to scroll is at its end as soon as it opens, and so is one you left at its end (`core/Dwell`, `app/DwellWatch`).
  "Mark the rest of this section reviewed" does the whole section at once. Installed apps work the same way.
- **A section opens where you left it** (`core/Place`, `app/Places`): the grid at the same file, the cards at the same card,
  also after the app was closed, without a time limit. When the file is gone, at the next one in the order; under another
  order, at the top. "Start over" forgets the places. Installed apps do it too.
- **Cards** (new in 4.6, `app/CardDeck`, `app/SwipeCard`): one file or one group of copies at a time, with the reason on the
  card. The card follows your finger and shows a word for what letting go will do; it counts from a quarter of its width or on a
  flick, else it springs back (`core/Swipe`). **One file:** left deletes, right keeps, up makes smaller (photos and videos with a
  smaller option; any other card springs back and says why). **Copies:** the best copy is big with a star, the others are in a
  strip below; a tap on a copy switches it between keep and delete at once (one always stays), right keeps them all, left goes
  with the card as it stands. **Undo** steps back, choices and marks included. The buttons under the card do the same as the
  swipes, a long press (or More) opens Keep / Compress / Delete, and *Why?* shows everything behind the suggestion
  (`core/Explain`). A card counts as reviewed for what it shows after a quarter of a second; the one the section opens on
  also waits for your first touch.
  The picture takes the height that is left, and what the card does and its links stay in sight above the buttons. With very
  large letters the rest of the card scrolls; a swipe that starts on one file's picture is always a swipe.
- **Order** (4.6): every section starts with the biggest saving, copies by what their whole group frees. *Sort* also offers
  newest first, oldest first and, where files are deleted, most sure first, with a heading per group. The choice is kept for
  every section. Installed apps sort by saving, longest unused or last used; the types and the biggest wins by what they free
  (`core/SortOrder`). The order goes by the suggestion, not by your choice, so nothing moves away under your finger.
- **Compare**: each group of pictures has a **Compare** button, on its heading in the grid and on its card (see **Choose which copies to
  delete**).
- **Planned files** are those the plan deletes or compresses plus the ones it suggested acting on that you moved to keep;
  "Reviewed X of Y" counts over them. A file is reviewed when you looked at it or decided on it (`core/ReviewMarks`,
  `files/marks.tsv`), and **only for what was shown**: the mark holds the action, for a delete also the pile, and the file's
  size and date. When any of them changes, the file needs a new look. So the marks stay over a new analysis, and go
  only with *Start over* or when a clean-up is done with the file. An app is reviewed when you saw it in the Installed apps
  list or decided on it.
- **After the update from 4.6.1** its marks are taken over once: for files made smaller and files you chose to keep. They said
  nothing about the action, so none counts for a delete; a note says how many files need a new look. Your choices stay, and
  the old mark files (`seen.txt`, `reviewed.txt`) are left as they are.
- **Reviewing while the analysis runs:** Review plan opens on a fixed copy of what is found so far, and the analysis goes on
  (`AnalysisRunner.showSoFar`). *Show newest results* makes a new copy; marks and choices carry over. Finalizing waits until
  the analysis is done or paused. When it ends, you stay where you are and the plan holds everything.
- **Standard action icons everywhere**: keep is a blue tick, compress a purple arrow, delete an orange bin
  (`Ui.actionIcon`, `Ui.actionInk`, `Ui.actionChip`, `Ui.actionBadgeText`, `ActionBadge`).
- The pure counting (planned files, progress, sections, groups, "delete the others") is `core/ReviewPlan.java`, tested by
  `jvmtest/.../ReviewPlanTest.java`. Plan logic (`FinalPlan`, rules, the trained model, the guard) is unchanged.
- Settings (rules, analysis, the trained model, app updates) and Train the model are reached from Home; *See all*
  under What's using space opens Review plan. Debug builds add Google Photos and the Algorithm Lab.
- This is the only plan. The older one, which aimed at a storage target and had its own screens (overview, swipe deck, picture
  browser and others), was removed in 4.6; a screen of it that Android restores after the update opens Review plan
  (`core/Screens`). Choices made there still count.

## Your plan: every file, by type and action (new in 1.12)

How the plan is made (the screens are described above):

- Every file starts with what the rules suggest (delete before compress before keep); your choices win and are kept
  between sessions (`files/finalplan.tsv`). Earlier decisions from the old review screens (kept, approved) count as choices.
- **Finalize and clean up** covers only the files you reviewed; the rest of the plan stays open. Those files then leave the
  plan and are in History: deleted, made smaller, or kept. A kept file, and one that can never be made smaller, is not
  suggested again (`core/Settled`, `files/settled.tsv`) unless the file changes or you choose **Suggest it again**: long-press
  it under *Everything else, kept*, or tap **In your plan** in the viewer or in History. What you said no to, and what the last
  check held back, stays in the plan. **Start over** puts every file back to its suggestion, those of earlier clean-ups too, and forgets the dates for *Delete later*.
- **Which files** (`app/ActingScreen`): a tap on what is deleted or made smaller on *Clean up* lists exactly those files, by type
  and the biggest saving first, photos and videos as pictures. The numbers, the list and the clean-up use the same files
  (`ReviewPlan.Finalization`), and *Clean up now* looks once more: when the plan has changed it shows the new numbers and starts
  nothing. A tap opens a file; **Keep** takes it out of the clean-up, with Undo. Looking marks nothing and starts nothing. The
  question before the Recycle bin has the same lists, and one of the files that stay, with the reason.
- **Clean up** asks once before anything moves, for all files together, after the smaller copies are made. Files to delete
  move to the phone's Recycle bin (Android's trash, Android 11+), where they stay 30 days and can be put back; files to make smaller get a checked copy first and the original goes to the bin. Home shows its three steps
  (smaller copies, your answer, Recycle bin) and what each has done, also after the app was closed; then nothing goes on before you say so. Details:
  [docs/CLEANUP.md](docs/CLEANUP.md).

**The trained model (one model since 4.6).** One model says whether you would delete a picture, from the picture's tags
(`core/TasteModel`, logistic regression in plain Java). It replaces the two things that learned from you before: the on-phone
learner of 3.2 and the trained model of 3.5 to 3.13.

- **What it does to your plan.** Your own choice comes first, then the model where it is more than 90% sure (`TasteModel.SURE`),
  then the rules. In a release build it can only take a delete *out* of the plan (the file is made smaller where that is
  possible, else kept), shown as *suggested by the trained model*. It never adds a delete, never spares an extra copy whose
  original stays (exact duplicates, extra burst shots, sent copies), only answers for the places it was trained on, and never
  touches what you chose (`core/ModelLimits`, fixed in the code). A debug build can switch these limits off one by one in
  Settings > Developer. A delete of its own then needs more than 95, 90 or 85% (*Soft*, *Mild*, *Aggressive*, soft until you choose);
  sparing a file and the daily suggestion ask for more than 90% at every strength, and people, favourites and ID documents
  stay out of its reach. Its answers are delete, compress and extra compress ("small is enough"): your *keep* counts as
  compress, so it does not tell "leave it" from "make it smaller", and leaves that to the rules.
- **The base model** is trained on a computer (`tools/learner-lab/train_dataset_model.py`) and published as a GitHub
  pre-release `model-N` (`.github/workflows/model-release.yml`, started by hand, from `models/taste-model.tsv`). The app looks for
  a newer one when it starts and from Settings > Trained model, checks its `.sha256` and its own check answers, and keeps it in
  `files/model-base.tsv`. Pre-releases are never offered as app updates. Model 5 is right about delete or not on 71.2% of the
  owner's 333 test labels (model 4: 70.9%, the rules: 45%): [DATASET-MODEL-5.md](tools/learner-lab/DATASET-MODEL-5.md). Its file is
  format 4, 10 KB of weights and nothing else; formats 1 to 3 are refused, and versions before 4.6 refuse format 4 and keep theirs.
- **It learns from your choices, on the phone.** After a clean-up, every file it carried out counts as your decision, changed
  or not; so do pictures under *Everything else* you looked at and left, but at most as many as the clean-up's own, picked at
  random. Every one of these pictures becomes a row, and so does every *Train the model* label. All rows are in one file,
  `files/dataset.tsv` (`core/Dataset`), one per picture, with the picture's tags, what the rules suggested, what you really chose,
  and whether you decided on purpose (`you`: a swipe or a button on a card, a tap or a long press on a tile, Keep, a notification's
  answer; `label`) or only scrolled past or marked a whole section (`seen`; `ReviewMarks.decide` and `mark`). The same answer
  for the same picture again is no new row, and scrolling past never replaces an answer given on purpose. Nothing leaves the phone.
- **Which rows it learns from** is one setting, `Dataset.learns`: `UNSURE` (as shipped: the model had no answer, was not more than
  90% sure, or was wrong), `PURPOSE` (only what you decided on purpose, whether the model knew it or not) or `ALL`. The rest is
  recorded and stays `aside`. The words in Settings follow the setting. In a file from before 4.7 a picture that agrees with the
  rule counts as only seen, because nobody can tell any more. Changing the setting later is safe for what you decided on purpose:
  what `UNSURE` left aside is new when the file is read under `PURPOSE` or `ALL`.
- **When it trains** (`core/TasteTrainer`): at 200 new rows. A random fifth is held back; a new model starts from the base's
  weights, learns from the other new rows and everything learned before, every row counting the same, and is compared with
  the model in use on the held-back rows. More of them right: it is used (`files/model-phone.tsv`). If not, the rows wait, and at
  400 the new model is used whatever it scores. A new base starts again from its own weights with your rows, and as good as the
  model in use is good enough. A place the base does not know joins at 30 rows. From 50 new rows you can start a round yourself
  (*Train it now*), once before the round at 200 and not on the way from there to 400: every look at a few held-back rows can be won by chance (when
  nothing can be better: 26.7% at 200 alone, 37.5% with one at 50 before it, 61% with 50, 100, 150 and 200).
  "Delete" means more likely a delete than everything else together (`Says.delete`), here, in the plan and in the
  trainer on the computer. Its settings are constants, chosen on a computer (`jvmtest/.../PhoneTrainingLab`): `PULL` 0.2 (how strongly it is held near the
  base's weights), `EPOCHS` 30, `RATE` 0.005, `MIN_COUNT` 5.
- **Settings > Trained model:** *Use it in my plan*, *Learn from my choices*, what is in use, how many new choices there are until it
  trains again, *Train it now*, how the last training went, *Check for a new model*, *Forget what it learned*. The screen says it in plain words;
  version, test numbers and how it learns are behind the info icons (`TrainedModel.inUse`, `details`, `numbers`; the sentence on the
  last training is `TasteTrainer.words`). Debug builds, under Developer: the limits, how often "over 90% sure" was right on what you cleaned up (`core/SureCount`, counted anew for
  each model), *Train now* (from 10 new choices), *Export my choices (CSV)*, and *Load a model file*. The export has IDs, sizes, choices
  and tags with fixed values only (numbers in ranges, yes/no, the app's own lists): no file names, nothing Mirage named, no app
  names, no rule names. What *Train now* and *Export* came to stays under their buttons until the app is closed.
- **Updating from 4.6.1:** what was kept of your choices (`decisions.tsv`, `learner.tsv`, the *Train the model* labels) is made
  into the one file once (`core/OldChoices`); the old files stay as they are. Until a base in format 4 is there, the plan
  follows the rules. With 200 rows or more, the first base is trained with them at once.
- `TasteModelTest`, `TasteTrainerTest`, `DatasetTest`, `OneCategoryTest` and `FinalPlanTest` check all this. To test the model on
  single pictures: Algorithm Lab > pick pictures > *Trained model: keep, compress or delete?*.

**Faces the scan is not sure of, and faces cut off (new in 3.7).** The scan looks for faces on a small copy (512 px). There a shirt collar and a price label can score 0.72 as a "face", just over the bar (0.70), which made a price-tag photo a photo of people with "someone has eyes closed", and kept the trained model from deleting it. Now a face scoring below 0.80 counts only if the bigger copy (1024 px, the detector's own size with its closer look) finds it too; only pictures with such a face pay for the second look. And when Mirage looked and named nobody, a picture whose only faces are such unsure ones has no faces. Clear faces always count. New tag *A face is cut off by the edge* (`face_cut_off`): a face whose box reaches past the frame. The trained model learns from it once pictures are labelled again (*Train the model*, then a new model); among near-identical shots, a shot with someone cut off loses 1.5 points per face. Pictures are measured again once after the update (sorting version 7); what Mirage saw is kept.

**Extra compress in Train the model (new in 3.10).** The labelling screen has four answers in two rows: **Keep**, **Compress**, **Extra compress** and **Delete**. *Extra compress* means "keep it, but small is enough" (about 480p: a 5 MB picture becomes about 200 KB), the same label as the Drive datasets (`dataset/`). It is a training label only: the CSV writes it as `extra_compress`, and nothing in your plan changes. Labels given before the update are kept.

**Train the model (new in 3.4).** A *Train the model* row on the start screen opens a labelling screen: 1,000 of your pictures, the newest from each place (camera, screenshots, downloads, WhatsApp received and sent, Pictures; the same number from each, and what a place lacks goes to the others), shown one at a time with Keep, Compress and Delete. Each answer teaches the trained model on this phone. Meanwhile the normal analysis runs on those pictures in the background (it never touches your plan or saved results; pictures already analysed are reused), and the circle at the top counts the pictures analysed. *Download CSV* (debug builds) saves `Download/StoragePlanner/training-<time>.csv` with one line per picture that is both labelled and analysed: a short id made from the path (no file names), place, file type, size, your label, the rules' action and reason, and the tags with fixed values (`id=value`). Labelled pictures still waiting for the analysis are left out until they are done. The set, your labels and the analysis are kept in the app's storage, so it carries on after a restart. While it analyses, the main analysis waits (and the other way round).

**Settings** (⚙ on Home): your rules, the analysis (how many pictures, measuring compression), PDFs, the trained
model, notifications, app updates and about. Pictures are always sorted into categories and their text read. A PDF of 10 MB or more counts as
large.

**Info icons (new in 4.6).** How something works, exceptions and technical details are behind a small (i) next to a title, a switch or
a rule (`Ui.info`): a tap opens a popup. What stays on the screen: anything about deleting or what can't be undone, questions and
their answers, states and problems, and in one line what a control does. A built-in rule shows its numbers, and all of its
conditions behind its icon; a screen reader still reads them with the rule.

### Debug and release builds

Developer tools are in debug builds only: the Algorithm Lab and its labs, Google Photos, test mode and loading a model file. One
constant decides, `BuildConfig.DEV_TOOLS`, read through `app/Dev.java`: it is false unless a build asks for it (Gradle's debug
build type; `DEV_TOOLS=true tools/build_offline.sh`). In a release build nothing leads to them, whatever an earlier version
saved. The Build APK workflow makes both APKs, and `tools/audit_apk.py` reads the constant from the finished APK: a release
must have it off, so a debug build cannot be published. Both have the same app ID and key, so one installs over the other and
keeps its data.

In a debug build, Settings > **Developer** has:

- **Developer mode**: shows the Algorithm Lab on Home (on unless you switch it off).
- **Model and rules** (`app/ModelRulesScreen`, `core/Disagree`): the pictures where the trained model and the rules disagree about
  deleting, both ways and grouped by what comes of it, the ones the model would delete at the chosen strength, and the strength
  itself. A tap shows what each side says. Looking changes nothing; the strength changes the plan only while *Never add a
  delete* is off. Numbers per strength: [DATASET-MODEL-5.md](tools/learner-lab/DATASET-MODEL-5.md).
- **Test mode** (`app/TestMode`): restarts the app on the folder `StoragePlannerTest` at the top of the phone's storage, as if
  that were the whole phone, with its own plan, choices, history, rules and settings (`files/testmode/` and preferences named
  `test_*`). A clean-up refuses any file outside the folder, clearing all app caches is off, and a strip on every screen says
  that test mode is on. Turning it off brings back the real data, which was not touched. The app switches only when nothing is
  running and everything is saved. **Make test files** writes a small invented set (copies, a burst, blank, dark and blurry
  pictures, a broken one, a payment stand, screenshots, an old document, empty files, installers...); **Make many test files** adds
  500 photos (200 and their copies), for an analysis long enough to pause and review meanwhile; **Make files for rule advice** adds old
  downloads and received pictures to change a rule's suggestions with; **Make files for a long clean-up** adds scanned papers whose
  smaller copies take a few seconds each, and old downloads; **Change a test file** and **Remove a kept copy** do what another
  app might between the review and the clean-up, to test the last check; **End the app during the next copy** and **End the app after the first moved files** close it in the
  middle of a clean-up, once; **Show the biggest file now**, **Make two bad shots from today**, **Look at new photos now** and
  **Make delete-later files due** run the daily notifications without waiting; **Clear test data** forgets test mode's data, not the files. The
  normal analysis skips the folder in every build.
- **Load a model file**: tries a trained model before it is published. The published model stays next to it, and *Remove the
  loaded model* goes back to it.

`FinalPlanTest` checks the suggestions, choices, earlier decisions, compress only where possible, tabs, groups, totals,
saving the choices and the card's analysis (`core/Explain`).

## One suggestion a day, a reminder to resume, and delete later (new in 4.6)
The suggestions and *Delete later* need Android 11 and newer (the phone's Recycle bin); the reminder works on every version.

**The daily notification** is on until you switch it off; Home explains it on a card first, and none comes before that card
was really on the screen. At 8 PM, or the time you set in Settings > Notifications:
- **The biggest file your plan would delete**, from 10 MB: one a rule suggests and the trained model does not spare, not one
  only you picked, reviewed or not. The same file may come again the next day until you answer. It doesn't wait for a finished
  analysis: paused or running, it is the biggest of the files analysed so far, and says how many are left. The card on Home
  comes as soon as there is such a file.
- **New blurry or blank photos**, on days when there are some: camera photos since the last look, at most two days back and 80
  of them (not screenshots: no rule calls one blurry or blank). The ones the last analysis doesn't have are looked at then, on the phone, with the same checks.
  Not in battery saver, below 15%, or without the Mirage model.

**A paused analysis** gets a reminder at the same time, once a day: how many files are left, and *Resume*. Paused also means that
Android or a restart ended it. None in the first hour after a pause, while an analysis runs, or when nothing is left. *Resume*
starts the analysis from the notification (`AnalysisService.ACTION_RESUME`); where Android doesn't allow that, because the app's
battery use is restricted or its access to files is gone, it opens the app and resumes there. Its own switch in Settings.

When several come on one day only the first makes a sound, and Android shows them as one group.

*Delete* opens the app, which asks before anything moves ([docs/CLEANUP.md](docs/CLEANUP.md)); while an analysis runs it offers to pause it first. *Keep* means it is never
suggested again. Both count as your decision, for History and for the trained model.

**What never comes in one** (`core/Notices.refuse`): people, favourites, ID documents and important papers, not even a copy of
one that stays; and any file whose checks for those haven't run. Not known means no. Favourites are read again from the
gallery at that moment. The file must be on the phone as it was analysed, and a copy must leave a copy.

**Delete later:** long-press a file (or the link on its card): 1 day, 1 week, 1 month, 6 months, 1 year, or a date. Until then
a clean-up leaves the file alone and the plan doesn't count what it frees. On the day a notification asks, once; nothing is
deleted by itself. Review plan > *Delete later* lists them, also the ones you didn't answer. A date is not a decision yet: nothing
is learned from it. A choice made meanwhile, and *Start over*, take its place.

How it works: one job a day (`app/DailyJob`), which sets the next one when it starts and is kept over a restart. No exact alarm, so
it can be some minutes late; up to three hours late it still comes, after that the day is skipped. Changed clocks, time zones and
daylight saving are handled in `core/DailyTime`. `app/DailyCheck` is what it does, `app/NoticeStore` the settings and the
notifications, `app/NoticeTap` what a tap does, `app/NewShots` the look at new pictures. Tests: `DailyTimeTest`, `NoticesTest`,
`LaterTest`. In test mode, Settings > Developer has a button for each.

## View files in the app

Tap any file's preview, or the **View** button on its details page, to open the in-app viewer:

| File type | What you get |
|---|---|
| Photos | Full-screen view. Pinch, drag and double-tap to zoom. TalkBack users get Zoom in / Zoom out / Fit to screen actions. |
| Video | Player with the standard controls. |
| Audio and voice notes | Player with play/pause, a seek bar, title, artist and album art. |
| PDFs | Every page, scrollable. |
| Text files | Contents shown as text (`.txt`, `.log`, `.csv`, `.json` and so on). |

Every viewer and details page also has three buttons:
- **Open with…:** every app on the phone that can open that file.
- **Show in folder:** opens your file manager at the file's folder. If no file manager supports this, the folder path is copied instead.
- **Share.**

Playback stops when you leave the viewer or switch apps, and resumes where it was.

## Tools (for the action taker)

The plan only **decides** what to do. A later phase, the **action taker**, will carry the plan out using
**tools**: code that changes files. The tools live in their own folder,
`app/src/main/java/com/storageplanner/tools/`. The planner never calls them.

The first tools compress images, and they are tested on a Galaxy S23 FE:
- **Photos and chat images** become HEIC or WebP, whichever passes the study's "looks identical" check
  (SSIM ≥ 0.98, PSNR ≥ 38 dB, no colour shift) and is smallest. EXIF is kept.
- **Screenshots** become pixel-identical lossless WebP.

Today only the Algorithm Lab uses them (**Compress (test copy)**, see below), and it never touches originals.

**Read [`app/src/main/java/com/storageplanner/tools/README.md`](app/src/main/java/com/storageplanner/tools/README.md)
before using or changing a tool.** It covers how to call them, what the caller must do (for example, removing
originals only through Android's trash with the user's confirmation), how they work, and the lessons from
testing on a phone.

Video compression: the research, desktop measurements and the five quality levels are in
[`docs/video-compression-research.md`](docs/video-compression-research.md) (benchmark script: `tools/video_bench.py`).
Zip archives: `ZipCompressor` puts any files into one checked `.zip` at four levels (see the
[tools README](app/src/main/java/com/storageplanner/tools/README.md#zip-archives-zipcompressor)).

## Choose which copies to delete

Exact duplicates, near-identical shots of the same moment and WhatsApp Sent copies of camera photos are shown together in the
Review plan, best copy (★) first. **Compare** on a group's heading, or **Compare side by side and choose** on a file's details,
opens the full-screen compare. The copies your plan deletes are ticked; tick or untick any of them. **Apply** puts the ticks
into the plan: ticked copies are deleted, the others kept (one that is made smaller stays so), and the copies count as
reviewed. At least one copy always stays (`core/CopyChoice`, `CopyChoiceTest`). Nothing is deleted until you confirm the
clean-up.

- **Two at a time.** Two copies are shown side by side or stacked, each with its tick box, badge, findings and caption.
- **Face markers.** Faces are outlined: green for **Eyes open**, red for **Eyes closed**.
- **Zoom together.** Pinch, drag or double-tap one photo and the other follows to the same spot.
- **Groups of three or more.** A strip of all copies appears below. Tap one to compare it on the right, long-press to put it on the left, and tick it right there.
- **Why the ★ one is suggested.** Compared with the other photo shown, for example "Eyes open, Face sharper".

## How the better photo is picked (new in 1.5)

For near-identical shots, every photo in the group is checked on the phone during the analysis
("Comparing similar photos"):

| Check | How |
|---|---|
| **Faces** | YuNet (OpenCV Zoo, MIT licence), a small face-detection network built into the app and run on the phone in plain Java (since 1.8; before that Android's `android.media.FaceDetector`). It finds faces down to about 10 px, tilted or partly turned, and gives the position of each eye. A face counts when its score is at least 0.7; faces much smaller than the main one (bystanders) are not counted. |
| **Eyes open or closed** | A small neural network built into the app looks at each eye. It was trained on real faces: Closed Eyes In The Wild for closed eyes, plus aligned open-eye faces. On 716 faces it never saw, it is right 98.5% of the time when it looks at each eye where the detector found it (97% from the old detector's eye midpoint). It is still 98% right when the eye positions are off by 6%, and 91% when they are off by 12%. |
| **Faces visible** | A shot where someone turned away has fewer faces. Each missing face counts like a blink. |
| **Smiling** | A small network looks at each mouth (see "What a photo shows" below). |
| **Looking at the camera** | The head is turned to the camera: the nose sits between the eyes, not off to one side, and the head is not tipped far up or down. |
| **Focus** | Sharpness of the faces, then of the whole photo. It is measured so that a brighter or darker copy of the same photo doesn't look "sharper". |
| **Lighting** | Blown-out highlights cost the most because they can't be recovered. Then crushed shadows, a photo that is far too dark or too bright, and a face that is too dark or washed out. |

**Ranking.** Each person blinking or missing costs 3 points. Focus is worth up to 1.5 and light up to 1, so a
blink outweighs any focus or light difference between near-identical shots. Each smiling face adds up to 0.75 and each
face turned to the camera 0.5: a smile can outweigh a small focus or light difference, never a blink. The reason is shown on
the card, for example "Near-duplicate of a better shot, IMG_2.jpg: eyes open, face sharper".

**Tests on real photos and real faces** (`PhotoQualityTest`):

| Test | Result |
|---|---|
| Original vs. its blurred copy | 52 of 52 |
| Original vs. its over-exposed copy | 32 of 34 |
| Original vs. its under-exposed copy | 34 of 34 |
| Same scene with 1–3 real people, one blinking in one shot: open-eyes shot kept | 96% |
| Same, when the blinking shot is the sharper one | 93% |
| Three shots (0, 1 or 2 people blinking): best shot kept | 84 of 86 |
| End to end (scan, plan and reason) on a virtual phone with 30 such bursts, faces found by the real detector | 28 bursts found; the right shot kept in 27 |

Photos analysed by version 1.4 or earlier keep working. Their shots are ranked by sharpness until you tap
**Analyse** again.

Not judged: where the eyes look when the head is straight (a sideways glance), and composition between the shots
(the aesthetic score below is per photo and is not used to pick the best shot). Near-identical shots measured before
smiles were added are compared again at the next Analyse.

## Your pictures: categories, search and clean-up (new in 1.6)

Every picture gets a category, which the rules use and [Search by tag](#search-by-tag-new-in-42) finds (try a shop name,
"pnr", "invoice" or "dog").

| Category | How it is recognised | Suggested for deletion? |
|---|---|---|
| People | The face detector (YuNet, on the phone); 31 of 31 test photos with people | No |
| Photos without faces | Camera photos with no faces and no text | No |
| QR codes & barcodes | The code is decoded (ZXing). The card says what it is for: "UPI payment code for …", "Wi-Fi network …", "Link to …" | No |
| Receipts | Text: totals, cash, change, GST lines, many prices; a tall, narrow shape | No (browse and search) |
| Bills & invoices | Text: invoice, bill to, due date, GSTIN, amount due; a page shape | No (browse and search) |
| Documents & text | Mostly text (pages, notes, printouts), or a photo of a handwritten or printed page that is recognised by its look alone (see below) | No |
| Payment screenshots | Text: paid to, UPI transaction ID, Google Pay / PhonePe / Paytm … | Yes, if older than 3 months |
| One-time codes | Text: OTP, verification code, "do not share", plus a 4–8 digit code | Yes, if older than 1 day |
| Tickets & passes | Text: PNR, train no., boarding pass, gate, seat, booking ID; for shows and events also M-Ticket, ticket(s), venue, date & time, "booking is confirmed" (any 3 of these words); the travel or show date is read | Yes, once the date has passed by a week (or 6 months after saving if no date is found) |
| Chat screenshots | Screenshot with chat layout and many timestamps | No |
| Greetings & forwards | A greeting ("Good morning", "Happy Diwali" …) read on an image received in a chat | Yes, if older than a week |
| Accidental shots | Almost completely dark, featureless, or shaken so badly that nothing is sharp (a small sharp subject on a blurred background does not count as shaken) | Yes, once Mirage has looked and sees nothing in it |
| ID documents (sensitive) | Text: Government of India (also "Government of" with the country cut off), Aadhaar, PAN, passport, licence, VID; Aadhaar and PAN number patterns; the gender written after its Indian-language word ("पुरुष / MALE"). A card held up in a photo is read when it has a face on it (see below) | **Never.** Other suggestions are removed too; only an identical extra copy may go |
| Graphics & images | Flat, drawn or designed images (memes, posters, cartoons) that are not screenshots or camera photos; with Mirage also comics and captioned collages | Yes (new), if received in a chat or saved in Download or Pictures more than a week ago: "Old meme or forward". Never camera photos, screenshots or what you sent |
| Other screenshots | Everything else from screenshots | No |

**Browsing.**
- Tap a category for a photo grid (newest first). It has an age filter: any, older than a month, three months or a year.
- Tap a picture to view it. Tap **Select** (or long-press a picture) to pick several, then:
  - **Approve deletion** adds them to your plan as "Approved by you";
  - **Keep** leaves them out of every plan;
  - **Undo** reverses either.
- ID documents need a second tap before they can be approved.
- Each picture's details page shows its category, any code, any date found, and the text that was read.

**Tags on every file.** A file's details page now also has a **Tags** section: a plain list of facts about the
file, such as where it came from (camera photo, screenshot, chat image received or sent, download, ...), its kind,
size, age (days since it was last *modified*; Android does not say when you last opened it), picture size, category,
whether text was read, faces, faces with eyes open, whether it has a QR code or barcode, and, for pictures, brightness, how dark, how much glare, how
colourful, how much of it is flat graphics, how much is paper (judged against the picture's own light), how much is
ink (pen or print on that paper), whether it looks like a page of paper, and how much text. Yes/no facts (exact duplicate, extra shot of a
burst, best shot of a burst, sent copy of a camera photo, installer of an app that is already installed, ID document,
someone has eyes closed, and so on) are listed only when they are true. Anything that was not measured is left out,
never shown as zero: for example faces are not looked for in screenshots. **Blur** (0 to 100, higher is blurrier) is
compared with your own camera photos, so it needs at least ten of them; it is not a measure against other people's
photos. Nothing the planner decides has changed: tags only show what it knows. They prepare the ground for rules you
will be able to write yourself later ("chat image, greeting, older than 3 days, no faces: delete"). The picture
measurements are saved with the results (results format 5); results saved by older versions still open, and the
tags that need them appear after the next scan. `paper_share` changed meaning in this step: it is now the share of
the picture that is plain, colourless and as bright as the picture's own white (so a page in dim light counts), not
the share above a fixed brightness. `ink_share` and the yes/no `looks_like_page` are new; none of the built-in rules uses them. The Algorithm Lab's **Picture category** run prints the same tags.

As everywhere else, the app deletes nothing itself.

**How it runs.** Everything happens on the phone, during **Analyse**:
1. **Sorting pictures.** Every picture is measured:
   - rows of character-shaped marks (text);
   - bright colourless areas (paper);
   - whether the whole picture is a page of paper (see **Pages of paper** below);
   - perfectly flat areas (screens);
   - darkness and blur;
   - QR codes and barcodes;
   - faces.

   Camera photos are measured from the same decode that the duplicate and burst checks already use.
2. **Reading text in pictures.** Screenshots, downloads, chat images, and photos that show text or paper are read
   with **Tesseract**, the open-source text reader. Screenshots and the newest pictures go first. Reading is
   limited to 20 minutes per scan; anything left says "text not read yet" and is read at the next **Analyse**.
3. **Next scans.** Pictures that have not changed (same size and date) keep their category, text and
   measurements, so later scans skip all of this. The exception is a picture that was sorted by an older version
   of the sorting rules: each sorted picture is saved with the version that sorted it, and when the version goes up,
   the picture is measured and sorted again once, at the next **Analyse**, even though the file is unchanged. In that
   one pass a verdict that came from the text or a code (receipt, ticket, ID, QR ...) is kept, text already read is not
   read again, and only pictures in Photos, People or Accidental shots can change category. This is how the page check
   below reaches pictures that were sorted before it existed. A picture that cannot be decoded at that moment keeps its
   old result.

**Pages of paper (handwritten notes, also in dim light).** Text found by its shape works for printed letters in
even rows; it does not work for handwriting (joined words, a headline line), and the text reader here is English only.
So a picture is also recognised as a page without reading anything. All of these must hold:
- **Paper, relative to the picture's own light.** The white level is the brightness of the brightest tenth of the
  picture. Paper is every colourless pixel within 25 levels of it. It must cover at least half the picture, and the
  white level must be at least 100, so a dark room is not paper. (The old paper-like share needed brightness 165, which a
  page in a dim room never reaches; it is still measured and still used by the old rules.)
- **Smooth.** At least half of that paper has almost no local variation (standard deviation under 8 in a 9 x 9 window
  at 1024 px). Concrete, gravel and cloth fail here.
- **Almost no colour.** Colourfulness under 15.
- **Marks on it.** Ink is a pixel clearly darker (25 levels) than the average of its surroundings (33 x 33 window),
  where those surroundings are paper. It must be between 1% and 15% of the picture and be present in at least 3 of 8
  horizontal bands, so one dark object on a white wall does not count.

A match makes the picture a **Document** ("Looks like a handwritten or printed page") and makes it worth reading, so a
printed page in dim light also gets its text read. It comes after the text, code, screenshot and accidental-shot
checks, so ID documents, receipts and so on keep their priority; a page is also looked at for faces, and a face in it
means someone holding it up, which stays a photo of a person. A page can only ever move a picture **into** Documents,
which is never suggested for deletion; it adds no delete suggestion. Known misses: a page that covers less than half
the frame, coloured paper, and a page under strongly coloured light. Where the numbers come from is in the Lab:
**Picture category** prints the white level, paper share, smoothness, ink share and bands, and which check failed.

**Cards held up in a photo (ID cards).** An ID card fills only part of the frame, so it fails the page check, and its
text was never read. A camera photo is now sent to the text reader when it has some plain bright paper (20%+ of the
picture), a few marks in lines (8+ marks in 2+ lines), and either a face (the photo on the card) or at least 3 lines
of print (a letter on a table). When it was sent only because of the face, the text may only make it an **ID
document**: any other verdict is ignored, so a person standing in front of a poster stays in People. Measured on one
real Aadhaar card held in a hand: the reader found "Government of", "VID:", the gender and the 12-digit number, and the
card became an ID document; before, it was never read and stayed in People. Not measured on a set of everyday photos
(the corpus was not available), so how many more photos get read is not known; the reading time limit still applies.

**Eyes open on every photo with a face.** The eye check that compares near-identical shots now also runs on every
sorted photo with a face, on the 1024 px picture, with the same rules for which faces count. It gives the tags
"Faces with eyes open" (`eyes_open`, a number) and "Someone has eyes closed" (`eyes_closed`), which rules can test.
Results format 6 saves it. Pictures sorted by an older version are measured once more at the next scan (sorting
version 2), so the tags and the ID-card check reach them too.

**Night shots: grain is not detail, and a glare tag.** The focus measure used to see the sensor grain in a night
photo's black sky as fine detail, so a soft night shot scored as sharp (a night street photo scored 2.2, sharper
than daylight photos). Focus now measures the grain in the picture's own empty patches (tiles that vary less than
a luma variance of 25, when there are at least 3) and takes it off every patch, and leaves those empty patches
out. A picture with no empty patches (texture everywhere) is scored as before. This changes the focus used for
"accidental shot" (shaken) and for picking the best of near-identical shots; saved similar-shot measurements from
before are dropped and measured again (results format 7).

A new number tag, **"Glare share"** (`glare_share`, %), is the share of the picture that is bright and within 5% of
the long edge of a blown-out spot (luma 245+): the halo and streaks around headlights and lamps. "Bright" means at least
40 levels brighter than the picture's median and at least 100. A night photo into headlights
measured 19%; three daylight and indoor photos measured 0-1%. A blown-out sky counts too, so pair it with darkness.
Nothing is deleted on glare alone: no built-in rule uses it. A rule you can add yourself:

> Camera photo is yes, Faces = 0, Dark share ≥ 20, Glare share ≥ 10 → delete

On the four real photos tried it matched only the night shot. It can also match night photos you want to keep
(a lit skyline, fireworks), and the limits come from one night photo, so try it on yours in the Lab first.
Sorting version 3 measures every picture once more at the next scan so the tag and the new focus reach them.

**A sharp subject on a blurred background is not a shaken shot.** "Shaken" used to mean a focus below 0.12, and focus
is the 90th percentile of the picture's 64 px patches, so it assumes at least a tenth of the picture is sharp. A
flower or a face shot in portrait mode, with the background blurred on purpose, has fewer sharp patches than that:
a rose photo (forwarded through WhatsApp) scored 0.110 on the phone and was suggested for deletion as an accidental
shot, although the rose itself was sharp (its sharpest patches 0.5 to 1.3; the background about 0.01). Now a shot is
shaken only if its sharpest parts are soft as well: the 3rd-sharpest patch below 0.3 (`PhotoCategory.SHAKEN_PEAK`;
the 3rd, so one or two odd patches do not count). On the four real photos tried here plus blurred and shaken copies
of each (Gaussian blur 2 and 4 px, motion 9 and 21 px in one and in two directions), every copy that was an
accidental shot before still is, the sharpest parts of those copies stayed at or below 0.23, and the rose (0.36 to
0.76, depending on the decoder) no longer is. The limit sits between those two with little room on either side and
comes from these few pictures only. The Lab's picture category line shows both numbers and why a soft picture is or
is not called shaken. Results format 8 saves the new number; sorting version 4 sorts every picture once more.

The start screen has a switch to turn sorting off.

**The text reader is offline.** It is Tesseract compiled to WebAssembly (tesseract.js 7.0.0, Apache-2.0)
with the English model from tessdata_fast. It runs in an invisible WebView that can only load files
packed inside the app:
- every other address gets an empty answer;
- the text reader's WebView answers every request itself and fetches nothing (the app's only network code is the update check, see **App updates**, the Mirage model download and the optional Google sign-in, see **Google Photos**);
- the audit checks that the reader's files are the published releases, byte for byte (pinned SHA-256 hashes);
- only the text-reader class uses the WebView, and it loads only the bundled page.

The app grew from about 0.1 MB to about 5 MB because of these files.

**Accuracy.** `CategoryTest` runs the real scan on a 399-picture test phone:

| Category | Right | Test pictures |
|---|---|---|
| Receipts | 57 / 60 (95%) | Real: SROIE receipt scans |
| Bills & invoices | 21 / 33 (64%) | Real invoices (invoice2data), as PDF pages and as simulated phone photos. Photos of a full page are often too small to read |
| Documents & text | 25 / 35 (71%) | Real test pages (Tesseract, OCRmyPDF), scanned and as simulated photos |
| Photos without faces | 47 / 47 | Real phone photos |
| People | 31 / 31 | Real faces on real photos |
| QR codes | 36 / 36 | Synthetic codes, on screens and photographed on real backgrounds |
| Payments, one-time codes, tickets, chats, other screenshots | 96 / 96 | **Synthetic** screenshots rendered at phone size |
| Accidental shots | 18 / 24 (75%) | Real photos made dark, smeared or shaken |
| Greetings & forwards | 13 / 36 (36%) | **Synthetic**. Decorative letters on busy pictures are hard for Tesseract; missed ones stay under "Photos" |

- **Overall:** 346 of 399 (87%). These numbers are from before the page check was added. The 399-picture corpus was not available when it was added, so it was not re-run and there are no accuracy figures for it; the page check is covered by `PageTest` (synthetic pages, walls, sky, scenes, a dark room, a lone dark object, rough surfaces, and re-sorting) and by one real handwritten photo, checked by hand. The same goes for the figure on extra reading below.
- **No wrong deletion suggestions on the test phone.** No everyday photo was put in a deletable category, and no greeting, OTP, payment or ticket was wrongly assigned.
- **Little extra reading.** Only 8 of 78 everyday photos were sent to the text reader.
- **Text rules on their own** (`TextRulesTest`, 25 cases): each kind, ID documents (Aadhaar, PAN, passport, and an Aadhaar card read at an angle) recognised before anything else, an article that mentions Aadhaar, a blank form's "male/female" and a state government notice *not* treated as an ID, and date reading.
- **The app's own reader page** (`tools/test_ocr_page.py`, run in Chromium with the app's offline rules): read a real receipt and an OTP screenshot correctly, and made no outside requests.

## Face detector replaced (new in 1.8)

Found with the Algorithm Lab on a night photo (IMG-20261015-WA0005): the Lab said "Eyes closed" and outlined a
dark patch of background. Android's built-in detector had reported a "face" there, missed the real face, and
gives every face the same confidence (about 0.51), so false faces could not be filtered out. The eye model
then judged the dark patch and called it closed eyes. The same kind of false face showed up on a dress and a
building in another photo.

1.8 uses **YuNet** instead (OpenCV Zoo `face_detection_yunet_2023mar`, MIT licence, 53,000 weights, 216 KB):

- It runs in plain Java on the phone (`core/FaceNet.java`), with no native code and nothing sent anywhere.
  `FaceNetTest` checks it against OpenCV's own `FaceDetectorYN`: 29 faces in 19 pictures, identical to 0.001 px.
- It gives a real score. At 0.7, 1 false face in 271 test pictures without people (Android's detector cannot be filtered at all), and no real face lost among 57.
- It gives both eye positions, so the eye check looks at each eye where it is, also when the head is tilted.
- **Second look.** A face that is small in the 640 px copy can score just under 0.7 (IMG-20261015-WA0005 on a phone: 0.69). Every candidate scoring 0.45 to 0.7 is looked at again on a crop two face-widths wide, taken from the full picture; that score replaces the first. It lifted that face to 0.85, and on the 368 test pictures without people it added no false face (it did find a real woman in sunglasses in one).
- Speed: about 0.2 s per picture on a desktop for the best-shot check (640 px copy), less for sorting (512 px copy). On a phone expect 2 to 4 times that, so the first scan takes longer.
- In the Lab, **Face detection** also lists what Android's old detector finds in the same picture, for comparison.

## Algorithm Lab: debug tool (debug builds only)

**Algorithm Lab** is on Home in debug builds (see **Debug and release builds**). On the compare screen,
**Debug this choice in the Algorithm Lab** opens the Lab with every copy of that group already loaded.

**Video compression** (the first button in the Lab) opens the **Video Lab**. Pick one video, then compress test
copies at **All five levels** or one level (Looks identical, High, Balanced, Space saver, Maximum; see the
[tools README](app/src/main/java/com/storageplanner/tools/README.md#videos-videocompressor)). It logs the encoder,
every sample bitrate tried with its worst SSIM / PSNR, the size before and after and the time taken, and says
whether a real run would keep each copy. **Play copy**, **Play the original** and **Compare worst frame** show the
result. Copies go to `Download/StoragePlanner/compressed/`; the original is never touched. Keep the app open while
it runs.

**Zip compression** (the second button) opens the **Zip Lab**. Pick any files (more than one at a time), then zip
them at **All four levels** or one (Store only, Fast, Balanced, Maximum). It logs each file's size before and after,
whether it was compressed or stored as it is, and the archive's total saving and time. **Share this zip** sends an
archive. Archives go to `Download/StoragePlanner/compressed/zip-<time>/`; the picked files are only read.

**Motion Photos** (the third button) opens the **Motion Photo Lab**. A Motion Photo stores a 1–3 second video after
the photo, often a third to half of the file. Pick photos and tap **Remove the videos (test copies)**: each copy
keeps the photo byte for byte (same pixels, EXIF, HDR gain map) and leaves out only the clip. The Lab checks that
the copy decodes to the same pixels, and saves the removed clip next to it so you can play it. **Survey DCIM**
reads your camera folder and says how much removing every clip would free. Works with Google (Pixel and others,
JPEG and HEIC) and Samsung Motion Photos ([how](app/src/main/java/com/storageplanner/tools/README.md#motion-photos-motionphoto)).
Copies go to `Download/StoragePlanner/compressed/motion-<time>/`; the originals are only read.

1. **Pick pictures** with the system file picker: one or more, up to 20. Tap a thumbnail to select it.
   **Treat as** sets how the picture is sorted: camera photo, screenshot, WhatsApp image or download.
2. **Run on the selected picture:**

| Button | What it shows |
|---|---|
| Run everything | All of the below (Rules instead of Picture category, which it includes), plus the group checks when two or more pictures are picked |
| Face detection | Exactly what the best-shot check sees (YuNet on the 1280 px picture): every face with both eye positions, eye distance and score, and whether it was counted. Faces are outlined on the picture. Since 1.8 it also lists what Android's old built-in detector finds |
| Faces: other sizes and tilts | The same detector at 640, 1280 and 2048 px, and with the picture turned ±10° and ±20°. Shows whether face size or a tilted head made it miss a face |
| Eyes open or closed | For each face: the eyes-open probability, each eye at the 7 positions tried, how much it counts in the score, and the eye patches the model looked at |
| Sharpness / blur | The focus number used to compare shots, the blur score used for "possibly blurry", and each face's focus |
| Lighting | Brightness, blown-out and black share, and each penalty that makes up the lighting score |
| Picture category | Every measurement used for sorting (including the page-of-paper check: white level, paper share, smoothness, ink share and bands, and which check failed), whether it looks like a card held up, any code, faces and eyes open, the text read and its evidence, the final category and the tags |
| Rules: which ones match | Picture category, then every rule (built-in and yours) on this picture: which match and what they would do, the first condition that fails for each built-in rule with this picture's value, every failing condition of your own rules, and the options the plan would get. Tags that need your whole phone (duplicates, bursts, blur, sent copies) are unknown here, so rules testing them do not match |
| QR code / barcode | Quick and thorough search at two sizes, with the decoded content |
| Read text | Every word the reader found, with its confidence, and what the text rules decided |
| Compress (test copy) | Compresses the picture with the compression tools ([tools README](app/src/main/java/com/storageplanner/tools/README.md)), with the same checks a real run would use, once per way of saving (each HEIC encoder, and WebP), and shows which copy a real run would keep (★). **Treat as** picks the kind: Screenshot becomes lossless WebP, anything else HEIC or WebP. Logs every quality tried with its worst SSIM, PSNR and colour shift, the size before and after, the time taken, and whether a real run would keep the copy. The copies go to their own folder under `Download/StoragePlanner/compressed/`. Every copy is kept, even ones a real run would throw away, so you can see why. Originals are never touched |

3. **Run on all picked pictures:**

| Button | What it shows |
|---|---|
| Best shot among them | Each picture's score split into its parts (eyes open, people missing or blinking, face sharpness, overall sharpness, lighting), the winner, and the reasons |
| Near-duplicate check | Each pair's hash difference, time apart and size, and whether the scan would group them |
| Rules on each picture | Rules: which ones match, for every picked picture |
| Exact duplicate check | SHA-256 of each file |
| Compress all (test copies) | Compress (test copy) for every picked picture |

4. **Compare original vs compressed.** Each test copy gets a **Compare** button under the results. The compare screen has three modes:
   - **Side by side:** stacked for landscape pictures, zooming together.
   - **Flip:** one picture at a time at the same zoom and spot. Switching back and forth makes any change jump out.
   - **Difference:** the change per pixel, amplified 8×, so black means identical. It also gives the average and largest change, and the share of pixels that changed.
5. **Log.**
   - Every line, with the phone model, Android and WebView versions and the app version, is written to a log in the app's private storage.
   - **Save log** copies it to `Download/StoragePlanner/lab-log-<time>.txt`, **Share log** sends that copy, **Copy log** puts it on the clipboard so you can paste it into a message (a very long log is cut to its newest 200,000 characters, with a note), and **Clear log** starts a new one.
   - Picked pictures are copied into the app's own storage, not its cache (20 slots, reused; the originals are not touched). Android deletes cache files whenever storage runs low, which would leave the Lab pointing at a picture that is gone. Each copy is checked against the size the picker reported; a copy that comes out short is not used. A slot is the lowest one no picked picture uses (never counted from how many pictures there are), and a pick that has not finished keeps its slots. The Lab never removes or renames files (only the compression tools may, and the APK audit checks this), so an older copy of a slot with another extension can stay in the folder unused until it is overwritten. Before every run the Lab checks that each copy is still there and the right size; if not, it copies it again from where it was picked and says so in the log.
   - **When a picture does not decode, the log says why**, for every tool (faces, eyes, sharpness, lighting, codes, category, reading text, best shot, near-duplicate and exact-duplicate checks), not just "could not decode". For example:
     ```
     ! could not decode the picture at 1280 px
       file: .../lab/p0.jpg
       the file is not there (missing or deleted)
       this was a copy the Lab made in the app's storage (Android deletes app cache files when storage runs low). Pick the picture again
     ```
     The lines that can appear: whether the file exists, its size and whether it can be read; the size the picker reported; the first 16 bytes and the type they show (read from the bytes, not the name), with a note when the name and the bytes disagree (a HEIC saved as .jpg) or the file is not a picture; what the phone's decoder reported (for example that it could not read the picture's size); and any error. On Android 9 and later, a picture that BitmapFactory cannot decode is tried with ImageDecoder, and the log says `note: ... decoded with ImageDecoder instead`. The group checks go on to the next picture instead of stopping at the first one that fails, so each failing picture gets its reason.

The Lab calls the same code as a scan (`core/Lab.java`), so its numbers are the scan's numbers. `LabTest` runs every tool on real pictures on the desktop.

### Try on my pictures

**Try on my pictures** is in the Algorithm Lab. It has a
number field for each place: **Camera photos**, **Screenshots**, **Downloads**, **WhatsApp images (received)**,
**WhatsApp images (sent)** and **Other pictures** (the Pictures folder), up to 100,000 each. The numbers are remembered.

**Analyse these pictures** runs the real analysis (the same one as on Home, in the background service
with its notification), limited to that many pictures from each place, and opens the plan when it is done. Every
picked picture goes through the whole pipeline (file type, exact duplicates, bursts, blur, sorting into categories,
reading text, your rules) and gets the options it would get in a full analysis, in the usual screens.

- **Which pictures:** files named .jpg, .jpeg, .png, .webp, .heic or .heif in those places, placed by the same folder
  rules as a scan (`DCIM/.thumbnails` is not a camera photo, `Pictures/Screenshots` is a screenshot). Picked at
  random, or tick **Take the newest pictures** to take the newest ones, which keeps bursts and near-identical shots
  together. Tick **Pick the same pictures as last time** to analyse the same ones again after changing a rule.
- **What the plan then covers:** only those pictures. No other files and no apps are included, and duplicates, bursts
  and blur (compared with your other photos) are looked for among the picked pictures only. The plan replaces your
  last results until you analyse again. Calibration ("Measure compression on a few of your photos") is skipped.
- **Time:** reading text takes a few seconds per picture, so 1,000 pictures can take over half an hour.

**Lab check only (no plan)** runs each picked picture through the sorting and your rules one by one, exactly as
**Rules: which ones match** does in the Lab, and lists the results on this screen: for each place, how many fell into
each category, how many would get each suggestion and roughly how much they would free, then every picture that would
get a suggestion or was skipped (the first 400). It makes no plan and keeps your last results. Each picture is judged
on its own, so duplicates, bursts, blur and sent copies are not checked. Every picture's details go to the Lab log
(**Save log** and **Share log** are on this screen too), in full for the first 300 pictures and one line each after
that. It runs on this screen, which stays awake; **Stop** ends it after the current picture.

Nothing is copied, changed or deleted by either button. `SampleTest` covers the listing, the random and newest picks,
the limited analysis (only the picked pictures, sorted, a plan built from them), skipping files that are not
pictures, stopping, and that no file changes.

## Five tags from the file and the gallery

Every picture now also gets these tags, which rules can use:

| Tag | Where it comes from | Unknown when |
|---|---|---|
| **Favourite in your gallery** (`favourite`, yes/no) | The heart or star you set in the phone's gallery (Android's media index, `IS_FAVORITE`; a read-only query) | Before Android 11, or the index could not be read |
| **Age in days (since taken)** (`taken_days`) | The date the camera wrote into the photo (EXIF DateTimeOriginal, with its time zone offset when the camera wrote one, else the phone's). Unlike "age" (the file's date), it survives copying, forwarding and restoring a backup | The picture has no such date (most screenshots, downloads and chat images, and PNG, WebP and HEIC files: only JPEG is read) |
| **Screenshot of app** (`screenshot_app`) | The screenshot's file name: Samsung writes the app's name (`Screenshot_20240115_123456_WhatsApp.jpg`), Xiaomi and others the package (`…_com.whatsapp.jpg`), shown as the app's name when the app is installed | Not a screenshot, or the name does not say (Pixel; OnePlus and Oppo write a code) |
| **Motion photo** (`motion_photo`, yes/no) and **Motion photo video size** (`motion_video_mb`) | The short video inside Samsung and Google Motion Photos, found by the Motion Photo tool's finder, which only reads | Not a camera photo (only JPEG and HEIC camera photos are checked) |
| **Code type** (`code_type`) | What the QR code or barcode found while sorting is: UPI payment, link, Wi-Fi, contact, e-mail, phone number, barcode, text, or none | The picture was not sorted |

**Favourites are never suggested.** A new built-in rule, **Favourite in your gallery**, keeps every favourite out of every
suggestion, like a keep rule of your own. Switched off on the rules screen, favourites can be made smaller, but are still
never suggested for deletion (4.6). The old-against-new test checks
that favourites get no option and every other file gets exactly the options it got before.

Date taken and the Motion Photo check read each picture's first 72 KB (and the end of camera photos) once; results
format 9 saves them, so a later scan reads only new or changed pictures. The favourites are asked again at every scan.
Rule ideas: `screenshot_app = Swiggy` and `age_days > 30` → delete; `code_type = UPI payment` and `category = Payment
screenshots`; `motion_photo is yes` and `taken_days > 365` (no rule can remove the video part yet: that is the
Motion Photo tool in the Lab). `PhotoMetaTest` covers the EXIF reader (both byte orders, offsets, blank and damaged
dates), screenshot names from several phones, code types, a scan of a small phone with a favourite and a Motion
Photo, saving and loading, and the favourites rule.

## What a photo shows, how nice it is, and who smiles

Three things that need small offline networks, all run on the phone in plain Java (no download, nothing leaves the
phone). The app grows by about 5 MB.

| Tag | How | How good (on pictures it never saw) |
|---|---|---|
| **Scene** (`scene`): food, nature, document, pet, vehicle, sky, selfie, other | Food, nature, pet and vehicle: MobileNetV3-Small, an ImageNet network (Keras Applications weights, Apache 2.0), added up over its 1000 classes (every dog and cat breed is "pet", dishes, fruit and vegetables "food", landscapes, plants, flowers and wild animals "nature", cars, buses, bikes, trains, planes and boats "vehicle"). A group needs 40% of the network's belief. Document: the picture category (papers, receipts, bills, tickets, ID cards). Selfie: a face close to the camera (eyes at least 9% of the short side apart). Sky: a smooth blue, sunset or cloud area joined to the top edge covering 45%+ of the picture (ImageNet has no sky) | On 29,468 labelled pictures: 92.5% right. Pets 95%, vehicles 94%, food 93% (9 Food-101 dishes), nature 80% (roses and tulips are not ImageNet classes), "other" 97% (also for kinds of things never used to tune it) |
| **Aesthetic score** (`aesthetic`), 1 to 10 | A linear layer on the same network that copies NIMA, a model that learned from 255,000 photos each rated by about 200 photographers (AVA). On NIMA's scale an average photo is about 5; ordinary phone and web pictures score around 4.6, and blurred, dark or crushed copies of them 3.2–3.9 | Follows NIMA closely (Spearman 0.81 on 8,419 held-out pictures, mean difference 0.35 points). NIMA itself agrees with the photographers only roughly (Spearman 0.61), so treat it as a hint |
| **Faces smiling** (`smiling`) | A small network on a patch around each mouth, lined up with the eyes, trained on 13,156 faces marked smiling or not (SMILEs, from Labeled Faces in the Wild), shrunk to phone-photo sizes | 90.5% right on 2,560 held-out faces (AUC 0.96); 86% when the eyes are under 20 px apart |
| **Faces looking at the camera** (`looking_at_camera`) | The head is turned to the camera (nose between the eyes, head not tipped far up or down) and the eyes are open | Geometry, not trained: a sideways glance with the head straight still counts as looking |

Smiles and looking need the mouth and nose positions, which only the built-in face detector (YuNet) gives; with
Android's own detector they stay unknown. They are measured on every photo with a face (counted like "faces with eyes
open"), so every picture is sorted once more at the next Analyse.

**Time.** The scene network takes about 50 ms per photo on a desktop and should take roughly 100–300 ms on a phone; it
runs on up to 4 cores, photos only (not screenshots, papers or chat graphics), newest first, for at most 15 minutes per
Analyse. Photos not reached are done at the next Analyse; until then their scene and score are unknown, and a rule that
tests them does not match. Unchanged photos are never looked at again.

In the Algorithm Lab, **Scene, aesthetic score, smiles (models)** runs the models on the selected picture, whatever its
category: the scene network's 5 likeliest ImageNet classes (and which scene group each counts for), the share of each
group, the sky share, the scene it gives, the aesthetic score, and for every counted face the smile probability, the
head turn and whether it is looking at the camera. **Scene and score on each picture** does the same for all picked
pictures, and **Run everything** includes it. Picture category also shows the scene and score as a scan would.

Rule ideas: `scene = food` and `taken_days > 180` → delete; `aesthetic < 3.5` and `source = chat image (received)` →
delete; `scene = document` and `age_days > 365`; `faces > 0` and `smiling = 0`.

`SceneTest` checks that the Java network gives Keras's numbers for the same weights, which classes count for which scene,
how a scene is decided, the sky measure on drawn pictures, the head-turn geometry, that a scan measures photos only and
keeps the numbers for unchanged ones, saving, and the four tags. With the held-out data (kept outside the repository)
it also checks that Java gives Python's smile probabilities and aesthetic scores. How the models were made:
`tools/scenemodel/README.md` and `tools/smilemodel/README.md`.

## Mirage in the Algorithm Lab (new)

[Mirage](https://cactuscompute.com/blog/mirage) is a 22 MB vision model from Cactus Compute (weights and engine Apache
2.0). In one pass it names the kind of scene, the objects in a picture and reads its text (Latin script only). It runs on
the phone through the Cactus engine, linked into a small native library (`lib/arm64-v8a/libmirage.so`), so it works on
64-bit ARM phones only; on others the Lab says it is not available. Nothing leaves the phone. The 22 MB model is **not
packed in the APK** (an update is a few MB). **The first analysis downloads it by itself** (one time, on Wi-Fi or mobile
data), shown in the analysis's own progress ("Downloading the Mirage model, MB (one time) 12 of 22"), then carries on.
It fetches the one pinned file from Hugging Face (fixed revision, SHA-256 checked, only that request) into the app's
private files folder, which an app update keeps, so a new version reuses it. The Lab also shows a box to
download it now or remove it (frees 22 MB; the next analysis downloads it again). If the download fails (no connection),
the analysis carries on without Mirage and its "Done" message says so; the rules that need Mirage (accidental shots,
photos taken to remember something) then hold back rather than suggest more deletions, and the next analysis tries again.

In the Lab you can try it on any picture (below). Since 1.11 the analysis also runs it and turns what it sees into tags
for the rules ("Mirage in the decision engine", below); since 4.6 its answer is also the picture's
one category ("The two sortings", below).
- **Mirage: scene, objects, text (22 MB model)** on the selected picture: how long it took, the scene (background,
  lighting, style), each object it named with its detection score and description, and each line of text with its score
  and box. Then the app's own text reader (Tesseract) on the same copy, with its time and the words it read, to compare.
- **Mirage on each picture** does the same for every picked picture.
- **Mirage verdict: would the plan delete it?** sorts the picture twice, as a scan does today (with Tesseract) and with
  Mirage, then runs your rules on both and ends with the verdict, e.g. `SUGGEST DELETING (Greeting images from chats)
  (today: KEEP)`. With Mirage:
  - its text, cleaned up (a caption read in overlapping pieces is merged into its longest reading, one- and two-letter
    icon fragments below 0.45 are dropped; other low scores are kept, they are not a reliable sign of a wrong reading),
    goes through the same text rules as Tesseract's (one-time codes, payments, tickets with their date, receipts, bills,
    greetings, ID documents);
  - a meme or forward: a picture received in a chat or saved (Download, Pictures) that Mirage calls drawn ("illustration",
    "cartoon", "graphic design", "poster"...; people in it are drawings), or a collage with captions (8 or more words: a
    comic strip; a photo collage of your family has little text and stays a photo), and whose text is not a ticket, bill,
    ID... is Graphics & images, and the new built-in rule "Old meme or forward" suggests deleting it after a week.
    Mirage's words for real photos ("portrait", "food photography", "close-up") count as photographs;
  - a comic or drawn picture with many words is Graphics & images, not Documents & text;
  - a picture the pixel checks call an accidental shot is not one when Mirage reads its text or names something in it
    clearly (a camera photo where it sees a man becomes People, and is not suggested for deletion);
  - it also lists what no rule uses yet: how many people, and things photographed only to remember them (a price tag,
  a sign, a screen).
  **Mirage verdict on each picture** does it for every picked picture.
  A picked picture whose name says where it came from is treated that way by itself: WhatsApp's names for received
  images (`IMG-20261105-WA0007.jpg`) as a WhatsApp image, `Screenshot_...` as a screenshot (Treat as changes with it).
- The first run loads the model (a few seconds). Run everything leaves Mirage out because it is slow.

What it did in a test on a desktop processor (4 cores), see `tools/mirage/README.md`: about 2 s per picture; text on
clean receipts, tickets, bills and screenshots read exactly, and on photos of them a few letters wrong; its scenes were
no better than the scene network's (90% against 91% on the same 240 labelled pictures; better on flowers, worse on
ordinary objects). The APK is only about 1 MB bigger with it (the engine); the model is downloaded once.

The APK audit checks the model is not packed but downloaded at the pinned revision and hash (MirageModel is the second network user besides the Updater), and that the native library is 64-bit ARM, needs only the C
library, exports only the bridge's three methods and imports nothing that can reach the network, remove or rename a
file, start a process or load more code. Only `MirageEngine` may load it. `MirageTest` checks reading Mirage's answers
and the Lab output with invented data, and the verdict on drawn pictures with saved answers (a greeting forward and a
one-time code screenshot are suggested for deletion, a photo of a person is kept, an "accidental" picture Mirage reads is
not accidental).

### The two sortings, v2 and v3

**One category per picture (4.6).** Every picture has one category, and the plan, the rules, the search and the trained
model all read that one. It is **v3's** once Mirage has looked at the picture; until then, and on phones Mirage cannot
run on, **v2's** stands in. `PhotoCategory.settle` makes it from the two answers, after sorting and when saved results are
loaded (the results file keeps both, in the format it had). Three corrections belong to it: a photo v3 calls People stays
one only when the app found a face or Mirage names a man, woman, child or the like ("person" alone is not enough, it says
that for hands and for people far in the background), a photo with a face is a photo of People, and a bill,
receipt, payment, ticket or page that v2's reader found around a code stays that when v3 only says "a code". An ID document is one
when either answer says so. A rule of yours that tested `mirage_category` (gone) now tests `category` AND `mirage_looked is
yes`; because of the People check it can match a few files fewer or more than before.

**v2** is the app's own sorting (its own text reader, Tesseract, and the picture checks). **v3** (`AlgorithmV3`) sorts
with Mirage and never changes v2's answer. Mirage has no fixed list of labels:
its decoder writes object names, scene words and a style freely (an 8,192-token vocabulary, up to 64 detections), so v3
maps what it says onto the app's 15 categories: its text through the same text rules (one-time codes, payments, tickets,
receipts, bills, chats, greetings, ID documents, documents), memes and forwards from its style (drawn, or a collage
with captions, received or saved), no accidental shot where it clearly sees something, a photo of people when it names
a person with a score of 0.5 or more (the face detector misses small or dimly lit faces in group photos), and the rest
as v2 sorts it.

**Faces on received and saved photos (sorting version 6).** Before, the face detector ran only on pictures whose text
was not read, and pictures received in chats, downloads and the Pictures folder always have their text read, so every
such photo of a person came out as "Photos without faces". Now faces are looked for on them too (not on screenshots,
accidental shots or flat drawn graphics such as memes and posters). Pictures already sorted are sorted again once at the
next analysis.

## Mirage in the decision engine (new in 1.11)

The analysis runs Mirage (v3, `AlgorithmV3`) on every sorted picture and keeps what it saw as **tags** the rules can test.
Since 4.6 its category is also the picture's one category (`category`, see "The two sortings").

**How it runs.** After the scene pass: screenshots, chat images, downloads and other pictures first, then camera
photos, newest first in each, within 20 minutes a scan (`Scanner.Options.mirageBudgetMs`); the rest is done at the next
analysis, and pictures already looked at are not looked at again (unless the picture or the sorting changed). About
0.3-1.7 s a picture on a recent phone. On a phone where Mirage cannot run (not 64-bit ARM) the pass stops at once and the
Mirage tags stay unknown. Only short facts are kept, never the text Mirage read, so names, booking IDs and number plates
are not saved (results format 11).

**Faces and people are separate.** Mirage has no face detector: it names whole people ("man", "woman", "child"). The
app's face detector (YuNet) still gives `faces`, eyes open, smiles and looking at the camera; Mirage gives
`mirage_people`, which also counts people with their back turned and small or dim faces the detector misses.

| Tag | Type | What it is |
|---|---|---|
| `mirage_looked` | yes/no, always known | Mirage looked at the picture |
| `mirage_sees` | yes/no, always known | Mirage clearly sees something: a person, a thing it names with a score of 0.5+, or 3+ words. "no" where it has not looked |
| `mirage_style` | text | photograph, drawn, collage, screenshot or unspecified |
| `mirage_people` | number | people it names with a score of 0.5 or more |
| `mirage_objects` | text | the things it names (score 0.3+), e.g. "woman, man, red car"; test with `contains` |
| `mirage_scene` | text | its scene words, e.g. "setting outdoor festival; lighting bright; time of day night" |
| `reference_photo` | yes/no | a photo taken to remember something: a sign, price tag, label, screen, notice, menu... with nobody in it, not drawn, not a screenshot |

Every tag but `mirage_looked` and `mirage_sees` is unknown until Mirage has looked, and an unknown tag never matches.

**New comparison `contains`** for text tags: `mirage_objects contains car, price tag` is true when any of the listed
words or phrases appears as whole words ("car" finds "red car", not "carpet").

**New action "Never delete" (protect).** A protect rule takes away every delete suggestion for the files it matches,
except an identical copy, a sent copy (the original is kept) or a worse shot of a burst; compressing is still suggested.
(A keep rule takes away every suggestion, compressing included.)

**Built-in rules that use Mirage:**
- **Accidental shot** needs `mirage_looked is yes` AND `mirage_sees is no` (1.13): a picture the pixel checks call an
  accidental shot is suggested only once Mirage has looked and sees no people, things or text in it. Where Mirage has not
  looked yet (model not downloaded, the scan's Mirage time ran out, or a phone it can't run on) the rule holds back.
  Rules saved by an earlier version with this rule unchanged get the new conditions; a rule you edited keeps yours.
- **Old photo taken to remember something** (new, delete, your call): `reference_photo is yes` AND
  `category in photo, qr` AND `age_days > 60` (the category since 4.6: a letter, receipt or ticket photographed the same
  way is not one of these). A rule whose number you changed keeps your number.
- **People seen by Mirage: never delete** (new, protect): `mirage_people >= 1` AND NOT `mirage_style in drawn, collage`
  (drawn people in comics and memes are not protected).

Rule ideas: `mirage_objects contains car` AND `source = download` -> delete; `mirage_style = drawn` AND `chat_media is yes`
AND `age_days > 30` -> delete.

In the Lab, **Mirage verdict** now shows the Mirage tags of the picture and two plans: without
Mirage (v2's category, no Mirage tags) and with it, as the scan has it (the one category and Mirage's tags). `OneCategoryTest` checks
how the category is settled and what old rules become; `MirageTagsTest` checks the tags,
`contains`, the protect action, the three rules, saving and loading, and the Mirage pass of a scan with a saved answer.

## Runs in the background

- **Foreground service.** The analysis runs in a foreground service, so it keeps going while you use other apps or the screen is off. A notification shows the stage and progress, with a **Cancel** button; tapping it opens the app.
- **Notification when done.** When the plan is ready you get *"Your storage plan is ready: frees X GB"* (or *Analysis failed / cancelled*). If the app is open at that moment, it just shows the plan.
- **Results are saved.** Finished results are stored in the app's private storage (`last_results.bin`, written atomically, so a crash mid-write never damages it). If Android closes the app while it is in the background, reopening it shows *"Loading your last results..."* and then the last plan, without scanning again. Plans are rebuilt from the saved scan, so they are identical.
- **Back where you were.** The screen you were on (plan, a section, a file's details) is restored. Items that no longer exist are skipped.
- **Interrupted scans.** If Android stops the app in the middle of a scan anyway (rare, e.g. "force stop" or a very aggressive battery saver), the start screen says: *"The last analysis was interrupted. Tap Analyse to run it again."* Earlier results stay.

## App updates (new in 1.9)

- **On every start** the app asks GitHub for this project's latest release (`GET https://api.github.com/repos/pncodes10/storage-planner/releases/latest`). Nothing about your phone or files is sent. If the release is newer than the installed version, a dialog offers **Update now** or **Later**.
- **Settings > App updates** shows the installed version, a **Check for updates** button, and a switch to stop the check at start-up.
- **Update now** downloads the release's APK (only from this project's release address), compares its SHA-256 with the `.apk.sha256` file published beside it, confirms it is this app and a higher version code, and opens Android's installer. Android itself requires the same signing key as the installed app and asks you to confirm; an app cannot install silently. The first time, Android asks you to allow Storage Planner to install apps.
- Pre-releases and drafts are ignored. A build from CI (`1.9.0-abc1234`) is not offered the release of the same version.
- Only `app/.../Updater.java` (and `MirageModel` and the optional Google sign-in, `GoogleAccount`, which may only reach Google's sign-in, Drive storage and Photos Picker addresses) touch the network; `tools/audit_apk.py` fails the build if any other class does, or if it can delete or rename files outside its known places.

### Making a release

1. Run `tools/release.sh 1.9.1` on the main branch. It raises `versionName`/`versionCode` in `app/build.gradle` and `tools/build_offline.sh`, commits, tags `v1.9.1` and pushes the tag. (`--no-push` only commits and tags.)
2. The **Release** workflow (`.github/workflows/release.yml`) runs on the tag: it checks the tag matches `versionName`, runs the tests, builds, signs with the repository secrets `SIGNING_KEY_PEM` / `SIGNING_CERT_DER_B64` (it fails without them: a release signed with a one-off key cannot update an installed app), audits the APK, and publishes `StoragePlanner-1.9.1.apk`, `StoragePlanner-1.9.1.apk.sha256` and the audit report as a GitHub release.
3. Phones that have 1.9.0 or later find it at their next start. 1.8.1 and older have no update check: install 1.9.0 by hand once.

## Permissions

The app also contains one private, read-only file provider. It isn't exported, and it only hands one file at a time to an app you pick under Open with or Share, through a temporary read grant.

- **All files access** (`MANAGE_EXTERNAL_STORAGE`; `READ_EXTERNAL_STORAGE` up to Android 12): read photos, videos, downloads and WhatsApp media. Read only, except the Lab's test copies in `Download/StoragePlanner/`.
- **`WRITE_EXTERNAL_STORAGE`** (Android 8-10 only): save the exports, the Lab log and the Lab's test copies to Download.
- **Usage access** (`PACKAGE_USAGE_STATS`, optional) and **`QUERY_ALL_PACKAGES`**: app sizes, caches and last-used dates for every installed app.
- **`FOREGROUND_SERVICE`** and **`FOREGROUND_SERVICE_DATA_SYNC`** (new in 1.2): run the analysis as a foreground service of type *dataSync* (local file processing) so it is not stopped when you switch apps.
- **`POST_NOTIFICATIONS`** (new in 1.2, asked on Android 13+): show the progress, "plan is ready" and daily notifications, and the reminder to resume. Optional.
- **`RECEIVE_BOOT_COMPLETED`** (new in 4.6): Android wants it for a job that is still there after the phone restarts (the daily notification). The app itself does not start with the phone.
- **`WAKE_LOCK`** (new in 1.2): keep the processor awake during the scan when the screen turns off (released when done, at most 60 minutes).
- **`ACCESS_MEDIA_LOCATION`** (new with the Motion Photo Lab, asked on Android 10+ when the Lab opens): without it Android hides the GPS location inside photos from the app, so a Motion Photo copy would silently lose it. It only lets the app read the location already stored in your photos; nothing is sent anywhere. Optional: without it the Lab warns that copies may lack the location.
- **`INTERNET`** (new in 1.9): for the update check and download (see **App updates**), the Mirage model download, and, only after you sign in with Google, the Google Photos account features (see **Google Photos**). The audit fails if any other class uses the network.
- **`REQUEST_INSTALL_PACKAGES`** (new in 1.9): lets the app open Android's installer for a downloaded update. Android still asks you to confirm, and the first time asks you to allow Storage Planner to install apps.

## What the plan contains

| Tier | Meaning | Examples |
|---|---|---|
| R0 | Rebuildable or junk | App caches, thumbnails, temp files, leftovers of uninstalled apps, expired statuses |
| R1 | Nothing lost | Exact duplicates, installers for installed apps, WhatsApp Sent copies of photos still in your camera roll, trash, old WhatsApp backups, Telegram media (re-downloadable), archiving idle apps (Android 15), lossless screenshots |
| R2 | Visually identical | Photos re-encoded to HEIC/WebP, H.264 videos re-encoded to HEVC |
| R3 | Small quality trade-off | Music above 256 kbps to 128 kbps |
| R4 | Needs your confirmation | Burst near-duplicates (keeps the sharpest), possibly blurry photos, unused games/apps, old downloads |

The plan suggests, for every file, its delete option if a rule gives one, else making it smaller, else keeping it (`core/FinalPlan`). For an installed app it suggests the option with the lowest risk, so archiving before uninstalling (`core/AppPlan`). There is no storage target.

**Exact vs estimated.** Deletions, caches and app sizes are exact. Re-encoding savings are estimates:
- **Photos, chat images and screenshots:** if "Measure compression" is on, these are **measured on some of your own files at the
  start of an analysis**, before the first number is shown (`core/Savings`, `app/Calibrator`): up to 24 photos, 24 chat images and
  12 screenshots, spread evenly over the years and sizes, for at most about 90 seconds (at least 8 of a kind, however long they
  take). The clean-up's own tool makes each copy, with Android's WebP encoder only; HEIC can save more. What counts is the
  share of all their bytes, and a picture a clean-up would leave as it is counts as nothing saved. The whole analysis uses
  that one number, also when it is paused and resumed. A kind that was cut off by a pause is measured when you resume.
- **Under 10 %** a kind of picture isn't suggested for making smaller, because a clean-up doesn't keep such copies. Review plan
  says so, and you can still choose it for a file. Your own rules follow the same limit.
- **If the app is closed while it measures,** the next analysis skips it once and uses what the last one measured,
  or else the fixed values (45, 25 and 25 %).
- **Video:** a conservative 45% for high-bitrate H.264.

## Rules (new)

The suggestions for single files are now **rules**, and you will be able to add your own. A rule is a list of conditions that must **all** be true, plus one action. Each condition tests one tag of a file (see Tags: `age_days`, `source`, `category`, `faces`, `blur`, `brightness`, `size_mb`, ...) and can be turned around with NOT. If you need "or", write two rules. The actions are delete, re-encode (photo, lossless image, video, audio), keep, and never delete (protect: no delete suggestion, compressing allowed). For example:

- `source = chat image (received)` AND `category = greeting` AND `age_days > 3` AND NOT `faces > 0` -> delete
- `camera_photo = yes` AND `blur > 70` AND `brightness < 20` -> delete
- `faces > 0` -> keep (never touch pictures with people)

**Unknown means no.** If a tag was never measured for a file (faces in a screenshot, blur with too few camera photos, a date that was not read), the condition is false, also when it has NOT. So `NOT faces > 0` does not match a picture whose faces were never checked.

**Today's suggestions are built-in rules** (`BuiltInRules`: thumbnails, temp files, exact duplicates, bursts, old payments, re-encoding of camera photos, ...). With no rules of your own the plan is exactly the one the app made before; a test compares the two on tens of thousands of files. A built-in rule can be switched off or have its numbers changed (for example greetings after 3 days instead of 7). Apps and app caches are still decided in code, not by rules.

**Limits on your rules**, enforced in the core and not only on screen:
- A delete from your rule is always R4: it needs your confirmation. A re-encode is always R2. Its technique is shown as "My rule: name".
- A keep rule removes every suggestion for the files it matches, built-in ones included.
- A never-delete (protect) rule removes every delete suggestion except an identical copy, a sent copy or a worse burst shot; compressing stays.
- ID documents never get a delete suggestion from any rule; only an identical extra copy may go.

Rules are saved as plain text (`RuleSet.toText()`, one block per rule, versioned). A rule that names a tag this version does not know is loaded switched off.

**Every rule is for one file type.** A rule says which files it is for: any file, a kind (pictures, videos, music and
audio, documents, app installers, other files) or one format (JPEG, PNG, WebP, HEIC, AVIF, MP4, MKV, MP3, FLAC, M4A,
OGG, PDF, ZIP). It never matches a file of another type; the file type is read from the file's first bytes, not its
name. On top of that, a compress action only ever touches its own kind of file, whatever the rule says: compress
photo and compress screenshot only pictures, compress video only videos, compress music only music and audio. So a
music rule can never act on a JPEG, even one set to "any file". A rule whose file type does not fit its action
("compress music" for JPEG pictures) cannot be saved, and if one is found in the saved rules it is loaded switched off.

The built-in rules have fixed file types: the photo re-encodes are for JPEG, the lossless screenshot rule for PNG,
video for videos, music for music and audio; the picture categories, bursts, blur, sent copies and accidental shots
for pictures; installers for app installers; the area rules (thumbnails, temp files, trash, ...), exact duplicates
and old downloads for any file. Before, a built-in rule kept to its type only through its conditions (for example
"file type is png"), and a rule of your own had no type at all: "age more than 365 days -> compress music" would have
matched JPEGs too. The old-against-new test (`RulesEquivalenceTest`) still finds every option identical on files
that can occur in a scan; its random files no longer give a category to a video or a music bitrate to a JPEG, which a
real scan never does. A file outside the media folders (camera, screenshots, pictures, downloads, music, movies,
WhatsApp, installers) has no file type read during a scan, so a rule for a format does not match it.
Rules saved before file types existed load as "any file".

### How sure a delete is, and what may never go (4.6)

Every delete rule belongs to one of three groups (`core/Sureness`), and what it suggests is in that group:

| Group | Meaning | Built-in rules in it |
|---|---|---|
| **100% sure** | Nothing is lost | Copies (exact, sent), installers of an app you have, accidental shots, trash, leftovers and caches, expired statuses, old WhatsApp backups, **empty files**, **broken pictures** |
| **Most certain** | Past its date | Codes, old payments, expired tickets, old receipts, **photos of a shop's payment code** |
| **Your judgement** | Worth a look at each one | Everything else: blurry photos, bursts, greetings, memes, old downloads, extra installers of an app you don't have |

*How sure is it?* in a rule's editor moves it to another group; your own rules start in the last one. Nothing moves by
itself. The group sorts and labels what you see; it changes nothing about what is suggested.

**One protection that no rule can change** (`core/Protection`). Asked last, for every rule and for the trained model:
- a **favourite** is never suggested for deletion;
- an **ID document**, by either sorting, only as an exact copy;
- a picture sorted as **People**, or one Mirage saw people in, only as a copy (exact, sent, or a worse shot of the same moment).

Switching off *Favourite in your gallery* therefore does not open them to deletion, and the two people rules have no switch. What you
choose yourself for a file still counts.

New rules and changes in 4.6:
- **Empty file:** nothing in it, more than a day old, not hidden (`.nomedia` stays).
- **Broken picture:** a JPEG, PNG or WebP that the phone shows nothing of, although it was read to its end (`core/BrokenCheck`).
  A picture cut off halfway stays. So does one the app could not judge: HEIC and AVIF, rare kinds of JPEG, a read error, too
  little memory. More than a day old, not hidden.
- **Photo of a payment code:** a camera photo of a shop's UPI code goes after 7 days instead of being made smaller. Not with a
  face in it, not when it looks like a page, and not before its text was read. A stand names the payment apps, so it may be
  sorted as a payment: it goes too, but only when the words the app read are a stand's. **A payment that was made stays**
  (paid, successful, a transaction or UTR number, an amount, a date), and so does anything either reader calls a bill, receipt
  or ticket: the tag *Payment made, or a bill* (`payment_proof`, `TextRules.paymentProof`). One of the two readers seeing a
  payment is enough. Of what Mirage reads only that yes or no is kept (results format 20). A picture with a payment code that
  Mirage looked at before stays out of the rule until Mirage has looked again, at the next analysis.
- **Installers:** `.xapk` and `.apks` count too (`core/ApkBundle` reads which app and version, and unpacks nothing). For an app
  you have, every loose copy goes. For one you don't, **one stays**, the newest version, and only the others are suggested.
- **App caches under 1 MB** are left out.

Rules saved by 4.6.1 get the new conditions and keep the numbers you changed. `SurenessTest`, `NewRulesTest` and
`ApkBundleTest` check all of this; results format 19 saves whether a picture opens.

### The Rules screen

Open **Your rules** from the top of Settings. Your own rules come first, then the built-in ones by how sure they are, then those that make files smaller or keep them. Each row says which files the rule is for ("For JPEG pictures only"), its numbers ("older than 7 days"), what it does and its risk, and, once you have analysed your storage, how many files and how much space it matches right now. Everything that must be true is behind its info icon ("Picture category is Greetings & forwards", "Age more than 7 days", "Is chat or Telegram media"); your own rules show that on the row. Scanning is not repeated: the counts and the plan come from the scan already on the phone.

- **Switch a rule off or on** with its switch. A rule that is off suggests nothing; a rule that cannot run (it names a tag this version does not know) stays off and says why.
- **Change a built-in rule:** tap it. Its name, action and conditions are fixed, but its numbers (greetings after 3 days instead of 7) and how sure it is can change. **Reset to default** appears on a changed rule, in the list and in the editor.
- **Add a rule:** tap **Add a rule**. Give it a name, pick what it does (Delete, Compress photo, Compress screenshot (lossless), Compress video, Compress music, or Keep), pick its **File type** (any file, a kind or one format; the formats are listed under their kind), and add conditions. Each condition is a tag (shown by its plain label, such as "Age in days" or "Picture category"), a comparison that fits the tag (more than, at least, less than, is, is not, is one of; yes or no for yes/no tags), a value (a number with its unit, or a choice from the values the app knows plus the ones your scan has), and an optional NOT. All conditions must be true; for "or", write two rules.
- **Live preview:** under the form, "Matches 143 files, 1.2 GB" and a grid of the largest matching files update about a third of a second after each change. Tap a file to see its details, including every tag. It also says how many of the matches another rule already suggests, how many are ID documents (left out of a delete), and, for a compress rule, how many a built-in compress rule claims first (only the first compressing rule that matches a file counts). Without a scan the editor still works; it just says "Analyse your storage to see what this rule matches".
- **Delete a rule** from its row or from its editor; the button asks you to tap it a second time.
- **Advice from what you changed (new in 4.6)** (`core/RuleAdvice`, `app/Advice`). The page counts, for every rule, how often you
  chose something else than it suggested: from your clean-ups and your answers in a notification, as the trained model's dataset
  keeps them ("You changed 9 of its suggestions: 7 kept, 2 made smaller"). The rule with most, from 5 up, comes in a card on top:
  "You kept 7 files it wanted to delete. With 230 days instead of 180, this rule would have left out all 7. It would match 41 files
  instead of 53." **Try 230 days** opens the rule with that number filled in and its live preview; only **Save** changes it.
  **Leave it as it is** is quiet about that rule until there are 5 more.
  - The number is the nearest round one that leaves those files out. When at most one in five needs more than twice the step of the
    others, it is not included, and the card says so. With several numbers in a rule, the one that leaves the rule the most files
    of your scan. Without a number that helps, the card says that too.
  - Swapping which copy stays (another shot than the best one) is not a "no" to the rule and doesn't count (`CopyChoice.swapped`);
    keeping all of them does.
  - Only changes the rule would still suggest count. A new rule, or one that became another rule (another condition, action or file
    type), starts at none. Choices from before 4.6 don't say which rule they were about, so they don't count. What you agreed with
    is not all kept, so the app never says how large a part you changed.

When you save, the rules are stored on the phone (`rules.txt` in the app's private storage, written so that a crash cannot leave half a file; no file means the built-in rules) and the plan is rebuilt from the scan in memory. Your kept and approved decisions stay. An approval that named a suggestion that no longer exists (you switched that rule off) is ignored and not counted, and it comes back if the suggestion does. Each later analysis uses the saved rules.

**Safety limits the screen adds** (the core enforces the ones in the first list above as well):
- A rule needs a name that none of your other rules has (the name is how its suggestions are grouped; saving is refused for a duplicate, in any letter case), at least one condition, and every condition filled in.
- A delete rule needs at least one condition that says more than the kind of file. "Kind is image" or "File type is jpeg" alone is refused, so a rule cannot delete every picture.
- A delete rule that matches more than a quarter of all your scanned files shows a warning in words, and Save changes to **Save anyway**: you have to tap it a second time.
- A delete from your rule is still always "Your call": nothing happens without your confirmation, and the app never deletes anything itself.

## Build it yourself

**Android Studio:** open this folder, let it sync (AGP 8.5, JDK 17), then **Build → Build APK(s)**. The project has no dependencies beyond the Android framework.

**On GitHub (no setup):** the **Build APK** workflow (`.github/workflows/build-apk.yml`) runs `tools/build_offline.sh` on every push, and on demand from the Actions tab. It runs the image-compression tests first and the APK audit after. Each run makes two APKs, a release and a debug build (see **Debug and release builds**). Download them from the run's **Artifacts**. Android installs a new APK as an update only when it's signed with the same key. The workflow takes that key from two repository secrets (Settings → Secrets and variables → Actions): `SIGNING_KEY_PEM` (contents of `key.pem`) and `SIGNING_CERT_DER_B64` (`base64 -w0 cert.der`). Use the key the released 1.8.1 was signed with, so builds also install over that release. Without the secrets, each APK is signed with a one-off key and installs only after uninstalling the app. Each run's summary shows its certificate fingerprint. The key is never kept in the Actions cache: in a public repository, a fork's pull request could restore it. The Python packages the job installs are pinned by hash in `tools/ci-requirements.txt`, and the APK is uploaded only after it passes the audit.

**Mirage (optional for your own builds):** `bash tools/mirage/fetch.sh` downloads the model and the engine at pinned
hashes, and `ANDROID_NDK=<NDK r28+> bash tools/mirage/build_native.sh` builds the bridge; `build_offline.sh` then
includes both. Without them the app builds as before and the Lab says Mirage is not in this build. The workflow always
includes them.

**Without Android Studio:** `tools/build_offline.sh` builds it from javac, D8, aapt2 and a small Python v2 signer. The supplied APK was built this way, because Google's Maven was not reachable from the build machine. An APK you build yourself is signed with your own key, so uninstall the supplied one first.

## Layout

- `app/src/main/java/com/storageplanner/core/`: the algorithm in pure Java, with no Android imports.
  - **Scanner:** walk, duplicate check, media features.
  - **Classifier:** path rules.
  - **ImageFeatures:** perceptual hash and sharpness.
  - **PhotoQuality / EyeState:** which near-identical shot is better (faces, eyes, focus, light).
  - **FaceNet / Faces:** the YuNet face detector in plain Java, and the face list format (1.8).
  - **Sorter / ImageSignals / Codes / TextRules / PhotoCategory:** picture categories (1.6).
  - **Lab:** the Algorithm Lab's step-by-step runs (1.7).
  - **Sample:** Try on my pictures: picks pictures at random from each place and runs the sorting and the rules on them.
  - **Tags:** the named facts about every file (source, kind, age, blur, brightness, faces, duplicate, ...) shown on the details page, and a listing of them (label, type, unit) for the rule editor.
  - **Rule / RuleSet / BuiltInRules / RuleText:** the rule engine, the built-in rules, matches and checks for the Rules screen, and rules in words.
  - **TagLexicon / PictureIndex / PictureQuery:** search by tag (4.2): words, plurals and synonyms; the index of tags with posting lists, prefix search, ranking and suggestions; a query (TagLexiconTest, PictureIndexTest).
- `app/src/main/java/com/google/zxing/`: ZXing 3.5.3 decoding code (Apache-2.0, unmodified; encoders left out).
- `app/src/main/assets/licences/`: the texts the Open-source licences page shows: the app's own MIT licence (`LICENSE-app.txt`, kept identical to the root `LICENSE`; `tools/audit_apk.py` and `LicencesTest` check it), ZXing's licence and notice (copies of the files beside its source) and the WordNet licence. The list of components is `core/Licences.java`; `LicencesTest` checks every listed text exists.
- `app/src/main/assets/faces/`: YuNet's weights converted by `tools/facemodel/export_yunet.py` (MIT licence, in `LICENSE-yunet.txt`).
- `app/src/main/assets/ocr/`: the offline text reader (tesseract.js 7.0.0, tesseract.js-core 7.0.0, tessdata_fast English; Apache-2.0).
  - **UnitBuilder:** options (finds duplicates, bursts, blur, sent copies, then lets the rules decide per file; apps are decided in code).
  - **Rule / RuleSet / BuiltInRules:** the rule engine: conditions on tags, the built-in rules, the user's rules and their text format.
  - **FinalPlan / ReviewPlan / Piles:** what happens to every file, and the review's sections, groups and progress.
  - **ReviewMarks / Dwell / Settled:** what counts as reviewed, when a tile was looked at, and the files a clean-up is done with.
  - **DailyTime / Notices / Later:** when the daily notification is due, what may come in one and what is remembered of it, and the files with a day to delete them on.
  - **Swipe:** what a drag on a review card means.
  - **Sureness / Protection:** how sure a delete is (three groups), and what is never suggested for deletion.
  - **SortOrder:** the orders of a section, the installed apps and the biggest wins.
  - **BrokenCheck / ApkBundle:** whether a picture shows anything; which app is in an installer or bundle.
  - **Cleanup:** one clean-up as data: its files, what has happened to each, its text form, and how it is put right after the app was closed.
  - **BinCheck / Lasting:** the last check before the Recycle bin; the reasons a file is never made smaller.
  - **AppPlan / CopyChoice:** what is suggested for installed apps; what the ticks on Compare change.
  - **Screens:** what opens in place of a screen an older version saved.
  - **TestFolder:** test mode's folder, and what counts as inside it.
  - **Report:** sizes and dates in words.
  - **ResultStore:** versioned binary format for saved results (with checksum).
- `app/src/main/java/com/storageplanner/app/`: the Android layer. Screens: SetupScreen (Home), PlanScreen, TypeScreen and SectionScreen (Review plan), ConfirmScreen, ActingScreen, CleaningScreen and ChangesScreen (clean-up and history), ListScreen (installed apps), DetailScreen, CompareScreen, ViewerScreen, SearchScreen, SettingsScreen, RulesScreen and TrainScreen; Group holds the copies of one photo; Tick is the delete box; LabScreen and LabLog are the Algorithm Lab; OcrEngine runs the offline text reader; Session holds the results; PlanStore the plan and your choices; Saver is the one thread that writes the app's files; Thumbs, MeterView, MediaOpen.
  - **DailyJob / DailyCheck / NewShots / NoticeStore / NoticeTap / NoticeViews:** the daily notifications; **LaterPicker / LaterScreen:** delete later.
  - **CleanupRun / CleanupStore / TrashAction / HistoryStore:** carries out a clean-up, keeps its progress, moves files to the Recycle bin, keeps the history. CleanupSteps is its three steps on Home.
  - **Dev / TestMode / TestFiles / TestNotices / App:** the developer tools' gate, test mode and its files (debug builds).
  - **AndroidPlatform:** reads files and system stats.
  - **Calibrator:** measures how much smaller pictures get, with `core/Savings` (which pictures, the sum, the time) and the clean-up's own tool.
  - **MainActivity:** the UI, back stack and its restore after process death.
  - **Updater:** the update check, checked download and hand-off to the installer (the only network code); `core/Version` compares versions (UpdateTest).
  - **AnalysisService / AnalysisRunner / AnalysisState:** the foreground service, the pipeline and the live progress the screen observes.
  - **CompressCompareScreen:** the Lab's original vs compressed view: side by side, flip, and amplified difference.
- `app/src/main/java/com/storageplanner/tools/`: **tools** for the future action taker, never called by the planner. Today: image compression (ImageCompressor, HeifEncoder, Guard, Ssim, Exif, WebpMeta, CopyPaths). See its [README](app/src/main/java/com/storageplanner/tools/README.md).
  - **ResultFiles:** saves and loads results in app-private storage (AtomicFile).
- `jvmtest/`: runs the unchanged core on a desktop against the virtual phone from the study, plus classifier, plan (FinalPlanTest, ReviewPlanTest, AppPlanTest, CopyChoiceTest), what counts as reviewed (ReviewMarksTest, DwellTest), where a list opens again (PlaceTest), swipes on cards (SwipeTest), the daily notification and delete later (DailyTimeTest, NoticesTest, LaterTest), the last check before the Recycle bin on real files (BinCheckTest), the three groups and the fixed protection (SurenessTest), empty files, broken pictures and payment stands (NewRulesTest), installers and bundles (ApkBundleTest), the orders (SortOrderTest), saved-results (ResultStoreTest), restored screens (ScreensTest), test mode's folder (TestFolderTest), file tags (TagsTest), rules (RulesTest, RuleMatchTest for matches, wording and checks, and RulesEquivalenceTest against a copy of the old hard-coded builder), eye-model (EyeStateTest), photo-quality (PhotoQualityTest), face detector against OpenCV (FaceNetTest), picture-category (CategoryTest, TextRulesTest, PageTest for pages of paper and re-sorting), reader-bridge (OcrBridgeTest), Algorithm Lab (LabTest on real pictures; LabFilesTest for picked-picture slots and decode failures, no pictures needed; SampleTest for Try on my pictures; PhotoMetaTest for favourites, date taken, screenshot app, Motion Photos and code type; SceneTest for scene, aesthetic score, smiles and looking at the camera) and image-compression rules (CompressionTest) tests.
- `tools/eyemodel/`: how the eye model was trained and checked.
- `tools/test_ocr_page.py`: runs the app's offline text-reader page in Chromium the way the app serves it.
- `tools/ocr_assets.sha256`, `tools/face_assets.sha256`: pinned hashes of the text-reader and face-detector files (checked by the audit).
- `tools/facemodel/`: converts YuNet for the app, and records OpenCV's answers for FaceNetTest.
- `tools/mirage-groups/`: builds the word -> concept -> group table for Mirage's object names (`app/src/main/assets/mirage/mirage_groups.tsv`), with its review file and hand overrides.
- `tools/`:
  - **release.sh:** bumps the version, tags `vX.Y.Z` and pushes it (starts the Release workflow).
  - **apkbuild.py:** packager and v2 signer.
  - **strip_methodparams.py:** strips an attribute old D8 can't read.
  - **audit_apk.py:** independent APK audit.
  - **build_offline.sh:** the offline build.

## Licence

The app's own code is under the **MIT licence** (`LICENSE`, Copyright (c) 2026 pncodes10). The parts it bundles or downloads keep
their own licences: the Cactus engine and the Mirage model, Tesseract (tesseract.js), the Keras MobileNetV3 weights and ZXing
(Apache 2.0), YuNet (MIT), and WordNet (the table Mirage's names are grouped with was built from it). They are listed with what each
is used for, its copyright, source link and full licence text in the app's **Settings > About > Open-source licences** page
(`core/Licences.java`), and the licence texts sit in `app/src/main/assets/` (`mirage/`, `scene/`, `ocr/`, `faces/`, `licences/`).

## Known limits

- **Not run on a real device.** It was compiled against API 34 and the algorithm was tested on a desktop. The Android-specific code (permissions, decoding, system stats, the background service and notifications) has not run on a phone, so first-run issues are possible.
- **Background limits.** Some manufacturers (e.g. aggressive battery savers) can still stop a foreground service; the app then reports the interrupted scan. Results are only saved once a scan finishes.
- **Android/data is unreadable on Android 11+.** App data there is counted through system stats instead, so leftover files of uninstalled apps in that folder can't be found.
- **Face detection.** YuNet finds most faces, but faces in full profile, very small faces (eyes under about 6 px apart in the 640 px copy) and heavily covered faces can be missed; those shots are judged on focus and light only. Eyes that are looking down can read as closed. The detector has been checked against OpenCV on a desktop; its speed on a phone has not been measured yet.
- **Picture sorting is new and untested on a phone.**
  - The text reader runs in Android's WebView, which differs between phones; if it cannot start, pictures are sorted without reading text.
  - The first scan with sorting on takes noticeably longer. Estimated from desktop timings, not measured on a phone: about a quarter of a second per picture, plus one to three seconds for each picture whose text is read.
  - Only English letters are read, so Hindi and other scripts are not.
  - Greeting images are often missed.
- **The compression tools are tested on one phone only** (Galaxy S23 FE, Android 16). The HEIC writer depends on each phone's encoders. The path through a dedicated HEIC encoder hasn't run on a phone yet. See the [tools README](app/src/main/java/com/storageplanner/tools/README.md).
- **Cache clearing is manual.** Android doesn't let one app clear another app's cache, so you do it from each app's settings page.
