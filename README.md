# Riven

**A privacy-first, feature-packed Android browser.** Lightweight WebView shell, no telemetry, no accounts, no vendor lock-in.

Riven is an independent clean-room project. Its feature set was guided by reverse-engineering a reference Chromium-derived browser APK, then rebuilding the useful parts as readable, auditable Java and JavaScript. See [`docs/reverse-engineering.md`](docs/reverse-engineering.md) for that analysis and [`docs/features.md`](docs/features.md) for the parity map.

The interface follows a **Liquid Glass** direction adopted from [Lelonio/Square](https://github.com/Lelonio/Square): soft ambient color, floating translucent pills, big corners, Inter typography and a single accent. See [`docs/design.md`](docs/design.md) for the token system and component specs.

## Features

| Area | What Riven does |
|---|---|
| **Riven Shields** | ABP-syntax network ad/tracker blocker with domain anchors, wildcards, `@@` exceptions, type/party/domain options and an allow-before-block policy. Cosmetic element hiding with generic, site-specific and `#@#` exception rules. Live per-page block counter. |
| **Togglable block lists** | Built-in, custom, imported and cosmetic lists each toggle on/off independently with live rule counts, plus a master network switch — all under *Shields → Block lists & toggles*. |
| **Translate** | One-tap full-page translation into 19 languages with an in-page progress toast and one-tap restore of the original text. No API key. |
| **Extensions** | Top-bar puzzle button. Install content-script MV3/MV2 packages straight from the **Chrome Web Store** (paste a store link or the 32-char ID — Riven fetches the signed CRX from Google's update service), or import a `.zip` / `.crx` / `.user.js`. Content scripts and CSS are injected on matching pages; `__MSG_*` names resolve from `_locales`; a small `chrome.storage` / `chrome.runtime` / `chrome.i18n` shim is provided. Samples ship with the app. |
| **ZIP extraction** | Pick a `.zip` and extract it safely (zip-slip rejected, size/entry caps) into `Download/Riven/<archive>/` via MediaStore — no storage permission needed on Android 10+. |
| **Reader mode** | Article detection, clutter stripping, clean overlay with font-size controls and Escape/Close. Works offline, no network round-trip. |
| **Auto media detection** | No feature list to hunt through: Riven watches requests and pops a floating pill ("▶ 3 media streams · tap to view") above the nav bar whenever the current page has HLS (`.m3u8`), DASH (`.mpd`), direct video/audio or playlist candidates. Tap to download, copy URL or open the stream. |
| **Tabs & tab preview** | Multiple WebView tabs. The Tabs button opens a horizontal card rail with live page thumbnails, per-card close buttons, a highlighted active card and a dashed "+" new-tab card. New tab (+) also lives in the top bar. |
| **History & bookmarks** | Local SQLite history and bookmarks with quick dialogs. |
| **Search & omnibox** | Google, DuckDuckGo, Bing or Brave. Smart input: URLs load directly, bare domains become `https://`, everything else searches. |
| **Find in page** | Native WebView find with match counter. |
| **Downloads** | Built-in **32-chunk downloader** (Prism-like): probes for HTTP Range support, splits the file into up to 32 parallel ranged workers writing positionally into a staging file, follows redirects manually so headers survive, retries chunks, falls back to a single stream when Range or length is unavailable, then publishes to `Download/Riven/` via MediaStore. A floating pill tracks active progress; the Downloads sheet is a **directory browser** over `Download/Riven/` (subfolders, Open / Share / Delete) with active transfers, progress bars and Cancel. |
| **DevTools** | In-app DevTools sheet: console capture per tab (log/info/warn/error, uncaught errors, unhandled rejections; 300-line ring buffer), a JS prompt that evaluates in the page and shows the result, and Clear. Settings toggles `WebView.setWebContentsDebuggingEnabled` for remote Chrome DevTools inspection over `chrome://inspect`. |
| **Full-bleed page** | The page is not a card: the WebView fills every pixel between the toolbars, edge to edge, with no margins, rounding or elevation — the Chromium/Firefox Android content model. Menu → *Fullscreen* hides both toolbars and the system bars (immersive sticky, Back exits); HTML5 fullscreen video is handled natively too. |
| **Incognito tabs** | Menu → *New incognito tab*, or long-press the top-bar **+**; also a "Private tab" card in the tab preview rail. Private tabs use a dark URL pill and "Search privately…" hint, never write history, disable form autofill and disk cache. When the last private tab closes, cookies, localStorage/IndexedDB, form data and HTTP auth are cleared (cookies of open regular tabs are restored). |
| **Password manager** | Menu → *Passwords* or Settings → Passwords. Add/edit/delete credentials, generate 20-char random passwords, copy username/password, and *Fill on this page* injects credentials into the login form (native value setter + input/change events so React/Vue forms pick them up). Passwords are encrypted with AES-256-GCM using a key in AndroidKeyStore; vault lives in `filesDir/passwords.json` and is excluded from backup. |
| **Search engines** | 9 built-ins (Google, DuckDuckGo, Bing, Brave, Startpage, Ecosia, Qwant, Yahoo, Wikipedia) plus unlimited custom engines (name + URL template with `%s` or `{query}`). Settings → Search engine shows a radio list; *Add engine* / *Remove custom*. The new-tab pill and omnibox both use the selected engine. |
| **Privacy posture** | No analytics, no crash reporting, no remote config, no ad IDs. Only `INTERNET` and `ACCESS_NETWORK_STATE` are requested. |
| **New tab** | Deliberately minimal: ambient backdrop, "New tab" eyebrow, oversized **Riven** wordmark and one big glass search pill. No stats, cards or dashboard — the omnibox and top-bar buttons handle everything else. |
| **Liquid Glass chrome** | Compact top toolbar (Shields circle, glass URL pill, new-tab (+) circle, extensions puzzle circle) and a 58 dp floating glass nav pill with five items, following the Chromium/Firefox Android pattern of a full-width page framed tightly by chrome. The ambient peach/lilac/cyan wash shows only around the toolbars. All dialogs are translucent rounded glass panels with dark pill actions. |

Min SDK 29 (Android 10), target SDK 34. About 1 MB as a debug APK (the bundled Inter font is most of it) — no bundled engine, uses the system WebView.

## Install

Grab the artifact from a [GitHub Actions](../../actions) run, or build locally:

```bash
adb install -r dist/riven-0.3.0-debug.apk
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

- **New tab** → type in the big search pill or URL bar. Nothing else on the page.
- **Top bar** → Shields circle, URL pill, **+** new tab (long-press = private tab), **extensions** puzzle (badge shows installed count). The Tabs item in the bottom bar opens the thumbnail preview rail, which also has a *Private tab* card.
- **Menu** (bottom pill) → New tab, New incognito tab, Tabs preview, Fullscreen, Passwords, translate, reader, find, DevTools, detected media, extensions, ZIP extraction, bookmarks, history, downloads, share, settings, about.
- **Incognito** → dark ink URL pill with "Search privately or enter URL"; private tabs are marked in the preview rail; closing the last one wipes private browsing data.
- **Passwords** → add/generate/edit credentials; entries matching the current host are marked ● and can *Fill on this page*; or copy username / password.
- **Search engines** → Settings → Search engine: pick from 9 built-ins or add a custom engine with a `%s` URL template.
- **Shields circle** (top-left) → per-page and session block counts → *Block lists & toggles* to switch built-in / custom / imported / cosmetic / master blocking individually, or reset counters. It shows an accent badge when content was blocked.
- **Extensions** → *Add extension*: install from Chrome Web Store (link or ID), import `.zip` / `.crx` / `.user.js`, or install bundled samples.
- **Media** → just browse. When a page requests video/audio, the auto-detected pill appears; tap it.
- **Downloads** → tap the progress pill, or Menu → Downloads. Browse `Download/Riven/` folders, open/share/delete files, cancel active transfers, clear finished history.
- **DevTools** → Menu → DevTools for console + JS prompt; enable *DevTools & remote debugging* in Settings to attach Chrome desktop via `chrome://inspect`.
- **Settings** → cycle search engine, block lists & toggles, edit custom filters, import a remote filter list, toggle DevTools/remote debugging, inspect rule counts.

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
    RivenBridge.java         JS bridge: translate, new-tab search, console log
    Downloader.java          32-chunk ranged HTTP downloader + MediaStore publish
    PasswordStore.java       AES-256-GCM password vault (AndroidKeyStore)
    SearchEngines.java       built-in + custom search engine registry
    MediaSniffer.java        media URL detection
    HistoryStore.java        SQLite history/bookmarks
    UrlUtils.java            omnibox/search/URL helpers
    Prefs.java               typed SharedPreferences wrapper
  assets/riven/
    home.html                minimal Liquid Glass new-tab page
    fonts/inter.ttf          Inter for web surfaces (SIL OFL)
    filters.txt              starter filter list
    translate.js             in-page translator
    reader.js                glass reader overlay
    devtools.js              console/error hook forwarding to RivenNative.log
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
- Extensions run **content scripts only**. Chrome Web Store extensions install from their signed CRX (content scripts + CSS + `_locales` names), but MV3 background service workers, popup/options UI, DNR rules, side panels, `webRequest` and privileged APIs are not executed, so service-worker-dependent extensions stay inert. `chrome.*` shims cover `storage.local`, `runtime.sendMessage/getURL`, and `i18n` basics. Store installs are unverified beyond Google's own CDN signature; no update checks.
- In-app DevTools is a console + JS evaluator, not full Chrome DevTools; for DOM/network/sources use remote debugging with desktop Chrome over `adb`/`chrome://inspect`.
- The 32-chunk downloader needs servers that honor `Range` and report length; other downloads fall back to one stream. No pause/resume yet, and `blob:`/`data:` URLs are not handled.
- Unsupported ABP options (`popup`, `csp`, `redirect`, `rewrite`, `$elemhide`, procedural cosmetic selectors) are ignored. All filters apply globally; there is no per-site allowlist yet.
- Translation uses a public Google endpoint, so translated text leaves the device. No offline translation model is bundled.
- Media sniffer detects URLs; it does not mux HLS/DASH into MP4 (no FFmpeg), and DRM streams will not download.
- ZIP extraction only; RAR/7z/tar are not supported yet. MOBI→EPUB and EPUB reading are not implemented.
- No sync, no account, no email masking, no favicon service; the Downloads folder browser only lists `Download/Riven/`.
- Debug key only by default — replace it for any real distribution.
- The Liquid Glass UI is light-only for now; there is no dark theme, dynamic color extraction from pages, or glass material intensity slider yet.
- Incognito is best-effort: WebView shares one cookie jar and web-storage pool across tabs, so private tabs don't save history / form data / disk cache, and closing the last private tab clears cookies + site data app-wide (open regular tabs get their own cookies restored). There is no separate private process.
- Password manager is local-only with no sync; filling requires a visible `input[type=password]` (cross-origin iframes and native apps are out of scope), and the vault key is non-exportable — clearing app data or uninstalling loses saved passwords. No biometric lock yet.

## Roadmap

1. Per-site Shields allowlist + cosmetic picker, subscription lists with auto-update.
2. Background page/worker support and `chrome.tabs`/`chrome.webRequest` subset for extensions (plus extension popups).
3. Pause/resume and resume-from-interrupted for the chunked downloader, and opening extracted archives in place.
4. Offline translation fallback and reader typography/theme preferences.
5. HLS download via MediaCodec/MediaMuxer (non-DRM).
6. Vertical tabs, tab groups, private tabs with isolated cookie jars.

## License

MIT — see [LICENSE](LICENSE).
