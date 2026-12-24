# Deleting the flagged photos from Google Photos: research and findings

Research done in December 2026 (13 Dec), on the owner's request. **Nothing here is built.** The app (4.1+) already analyses a
Google Takeout export and an optional Picker selection (see `docs/GOOGLE-PHOTOS.md`); this document is about the step
after: getting the photos it flags (copies, similar, blurry, big videos, screenshots) out of Google Photos faster than one
at a time.

How sure each point is: **verified** = read in Google's documentation or in the tool's source code; **reported** = press or
search snippets, not read at the source; **guess** = reasoning, not confirmed. Some sources (developers.google.com,
support.google.com, 9to5google.com) could not be opened from the research sandbox, so several Google facts come from search
snippets of those pages.

## The short answer

- **No official way exists** for an app to delete a user's Google Photos, or to put their existing photos into an album.
- **What the app does today (4.1):** each flagged photo has "Open in Google Photos" (the photo's own link from the Takeout
  `.json` file); the user deletes it there, one at a time. A "Delete these N in Google Photos" list can be shared or saved.
- **Fastest routes** use the unofficial, open-source **Google Photos Toolkit** (or an extension of our own) on a desktop
  browser. They work through the Google Photos website's hidden internal requests, which Google can change at any time.
- **Trash:** photos moved to the trash **still use storage** until the trash is emptied or they expire, and the trash now
  keeps them **30 days** (was 60).

## How the app knows which photo to delete

Every photo in a Takeout export has a `.json` file next to it with, among other things, `title` (file name),
`photoTakenTime` and `url`, e.g. `https://photos.google.com/photo/AF1Qip…`: that one photo's address in the user's
account. `core/Takeout.java` matches each photo to its `.json` (handling Takeout's cut-short names, the "(1)" moved to the
end, `-edited` copies, the video of a live photo) and keeps the url. "Open in Google Photos" (`app/GooglePhotos.java`)
opens that url with ACTION_VIEW, sent to the Google Photos app if it takes the link, else the browser. Limits: the export
is a snapshot (a photo deleted or moved since opens nothing); a photo without a `.json` has no link (the app shows its name
and date instead); photos picked through the Picker have no link either. **Not yet tested on a phone** whether Google Photos
opens straight on the photo from the link.

## What Google allows (official APIs)

- **Library API** (verified): since 31 Mar / 1 Apr 2025 the `photoslibrary.readonly`, `photoslibrary.sharing` and full
  `photoslibrary` scopes are gone. Apps can only list, read and manage media they created themselves. Albums can still be
  created, but `albums.batchAddMediaItems` only accepts media the app uploaded. No API has ever deleted user media.
  Sources: https://developers.google.com/photos/support/updates ,
  https://developers.google.com/photos/library/support/release-notes ,
  https://developers.google.com/photos/library/reference/rest/v1/albums/batchAddMediaItems
- **Picker API** (verified): the user picks items in Google's window; the app gets read-only access to those items (base
  URLs valid 60 minutes). It cannot delete them or add them to albums (reported: picked items count as app-created only if
  the app adds them to the library itself).
- **Drive API** `about.get` storageQuota gives the account's total use (the shared 15 GB), not split by Photos.
- So "add our list to an album, then select all and delete" **cannot be done officially**.

## Google's own tools

- **Google Photos website** (verified): shift-click range select works in the Photos view, search results and albums
  (tick the first, hold Shift, click the last); ticking the circle next to a date selects that day; then the bin icon and
  "Move to trash". https://support.google.com/photos/answer/6220402 . Select-all (Ctrl+A): reported not to exist; possibly
  outdated. Any limit on how many can be selected at once: none documented, not tested.
- Whether Photos search finds a photo by file name (e.g. "IMG_1234"): **not confirmed**; test on the live site.
- **"Review and delete" / Manage storage** (verified): Google Photos and Google One gather blurry photos, screenshots, large
  photos and videos, and documents for bulk deletion, on web and in the app. It does not find copies or similar shots and
  cannot take our list. Reviewers say its blurry threshold is loose. https://support.google.com/photos/answer/10100180
- **"Free up space"** removes phone copies already backed up (the app has a button for it since 4.1).
- Reported (Nov 2026 APK teardown, unannounced): bulk actions may come to "Ask Photos".

## Google Photos Toolkit (GPTK)

https://github.com/xob0t/Google-Photos-Toolkit , MIT, a Tampermonkey userscript; about 1.3k stars. Last commit
**5 Dec 2026**; 13 open issues, none about breakage or bans (newest bug Sep 2026). Actively maintained.

How it works (verified from its source, `src/api/api.ts`, `src/windowGlobalData.ts`):
- It does **not** click buttons. It calls the site's internal endpoint
  `POST https://photos.google.com/…/data/batchexecute?rpcids=…` with the page's own tokens read from `WIZ_global_data`
  (`at` = SNlM0e, `f.sid` = FdrFJe, `bl` = cfb2h, …), so it must run inside the photos.google.com page.
- Move to trash: rpcid `XwAOJf`, args `[null, 1, dedupKeys, 3]`. Restore from trash: same rpcid, `[null, 3, keys, 2]`.
- Item info: rpcid `fDcn4b` with a **mediaKey**, returns the item's **dedupKey**, file name, time and size ("only works with
  mediaKey belonging to your library"). So mediaKey → fDcn4b → check name/time/size → XwAOJf is a complete
  resolve-and-trash chain.
- Albums: create `OXvT9d` `[albumName, null, 2]`; add items `E1Cajb` `[mediaKeys, albumKey]` or
  `[mediaKeys, null, albumName]` (creates the album and adds in one call); takes mediaKeys directly.
- Exposed in the page as `window.gptkApi` (e.g. `getItemInfoExt`, `moveItemsToTrash`, `addItemsToAlbum`), usable from the
  DevTools console; the README also documents use by AI agents through a browser MCP.
- Reliability: 3 retries with backoff, splits rejected batches in half, stops after 50 rejections. No delay between chunks.

**Is the Takeout id (`AF1Qip…` in the url) the same as the web app's mediaKey?** Not confirmed anywhere (guess: likely,
since web media keys also start `AF1Qip…`). One-photo test: in the console on photos.google.com with GPTK installed,
`await gptkApi.getItemInfoExt("<id from our list>")` and compare the file name, date and size with our list.

Other tools found (descriptions only, source not read; most "delete all" or "the next N", none take a list):
shtse8/google-photos-delete-tool (Chrome Web Store listing, ~500 photos/min claimed), mrishab/google-photos-delete-tool,
Greasyfork "Google Photos Auto Delete", Chrome Web Store "Bulk Delete Google Photos", "Delete All Google Photos",
"Google Photos Cleaner", Firefox "Bulk Select Google Photos". **Not recommended:** they can't target our list, so a wrong
selection is likely, and they are third-party code with full access to the Google account session.

## Chrome extensions (Manifest V3)

- A content script with `"world": "MAIN"` on `https://photos.google.com/*` can reach the page's JavaScript and make
  same-origin requests with the user's session; a host permission for photos.google.com is enough. MV2 is gone (Aug 2026).
- For personal use, "Load unpacked" works; since Chrome 133/134 unpacked extensions stay enabled only while Developer mode
  is on. Publishing on the Web Store is possible (similar tools exist) but not needed.

## The album idea (owner's question)

Put the flagged photos into a new album (e.g. "To delete"), so the user can open it and delete them, especially if
automatic deletion fails.
- **Officially: not possible** (Library API only adds app-uploaded media to albums; Picker can't add to albums).
- **Unofficially: possible** with GPTK: `await gptkApi.addItemsToAlbum(ids, null, "To delete")`, or its "Add to new album"
  on filtered results.
- **An album is not a folder.** It only points at photos in the library; adding to an album does not move or copy them.
- Deleting from the album: on the web, select all in the album (tick + shift-click) and choose **"Move to trash"**, which
  deletes from the library. **"Remove from album" does not delete**: the photo stays in the library (people confuse the two:
  https://issuetracker.google.com/109759781 ). Android: trash from an album you own works; shared albums only offer
  "Remove". Select-all in albums on Android: not verified. Do it on the desktop website.
- Locked Folder is no help (moves, doesn't delete); shared albums should be avoided.

## Risks

- **Terms:** nothing Photos-specific on userscripts was found; Google's terms bar scraping/automated access in general and
  allow suspension (with notice where possible). https://www.google.com/drive/terms-of-service ,
  https://support.google.com/photos/answer/9292998 . The owner accepted this grey area for an extension.
- **Bans:** no reports found of accounts suspended for these tools (Reddit not searchable here); not ruled out. Guess: low at
  modest volume with pauses.
- **Breakage:** internal requests and page layout change without notice; GPTK gets patched, our own code would need the same.
- **Wrong photos:** match on id plus file name, date and size, never file name alone (copies share names); preview first;
  try 3 first; trash only, never empty trash automatically.
- **Trash and storage:** trashed items count against storage until the trash is emptied or retention ends; space can take
  48–72 h to update. Retention: Google's help page snippet says 60 days (backed up) / 30 (not backed up), but 9to5google
  (8 Sep 2026) reports it was cut to **30 days** from about 4 Sep 2026. Treat as 30 days.

## The options, safest first

| # | Option | Risk | To build | Notes |
|---|---|---|---|---|
| 1 | Website by hand, with our list grouped by day and sorted by date | none | small: a new list format in the app | lets the user tick whole days and shift-click ranges |
| 2 | Google's "Review and delete" | none | nothing (maybe a link) | blurry, screenshots, large items only; not our list |
| 3 | "Open in Google Photos" per photo | none | built (4.1) | safe but one at a time |
| 4 | GPTK puts our list into an album; user reviews and moves it to trash | unofficial | small: a "copy photo IDs" button | user decides before anything is deleted |
| 5 | GPTK moves our list straight to trash | unofficial | same button | faster, no album review |
| 6 | Our own extension that only **ticks the checkboxes**; user presses delete | unofficial, UI-only | about 1 day | see below |
| 7 | Our own extension that trashes via internal requests (GPTK-style) | unofficial | about 1–2 days | preview, try 3, pause/stop, restore log |

**Recommended (13 Dec):** option 4 as the main route, options 1 and 2 as the no-risk fallback. Test one photo id first.

### Option 6: an extension that ticks the boxes, the user deletes (owner's idea)

The user opens photos.google.com and loads our list; the extension scrolls the library, and where a photo's link
(`/photo/AF1Qip…`) matches an id in the list it ticks that photo's checkbox; then it reports "Ticked 412 of 430
(18 not found)". The user checks the selection and presses the bin and "Move to trash". It only clicks checkboxes like a
person would (no internal requests) and the final delete is the user's.
Unknowns (none tested): scrolling a large library takes minutes (could jump to the dates in our list); whether ticks stay
while scrolling and whether Google caps the selection size; whether the ids on the page match our export; breaks when
Google redesigns the page.

## Open decisions for the owner

1. Which route: try GPTK by hand first (nothing to build), or build option 6, or option 7.
2. If anything is built for the app: a "copy photo IDs" button and/or a list grouped by day.
3. Before building option 6: research the unknowns (selection limits, matching ids, how other tools scroll) or build
   straight away.
4. The one-photo test that settles whether Takeout ids are web mediaKeys.

## History

- 13 Dec 2026: first research (official APIs, Picker, Takeout, OAuth); Takeout analysis, Free up space and optional sign-in
  built and released in 4.1.0.
- 13 Dec 2026: desktop bulk-delete research; a Chrome extension build was started and **stopped on the owner's request
  before anything was written**; research on the extension approach and the album idea (this document).
