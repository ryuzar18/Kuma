# Kuma

Kuma is a private, local-only video player for Android. It plays video files
that are already on your own device — your own downloads, recordings and
collections — with no streaming, no account, no ads and no internet access.

It is made for people who keep their videos as files and want a player that
stays out of the way: pick your folders once, browse them like a library,
and play. That is the whole product.

- Package: `com.ishar.kuma`
- Version: 2.0.5 (versionCode 20005)
- Android 8.0+ (API 26); built against SDK 35
- Playback engine: libmpv (mpv + FFmpeg), bundled as `app/libs/libmpv-arm64.aar`

## How it works

**Library.** You choose folders with the Android Storage Access Framework
(SAF) picker. Kuma indexes only those folders and their descendants into a
private on-device SQLite index, so the library survives restarts and shows
cached rows immediately while it reconciles in the background. Folders can
be read-only or read-and-write; file actions (rename, move, delete) need
persisted write access and stay inside the folders you selected. There is
no manual Refresh button — the library updates itself from provider
notifications and bounded background checks.

**Playback.** `PlayerActivity` plays through libmpv (`dev.jdtech.mpv.MPVLib`).
Controls include exact seeking (±10 s and ±300 s), previous/next video
within the current folder list, aspect-ratio switching, and subtitle
selection. Playback is landscape; there is no auto-advance at the end of
a video.

**Upscaling shaders.** The player can apply bundled GLSL shader presets
to upscale and restore video: Anime4K (Restore + Upscale) and FSRCNNX.
The shader mode is a per-device setting (`shader_mode` in the
`shader_settings` preferences) with Off, Auto, Anime4K, Anime4K VL and
FSRCNNX choices. Auto picks a preset based on the video resolution when
no manual choice was saved. The shader files live in
`app/src/main/assets/shaders/`.

**Subtitles.** Kuma finds same-folder sidecar subtitles (SRT, ASS/SSA, VTT)
and remembers a subtitle choice per video. Subtitle files you import are
validated (max 8 MiB), normalized to UTF-8 and stored privately for that
exact video. "Find in Subtitle app" hands the video title to the separately
installed Subtitle Hunter app (`com.subtitlehunter.android`); Kuma does not
bundle that app and does not download subtitles itself.

**TV display.** When Android exposes a presentation display, Kuma shows the
video (with subtitles) on it through the Android `Presentation` API while
the phone controls the same player (`ExternalDisplayController`). Disconnect
returns video to the phone. Clone-only mirroring cannot become independent
output through this app, and compatibility depends on the device and TV.

**Privacy.** The manifest declares no permissions at all — no Internet
permission, no network access, no Cast, no analytics. Everything happens
on the device: your files, your index, your subtitle copies.

## Build and test

Requirements: JDK 17 and the Android SDK (platform 35, build-tools 35+).
Set `ANDROID_HOME` or create `local.properties` with `sdk.dir`.

```sh
./gradlew --no-daemon assembleDebug
./gradlew --no-daemon testDebugUnitTest
```

Release signing uses `key.properties` at the project root (`storeFile`,
`storePassword`, `keyAlias`, `keyPassword`). That file is git-ignored and
never committed; the GitHub Actions workflow writes it from repository
secrets instead. Never commit signing material, and never generate a
replacement update identity.

Unit tests live in `app/src/test/` and cover library rules, seek
coordination, subtitle policy and content rules. Device behaviour (SAF
providers, real playback, TV display, accessibility) still needs
acceptance testing on a real phone and TV — a passing build is not proof
it works on a device.

## Lisensi

- **Kuma itself is licensed under the GNU General Public License version 3
  (GPL-3.0).** See the `LICENSE` file at the root of this repository.
  That file contains the full GPL version 3 text.
- **libmpv 1.4.0 (`io.github.midasvo:libmpv`), including the mpv and FFmpeg
  libraries inside it — GPL-3.0**, as stated in
  `app/src/main/assets/third-party-notices.txt` ("GNU General Public
  License, version 3 (binaries as shipped)"). Source:
  https://github.com/midasvo/libmpv-android
- **Anime4K GLSL shaders — MIT License**, by bloc97. The license text is
  in the header of each bundled shader file under
  `app/src/main/assets/shaders/`. Source: https://github.com/bloc97/Anime4K
- **FSRCNNX GLSL shader — GNU Lesser General Public License version 3 or
  later (LGPL-3.0-or-later)**, by igv. The license text is in the header
  of `app/src/main/assets/shaders/FSRCNNX_x2_8-0-4-1.glsl`. Source:
  https://github.com/igv/FSRCNN-TensorFlow
- **AndroidX support libraries — Apache License 2.0.** The full Apache
  License 2.0 text is bundled at `app/src/main/assets/LICENSE-Apache-2.0.txt`
  and the notice is in `app/src/main/assets/third-party-notices.txt`.
  The same notices file also lists the other Apache-2.0 and MIT transitive
  dependencies (Guava, Error Prone, JSpecify, Checker Framework, Kotlin
  standard library).

Note: an earlier version of this README claimed Kuma's own code was
"GPL-2.0-or-later". That was wrong — no file in this repository states
GPL-2.0 for Kuma's own code, and the repository `LICENSE` file is the
GPL version 3 text. The statement above (GPL-3.0) is the corrected one.
No "or later" is claimed for Kuma's own code, because no source file in
this repository carries a license header stating it.

## Konten

- **No video or audio files are bundled in this repository.** A search of
  the repository finds no `.mp4`, `.mkv`, `.mp3`, `.flac` or similar media
  files. The only media-related files are GLSL shader text files and the
  libmpv playback library.
- **Kuma plays only the user's own video files, locally.** The app opens
  files from folders the user explicitly selects on their own device.
- **Kuma has no internet access.** The Android manifest declares no
  permissions, including no Internet permission, so the app cannot
  download, stream or upload anything.
- **Kuma contains no third-party video, audio, images or branding.** The
  library, player and shaders are the app's own code plus the licensed
  third-party libraries listed under Lisensi above.
