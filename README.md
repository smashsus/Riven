# Riven

**A privacy-first, feature-packed Android browser.** Lightweight WebView shell, no telemetry, no accounts, no vendor lock-in.

Riven is an independent clean-room project. Its feature set was guided by reverse-engineering a reference Chromium-derived browser APK, then rebuilding the useful parts as readable, auditable Java and JavaScript. See [`docs/reverse-engineering.md`](docs/reverse-engineering.md) for that analysis and [`docs/features.md`](docs/features.md) for the parity map.

The interface follows a **Liquid Glass** direction adopted from [Lelonio/Square](https://github.com/Lelonio/Square): soft ambient color, floating translucent pills, big corners, Inter typography and a single accent. See [`docs/design.md`](docs/design.md) for the token system and component specs.

## Features

| Area | What Riven does |
|---|---|
| **Riven Shields** | ABP-syntax network ad/tracker blocker with domain anchors, wildcards, `@@` exceptions, type/party/domain options and an allow-before-block policy. Cosmetic element hiding with generic, site-specific and `#@#` exception rules. Live per-page block counter. |
| **Filter lists** | Hand-curated starter list bundled. Paste custom rules, import an EasyList-style list from any URL (8 MB cap), or remove the import. |
| **Translate** | One-tap full-page translation into 19 languages with an in-page progress toast and one-tap restore of the original text. No API key. |
| **Extensions** | Install unpacked MV3/MV2 packages from `.zip` or `.crx`, or install `.user.js` userscripts. Content scripts and CSS are injected on matching pages; a small `chrome.storage` / `chrome.runtime` / `chrome.i18n` shim is provided. Both a sample extension and a demo userscript ship with the app. |
| **ZIP extraction** | Pick a `.zip` and extract it safely (zip-slip rejected, size/entry caps) into `Download/Riven/<archive>/` via MediaStore — no storage permission needed on Android 10+. |
| **Reader mode** | Article detection, clutter stripping, clean overlay with font-size controls and Escape/Close. Works offline, no network round-trip. |
| **Media sniffer** | Passive detection of HLS (`.m3u8`), DASH (`.mpd`), direct video/audio and playlists while you browse. Download, copy URL, or open the stream. |
| **Tabs** | Multiple WebView tabs, tab switcher with titles/URLs, close current, new tab. |
| **History & bookmarks** | Local SQLite history and bookmarks with quick dialogs. |
| **Search & omnibox** | Google, DuckDuckGo, Bing or Brave. Smart input: URLs load directly, bare domains become `https://`, everything else searches. |
| **Find in page** | Native WebView find with match counter. |
| **Downloads** | System DownloadManager with cookies, user agent and referrer forwarded. |
| **Privacy posture** | No analytics, no crash reporting, no remote config, no ad IDs. Only `INTERNET` and `ACCESS_NETWORK_STATE` are requested. |
| **Home page** | Liquid Glass dashboard: ambient backdrop, editorial "Riven" header, glass search pill, live stats (blocked / rules / extensions), pastel quick-access cards and one-tap tool cards that open Shields, Extensions, ZIP extractor, Sniffer, History and Bookmarks. |
| **Liquid Glass chrome** | Floating URL pill and circular Shields button over an ambient peach/lilac/cyan wash; page rendered in a 28 dp rounded pane; five-item floating glass nav pill with selected-state highlighting; all dialogs rebuilt as translucent rounded glass panels with dark pill actions. |

Min SDK 29 (Android 10), target SDK 34. About 1 MB as a debug APK (the bundled Inter font is most of it) — no bundled engine, uses the system WebView.

## Install

Grab the artifact from a [GitHub Actions](../../actions) run, or build locally:

```bash
adb install -r dist/riven-0.1.0-debug.apk
```

## Build

No Gradle, no Android Studio required. You need JDK 17+, Android SDK build-tools (`aapt2`, `d8`, `zipalign`, `apksigner`), `keytool`, `zip`, and `android.jar` for API 34.

```bash
# Android SDK installed:
export ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
export PATH="$ANDROID_HOME/build-tools/34.0.0:$PATH"
bash scripts/build.sh
```

Or with a standalone `android.jar`:

```bash
ANDROID_JAR=/path/to/android-34/android.jar bash scripts/build.sh
```

Output: `dist/riven-<version>-debug.apk`, signed with a locally generated debug key (`build/debug.keystore`, ignored by git). For a release build, point `RIVEN_KEYSTORE`, `RIVEN_STORE_PASS` and `RIVEN_KEY_ALIAS` at your own keystore.

CI: `.github/workflows/android.yml` builds the APK on pushes and pull requests and uploads it as an artifact.

## Usage

- **Home dashboard** → search, stats, quick-access sites and tool cards (Shields, Extensions, ZIP extractor, Sniffer, History, Bookmarks).
- **Menu** (bottom pill) → everything: tabs, translate, reader, find, sniffer, extensions, ZIP extraction, bookmarks, history, downloads, share, settings, about.
- **Shields circle** (top-left) → per-page and session block counts, toggle blocking, reset counter. It shows a small accent badge when content was blocked on the page.
- **Extensions** → *Samples* installs the bundled starter extension and userscript, *Import file* accepts `.zip`, `.crx` or `.user.js`.
- **Settings** → cycle search engine, toggle network/cosmetic blocking, edit custom filters, import a remote filter list, inspect rule counts.

Try the starter extension on `https://example.com` or Wikipedia: it adds a clickable visit counter. The demo userscript adds a badge on `example.com`.

## Project layout

```
app/src/main/
  AndroidManifest.xml
  java/com/riven/browser/
    RivenApp.java            application singletons
    MainActivity.java        tabs, omnibox, interception, all dialogs/features
    GlassDialog.java         Liquid Glass dialog builder (replaces AlertDialog)
    AdBlocker.java           ABP network + cosmetic engine
    ExtensionManager.java    MV3/MV2 + userscript install & injection
    ArchiveManager.java      safe ZIP extraction via MediaStore
    TranslationManager.java  translate endpoint client
    RivenBridge.java         JS bridge for translation
    MediaSniffer.java        media URL detection
    HistoryStore.java        SQLite history/bookmarks
    UrlUtils.java            omnibox/search/URL helpers
    Prefs.java               typed SharedPreferences wrapper
  assets/riven/
    home.html                Liquid Glass dashboard / start page
    fonts/inter.ttf          Inter for web surfaces (SIL OFL)
    filters.txt              starter filter list
    translate.js             in-page translator
    reader.js                glass reader overlay
    sample-extension/        bundled MV3 starter extension
    userscripts/             bundled userscript
  res/
    font/inter.ttf           Inter for native chrome and dialogs
    drawable/                glass pills, ambient backdrop, nav icons
    color/                   selected-state nav text/icon selectors
    layout/activity_main.xml floating header, page pane, glass nav pill
docs/
  reverse-engineering.md     analysis of the reference APK
  features.md                feature map + parity status
  architecture.md            how Riven's pieces fit
  design.md                  Liquid Glass tokens and component specs
licenses/Inter-OFL.txt
scripts/build.sh
.github/workflows/android.yml
```

## Known limits

- Riven is a **WebView browser**, not a Chromium fork. Site isolation, custom renderer hardening, V8/Blink patches and native adblock integration are out of scope; blocking happens in `shouldInterceptRequest` and CSS injection.
- Extensions run **content scripts only**. MV3 background service workers, DNR rules, side panels, `webRequest` and privileged APIs are not executed; `chrome.*` shims cover `storage.local`, `runtime.sendMessage/getURL`, and `i18n` basics.
- Unsupported ABP options (`popup`, `csp`, `redirect`, `rewrite`, `$elemhide`, procedural cosmetic selectors) are ignored. All filters apply globally; there is no per-site allowlist yet.
- Translation uses a public Google endpoint, so translated text leaves the device. No offline translation model is bundled.
- Media sniffer detects URLs; it does not mux HLS/DASH into MP4 (no FFmpeg), and DRM streams will not download.
- ZIP extraction only; RAR/7z/tar are not supported yet. MOBI→EPUB and EPUB reading are not implemented.
- Bookmarks/Downloads have simple list UIs; no sync, no account, no email masking, no favicon service.
- Debug key only by default — replace it for any real distribution.
- The Liquid Glass UI is light-only for now; there is no dark theme, dynamic color extraction from pages, or glass material intensity slider yet.

## Roadmap

1. Per-site Shields allowlist + cosmetic picker, subscription lists with auto-update.
2. Background page/worker support and `chrome.tabs`/`chrome.webRequest` subset for extensions.
3. Download queue UI, pause/resume, and local file manager for extracted archives.
4. Offline translation fallback and reader typography/theme preferences.
5. HLS download via MediaCodec/MediaMuxer (non-DRM).
6. Vertical tabs, tab groups, private tabs with isolated cookie jars.

## License

MIT — see [LICENSE](LICENSE).
