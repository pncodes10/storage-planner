# Analysis bottlenecks, and how the industry does on-device media analysis

Code as of `edf834c` (3.3.1). The pipeline files have not changed since `docs/ANALYSIS-pipeline-review.md`; 3.3.x added
`ProgressRing` and `ShimmerBar` to the progress screen. Paths are under `app/src/main/java/com/storageplanner/`.

| Tag | Meaning |
|---|---|
| [V] | Verified in the code |
| [M] | Measured on a phone (`docs/PERF-background-slowdown.md`, Samsung S23 FE, 100 pictures, version 1.9.2) |
| [E] | Estimate |
| [S] | From web search summaries only: **the pages could not be opened** (see Sources) |
| [K] | Background knowledge, not checked in this session |

## Summary
- **Bottlenecks, in order:** (1) Mirage, about 56% of the time [M], one locked engine on every sorted picture; (2) running in the background is 5–10x slower [M]; (3) Tesseract text reading, about 25% [M], one WebView driven through the main thread; (4) stage barriers and thread churn [E]; (5) each picture decoded 3–6 times [E]; (6) the Calibrator's full-resolution pass and memory peaks [E]; (7) lost caches: "Try on my pictures" overwrites the saved results, hashes and video metadata are redone every scan [V]; (8) checkpoint rebuilds [E]; (9) battery: screen kept on, never-ending progress-bar animation [V/E].
- **Industry patterns [S]:** Samsung Gallery analyses photos only while charging. Apple's background processing tasks run only while idle, often only on power, and its scene analyser is one shared model giving several answers at once. Android has MediaStore generation numbers, ready-made thumbnails and a thermal API. From Android 15 the `dataSync` service type (used here) is limited to 6 hours a day. NNAPI is deprecated in favour of LiteRT's GPU path.
- **What fits this app:** platform JobScheduler for charging/idle runs (androidx is not allowed by the APK audit), MediaStore generation numbers on Android 11+, cheap checks gating expensive models, adapting to heat. **Does not fit as it stands:** ML Kit text recognition and LiteRT (they break the audit's own-classes-only rule; ML Kit may need Play services).
- **Roadmap:** quick wins (fix the cache loss, cache hashes/metadata, reuse the Calibrator, persistent thread pools) → medium (Mirage only where it changes the plan and on its own thread, decode once, reuse results for exact copies, heat/battery aware) → bigger bets (JobScheduler charging/idle analysis, incremental MediaStore listing, Tesseract without the WebView or Mirage reading text first). Measure each with the 100-picture Timing test, in front and in the background, and check the plan comes out the same.

## 1. Bottlenecks, ranked by impact

| # | Bottleneck | Hits | Evidence |
|---|---|---|---|
| 1 | **Mirage** runs on every sorted picture, on one engine behind a lock; only 2 threads decode ahead; nothing else in the batch overlaps with it. | Time, CPU, battery | [M] 98 of 173.5 s in front (about 56%); 400–590 s in the background. [V] Every sorted picture qualifies (`core/Sorter.java:224`); loop `:234-300`; lock `app/MirageEngine.java:70`. Only 3 built-in rules read its tags (`core/BuiltInRules.java:100-104,135-136`). Whether the Cactus engine uses threads internally is unknown (header not in the repo). |
| 2 | **Background throttling:** the OS gives the app far less CPU when it is not on screen. | Time | [M] 976–1,050 s in the background against 173.5 s in front (5–10x), every stage slower; lifting the battery limit made no measurable difference. [V] `dataSync` foreground service (`AndroidManifest.xml:56`). |
| 3 | **Tesseract text reading:** one hidden WebView; each read posted to the main thread (`app/OcrEngine.java:121`); each picture decoded at 1600 then encoded as JPEG q92 (`app/AndroidPlatform.java:478-500`); every chat image is read (`core/PhotoCategory.java:162`). | Time, main thread | [M] 43 of 173.5 s (about 25%); 180–420 s in the background. |
| 4 | **Stage barriers and thread churn:** `Par` starts new threads on every call (`core/Par.java:33-55`) for batches of 12 (`core/Scanner.java:86`); new pools every batch (`Sorter.java:148,252`); scene decoding under a lock (`Sorter.java:339-343`); PDFs, videos, EXIF and hashing on one thread (`Scanner.java:374-460`). | Time, idle cores | [E] 10–25% of wall time lost waiting at stage ends. |
| 5 | **Repeated decodes:** 1024, 1280, 1600, 1600, 448 and 360 px of the same file; each call reads the size, decodes, parses EXIF and makes a scaled copy (`AndroidPlatform.java:315-345`); 1024, 1280 and 1600 share inSampleSize 2 (`:322`). | CPU, memory churn | [E] 0.2–0.5 s CPU per picture plus GC pressure. |
| 6 | **The Calibrator** decodes up to 17 files at full resolution (`app/Calibrator.java:78`) with repeated full WebP encodes (`:94`) after every analysis; its result is saved but never reused. | Time, memory | [E] 10–60 s; a 50 MP photo is about 200 MB as ARGB (out-of-memory risk; the error is caught). |
| 7 | **Lost cache work:** a "Try on my pictures" run starts without the saved results (`app/AnalysisRunner.java:64`) and overwrites them (`:123`; one file, `app/ResultFiles.java:22`). Redone every scan: full and quick hashes (`Scanner.java:205-228`, though sha256 is saved), magic bytes (`:195-203`), video/music metadata (`:418-422`), `apkInfo`. | Time | [V]. [E] Seconds to minutes per scan; after a sample run, almost the whole analysis again. |
| 8 | **Checkpoints** block the analysis thread: full `UnitBuilder` + `FinalPlan` (`AnalysisRunner.java:177-189`), a full save every 60 s (`:85-89,165`), sent-photo matching with `ArrayList.contains` (`core/UnitBuilder.java:26,117-125`). | Time on big phones | [V] Interval grows to 5x the rebuild time (`Scanner.java:364`), so at most about 17% [E]. |
| 9 | **The walk:** 3 stat calls per file through FUSE (`Scanner.java:156-170`). | Time in phase A | [E] Several seconds per 10,000 files. |
| 10 | **Videos** on one thread; frames decoded full size then scaled (`AndroidPlatform.java:538`); one file opened 3–4 times. | Time early in the run | [E] |
| 11 | **Main thread at the end:** `Session.loadKept` + `Session.set` + two plans (`AnalysisRunner.java:129-139`, `app/Session.java:73-96,151-156`). | Jank | [E] 50–500 ms on phones with many files. |
| 12 | **Battery and UI:** screen kept on by default (`app/MainActivity.java:335-342`); `ShimmerBar` runs an endless animation (`app/ShimmerBar.java:69-74`) and makes a new `LinearGradient` every frame (`:111`), on the main thread that also dispatches OCR. | Battery, main thread | [V]. [E] Small, but it never stops while the analysis runs. |
| 13 | **Memory peaks:** up to 6 text pictures in flight (about 7.7 MB of int pixels each plus bitmap and JPEG), 3 Mirage decodes ahead. | Memory | [E] 60–100 MB at peak. |

## 2. How the industry does it [S]

All of this section comes from search-result summaries; none of the pages could be opened from this session. Verify before relying on it.

- **Samsung Gallery:** One UI 7 support pages say Gallery analyses stored photos for search **while charging**; depending on library size this can take a day to more than a week.
- **Apple Photos:** Apple's "on-device scene analysis" research describes ANSA, one shared model with several outputs from a single pass (a later version reported at 16 M parameters, all outputs in under 9.7 ms on the Neural Engine). Apple's Photos privacy page says scene, people, quality and audio analysis run on the device. `BGProcessingTask` runs only when the device is idle and stops when the user starts using it; the WWDC25 sample sets `requiresExternalPower = true` for ML work. Forum threads report heavy ML tasks killed for CPU use and background work running 4–5x slower.
- **Android background work:** WorkManager has charging, idle and battery-not-low constraints; the platform `JobInfo.Builder` has the same. Apps targeting Android 15 get `dataSync` and `mediaProcessing` foreground services limited to 6 hours in 24, after which `onTimeout()` is called.
- **Incremental indexing:** Android 11 added `GENERATION_ADDED` / `GENERATION_MODIFIED` columns and `MediaStore.getGeneration()` "for use in quickly and reliably detecting changes".
- **Decoding and thumbnails:** `ContentResolver.loadThumbnail(uri, Size)` (API 29); Android's guide recommends ImageDecoder resampling from Android 9, BitmapFactory bounds and sampling before.
- **Accelerators:** NNAPI deprecated from Android 15; the migration guide points to LiteRT (Play services) with the optional GPU delegate.
- **Thermal:** `PowerManager.getThermalHeadroom()` (API 30) predicts throttling (0–1); calls more often than about every 10 s may return NaN.
- **Perceptual hashing:** Meta's PDQ (256-bit DCT hash with a quality score; values can differ between implementations); Thorn's `perception` library offers PDQ, pHash and dHash.
- **OCR:** ML Kit text recognition v2 can be bundled or loaded from Play services; bundled models make the app bigger; advice is lower-resolution input with at least 16 x 16 px per character. Older Fritz benchmarks found ML Kit more accurate than Tesseract, with a small gap on Android and Tesseract faster on easy pictures.
- **Clean-up apps:** no official account found of how CCleaner or Files by Google find similar photos; competitors describe sharpness checks and perceptual grouping, which this app already does.
- **Common thread [K]:** large galleries analyse incrementally (keyed by asset ID or content), on power and when idle, with cheap checks gating expensive models, one shared model giving several answers, and results shown as they become ready.

## 3. Mapping the practices to this app

Constraints: offline (network only for updates and the Mirage model download), read-only on user files, the APK audit in `tools/audit_apk.py` (dex holds only the app's own classes; fixed permission list; native code may only call libc/libm/libdl), no Gradle (`tools/build_offline.sh`), min SDK 26.

| Practice | What it means here | Gain [E] | Effort | Risk | Fits? |
|---|---|---|---|---|---|
| **Cheap checks gate expensive models** | Run Mirage only where it can change the outcome: accidental shots, photos over 60 days old with no faces, pictures a delete rule would match while Mirage tags are unknown; everything only if a user rule reads Mirage tags (`RuleSet.Compiled`). Tighten `worthReading` for chat images using `ImageSignals` text rows. | 30–50% of a first scan | Medium | A missed people protection; never skip Mirage before deleting a picture | Yes |
| **One model, several answers** | Already done for SceneNet + Aesthetic (`Sorter.measureScene`). Mirage could replace Tesseract where it reads enough text (Mirage first, Tesseract only to confirm). | Up to about 25% | Medium–high | Changes categories rules rely on; Mirage is an optional download. Compare in the Versus Lab first | Yes |
| **Pipeline the slow single engine** | Mirage on its own long-lived thread and queue across batches; a file stays pending until its result is in. | 15–30% | Medium | Pause and save handling | Yes |
| **Analyse while charging and idle** | Platform `JobScheduler` job with `setRequiresCharging(true)` + `setRequiresDeviceIdle(true)` continuing the resumable analysis in steps (batches and saved results already support this). | Repeat analyses feel instant; avoids bottleneck 2 | Medium | Job time limits; must respect "Throw it away" | Yes with JobScheduler; **WorkManager breaks the own-classes rule**; `setPersisted` needs `RECEIVE_BOOT_COMPLETED` (audit permission list change) |
| **Foreground service time limits** | Before targetSdk 35: handle `onTimeout()`, consider the `mediaProcessing` type. | Avoids a future crash | Low | | Manifest + audit permission list change |
| **Thermal and battery aware** | `getThermalHeadroom()` (API 30, at most every 10 s) or `addThermalStatusListener` (API 29) to lower workers and text pictures in flight; pause heavy stages at low battery unless charging. | Steadier speed, less heat | Low | NaN on some devices | Yes, behind SDK checks |
| **Incremental listing** | On API 30+, save `getGeneration()` with the results and query `GENERATION_MODIFIED >` saved value so unchanged media skip magic bytes and metadata; keep the walk for non-media files and API 26–29. | Seconds in listing on big phones | Medium | MediaStore index can lag | Yes, read-only |
| **Content-keyed cache** | Key results by `(size, quick hash)` as well as path so moved/renamed files keep them; reuse a copy's pixel results for exact duplicates; cache sha256, metadata, type; fix the sample-run overwrite. | Large after reorganising; repeat scans | Low–medium | Re-classify each copy for its own folder | Yes |
| **Decode once** | One decode near 1600, shrunk in memory for 1024, 448, 360; scale while decoding (`inDensity`/`inTargetDensity`, or ImageDecoder `setTargetSize` on API 28+); read EXIF once; `loadThumbnail` only for the 448 scene input after checking results match. | 2–4 fewer decodes per picture | Medium | Pixel differences may move thresholds; rerun `RulesEquivalenceTest` | Yes |
| **Accelerators / LiteRT / NNAPI** | FaceNet and SceneNet are plain Java and take only a few %; Mirage is native Cactus with 2-bit weights; LiteRT adds third-party classes and a native library. | Small | High | | **No** under the current audit; NNAPI deprecated. First check Cactus's thread/NPU options |
| **Quantisation** | Mirage already 2-bit; SceneNet fp16 weights in Java floats. | Small | | | Not worth it |
| **Perceptual hashing** | 64-bit DCT pHash + Hamming within 10-minute windows is industry standard. Speed up sent-photo matching (aspect-ratio or bit buckets), HashSet for `blurry`; PDQ optional. | Faster checkpoints | Low | | Yes |
| **On-device OCR** | ML Kit v2 is closed source, Google classes in the dex, possibly needs Play services. Alternatives: native Tesseract over JNI (no WebView, main-thread or JPEG step), or Mirage's text. | Native Tesseract perhaps 1.5–3x faster than WASM [E] | High | Audit's native-library checks | ML Kit **no**; native Tesseract possible with an audit update |
| **Progressive results and priorities** | Order by expected saving per second (chat images, screenshots, suspicious videos before large camera photos, which are mostly kept). | Better plans when paused | Low | | Yes |
| **UI power** | Animate the shimmer at a low rate or stop after a while; build the gradient once. | Small battery gain | Low | | Yes |

## 4. Roadmap

**Phase 1: quick wins, low risk**
- Stop "Try on my pictures" overwriting the saved results (`AnalysisRunner:64,123`); cache sha256, video/music metadata, `apkInfo` and type; reuse the Calibrator's estimates and crop with `BitmapRegionDecoder`; `blurry` as a HashSet and bucketed sent-photo matching; one persistent thread pool for `Par`, text and scenes, scene decoding outside the lock; cheaper shimmer; remove the dead per-stage budgets.
- Measure: 100-picture Timing test in front and in the background; a second "Analyse again" should take about as long as the listing alone; "Try on my pictures" then Analyse should stay cached; the plan must be identical.

**Phase 2: medium**
- Mirage only where it can change the plan (rule-aware); Mirage on its own pipelined thread; decode once; reuse results for exact duplicates and moved files; videos on 2 threads with `getScaledFrameAtTime` (API 27+, fallback for 26); worker counts that adapt to heat and battery.
- Measure: stage times in the Timing line (target Mirage below 50 s, total below 120 s in front [E]); `RulesEquivalenceTest` and `AnalysisOrderTest` pass; freed MB matches a 3.3.1 baseline recorded first.

**Phase 3: bigger bets**
- Analyse while charging and idle (JobScheduler); incremental listing with MediaStore generation numbers (API 30+); a Mirage-first text cascade or Tesseract over JNI; the `mediaProcessing` service type and `onTimeout` before targeting API 35; find out whether Cactus can use more threads or the NPU.
- Measure: time from tapping the button to the plan after a night on the charger; background vs front Timing; battery % per 100 pictures; an audit pass on every change.

## Sources

**Opened: none.** The session's network allowlist blocked machinelearning.apple.com, www.samsung.com and support.google.com, so fetching stopped. The links below came up in web search results and were **not opened**; treat them as leads to verify.

- https://machinelearning.apple.com/research/on-device-scene-analysis
- https://machinelearning.apple.com/research/recognizing-people-photos
- https://www.apple.com/legal/privacy/data/en/photos
- https://developer.apple.com/videos/play/wwdc2025/227/
- https://developer.apple.com/forums/thread/127500
- https://developer.apple.com/forums/thread/690666
- https://developer.apple.com/forums/thread/807957
- https://www.samsung.com/ae/support/mobile-devices/why-didnt-the-search-bar-in-gallery-find-my-results-in-one-ui-7
- https://www.samsung.com/ae/support/mobile-devices/why-wont-my-story-generate-with-the-sentences-i-entered-in-one-ui-7s-gallery
- https://support.google.com/files/answer/9764075
- https://developer.android.com/develop/background-work/services/fgs/timeout
- https://developer.android.com/reference/androidx/work/Constraints.Builder
- https://developer.android.com/guide/background/persistent/getting-started/define-work
- https://source.android.com/docs/core/media/media-provider
- https://d.android.com/reference/android/provider/MediaStore.MediaColumns
- https://developer.android.com/social-and-messaging/guides/media-thumbnails
- https://developer.android.com/reference/android/provider/MediaStore.Images.Thumbnails
- https://developer.android.com/ndk/guides/neuralnetworks/migration-guide
- https://developer.android.com/games/optimize/adpf/thermal
- https://developers.google.com/ml-kit/vision/text-recognition/v2/android
- https://developers.google.com/ml-kit/tips/installation-paths
- https://raw.githubusercontent.com/facebook/ThreatExchange/main/pdq/README.md
- https://github.com/thorn-oss/perception
- https://fritz.ai/choose-the-right-on-device-text-recognition-sdk-on-android/
- https://fritz.ai/comparing-on-device-text-recognition-ocr/
- https://tidy.gallery/blog/what-is-photo-cleaner-app/
