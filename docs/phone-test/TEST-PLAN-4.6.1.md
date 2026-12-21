# Phone test plan: Storage Planner 4.6.1

Written 21 Dec 2026. This is step 1 of the owner's sequence for the next public release:

1. **Test the current APK on the phone (this plan).**
2. The owner reviews photos, videos and the storage plan on the phone to make labelled data.
3. Train the model on those labels.
4. Test again with the trained model.
5. Publish the new APK to all users.

The tests marked **Gate** must pass before step 2 starts, because step 2 and step 3 depend on them (labels are saved,
exported and read by the trainer).

## What is under test

- **APK:** release [v4.6.1](https://github.com/pncodes10/storage-planner/releases/tag/v4.6.1) (18 Dec 2026), built
  from branch `claude/zealous-tesla-q2c7h2` (versionCode 56). `main` is still at 6 Dec and does not have 3.2.0–4.6.1.
- **Not yet tested on the phone:** everything from **3.2.0 to 4.6.1**. The last Phone Pilot checks recorded in the repo
  are from late November (`docs/WORKLOG-storage-algorithm-review.md`, `docs/PERF-background-slowdown.md`), and the
  5 Dec handoff (`docs/HANDOFF-2026-12-05.md`) lists 3.2.0, 3.3.0 and 3.3.1 as not tested. No later release has a test
  note. The owner did use **Train the model** on 5 Dec (339 labels, 3.4.0), so its labelling screen has run once.
- **Not in this APK (left out of this plan):**
  - 3.14.0 and 3.14.1 (plan sections as separate screens) live on another line: 8 commits that are not on
    `claude/zealous-tesla-q2c7h2`. Whether they ship is a decision for moving the release onto `main`.
  - Dropping the storage target (owner's decision, 20 Dec): not built yet, so Settings still shows the target.

## Safety rules for every session

- **Never tap "Clean up now", "Clean Now" or "Continue clean-up".** They move files to the Recycle bin. The finalize
  test stops on its confirm screen and taps **Look again first**.
- No Google sign-in and no OAuth setup. Free up space only opens Google Photos' own screen, which is backed out of.
- **Clear all app caches**: open Android's dialog to see it appears, then press Back. Never confirm it.
- Lab compression makes test copies only (in `Download/StoragePlanner/`); originals stay.
- Plan decisions are training data for step 2. A test that changes one picture's action undoes it straight away, and
  no test gives a Train the model label.
- Starting a **new** analysis clears the "reviewed" marks (not your decisions). Use the existing plan when there is
  one; start a new analysis only with the owner's OK.
- The Phone Pilot address and token are never written to a file or committed.

## Before each session (owner, about 5 minutes)

1. Charge the phone; set aside about an hour.
2. Open Phone Pilot, turn on its accessibility service, tap **Start Wi-Fi bridge**, and in Termux run
   `cloudflared tunnel --url http://localhost:8765`. Share the address and token in the chat.
3. Follow the chat from a laptop, not the phone, and leave the phone unlocked and untouched.
4. First session only: install 4.6.1 (Home > **Check for updates**, then tap **Install** when Android asks).

## Sessions

| Session | Tests | Needs |
|---|---|---|
| 1 | T01, T02, T05, T08, T16, T17, T21, T23 (all scripted, about 15 min), then T03/T04 if a new analysis is OK | 4.6.1 installed |
| 2 | T06, T07, T09, T10–T15 | a finished analysis with Mirage tags |
| 3 | T18, T19, T20, T22 (Gate), T24 photo category test | the T24 pictures on the phone |

## Test cases

Scripts are in `tools/phone-test/scripts/` and run with `python3 phonectl.py run <script>`. "Agent" means driven step
by step with Phone Pilot commands, because the screen depends on the phone's data.

### A. Install and basics

| ID | From | What changed | How | Pass when |
|---|---|---|---|---|
| T01 | 4.6.1 | The release to test | Home > Check for updates, owner taps Install; then `01-version.yaml` | Settings shows 4.6.1 |
| T02 | 4.5.0 | Open-source licences page | `02-licences.yaml` | "This app" (MIT) and "Parts made by others" list Mirage, YuNet, ZXing; a licence text opens |

### B. Analysis, Home and the review flow (4.0 redesign)

| ID | From | What changed | How | Pass when |
|---|---|---|---|---|
| T03 | 3.3.0 | Progress ring and shimmering bar | Agent, only if a new analysis is OK: Start analysing / Analyse again, screenshots at 3 moments, Pause, Carry on | The ring's percentage moves and the bar's highlight moves; both stop when paused |
| T04 | 4.0.0 | Home idle / running / done states | Agent during T03: check Pause, Stop, Found so far, "Review plan (found so far)" (it pauses and opens the plan); after it ends `05-home-inside-apps.yaml` | Each state shows its cards; "Review plan (found so far)" pauses the analysis |
| T05 | 4.0.0 | Review plan screen | `03-review-plan.yaml` | Delete / compress / keep split, "Reviewed X of Y" bar, type cards lead with the planned figures, Continue reviewing opens a section with Grid and Cards |
| T06 | 4.0.0 | Type and section screens | Agent, in one small section the owner names: Grid and Cards; the + and - zoom buttons; tap a file to switch it to keep, then tap again to put it back; long-press shows Keep / Compress / Delete (Back out); scroll a few rows | The tapped file returns to its suggestion; scrolled files get counted ("Reviewed" goes up); the section's tick appears only when all its files are reviewed |
| T07 | 4.0.0 | Copy cards | Agent, in Exact copies or Shots of the same moment, Cards view: tap a smaller copy | It swaps into the large window; the best copy keeps its star; "Delete the N others", Keep all and Compress all are shown (none tapped); Compress is greyed where it cannot shrink |
| T08 | 4.6.0 | Finalize only the reviewed files | `04-finalize-scope.yaml` (stops at the confirm screen) | The screen names how many reviewed files it covers and says the others stay; with nothing reviewed the button is greyed and says so |
| T09 | 3.9.0 | More hidden junk, Inside your apps | `05-home-inside-apps.yaml`; agent opens Leftovers and Clear all app caches (Back out of Android's dialog) | Inside your apps shows both rows; video and music apps over 500 MB are listed if there are any; Leftovers lists the new kinds found on this phone, risky ones as Your call |

### C. Search and tags (4.2–4.4)

| ID | From | What changed | How | Pass when |
|---|---|---|---|---|
| T10 | 4.2.0 | Search by tag | `07-search.yaml`; agent also opens it from the search icon on Review plan, types "do" and tries the date and size filters | Tag chips with counts; suggestions while typing; coverage line "X of Y pictures analysed"; filters narrow the grid |
| T11 | 4.2.0 | Act on found pictures | Agent: Select one found picture, Keep, then Undo | The choice is applied and Undo puts it back ("Undone.") |
| T12 | 4.3.0 | Show tags panel, Open in Algorithm Lab | Agent: tap a found picture, Show tags, tap a tag; then Open in Algorithm Lab | The panel lists kind, scene, Mirage's objects with scores, people, text, plan tags; matched tags highlighted; the tapped tag joins the search; the Lab opens with that picture |
| T13 | 4.3.1 | Mirage scene as named fields | `07-search.yaml` ("weather" finds nothing, "night" shows night photos); agent checks "time" and "surface" too | Field names find nothing; values do; the tags panel lists each scene word once with its field |
| T14 | 4.4.0 | Mirage object groups | `07-search.yaml` ("vehicle"); agent tries "car", "people", "man" and opens Show tags on a car | "vehicle" finds suv/car/bus pictures; "car" finds the suv; "people" finds man and woman; the panel shows the concept ("car · same as suv") and the group |
| T15 | 4.4.0 | Unknown Mirage names logged | Agent: Algorithm Lab log after T14 | Lines "Mirage names without a group" are there if Mirage named anything the table lacks (none is also fine) |

### D. Learning and the trained model (3.2–3.13, 4.6.1): what steps 2–4 rely on

| ID | From | What changed | How | Pass when |
|---|---|---|---|---|
| T16 | 3.2.0, 3.3.1 | Learning from your changes | `06-settings-learning-model.yaml` (opens Forget, then Cancel) | Learning shows "Learn from my changes" and what was learned or "Nothing learned yet"; Forget asks first |
| T17 | 3.5.0, 3.11.0, 3.13.0 | Trained model downloaded and used | `06-settings-learning-model.yaml`; agent taps Check for a new model and opens one picture's details in the plan | Trained model shows version 4 with "Tested on …"; the check finds nothing newer (model-4 is the newest release); a picture's card says what the model thinks |
| T18 | 3.12.0 | The model trains on the phone | Agent: Settings > Train now on my reviewed pictures (needs 20 reviewed pictures), then Use the published model | Either "In use: trained on this phone on …" or the reason it kept the published model; Use the published model goes back ("Using the published model again.") |
| T19 | 3.6.0 | Lab: trained model on one picture | Agent: Algorithm Lab, pick one picture (owner picks in the picker), "Trained model: keep, compress or delete?" | Probabilities for keep / compress / delete, the rules' suggestion, whether it would change the plan and why, and the tags that pushed it |
| T20 **Gate** | 3.4.0, 3.10.0 | Train the model screen, Extra compress | `09-train-the-model.yaml`; agent checks Download CSV is offered (or "Download the CSV when the analysis is done.") | Keep / Compress / Extra compress / Delete in two rows, the analysed counter moves, no label is given |
| T21 **Gate** | 3.8.0 | Export plan decisions | Agent: Settings > Export my plan decisions (CSV), read the file's first line from `Download/StoragePlanner/` with the owner's file manager or the share sheet | A CSV is written; it has the source and weight columns; the row count matches the toast |
| T22 **Gate** | 4.6.1 | Decisions written when the app goes to the background | Agent: in the plan, set one picture to Keep, press Home at once, reopen, export decisions (T21): the row is there; then put the picture back to its suggestion | The decision survives going to the background; the picture is back to its suggestion afterwards |

### E. Google Photos (4.1.0)

| ID | From | What changed | How | Pass when |
|---|---|---|---|---|
| T23 | 4.1.0 | Google Photos screen, Takeout check | `08-google-photos.yaml`; agent: Free up space on this phone (Back out of Google Photos), then in developer mode Make a sample export, Pick the Takeout zip files (owner picks `Download/StoragePlanner/takeout-sample.zip`), wait, See what to delete, tap Stop once on a second run | The check runs with a notification; findings show Exact copies, Similar shots, Blurry photos, Big videos, Screenshots; Stop stops within about a second; "Your Google account (optional)" is not needed |

### F. Photo category test with the Drive photos (T24)

**Why:** the picture categories decide many suggestions (accidental shots, forwards, screenshots, documents), and
sorting on a phone has not been compared with the desktop since 4.0. The owner's **"Photos dataset"** folder in Google
Drive (1,219 files) is already labelled and tagged on a desktop with the same sorting code (`dataset/v2/batches/`:
1,000 pictures, each with the desktop's `category`). Running the same pictures through the phone's sorting shows
whether the phone agrees.

**The sample:** `tools/phone-test/pick_category_sample.py` picks 46 pictures (fixed seed) into
`docs/phone-test/category-sample.csv`, covering every category the desktop found (people, photo, document, graphic,
qr, accidental, screenshot), in three rounds because the Lab takes 20 pictures at a time and treats a picture by its
place:

| Round | What | Lab setting | Pictures |
|---|---|---|---|
| A | WhatsApp images (IMG-…-WA… names) | treated as WhatsApp image from the name | 20 |
| B | Camera and Pictures-folder photos | Treat as: Camera photo | 20 |
| C | Screenshots | treated as screenshot from the name | 6 |

No ID documents are in the sample. Only the 46 sampled files are used; nothing else is copied out of Drive, and the
pictures are never committed (only their names and Drive ids, which are already in `dataset/v2/`).

**Preparation (once, owner or agent with the owner's OK):** put each round's pictures on the phone in
`Download/SP-CategoryTest/A`, `/B` and `/C`. Two ways:
- On a computer: open the "Photos dataset" folder in drive.google.com, search each file name from the CSV, download
  them, and copy the three folders to the phone's `Download/` over USB.
- Or Claude makes a private folder "SP category test" in the owner's Drive with copies of the 46 files in A, B and C
  (this needs the owner's yes, since it writes to Drive), and the owner downloads it on the phone.

**Run (about 20 minutes):** `tools/phone-test/category_round.sh A`, then `B`, then `C`. Each round opens the Algorithm
Lab, asks the owner on the phone to select the round's folder in the picker (the system picker ignores automated
taps), runs **Rules on each picture**, and saves the Lab's text to `category-round-<round>.txt`. Then:

```
python3 tools/phone-test/compare_categories.py category-round-A.txt category-round-B.txt category-round-C.txt
```

It prints each picture's desktop and phone category and writes `docs/phone-test/results/category-YYYYMMDD.csv`.
The desktop tagging did not read text, so a phone category that comes from reading text (chat, payment, ticket,
receipt, bill, greeting, one-time code) where the desktop said screenshot, document, graphic or photo counts as
"finer", not as a difference. The same output also shows the faces "not sure of" line from 3.7.0's face recheck
for pictures with faces.

**Pass when:** at least 90% are the same or finer, and **no** picture the desktop calls people or document lands in a
category whose rules suggest deleting (accidental, greeting, one-time code, other screenshots); the script exits 1 and
lists any such picture as RISK. Every difference goes into the results with a screenshot of the Lab text, for
step 3's training notes.

## Reporting

For each session: a table of test, result (pass / fail / blocked), what the screen showed, and the PASS/FAIL output
of each script. Failures are reported with the script's saved screenshot, and told apart from Phone Pilot or tunnel
problems. Results go in `docs/phone-test/results/` on this branch.
