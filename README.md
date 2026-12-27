<div align="center">

![HyperMusic, an independent open-source YouTube Music client for Android, showing Speed Dial, player, and shareable lyrics screens](web/public/images/hypermusic-cover.jpg)

[![License](https://img.shields.io/badge/License-GPLv3-blue.svg?style=flat-square)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android_8.0+_(API_26+)-success.svg?style=flat-square)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0+-7F52FF.svg?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4.svg?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/jetpack/compose)

Native Android source using **InnerTube** and **NewPipeExtractor** for YouTube Music catalog & stream playback, **Room** for local library storage, and **Media3** for audio/video playback.

[Releases](https://github.com/SachinYedav/hypermusic/releases) · [Features](#features) · [Tech Stack](#tech-stack) · [Build](#build-from-source) · [Website](https://gethypermusic.vercel.app) · [Privacy](#privacy--transparency) · [Disclaimer](#disclaimer)

</div>

---

## Installation

<p>
  <a href="https://gethypermusic.vercel.app/download"><img src="assets/readme-badges/official-website.svg" alt="Get the APK from the official HyperMusic website" width="250" height="70"></a>
  &nbsp;&nbsp;
  <a href="https://github.com/SachinYedav/hypermusic/releases"><img src="assets/readme-badges/github-releases.svg" alt="Browse HyperMusic releases on GitHub" width="250" height="70"></a>
</p>

Download the latest signed APK and checksum verification steps from the website, or browse all published builds on GitHub Releases.

---

## Features

### Discovery & Search
- **Personalized Home** — Recommendations driven by listening activity, liked tracks, and favorite artists, plus unfinished podcast episodes and recent collections.
- **Explore Tab** — Browse new releases, podcasts, charts by country, and moods & genres directly from the bottom navigation.
- **Custom Mixes** — Use **Create (`+`)** to build mixes from up to 5 artists or songs with variety, discovery, and filter tuning; save them to Library or pin them to Speed Dial.
- **Speed Dial** — Pin songs, music videos, albums, playlists, custom mixes, artists, and podcasts alongside smart suggestions and Quick Mix.
- **Search & Filters** — Narrow YouTube Music results with per-query filters, spoken voice search, and dedicated search / sound-search history screens.
- **Song Recognition** — Identify nearby music from Search using on-device acoustic fingerprinting (`Songprint` → Shazam constellation lookup; no raw audio uploaded).
- **Start Mix** — Launch radio queues from supported tracks, artists, albums, or playlists with queue filter chips.

### Playback & Audio
- **Audio Quality & Cache** — Data Saver, Standard (~128 kbps), and High profiles for streaming and downloads (with separate cellular streaming quality), matched against source Opus and AAC streams, plus a configurable playback cache limit (100 MB, 200 MB, 500 MB, or 1 GB; applies after restart).
- **Audio / Video Switching** — Toggle between audio and video when a supported version is offered for a track or podcast episode.
- **Playback Speed** — Adjustable speed for music and video; podcast speeds are remembered per show/playback flow.
- **Audio Effects** — Multi-band equalizer, Bass Boost, Virtualizer, and Loudness Boost with selectable boost levels where hardware supports them.
- **Sleep Timer** — Stop after 15, 30, 45, or 60 minutes, or at the end of the current track.
- **Ringtone Editor** — Trim and preview up to 40 seconds from supported downloaded tracks or local audio, then save or set as ringtone.

### Lyrics & Interface
- **Word-Synced & Line-Synced Lyrics** — Word-level highlighting when `lyricsfile` timing is available (`LRCLIB` primary via `snakeyaml-engine`), with line-synced, plain-text, and YouTube Music fallbacks plus translation via Google Translate.
- **Sharing & Deep Links** — Share track, video, album, playlist, artist, creator, podcast, and lyric card links; supported Android links open directly inside HyperMusic.
- **Song Credits** — Track contributors with links to credited artist pages where available.
- **Themes & Widgets** — Light/dark themes, artwork-driven player glows, Android 13+ themed icons, launcher quick actions, and 4 home-screen widgets (Search & Play, Capsule, Recommended, Large Player).

### Library & Offline
- **Background Downloads** — Offline downloads for supported tracks and podcast episodes (video where available, audio fallback) via WorkManager.
- **Local Audio** — Scan and play audio files stored in device music folders.
- **Library & History** — Custom playlists, liked tracks, queue reordering, and date-grouped History with Songs / Podcasts filters.
- **Stats & Recaps** — On-device plays, listening time, streaks, top items, and yearly recap cards.
- **Settings & Storage** — Unified **Downloads & Storage** (storage breakdown, cache limit, clear cache/downloads) and **Content & Privacy** (language, region, explicit filter, clear listening/search history), plus direct history clearing from the History screen and optional update checks on launch.

---

## Tech Stack

| Component | Technology | Role |
| :--- | :--- | :--- |
| **Language & Concurrency** | Kotlin 2.0+, Coroutines, StateFlow | Reactive, lifecycle-aware async streams |
| **UI Framework** | Jetpack Compose & Material 3 | Declarative UI, themes, and artwork-driven player colors |
| **Playback Engine** | AndroidX Media3 (ExoPlayer) | Audio/video playback, queues, caching, and MediaSession |
| **Local Storage** | Room & DataStore | Tracks, playlists, history, stats, and preferences |
| **Background Jobs** | AndroidX WorkManager | Managed download queue workers |
| **Dependency Injection** | Koin | Lightweight reflection-free DI |
| **Catalog & Streams** | Custom InnerTube & NewPipeExtractor | Browse/search extraction and stream URL resolution |
| **Networking** | OkHttp 4.12.0 & HttpURLConnection | Media/lyrics requests and GitHub release feed checks |
| **Image Loading** | Coil Compose | Artwork loading with memory and disk caching |

---

## Build from Source

### Prerequisites
- **JDK 17** (Temurin, OpenJDK, or Zulu)
- **Android SDK** with Platform `API 36` and Build Tools installed (`minSdk 26`, `targetSdk 36`)
- Android Studio or command-line SDK tools; use the bundled Gradle wrapper
- Internet access for the first build to fetch dependencies

### Steps

1. **Clone:**
   ```bash
   git clone https://github.com/SachinYedav/hypermusic.git
   cd hypermusic
   ```

2. **Add `local.properties` at the repository root:**
   ```properties
   # Windows
   sdk.dir=C:/Users/your-username/AppData/Local/Android/Sdk
   # macOS: sdk.dir=/Users/your-username/Library/Android/sdk
   # Linux: sdk.dir=/home/your-username/Android/Sdk
   ```

3. **Assemble Debug APK:**
   - **Linux / macOS:** `./gradlew assembleDebug`
   - **Windows:** `.\gradlew.bat assembleDebug`
   - Output: `app/build/outputs/apk/debug/app-debug.apk`

### Release Signing

Debug builds do not require a keystore. For local signed release builds, place your keystore at `app/hypermusic-release.keystore`, define `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, and `RELEASE_KEY_ALIAS` in `local.properties`, and run `assembleRelease`. Output: `app/build/outputs/apk/release/app-release.apk` (ARM64, ARMv7, x86, x86-64).

See [web/README.md](web/README.md) for the static website setup, build, and release feed pipeline.

---

## Privacy & Transparency

- **Local Storage** — Library, playlists, custom mixes (including generated cover images), favorites, history, stats, and settings stay locally in Room and DataStore; no HyperMusic account or app-managed cloud sync.
- **Android Backup** — `android:allowBackup="true"` is enabled; backup/restore depends on device settings and platform behavior.
- **No Ad / Analytics SDKs** — HyperMusic ships without advertising or analytics SDKs.
- **External Requests:**
  - **YouTube Music / InnerTube** — Search, catalog metadata, radio queues, and media streams.
  - **Shazam (`amp.shazam.com`)** — Compact acoustic fingerprints only when triggering Song Recognition (never raw audio).
  - **LRCLIB** — Title, artist, and duration lookups for lyrics.
  - **Google Translate** — Lyrics text when translation is requested.
  - **GitHub** — Reads [public/releases.json](public/releases.json) for update checks.
  - **Artwork servers** — Cover art and artist images.
- **Availability & Sponsorships** — Streaming requires internet access and depends on upstream availability/region. HyperMusic does not filter creator-embedded video sponsorships.

---

## Disclaimer

HyperMusic is an independent, unofficial open-source project:

- **Not** affiliated with, endorsed by, or sponsored by Google LLC, YouTube, or YouTube Music.
- YouTube and YouTube Music are registered trademarks of Google LLC.
- Online media and metadata come from third-party services; local audio is read from your device. InnerTube usage is not an official YouTube API partnership.
- Content availability does not grant ownership or redistribution rights. See [LICENSE](LICENSE).

---

## Acknowledgements

- **[Team NewPipe](https://github.com/TeamNewPipe/NewPipeExtractor)** — `NewPipeExtractor` (GNU GPLv3) for stream resolution.
- **[Songprint](https://github.com/hitenpatel/songprint)** — Pure-Kotlin acoustic fingerprinting (MIT) for Song Recognition.
- **[SnakeYAML Engine](https://bitbucket.org/snakeyaml/snakeyaml-engine)** — Safe YAML parsing (Apache-2.0) for word-synced `lyricsfile` lyrics.
- **[LRCLIB](https://lrclib.net)** — Public lyrics database.
- **[Lucide Icons](https://lucide.dev)** — UI icon set (ISC; Feather-derived icons MIT).
- **Library Authors** — Jetpack Compose, Media3, Koin, Coil, OkHttp, Room, and other dependencies (see **Settings → About → Open Source Licenses** inside the app).

---

## License

Licensed under the **GNU General Public License, version 3 or later** (GPL-3.0-or-later). See [LICENSE](LICENSE).

```text
Copyright (C) 2026 Sachin Yadav

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.
```
