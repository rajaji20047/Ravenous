# Ravenous Browser (Reverse-Engineered Source Project)

Reconstructed Android/Kotlin source project from `Ravenous_1.0.apk` (`com.ravenous.browser`, version `1.0`).

## Structure

- `app/src/main/AndroidManifest.xml` — Decoded manifest with permissions, activities, services, FileProvider, and receiver.
- `app/src/main/assets/torrent-grabber/` — Original built-in WebExtension (`manifest.json`, `scan.js`).
- `app/src/main/res/` — 69 extracted & decoded resources (drawables, mipmaps, animations, color selectors, XML configs, values).
- `app/src/main/java/com/ravenous/browser/` — 18 reconstructed Kotlin source files:
  - **1:1 Bytecode Reconstructions (17 files):**
    - `AdBlockManager.kt` — Mozilla Add-ons installer/manager (uBlock Origin, Privacy Badger, Dark Reader, Bitwarden, Video Background Play Fix, User-Agent Switcher, custom slugs)
    - `BackgroundPlaybackService.kt` — Foreground `MediaSession` service for background audio/video
    - `BrowserDownloads.kt` — `DownloadManager` wrapper with sequential/parallel queue, rename, open/share intents
    - `DownloadCompleteReceiver.kt` — BroadcastReceiver triggering queued downloads
    - `MagnetGrabber.kt` — Native messaging bridge to `torrent-grabber@ravenous.browser`
    - `PrivacyOptions.kt` — GeckoRuntime ETP, anti-tracking, fingerprinting, Cloudflare DoH, HTTPS-only settings
    - `PullToRefreshGeckoView.kt` — Custom `GeckoView` subclass with overscroll pull-to-refresh gesture
    - `SlimToggleStyle.kt` — Custom minimalist `Switch` track/thumb/ripple styling
    - `TorrentEngine.kt` — `libtorrent4j` session manager, atomic JSON journal, resume data, network policy, migration
    - `TorrentNetworkPolicy.kt` — Wi-Fi / mobile data policy check via `ConnectivityManager`
    - `TorrentPanel.kt` — Full-screen torrent manager dialog, built-in folder browser, network settings sheet
    - `TorrentService.kt` — Foreground data-sync service with persistent notification and auto-stop when idle
    - `TorrentStorage.kt` — Public `Download/ravenous/torrents` storage access & SHA-256 verified folder migration
    - `WallpaperStore.kt` — Async wallpaper import/decode (ImageDecoder / BitmapFactory + EXIF)
    - `ui/theme/Color.kt`, `Type.kt`, `Theme.kt` — Compose Material3 theme scaffolding
  - **Clean Architectural Reconstruction (1 file):**
    - `MainActivity.kt` — Full browser UI (address bar, bottom toolbar, home screen, shortcuts, search engines, tabs, private mode, settings, add-ons, downloads, torrents, bookmarks, history, QR scanner, voice search, link context menu, site info). Note: the original compiled class was 30,129 lines of Dalvik bytecode including low-level custom animations (`SwipeTabCard`, `TabZoomOverlay`); full exact bytecode is kept in `_analysis/disasm/MainActivity.smali`.
- `_analysis/disasm/` — Complete Dalvik disassembly (368 classes) extracted directly from `classes2.dex` and `classes3.dex`.

## Building the APK

- Push to `main` (or trigger **Actions → Build Android APK → Run workflow**) to build `app-debug.apk` on GitHub Actions (`ubuntu-latest`, JDK 17, Gradle `9.6.0`, AGP `9.4.1`, SDK `37`, Build Tools `36.0.0`).
- Download the built APK from the workflow run's **Artifacts** section (`RavenousBrowser-debug-apk`).

## Notes for Building in Android Studio

- The exact AndroidX, Compose, Coroutines, and ML Kit versions match `META-INF/*.version` and `*.properties` from the APK.
- `geckoview-arm64-v8a:162.0.20261214154921` and `libtorrent4j:2.1.0-39` are pinned to the latest verified releases from Mozilla Maven / Maven Central (exact versions were not stored inside `META-INF`).
- This environment has no JDK/Android SDK, so compilation runs via GitHub Actions rather than locally; XML resource validity, enum attributes, resource refs, and Kotlin syntax checks were verified locally.
