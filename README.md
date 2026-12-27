# Riven

**A privacy-first, feature-packed Android browser.** Lightweight WebView shell, no telemetry, no accounts, no vendor lock-in.

Riven is an independent clean-room project. Its feature set was guided by reverse-engineering a reference Chromium-derived browser APK, then rebuilding the useful parts as readable, auditable Java and JavaScript. See [`docs/reverse-engineering.md`](docs/reverse-engineering.md) for that analysis and [`docs/features.md`](docs/features.md) for the parity map.

**0.4.0 — reference-matched UI.** The chrome now follows the seven supplied reference screens: dark starfield/mountain home with the oversized **Riven** wordmark and shortcut grid; a white floating address pill (extensions puzzle, Shields, omnibox, tab count, kebab); a top-right tune button that opens the engine-selection dropdown (logo, name, domain, checkmark); a rounded bottom-sheet menu with Favourites / History / Downloads / Playlist tiles, a tinted *Set Riven as Default Browser* row, Passwords, Settings and a five-icon quick pill; a full-screen Settings page; `riven://extensions` manager; `riven://store` **Riven Extensions** storefront backed by the live Chrome Web Store; and a full-tab `devtools://` page. The palette switched to a light grey canvas, white cards and a single rose accent (`#F0516B`). See [`docs/design.md`](docs/design.md).

> **Rendering engine / Linux VM:** Riven still renders with the system Android WebView. Moving to a Linux VM engine (proot + rootfs + Chromium) is **not implemented** in 0.4.0 — it cannot be shipped in a ~1 MB Gradle-free APK without bundling a multi-hundred-MB runtime and rootfs. The feasible next step is a Termux-style companion rootfs downloaded on first run and driven over a local bridge; details and constraints are in [`docs/architecture.md`](docs/architecture.md#engine-plan--linux-vm).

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
| **Home** | Dark night-mountain/starfield backdrop (4 wallpapers), giant **Riven** wordmark, 4-column shortcut grid with favicons (bookmarks when present, sensible defaults otherwise) and a page-down chevron. A floating circular tune button top-right opens the engine selector. |
| **Floating chrome** | White rounded address pill over the page: extensions puzzle, Shields glyph with blocked-count badge, borderless omnibox, boxed tab count (opens the thumbnail tab rail) and kebab. The kebab opens a bottom sheet (4 pink-icon tiles, default-browser row, passwords, Settings, extras and a 5-icon quick pill: forward, bookmark, close tab, extensions, refresh). On ordinary web pages a floating bottom nav pill adds back, forward, home, refresh and extensions; it hides on home and internal pages. Incognito tabs get a dark pill. |
| **Engine selection** | Tapping the tune button on Home (or the leading pill control while on Home) drops a white rounded card under the top-right corner listing every search engine with a coloured logo, name, domain and pink checkmark on the active one; selecting switches the omnibox/search engine instantly. |
| **Settings page** | Full-screen `riven://settings` with the reference three sections: GENERAL (Search Engine, Appearance with 4 wallpapers, Extensions Beta, Video Settings, Download Settings, Accessibility/fullscreen), PRIVACY & SECURITY (Privacy Guard with every block-list toggle, filters, Lock Access/passwords, Manage Personal Data/clear data) and ABOUT (Set as Default Browser, Notifications, Invite Friends). White rounded group cards, line icons, trailing arrow circles, live values. |
| **Riven Extensions store** | Full-screen `riven://store` titled *Riven Extensions* in rose accent, layout toggle (4-column grid ⇄ list), Chrome Web Store search, category chips, skeleton loaders, and a detail sheet with description, ID and one-tap **Install** — the signed CRX is fetched from Google's update service and installed by `ExtensionManager`. Store HTML is parsed by `WebStore` using a desktop Chrome UA (the store blocks mobile UAs). |
| **Extensions manager** | `riven://extensions` (reference browser's extensions page layout): search, Developer mode switch, `(from .zip/.crx/.user.js)` file install, Update, extension cards with letter icon + script badge, name/version, description, `ID: <hash>`, inspect-views line, pink outline Details/Remove buttons, reload and pink enable toggle. |
| **DevTools** | Full-tab `devtools://devtools/bundled/devtools_app.html` page styled like desktop Chrome DevTools: Lighthouse, Elements, Sources, Network (⚠ blocked count), Security, Performance, Memory, Console, Application tabs; inspected URL toolbar; a real Console with live capture and JS evaluation in the inspected page; Elements DOM snapshot; Network resource timings; Application storage/cookies; bottom drawer with Console, Issues, Network conditions, Request conditions and Quick source. The tab keeps its own console ring buffer; remote debugging via `chrome://inspect` still available. |

Min SDK 29 (Android 10), target SDK 34. About 1 MB as a debug APK (the bundled Inter font is most of it) — no bundled engine, uses the system WebView.

## Install

Grab the artifact from a [GitHub Actions](../../actions) run, or build locally:

```bash
adb install -r dist/riven-0.4.0-debug.apk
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

- **Home** → type in the top pill. The floating tune button (top-right) or the leading shield while on Home opens the engine dropdown. Shortcuts open sites in the current tab; bookmarks appear first.
- **Top pill** → extensions puzzle (opens `riven://extensions`), Shields glyph + blocked count, omnibox, boxed tab count (opens the thumbnail tab rail with *Private tab* card), kebab (bottom-sheet menu).
- **Menu sheet** → Favourites, History, Downloads, Playlist tiles; *Set Riven as Default Browser*; Passwords & autofill; Settings; extras (new tab, new private tab, DevTools, find, share, fullscreen); quick pill (forward, bookmark current page, close tab, extensions, refresh).
- **Web pages** → bottom nav pill offers back, forward, home, refresh and extensions; tap the Shields glyph for per-page/session counts and *Block lists & toggles*.
- **Incognito** → dark pill with "Search privately or type URL"; no history, no form autofill, no disk cache; closing the last private tab wipes cookies/storage/form data.
- **Settings** → `riven://settings` or menu sheet. Search engine, wallpapers, extensions, downloads, fullscreen, Privacy Guard, passwords (AES-256-GCM vault, fill on page), clear data, default browser, notifications, invite.
- **Riven Extensions** → `riven://store` or puzzle → Open store. Search or browse the real Chrome Web Store, tap an extension, read its description and Install. Updates work by reinstalling from the store; sideload `.zip`/`.crx`/`.user.js` from the manager.
- **Extensions manager** → `riven://extensions`: search, Developer mode, install from file, enable/disable, remove, IDs and injected-script counts.
- **DevTools** → menu sheet → DevTools opens a devtools tab inspecting the current page: live Console + JS prompt, Elements, Network, Application, Security info and drawer. Enable *DevTools* in Settings for remote `chrome://inspect`.
- **Media / Downloads** → browse; media pill appears for HLS/DASH/direct media; progress pill opens the `Download/Riven/` folder browser with 32-chunk transfers.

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
    RivenBridge.java         JS bridge: translate, search, console log, pageData/pageAction
    WebStore.java            Chrome Web Store search/detail/CRX client (desktop UA parser)
    Downloader.java          32-chunk ranged HTTP downloader + MediaStore publish
    PasswordStore.java       AES-256-GCM password vault (AndroidKeyStore)
    SearchEngines.java       built-in + custom search engine registry
    MediaSniffer.java        media URL detection
    HistoryStore.java        SQLite history/bookmarks
    UrlUtils.java            omnibox/search/URL helpers
    Prefs.java               typed SharedPreferences wrapper
  assets/riven/
    home.html                dark starfield home: wordmark, shortcuts, tune button
    settings.html            full-screen riven://settings page
    extensions.html          riven://extensions manager page
    store.html               Riven Extensions storefront (riven://store)
    devtools.html            devtools:// page (Console, Elements, Network, Application)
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
