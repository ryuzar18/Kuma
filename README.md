# Kuma 1.0.6 (Compose UI rebuild)

What changed from 1.0.5:
- Library, Settings, sheets and the Move browser are rebuilt in Kotlin + Jetpack Compose (Material 3, Kuma navy/blue theme).
- `MainActivity.java` (76 KB) is replaced by `MainActivity.kt` + `LibraryViewModel.kt` (state/logic) + `LibraryScreen.kt`, `Dialogs.kt`, `SettingsScreen.kt`.
- Lists are lazy (LazyVerticalGrid): "Show more" paging is gone and selecting a row no longer rebuilds every row.
- Sorting, filtering and search run off the main thread.
- Thumbnails: `ThumbnailStore.kt` adds a disk cache (survives restarts), cancels work for rows that scroll away, and takes the frame ~10% into the video instead of 0 ms.
- The old persisted search query no longer silently filters the library on launch.
- PlayerActivity and the Java engine (repository, file operations, SAF access, subtitle logic, policies) are untouched.
- Polish: back-gesture preview, selection/folder/search/scroll restored after Android kills the app, TalkBack actions on every row, UI text moved to `strings.xml` (engine messages from the Java layer stay English).
- Release builds now use R8 shrinking (`app/proguard-rules.pro`); enum names are kept because they are stored in preferences.
- New unit tests: `ContentRulesTest`, `FormatsTest`. Removed dead code (old thumbnail loader, paging policy, old sheets/Move chooser); stale verify scripts moved to `tools/legacy`, old reports to `verification-legacy`.
- Not verified by a build in the authoring environment: run `./gradlew testDebugUnitTest assembleRelease` and report any compile error.

# Kuma 1.0.5 — Media3 private update (v14 / 10005)

Fresh work copy from the delivered `Kuma-1.0.4-Media3-v13-source.zip` (SHA-256 `397ab6f71e771b031c18e1e51f22749625a50c41881dfcf3f73e1217be78e43c`), not VLC/LibVLC. Package `im.rey.kuma.privateplayer`; versionName `1.0.5`; versionCode `10005`; Android 8.0+ (API 26). Media3 ExoPlayer/UI remains pinned to 1.5.1 and uses Android decoders.

## V14 updates

Kuma keeps its own name, icon and deep-navy identity, with a restrained blue media-player accent, folder-first local browsing, familiar search/sort/file-action hierarchy, and coordinated library, sheet and player colors. The design borrows common local-player conventions, not MX Player artwork or proprietary assets. Explanatory library notes were removed; real provider/access warnings remain visible.

Library and folder lists initially attach up to 80 rows, while search attaches 40 folder and 40 video results per page. “Show more” reveals another page without truncating the underlying match set or changing playback-queue ordering. This reduces the initial view-tree work; it is not a device benchmark. API 26 thumbnail frame extraction is serialized across the app process, bounded to at most 1920×1080 source pixels, and recycles the full frame after scaling. The cached thumbnail remains 320×180 or smaller; no device-memory measurements are claimed.

After a complete index prune, content observers are reconciled against currently indexed directories so removed folders cannot consume the observer cap. Removing a selected SAF root releases persisted grants by logical URI identity, including tree/document aliases, using each persisted URI spelling; descendant or unrelated grants are not selected for release. Unit tests cover these policies and incremental pagination. Real provider grant-release and observer callbacks remain device/provider acceptance items.

## V13 hardening

Thumbnail requests now deliver through a synchronized weak-subscriber snapshot, while pending work is removed in a `finally` path. SAF folder upgrades reject write-only or canceled results before saving a grant; an unsuccessful verification releases only newly added access and does not replace the cached root. Sidecar matching accepts recognized language/region tags and explicit flags (`forced`, `sdh`, `cc`, `hi`, `default`, `signs`, `songs`) rather than arbitrary filename suffixes.

Rename/move success now requires provider confirmation of the returned video name/type, selected-root scope and direct destination parent. Move also requires a complete fresh listing of the original parent proving the source is gone. If proof is incomplete, Kuma reports an ambiguous outcome, refreshes affected parents and does not transfer per-video subtitle state. SQLite v3 upgrades are additive and run in SQLiteOpenHelper's transaction; they preserve roots and cached rows instead of dropping/recreating tables. Android instrumentation fixtures cover v1/v2 migration, but are compile-checked only because this build environment has no Android device or emulator.

Static layout tests cover cutout inset maxima, narrow-width wrapping, centered controls with mirrored horizontal insets and larger touch-cell constraints. TalkBack announcements, IME behavior, font scaling, RTL, dialogs/cutouts, SAF providers, playback and external display still require device/provider acceptance. The release verification report records source/APK hashes and signing-certificate identity; it contains no signing material.

## V12 refinements

Library rendering is cache-first: the first available cached snapshot is shown immediately while reconciliation continues; intermediate library redraws are batched, and the final result is published promptly. Sorting/search counts avoid unnecessary per-folder sort allocations. Subtitle availability is indexed from cached sidecar snapshots and remembered private-file state on a worker with a short debounce; the **SUB** badge appears in both list and grid without repeated SAF probing. Thumbnail decoding remains asynchronous, deduplicates requests by URI, uses weak row subscribers and a bounded work queue. These are low-risk responsiveness improvements, not a guarantee of instant notification from every SAF provider.

The library and Settings use tighter hierarchy and spacing, a clear “Choose folders” empty state, compact scan indicator, known-only one-line metadata, a compact subtitle badge, stable two-line titles, restored list position after playback, and a small About/version footer. Per-video ⋮ sheets use a navy/teal surface with a thumbnail/title header and grouped file, subtitle, organize and separated Delete actions. Move screens retain concise folder breadcrumbs, item count, chosen destination, brief validation and a fixed **Move here** action; explicit Move/delete confirmation and write-access safeguards remain.

The local subtitle section in each file menu shows the remembered name/state and offers Change, Off, Forget and explicit search in the separate Subtitle Hunter app. Local subtitle imports are validated and saved privately for that exact video; choosing or searching does not start or resume playback. Kuma still has no SubtitleCat/SubDL integration or Internet permission.

Seek feedback now uses compact position/delta overlays and a subtle buffering overlay that does not move the controls. Exact +300-second requests remain cumulative and serialized; each dispatched seek has its own generation, and cached seeks that stay READY release the next queued target after a short readiness check. Seek and selection haptics are disabled during Touch Exploration and respect the system haptic setting.

## V11 refinements

Video rows show a compact **SUB** badge only when Kuma finds a matching same-folder sidecar subtitle (including language variants) or an existing remembered private subtitle copy for that exact video. This uses the indexed sidecar list and private-file check; it does not probe every video or label unverified embedded tracks. Normal rescan/reconciliation, rename/move association transfer and delete cleanup update the badge.

Move screens now show the selected file count, folder path/name and short validation states; permission guidance appears only if access is needed. Settings uses tighter folder/status rows and less helper copy, while retaining all root access actions and notices. Playback drops the LOCAL • PRIVATE header and static ratio/local-playback line; transient seeking, buffering and playback errors remain, along with the TV phone-control hint, seek/time display and all controls.

## V10 fixes

**Exact +300-second seeking is retained.** The request is still 300,000 ms and Media3 uses exact seek parameters, not approximate keyframe snapping. A centralized seek coordinator preserves cumulative rapid-tap offsets and explicit play/pause intent, with Seeking…/buffering feedback. Ordinary seeking does not replace/prepare the media item. Other seek controls remain precise and pending work cannot cross video identity. Exact seeking may still take seconds because of keyframes, storage/provider latency and decoder work; physical speed improvement is not claimed.

**Enable file changes** is a separate Settings/action-error flow. Each root exposes Read-only / Read & write / Access unavailable status. Android’s permission picker is anchored at the existing root when supported; it is not the Move destination chooser. Existing selected roots, cached index and useful read access are retained during an upgrade. Returned/persisted modes, opaque tree/document identity, verified scope and provider capabilities are checked without creating, overwriting or deleting a probe file. Cancellation and wrong-root/read-only results do not remove the library. Equivalent aliases/overlapping roots are resolved without filesystem path-prefix assumptions. A grant returns to review: no pending delete/move is automatically retried. Permission, unsupported action, collision, provider failure and ambiguous result have distinct outcomes.

**Custom Kuma sheets** replace the plain action/error dialogs. A thumbnail/title header, grouped icon rows and separate Delete section use navy/teal styling. The in-app Move browser has folder icons, root/path breadcrumbs, count/destination summary, validation/progress and a pinned Move here action. Native same-provider Move, explicit final confirmation and cancellation guards remain. Actionable permission recovery is separate from moving. Failed/blocked selections are retained for review where possible.

**Android SAF permissions/operations, seek latency, Subtitle app handoff and phone/TV acceptance remain device-untested.** No emulator or hardware verification, instant-seek guarantee or preview is claimed.

## Persistent library and automatic updates (build 9)

A private SQLite index stores folders, videos and sidecars across activity/process restarts. Cached data is published before provider queries. Existing roots do not trigger a full recursive launch scan. A genuinely new root and newly discovered directory branches need initial enumeration; reselecting an existing root upgrades its grant without rebuilding every root.

SAF directory/cursor change notifications trigger targeted checks when supported. Persisted round-robin fallback checks known folders in bounded batches while the library is foregrounded. There is no manual Refresh button. Additions are recognized automatically, but providers without reliable notifications cannot promise immediate discovery: latency grows with library size and provider delays, and missed changes while the process is stopped require later reconciliation. Storage failures, revoked permissions, null/loading/incomplete results, cancellation and scan limits retain cached rows. Only successful complete immediate listings permit stale membership pruning. Removing a selected root removes its indexed membership, not files or another root's access.

## Video actions

Every video card, including Search and Grid, has a visible three-dot menu: Rename, Details, Find in Subtitle app, Move, Delete. Ordinary taps open unselected videos. Long-press starts multi-select and selects that row; ordinary taps then toggle items instead of opening playback. A selection count plus Move/Delete/Clear actions and Back provide bulk actions and a way out, up to 500 videos per batch. Details reads useful cursor/decoder metadata off the UI thread: name, size, modified date, duration and resolution, with unknown values retained as unknown. Deletion requires in-app confirmation naming files and explaining permanence; subtitles are not deleted.

Move uses Kuma’s own destination-folder chooser, not Android’s document-tree picker. Its candidate folders come only from the existing private index inside selected library roots, including empty folders. It filters incompatible/self/known-collision targets and revalidates the chosen destination off the UI thread before explicit confirmation. Reopen the chooser after automatic reconciliation to include newly indexed folders or cleared cache conflicts. Android’s folder picker is retained only for adding/reselecting library-root grants. Sources and move destinations must stay inside selected library roots. Operations require persisted write access and provider capabilities. Older roots may be read-only: use Enable file changes in Settings to request write access without removing the root or cache. Native same-provider move is used without copy-then-delete fallback, and known name collisions are rejected. Batches report partial success and unconfirmed provider outcomes, never retry them automatically, and reconcile affected parents. Successful rename/move transfers remembered per-video subtitle associations to the returned document URI.

## Subtitle app round trip

Find in Subtitle app now lives in each library file’s three-dot menu, not in the player. It launches explicit `com.subtitlehunter.android/.MainActivity`, action `com.subtitlehunter.android.action.SEARCH_SUBTITLE`, query extra `com.subtitlehunter.android.extra.QUERY` equal to that row’s display title. The companion 1.0.1 intent/result contract is unchanged. No video is opened, started or resumed by this flow.

Successful results prefer Intent.data, then the documented SUBTITLE_URI extra, and use SUBTITLE_NAME. Temporary content-URI access is read on the file worker, validated (SRT/ASS/SSA/VTT, existing 8 MiB input limit), normalized to UTF-8, copied atomically into private storage and remembered for that exact video’s next playback. Cancel/error leaves the previous subtitle unchanged. Requests have distinct codes so a replaced search’s late result cannot attach to another row. Pending origin/result state survives recreation; imports share the serial mutation executor. Confirmed app rename/move retargets pending associations; confirmed deletion cancels them. The player keeps its local subtitle picker, track choices and remembered modes.

Kuma does not bundle or modify the companion app and has no Internet permission. Actual cross-app dispatch, temporary grants and future auto-load remain device-untested.

## Player

The video viewport and PlayerView now remain full-window/match-parent with zero shared safe-inset margins. Insets are consumed once at the root, then used only for individual control positions: header/toggle avoid their local edges and the bottom cluster receives equal left/right padding based on the larger horizontal inset. A right cutout cannot narrow/shift the video viewport or cluster. Media3 FIT and centered layout preserve the complete original ratio without crop/stretch; Compact scales both axes equally. Legitimate ratio bars and any black pixels encoded in a source are not removed. Android/OEM window restrictions and physical cutout occlusion still require device acceptance.

`adb logcat -s KumaGeometry:I` exposes changing window/root origin, full viewport/player/content dimensions, control-safe insets and decoded video dimensions/pixel ratio. No filenames or media URIs are logged. These diagnostics distinguish a remaining OS-level window reservation from app bounds; no real-device logs were available for this release. Static tests are not proof that the device's strip is gone.

Nine icon-only controls appear in this order: Subtitles, Previous video, Rewind 300 seconds, Rewind 10 seconds, Play/Pause, Forward 10 seconds, Forward 300 seconds, Next video, Aspect. Seek glyphs contain their numeric step as part of the icon, not a separate caption. Previous/Next use bar-and-triangle glyphs. All have accessibility descriptions. Individual navy/teal button faces are normally 36 dp in tightly grouped 44 dp cells, centered as a cluster. Narrow windows compress or wrap within a centered cluster rather than overlapping or scrolling off-screen. No Rotate, More, filename or KUMA player label.

A small top-left show/hide icon lives outside the hideable chrome and always remains visible. It manually hides/restores the header, timeline and bottom cluster. Hidden state survives recreation. There is no controls auto-hide timer. Hardware media-volume keys remain; no volume gestures; sensor-landscape playback.

## Current-list navigation

Previous/Next use a snapshot of the displayed folder's current search-filtered, sorted video list. The queue is written asynchronously into app-private storage and passed by a small identifier, not a potentially oversized whole-list Intent. Navigation stops at list boundaries (disabled icons), with no automatic end-of-video advance. An unavailable snapshot safely falls back to single-video playback.

Switching keeps the same player/TV controller, starts the selected adjacent video at zero and preserves play/pause and controls-hidden state. It invalidates old asynchronous subtitle imports, clears old text overrides/configurations, updates the video URI and that entry's sidecars, and restores that URI's remembered manual/Off/Automatic subtitle mode. Current URI and sidecars survive recreation. Only local media/subtitles are accepted. Exact transition behavior and provider/file recovery are not device-tested.

## Search, layout and sort

Tap top-bar Search to replace the normal heading with an inline input, immediately focused with the keyboard requested. The left Close X exits search and clears the query; the right Clear X empties it while keeping search focus. Live folder/video results update beneath the field while typing and as scan snapshots arrive, without rebuilding the input. Matching remains case-insensitive on folder/video names in the chosen library only. Selecting a folder navigates into it; selecting a video opens it with that folder's current filtered/sorted queue. Search has no Music/Privacy/sharing tabs or bottom navigation. Settings and Sort remain accessible. Results render after a 100 ms debounce, with 40 folder and 40 video cards initially and explicit “Show more” actions for further pages; queue generation still uses the complete matched/sorted folder list. Search restoration does not force the keyboard open. Keyboard/focus and tap behavior still need phone acceptance.

The reference-inspired Layout & sort modal has List/Grid, selectable Last Modified/Name/Size/Path/File type criteria, explicit direction choices and Cancel/Done. Date direction is Oldest/Newest, size is Smallest/Largest, text is A–Z/Z–A. Done saves changes; Cancel does not. Last Modified, newest first is the default; existing v3 sort choices migrate. Folder dates mean newest direct-video date; folder sizes total direct-video bytes; File type affects video files, while folders use name ordering. Search, layout, criterion and direction persist.

Both list and grid retain 72 × 40 dp FIT video thumbnails. Folder glyph dimensions remain 28 × 48 dp. Unsupported screenshot criteria such as resolution, duration, frame rate and playback status are not offered because the current repository does not store those fields.

## Retained local-only features

Only explicitly chosen Storage Access Framework trees and descendants are scanned. Settings manages folder grants. Thumbnail extraction/fallbacks, file metadata, sidecar subtitles and scan safeguards remain. No Internet permission, Google Cast, network library or analytics. External Subtitle search is delegated explicitly to the separately installed app.

Validated local manual subtitle copies remain stored per video URI in private app storage, with remembered Off/Automatic settings. Imports support SRT, ASS/SSA and VTT, max 8 MiB, normalized UTF-8/BOM UTF-16. Full libass effects/fonts/karaoke are not promised. Successful app-initiated rename/move transfers its subtitle memory when the URI changes; externally moved files may require choosing subtitles again. Clearing app data removes private subtitle copies. Picker/player recovery remains; navigation adds per-video state isolation. Codec/embedded-subtitle support depends on Android/Media3; no software-codec fallback is bundled.

## TV display and untested acceptance

The unchanged Android `Presentation` path displays video and active subtitles on an exposed presentation display, with the phone controlling the same ExoPlayer. Disconnect returns video to the phone. It requires Android to expose `DISPLAY_CATEGORY_PRESENTATION`; clone-only mirroring cannot become independent output through this app. Android/OEM hardware, transport, audio routing and TV settings determine compatibility.

**Physical phone/TV installation, in-place update, UI/layout/search interaction, real SAF/picker behavior, automatic detection timing, mutations, the external Subtitle round trip, playback, subtitles and display routing remain untested. No emulator or hardware acceptance is claimed.** Adjacent-video transitions, safe-area/cutout geometry, manual hiding, accessibility and touch interaction also remain untested on devices. AndroidTest sources compile, but were not run. Build/JVM/static checks are not device acceptance. No preview was generated.

## Private build

Use JDK 17, Android SDK platform 35/build-tools 35+ and the included Gradle wrapper. Set `ANDROID_HOME` or your own `local.properties`. Restore the existing separately held private key and put its location and passwords in `key.properties` at the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) — that file is git-ignored and never committed; the GitHub Actions workflow writes it from repository secrets instead. Never generate a replacement update identity.

```sh
./gradlew --no-daemon assembleDebug assembleRelease testDebugUnitTest testReleaseUnitTest lintRelease compileDebugAndroidTestJavaWithJavac
python3 tools/verify-v14-apk.py app/build/outputs/apk/release/app-release.apk --reference-apk /path/to/delivered-v1.0.4.apk --output verification/v14/apk-checks.json
python3 tools/verify-v14-source.py
```

The ARM64 native file is an own-code architecture gate, not a codec; its sources are in `native/`. APK/native ELF alignment is 16 KiB. Source excludes signing secrets, build outputs, caches and local configuration. Fresh evidence is under `verification/`. Keep the APK/source/private identity private; no public release was made. Apache 2.0 and third-party notices remain in Settings. No rights to third-party branding are granted.

## Licenses

- Kuma itself is licensed under the GNU General Public License v3.0 or later (GPL-3.0-or-later); see `LICENSE`. Kuma's own code is GPL-2.0-or-later; linked with the GPLv3 libmpv binary below, the combined work as distributed is effectively GPLv3.
- libmpv 1.4.0 (`io.github.midasvo:libmpv`) — GPL-3.0-or-later; the FFmpeg libraries inside it were built with `--enable-gpl --enable-version3`. Source: https://github.com/midasvo/libmpv-android
- FFmpeg — GPLv3 as built into libmpv; see the FFmpeg license notes at https://ffmpeg.org/legal.html
- Anime4K — MIT License, by bloc97 (https://github.com/bloc97/Anime4K)
- FSRCNNX — LGPL-3.0, by igv (https://github.com/igv/FSRCNN-TensorFlow)
