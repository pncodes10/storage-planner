# Google Photos

**Debug builds only.** A published (release) APK doesn't have this screen. If you signed in with an earlier version, Settings
still lets you sign out.

Storage Planner's **Google Photos** screen (Home > Google Photos) has three parts:

| Part | Needs | What it does | What is sent |
|---|---|---|---|
| **Free up space on this phone** | Google Photos installed | Opens Google Photos' own "Free up space", which removes the phone's copies of photos and videos that are already backed up | Nothing |
| **Check a Google Takeout export** | A Takeout export on the phone | Reads the export (zip files or an extracted folder) and finds exact copies, similar shots, blurry photos, big videos and screenshots; each one opens in Google Photos to be deleted there | Nothing: all on the phone |
| **Your Google account (optional)** | The one-time setup below, then Sign in with Google | Your Google storage (used / limit, Drive vs Photos and Gmail) and **Check photos you pick**: pick photos in Google Photos, the app downloads them, checks them the same way and forgets them | Requests to Google only, after you sign in |

**Nothing is deleted by the app.** Since 31 March 2025 Google's Photos Library API only sees what an app uploaded itself, and
no Google API deletes a user's photos. So every finding has **Open in Google Photos** (the item's photos.google.com
address from Takeout's `.json`, which the Google Photos app opens) and a **Done** tick, and the list "Delete these N in
Google Photos (X MB)" can be shared or saved to `Download/StoragePlanner/`. The phone's own files are never touched by
this screen: the export is opened read-only through Android's file picker.

## Checking a Takeout export

1. On [takeout.google.com](https://takeout.google.com/settings/takeout/custom/photos) choose only **Google Photos**,
   file type **.zip**, any size (2 GB parts are easiest to download on a phone).
2. Download every part to the phone (or unzip them into a folder).
3. Google Photos > **Pick the Takeout zip files** (select all parts at once) or **Pick an extracted folder** (the folder
   you unzipped into: Android does not let apps open the whole Download folder).

To try it without a real export: turn on developer mode, then Google Photos > **Make a sample export (developer)** writes
`Download/StoragePlanner/takeout-sample.zip` (made-up photos with an album copy, an exact copy, two shots of the same
moment, a blurry photo, a screenshot, a 120 MB video and Takeout's name quirks); pick it with Pick the Takeout zip files.
Expected: 28 photos and 1 video; 1 exact copy, 1 similar shot, 1 blurry photo, 1 big video, 1 screenshot. The made-up
items' links open Google Photos, which will not find them.

The check runs in the background with a notification (Stop is in the notification and on the screen). Zips are read as
a stream, front to back, one file at a time (`core/ZipStream`): nothing is unpacked to storage and only a few photos
are in memory at once, so exports of tens of GB and tens of thousands of files work. Photos are measured like the phone
scan (`ImageFeatures` fingerprint and sharpness on a ~1024 px decode); videos are hashed but not decoded. A 240 px picture
of each photo is kept in the app's cache for the lists.

What is matched (`core/Takeout`):
- Each photo or video with its `.json`: `IMG_1.jpg.json`, `IMG_1.jpg.supplemental-metadata.json` (newer exports),
  names Takeout cut to 51 characters (`IMG_…jpg.supplemental-metad.json`, `…COVER.jp.json`), the duplicate number moved
  to the end (`IMG_1(1).jpg` ↔ `IMG_1.jpg(1).json`), edited copies (`IMG_1-edited.jpg` uses `IMG_1.jpg.json`, also in
  other languages), the video of a live photo (`IMG_1.MP4` uses `IMG_1.HEIC.json`), and `.json` files in another zip
  part than their photo.
- Albums: Takeout puts an album's items in the album folder **and** in their "Photos from YYYY" folder. Items with the
  same address are one item (counted once, shown in the year folder), so an album is not reported as copies.
- Only the Google Photos folder of an export is read (`Takeout/Google Photos/…`, any language), not Drive or Mail.
- Sections: **Exact copies** (same bytes, different items; keeps the one in a year folder, a favourite, or the oldest),
  **Similar shots** (fingerprints within 10 bits, same shape, taken within 10 minutes; keeps the sharpest), **Blurry
  photos** (sharpness under a quarter of the median of the export's photos, needs 20 photos), **Big videos** (over
  100 MB), **Screenshots** (by name or folder). Items already in the bin (`"trashed": true`) are left out.

Tested by `jvmtest/com/storageplanner/test/TakeoutTest.java` (a synthetic two-part export with every quirk above, the zip
reader against stored / deflated / Zip64 / trickling streams, 6,000 files, save and load). It runs in CI.

## Free up space

Google does not document a link to Google Photos' "Free up space", so the app tries, in turn: Google Photos' answer to
Android's "free up space" request (`android.os.storage.action.MANAGE_STORAGE`, sent to Google Photos only), an activity
of Google Photos that is open to other apps and named for free up space, else it opens Google Photos and says where it is
(profile picture > Free up space). Without Google Photos it opens its Play Store page. Which way worked is written to the
app's log (Algorithm Lab, in developer mode: the log).

## One-time setup for the account features (owner only)

The storage card and the picker need an OAuth client in Google Cloud. Only the person who builds and signs the app can
create it; until a client ID is saved, the account part shows **Needs setup** and nothing is sent. The Takeout check and
Free up space never need it.

1. Go to [console.cloud.google.com](https://console.cloud.google.com/) and create a project (any name, e.g. "Storage Planner").
2. **APIs & Services > Library**: enable **Photos Picker API** and **Google Drive API**.
3. **Google Auth Platform > Branding / Audience** (the OAuth consent screen): app name, your e-mail; audience
   **External**; leave it in **Testing**; under **Test users** add the Google account you use on the phone.
4. **Data access**: add the scopes
   - `https://www.googleapis.com/auth/photospicker.mediaitems.readonly` (the photos you pick)
   - `https://www.googleapis.com/auth/drive.file` (the narrowest Drive scope; `about.get` gives the storage figures with it).
5. **Clients > Create client > Android**:
   - Package name: `com.storageplanner`
   - SHA-1 certificate fingerprint: the SHA-1 of the release signing key (see below).
   - Create, then open the client again: **Advanced settings > Enable custom URI scheme** (on). Google turns this off
     for new Android clients; the app signs in through the browser and comes back on `com.storageplanner:/oauth2redirect`.
     The setting can take a few minutes to apply.
6. Copy the **client ID** (`…apps.googleusercontent.com`). On the phone: Google Photos > Your Google account > **Set up**,
   paste it, Save, then **Sign in with Google**. (Or put it in `GoogleAccount.BUILT_IN_CLIENT_ID` and rebuild, so every
   install has it.) The app's Setup screen also shows the package name and the installed copy's SHA-1, with Copy buttons.

In **Testing** mode Google ends the sign-in after 7 days: tap Sign in with Google again. Unverified apps show "Google
hasn't verified this app": tap **Continue** (you are its test user). Publishing the app for other people would need
Google's verification.

### The SHA-1 of the release key

The releases are signed with the key in the repository secrets `SIGNING_KEY_PEM` / `SIGNING_CERT_DER_B64`. Its SHA-1
(read from the signed `StoragePlanner-4.0.0.apk` release; a certificate fingerprint is public, not a secret):

    72:E0:7F:68:10:81:48:87:35:83:32:11:18:42:A5:E6:5D:BD:E5:EF

(SHA-256 `5b9501b60d11a343aa4a91da8b79f230eb4f1befe93289b828fdcee2963bdff2`, as in the Build APK summaries.) To check it
yourself, any of these gives the same value:
- the **Build APK** run's summary on GitHub (Actions > the run > "signing certificate SHA-1"), since this feature;
- the app itself: Google Photos > Set up > "SHA-1 of its signing key" (the installed copy's certificate);
- from the certificate: `echo "$SIGNING_CERT_DER_B64" | base64 -d > cert.der && openssl x509 -inform der -in cert.der -noout -fingerprint -sha1`;
- from a released APK: `keytool -printcert -jarfile StoragePlanner-X.Y.Z.apk` or `apksigner verify --print-certs StoragePlanner-X.Y.Z.apk`.

### Alternative: a "Desktop app" client

If an Android client with the custom URI scheme is not possible, create a **Desktop app** client instead (no package name
or SHA-1). Enter its client ID **and** client secret in the Setup screen: the app then signs in through a one-time listener
on `127.0.0.1` (the browser page then says to go back to Storage Planner). A desktop client's secret is not secret in an
installed app; Google knows this and relies on PKCE, which the app uses either way.

## What the account features send, and where

Only after you sign in, and only to Google:
- `accounts.google.com` (the sign-in page, in your browser) and `oauth2.googleapis.com` (the sign-in tokens; sign-out revokes them);
- `www.googleapis.com/drive/v3/about?fields=user(displayName,emailAddress),storageQuota` (your storage figures and e-mail);
- `photospicker.googleapis.com` (a picking session, the list of what you picked) and the picked photos' own addresses
  (each photo downloaded once, straight into the check, not saved; videos are only asked for their size and a small
  picture). The session is deleted when the check ends.

The sign-in (a refresh token) is kept in the app's private storage on the phone (`allowBackup` is off), never sent
anywhere else. Sign out removes it and revokes it at Google. The APK audit (`tools/audit_apk.py`) allows network code only
in `Updater`, `MirageModel` and `GoogleAccount`, and checks that `GoogleAccount`'s addresses are these Google ones.

## Code

- `core/ZipStream.java`: streaming zip reader; `core/Takeout.java`: names, `.json` parsing and matching, grouping,
  the delete list, saving and loading. Plain Java, tested on the desktop.
- `app/GooglePhotosScreen`, `GPhotosResultScreen`, `GPhotosSectionScreen`, `GoogleSetupScreen`: the screens.
- `app/GPhotosRun` + `GPhotosService`: the background check (one reading thread, up to three measuring threads).
- `app/GooglePhotos`: saved results and done marks (`files/gphotos/`), Open in Google Photos, Free up space, sharing.
- `app/GoogleAccount` + `OAuthActivity`: sign-in, storage, picker.
