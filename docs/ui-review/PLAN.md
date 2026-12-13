# Storage plan review: sections as separate screens (UI plan)

Goal: replace the single cluttered type screen (`PlanTypeScreen`, tabs + one giant mixed list) with three simple levels:

```
Your plan (file types)  ->  <Type> sections  ->  <Section> (only its files)
     PlanScreen             PlanSectionsScreen     PlanSectionScreen (renamed PlanTypeScreen)
```

Nothing changes in stored data (`finalplan.tsv`, learner, decisions). Only one SharedPreferences key is added (reviewed sections).

## 1. Problems seen in docs/ui-review/before/

- Three tabs, three tool buttons, a two-line hint, then thousands of rows mixing ~10 reasons in one scroll (04-photos-and-images-01..05).
- Internal wording: "Burst near-duplicates", "WhatsApp Sent copies", "Re-encode photos (HEIC/WebP)".
- Every sub-group repeats "Compare" and "Similar"; every reason header repeats "Tick all".
- Bug: the same reason header appears more than once ("Burst near-duplicates · 11 of 12" and later "· 283 of 283"). `load()` starts a new header whenever `FinalPlan.group()` changes between neighbouring rows. `copiesTogether()` pulls copies from another reason (for example WhatsApp copies of a burst) into the middle of a reason, so the header splits. Building sections by key (below) fixes it.

## 2. Screen map and wireframes

### 2.1 Your plan (PlanScreen): small changes only

```
+------------------------------------------+
| <-  Your plan                       [gear]|
| [hero: You can free up 9.9 GB ... bar]    |
| BY FILE TYPE                              |
| Tap a type to review it, one group at a   |
| time.                                     |
| +--------------------------------------+ |
| | [img] Photos & images              > | |
| |       19,317 files · 25.58 GB        | |
| |       Frees 9.9 GB · 3 of 9 reviewed | |   <- new line (or "All reviewed ✓" in green)
| |       Delete 4,189 Compress 3,123 ...| |   <- chips unchanged
| +--------------------------------------+ |
| ... Videos, Music, Documents, APK, Other  |
| Installed apps                            |
| [ Finalize plan ]   [ Start over ]        |
+------------------------------------------+
```
- `typeRow()` pushes `new PlanSectionsScreen(a, type)` instead of `PlanTypeScreen`.
- The hint text becomes "Tap a type to review it, one group at a time."
- Start over also clears the reviewed marks (`PlanSections.clearReviewed` / `PlanStore.clearReviewed`).

### 2.2 Type sections (NEW PlanSectionsScreen): one card per reason

```
+------------------------------------------+
| <-  Photos & images                       |
| +--------------------------------------+ |
| | 19,317 files · 25.58 GB              | |
| | You can free 9.9 GB here             | |
| | [=====-------]  3 of 9 reviewed      | |
| | [      Review next: Duplicates     ] | |  primary pill; "All reviewed ✓" when done
| +--------------------------------------+ |
| (if finalized: slim banner "The plan is   |
|  final." [Edit plan])                     |
| SAFE TO REMOVE                            |
| +--------------------------------------+ |
| | Duplicates                      ✓  > | |  ✓ = reviewed
| | Exact copies; one copy is kept.      | |
| | [t][t][t][t]                         | |  4 biggest files (icon tile for non-images)
| | 412 photos · 1.1 GB · all deleted    | |  decision summary
| +--------------------------------------+ |
| | Sent on WhatsApp                   > | |
| | Copies WhatsApp made; originals stay | |
| | [t][t][t][t]                         | |
| | 2 photos · 2.5 MB · all deleted      | |
| +--------------------------------------+ |
| WORTH A LOOK                              |
| | Similar shots  · 283 · 2.25 GB ·     | |
| |   281 of 283 deleted                 | |
| | Blurry photos ...                    | |
| MAKE SMALLER                              |
| | Smaller photos · 3,123 · frees 4 GB  | |
| YOUR OWN PICKS                            |
| | You chose to delete · 12 photos      | |
| +--------------------------------------+ |
| | Kept files                         > | |  always last; count of action==keep
| | 12,005 files · 14.2 GB · nothing     | |
| | changes                              | |
| +--------------------------------------+ |
+------------------------------------------+
```
- Decision summary per card: "all deleted" / "281 of 283 deleted" / "all kept" (red, partial, or green text). For compress sections: "compressed".
- When a type has no action sections: show an empty-state line "Nothing suggested for <type>." plus the Kept card.

**Single-section types still show this screen (decision).** It is the only place for review progress and for Kept files. It keeps Back behaviour predictable and costs one tap on small types (APK: 10 files). "Review next" makes that tap obvious.

### 2.3 Section screen (PlanSectionScreen): only one reason's files

```
+------------------------------------------+
| <-  Similar shots                         |
| Photos taken seconds apart that look      |
| almost the same. The best one is kept.    |
|                                   More v  |  expands Techniques.info(what + how)
| 283 photos · 2.25 GB · 281 deleted ·      |
| frees 2.2 GB                              |  live (updateSummary)
| [ Delete all 283 ]  [ Keep all ]          |  replaces All / None / Tick all
| ( Grid | One by one )                     |  replaces "▭ Cards"
| (tip, once: Tap a photo to keep it.       |
|  Hold to look closer.  [x])               |
| +--------------------------------------+ |
| | 4 shots of the same moment ·         | |  Sub row: tap = SimilarScreen (chevron),
| | 1 deleted              [Compare]   > | |  button = Compare
| +--------------------------------------+ |
| [★ best][   ][ x ]                        |  3-wide grid, unchanged Cell
| [   ]                                     |
| ...                                       |
| [ Undo ]                 [   Done   ]     |  Done = pop back to sections
+------------------------------------------+
```
- No group headers ("h" rows) inside action sections: the screen is the section.
- Sub-groups ("s" rows) stay for copy sections (duplicates, bursts, sent copies).
- **Kept files mode** (key `@kept`): title "Kept files".
  - Blurb: "These stay as they are. Pick any to delete or compress instead."
  - Toolbar: "Select" / "Done", as today.
  - Headers stay (keep groups, renamed below).
  - Bottom bar: "Delete N" / "Compress" when picked.
- **One by one mode**: the existing card mode, limited to this section's files.
  - Right swipe = the section action, left = keep, plus undo.
  - The end card text becomes "You've gone through all N here."
  - It gets a "Back to sections" button next to "Start again".

## 3. Section naming and order

Section key for an entry (new `PlanSections.section(e)`):
1. If `e.suggested != null` and `e.suggestedAction` is not keep: the key is `e.suggested.technique`. A file you unticked stays in its section, shown unticked; a file you moved to another action stays too, with that action's badge.
2. Else, if `e.action` is not keep: the key is `FinalPlan.group(e, e.action)`. That gives "You chose to delete" / "You chose to compress" / `MODEL_DELETE` / `MODEL_COMPRESS` / `LEARNED_COMPRESS`.
3. Else: `@kept` (the action is keep and no rule suggests anything).

The section's action is the most common `suggestedAction` of its entries for rule sections. For rule-2 keys it is the entries' action. Band: `safe` if every entry's `suggested.risk <= Option.R1` and the action is delete; `look` for other deletes; `smaller` for compress; `own` for rule-2 keys. Order: by band, then by bytes freed if all were done (sum of the option's saved value), descending.

| Internal key (Techniques / FinalPlan) | Friendly title | One-line explanation | Band |
|---|---|---|---|
| DUPLICATES "Exact duplicates" | Duplicates | Exact copies of the same file; one copy is always kept. | safe |
| SENT "WhatsApp Sent copies" | Sent on WhatsApp | Smaller copies WhatsApp made of photos you sent; the originals stay. | safe |
| INSTALLED_APK | Installers you've used | Setup files for apps that are already installed. | safe |
| WA_BACKUP | Old WhatsApp backups | Older chat backups; WhatsApp keeps the newest. | safe |
| JUNK / CACHE / TRASH / TELEGRAM | Leftover junk / App caches / Already deleted / Telegram downloads | (first sentence of Techniques.info what) | safe |
| BURSTS "Burst near-duplicates" | Similar shots | Photos taken seconds apart that look almost the same. The best one is kept. | look |
| BLURRY | Blurry photos | Much softer than your other photos. Some may be on purpose. | look |
| ACCIDENTAL | Accidental shots | Very dark, covered or shaky shots, usually by mistake. | look |
| ACCIDENTAL_CLIPS | Clips taken by mistake | Very short, dark or shaky clips with nobody in them. | look |
| OTP_SHOTS | One-time code screenshots | Login codes stop working within minutes. | look |
| OLD_PAYMENTS | Old payment screenshots | Payment confirmations older than 3 months. | look |
| EXPIRED_TICKETS | Past tickets | Tickets for trips and shows that are over. | look |
| GREETINGS | Greeting images | Good-morning and festival images from chats. | look |
| FORWARDS | Memes and forwards | Memes and posters received in chats, over a week old. | look |
| FORWARD_VIDEOS | Old forwarded videos | Videos forwarded to you in chats. | look |
| REFERENCE | Photos to remember something | Signs, labels and screens snapped months ago. | look |
| OLD_DOWNLOADS | Old downloads | Not opened for 6+ months, or installers for removed apps. | look |
| PDF_TICKETS / PDF_PAYMENTS / PDF_CODES | Past tickets (PDF) / Old receipts and bills / Old code PDFs | (from info) | look |
| PDF_LARGE_READING / PDF_LARGE_OLD | Big books and manuals / Big old PDFs | (from info) | look |
| PICKED | Pictures you picked | Pictures you chose to delete while browsing. | look |
| PHOTOS "Re-encode photos (HEIC/WebP)" | Smaller photos | Saved in a modern format that looks the same and takes less space. | smaller |
| CHAT_IMAGES | Smaller chat images | Same look, less space. | smaller |
| SCREENSHOTS | Smaller screenshots | The same pixels in a smaller file. | smaller |
| VIDEOS "Re-encode videos (HEVC)" | Smaller videos | Same look at about half the size. | smaller |
| MUSIC | Smaller music | 128 kbps sounds the same to most people. | smaller |
| PDF_SCANS / PDF_PICTURES | Smaller scanned PDFs / Smaller picture PDFs | (from info) | smaller |
| "You chose to delete" / "…compress" | Your picks to delete / Your picks to compress | Files you chose yourself. | own |
| MODEL_DELETE / MODEL_COMPRESS | Suggested from your habits | The app learned this from your past choices. | own |
| LEARNED_COMPRESS | Compress instead (learned) | You usually compress these rather than delete. | own |
| any other (user rule technique) | the technique text itself | first sentence of Techniques.info, else "" | by action |

(Verify each constant name against core/Techniques.java and core/FinalPlan.java; skip any that do not exist.)

Keep-group headers inside Kept files (from `FinalPlan.group(e, KEEP)`): "You chose to keep" → "You chose to keep these"; LEARNED_KEEP → "Kept from your habits"; MODEL_KEEP → "Kept by the trained model"; "Nothing to do" → "Nothing suggested".

## 4. What moves where

| Before | After |
|---|---|
| Delete / Compress / Keep tabs | Gone. Sections carry the action. Keep → "Kept files" card at the bottom of the sections screen. Counts stay as chips on Your plan. |
| "▭ Cards" button | "Grid / One by one" toggle on the section screen (same `cards` pref). |
| All / None | "Delete all N" / "Keep all" bar on the section screen (`setAll(tab, true/false)`). |
| Per-header "Tick all / Untick all" | Not needed: one section per screen, so the bar above does it. |
| Long status hint | One-time tip (`Ui.tip`, pref `plan_tip_seen`). The live count stays as the short summary line. |
| Compare + Similar on every sub-group | Compare button stays. Similar = tap the sub-group row (chevron, content description "See all similar"). |
| Reason explanation (only on cards' analysis) | One-liner on the section card and screen, "More" for the full what/how. |
| Select (Keep tab) | Kept files screen toolbar. |
| "The plan is final" banner + Edit plan | On both the sections and section screens (same `drawBanner`). |
| Undo | Bottom bar of the section screen (per-screen stack, as today per tab). |

## 5. Implementation steps

### Step 1. core/PlanSections.java (new, pure Java, no Android)
- `public static final String KEPT = "@kept";`
- `public static String section(FinalPlan.Entry e)`: the rules in section 3.
- `public static final class Section { String key, action, band; List<FinalPlan.Entry> entries; int done /* entries whose action == section action */; long bytes, saved /* sum of saved() for done */, potential; }`
- `public static List<Section> sections(List<FinalPlan.Entry> all, String type)`: action sections only, already ordered by band and potential.
- `public static List<FinalPlan.Entry> entries(List<FinalPlan.Entry> all, String type, String key)`. For KEPT, use the entries with `KEEP.equals(e.action)` (same as `FinalPlan.tab(..., KEEP)`), so unticked files appear in both their section and Kept, as today. Keep the `FinalPlan.tab` sort: biggest first; for KEPT, grouped by `FinalPlan.group`.
- `title(String key)`, `blurb(String key)`, `band(...)`, `keepGroupTitle(String group)`: a static map from the table above. `blurb` falls back to the first sentence of `Techniques.info(key).what`, then "".
- Add checks to jvmtest/.../FinalPlanTest.java:
  - a duplicate and a burst land in different sections;
  - an unticked file stays in its section;
  - a chosen delete with no rule lands in "You chose to delete";
  - keep files land in KEPT;
  - the order is safe before look before smaller before own;
  - an unknown technique gets its own text as the title.
- CI compiles core/ by glob, so no workflow change is needed.

### Step 2. Reviewed marks (app/PlanStore.java, additive)
- `static boolean reviewed(Context, String type, String key)`, `static void markReviewed(...)`, `static void clearReviewed(Context)`.
- Store them in prefs "finalplan", StringSet `reviewed_sections`, entries `type + "\t" + key`.
- Call `clearReviewed` from `PlanStore.reset()` and when a new analysis replaces results (wherever `invalidate()` follows a fresh scan; if unsure, only on reset).
- No change to finalplan.tsv, learner.tsv or decisions.tsv.

### Step 3. PlanSectionsScreen.java (new, about 300 lines)
- Constructor `(MainActivity a, String type)`. Call `PlanStore.markSeen(a, type)` here: this moves from PlanTypeScreen's constructor and keeps the same finalize-teaching semantics.
- `title()` = `FinalPlan.typeLabel(type)`; `descriptor()` = `"plansections:" + type`.
- `build()`: ScrollView → LinearLayout `content`; `refresh()` rebuilds it (also on resume/return from a section). A handful of sections, so plain views are fine; the files themselves are never listed here.
- Summary hero (`Ui.card`): totals from `FinalPlan.totals(entries, type)`; "You can free X here" = `t.freed()`; `Ui.progress(a, reviewed/total, ...)`; "Review next: <title>" pill (`Ui.pill`, primary) → push the first unreviewed section, else the first section.
- Finalized banner: copy `drawBanner()` from PlanTypeScreen (extract to a shared static helper, e.g. `PlanSectionScreen.lockBanner(a, Runnable onEdit)`).
- Band labels via `Ui.sectionLabel`. Section cards are built on `Ui.card`:
  - title (16 bold), with a `ic_check_circle` icon in green when reviewed (or a "✓" text if no such drawable), plus a chevron;
  - blurb (13, text2, max 2 lines);
  - a strip of 4 thumbnails, 56dp, `Thumbs.load(iv, f, dp(56))`, only when the file is image or video; else `Ui.iconTile(PlanScreen.iconRes(type), PlanScreen.tint(type))`;
  - a summary line coloured with `PlanScreen.color(action)`;
  - content description "Similar shots, 283 photos, 2.25 GB, 281 of 283 will be deleted, reviewed. Double tap to open."
- Kept files card always last (when the count is above 0) → `new PlanSectionScreen(a, type, PlanSections.KEPT)`.

### Step 4. PlanTypeScreen → PlanSectionScreen (git mv, then edit)
- Fields: replace `action` (tab) with `final String key` plus `String action` computed in `load()`: KEEP for KEPT, else the section's action. Keep `cards`, `picked`, `picking`, `cardAt`, `undo`, the adapter and all inner classes.
- Constructor `(a, type, key)`: `PlanStore.markReviewed(a, type, key)` and also `markSeen` (so a restored stack still marks the type).
- `descriptor()` = `"plansection:" + type + ":" + key`. `title()` = `PlanSections.title(key)` or "Kept files".
- `build()`: replace `tabs` with `head` (blurb + More expander + summary). Delete the "open on the first tab" logic and `hasSuggested()`.
- `load()`:
  - `tab = copiesTogether(PlanSections.entries(all, type, key))`; derive `action`.
  - Emit "h" rows only when `KEPT.equals(key)`, using `PlanSections.keepGroupTitle(FinalPlan.group(e, KEEP))`.
  - Keep the "s"/"c" logic unchanged.
- `drawTabs()`: delete. `apply()`/`undoLast()`/`decide()` call `drawHead()` instead; it only refreshes the summary numbers.
- `drawTools()`:
  - Row 1, action sections only: "Delete all N" (filled `PlanScreen.fill(action)`) and "Keep all" → `setAll(tab, true/false)`. Labels use `FinalPlan.actionLabel(action)`; show disabled when all are already done.
  - Row 2: segmented "Grid | One by one" (new `Ui.segmented`), plus "Select" / "Done" when KEPT.
- `updateSummary()`: drop the "tap to untick, long-press to look" suffixes. Add the Done button (primary, pops back) to `bottom` beside Undo.
- `Header` class: remove the flip button. `Sub`: remove the Similar button; set the row click → `a.push(new SimilarScreen(a, focus))`, add a chevron and keep Compare.
- `show()` empty text: "Nothing left here." with a "Back to sections" button (this also covers a stale restored key).
- `showCard()` end view: add a "Back to sections" button. Everything else in card mode is unchanged.
- One-time tip: on first open, add `Ui.tip(a, "Tap a photo to keep it. Hold to look closer.", onClose)` above the body; set pref `plan_tip_seen`. In Kept mode the wording is "Tap to look. Select to delete or compress some."

### Step 5. MainActivity.fromDescriptor (lines 185-225)
```java
if (d.startsWith("plansections:")) return new PlanSectionsScreen(this, d.substring(13));
if (d.startsWith("plansection:")) { String[] p = d.split(":", 3); return p.length == 3 ? new PlanSectionScreen(this, p[1], p[2]) : null; }
if (d.startsWith("plantype:")) { String[] p = d.split(":", -1); return p.length >= 2 ? new PlanSectionsScreen(this, p[1]) : null; } // stacks saved by older versions
```
Check "plansections:" before "plansection:" (prefix overlap). The split limit of 3 matters: keys contain ':'. Grep for any other `PlanTypeScreen` reference.

### Step 6. Ui.java helper
- `static LinearLayout segmented(Context c, String[] labels, int selected, OnPick onPick)`: a row of chips in one rounded bordered track; the selected chip is accent-filled. Define `interface OnPick { void pick(int i); }` in Ui.
- Reuse existing card, pill, sectionLabel, progress, tip, iconTile, statusDisc (verify they exist; add minimal versions if not).

### Step 7. PlanScreen
- `typeRow`: push `PlanSectionsScreen`. Add a subtitle line "Frees X · n of m reviewed", or "All reviewed ✓" in `Ui.green`. Change the hint text.
- `reset` handler: `PlanStore.reset` already clears the reviewed marks (step 2).

### Step 8. Release
- Version bump **minor**: 3.8.0 → 3.9.0. Visible change to how the plan is reviewed, new screens, no stored-data change, nothing removed.
- Follow .claude/CLAUDE.md: APK link, release, Phone Pilot test.

## 6. Performance notes
- `PlanSections.sections()` makes one pass over `PlanStore.entries()` (about 30k entries on the test phone): a HashMap keyed by section, O(n). Run it in `refresh()` only, not per card.
- Thumbnails: 4 per card, about 15 cards. `Thumbs.load` is already async and cached.
- The section screen keeps ListView + BaseAdapter with view recycling. "Kept files" builds `rows` like the current Keep tab does today, so cost is unchanged.
- `copiesTogether` and the Group lookups now run on one section, not a whole tab, so they are faster.

## 7. Manual test checklist (phone, real scan)
1. Your plan: each type row shows "Frees … · 0 of N reviewed". Tapping Photos & images opens the sections screen, not tabs.
2. The sections screen shows the bands in order (Safe → Worth a look → Make smaller → Your own picks), friendly titles, thumbnails, counts and sizes that add up to the type's Delete/Compress chips, and Kept files last.
3. "Review next" opens the first section. Going back shows ✓ on it, the progress reads 1 of N, and the button names the next section.
4. Similar shots shows only bursts (each burst once, ★ best first) and no header twice. Compare opens CompareScreen; tapping the burst row opens SimilarScreen.
5. Tapping a cell unticks it: the summary updates and Undo appears. Undo restores it. Long-press opens the viewer.
6. "Keep all" then "Delete all": counts update on screen, on the sections card after Back, and on the Your plan chips. Undo reverts a bulk change in one step.
7. One by one: swipe right deletes, left keeps, the ↶ button works, and the end card offers "Back to sections". The Grid/One-by-one choice persists across sections and restarts.
8. Kept files: the groups have friendly titles. Select → pick 3 → "Delete 3": the files now count in "Your picks to delete".
9. Compress section (Smaller photos): ticks are compress-coloured; a file moved to Delete elsewhere shows as not ticked here.
10. Videos, Documents, APK (one section) and Other files all open their sections screen. A type with nothing suggested shows the empty line plus Kept files.
11. Finalize on Your plan, then open a section: the banner shows, taps toast "The plan is final…", and Edit plan unlocks.
12. Start over clears the ✓ marks and the decisions.
13. Process death: restored stack goes section → sections → Your plan. An old `plantype:image:delete` restores to the sections screen.
14. TalkBack: section cards read title, counts, decision and reviewed state; the segmented toggle announces "selected".
15. Learner still records changes (path unchanged through `PlanStore.set` and `markSeen`).

## Critical files
- app/src/main/java/com/storageplanner/app/PlanTypeScreen.java (→ PlanSectionScreen.java)
- app/src/main/java/com/storageplanner/app/PlanScreen.java
- app/src/main/java/com/storageplanner/app/MainActivity.java (fromDescriptor 185-225)
- app/src/main/java/com/storageplanner/core/FinalPlan.java (group/tab, used by new core/PlanSections.java)
- app/src/main/java/com/storageplanner/app/PlanStore.java (reviewed marks, markSeen, set)
- jvmtest/com/storageplanner/test/FinalPlanTest.java
