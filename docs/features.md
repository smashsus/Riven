# Riven feature map

This page tracks what the reference APK exposed, what Riven ships today, and what is deliberately deferred. The reference is a rebrand of a Chromium + Brave fork ("Cloak"), so many features are C++ components inside `libchrome.so` rather than app-level Java.

## Legend

- **Shipped** — working in Riven 0.3.0, in-app.
- **Partial** — useful subset implemented, meaningful gaps remain.
- **Native spec** — feature understood from the reference, independent implementation planned or deferred.
- **Dropped** — intentionally not built.

## Browsing core

| Feature | Reference evidence | Riven status |
|---|---|---|
| Tabbed browsing | Chromium tab model | **Shipped** — WebView tabs, horizontal thumbnail preview rail with per-card close and "+" card, top-bar new-tab button |
| Omnibox with search + URL detection | Chromium omnibox | **Shipped** — 9 built-in engines + unlimited custom template engines (`%s` / `{query}`), URL heuristics |
| Full-bleed page + fullscreen | Chromium/Firefox Android content model, fullscreen API | **Shipped** — WebView fills between toolbars edge-to-edge with no card/rounding; Menu → Fullscreen immersive mode hides toolbars + system bars; native `onShowCustomView` video fullscreen |
| History | Chromium history | **Shipped** — SQLite, list dialog, clear |
| Bookmarks | Chromium bookmarks | **Shipped** — SQLite, add current page, remove |
| Find in page | Chromium find | **Shipped** — native WebView find |
| Downloads | `CloakDownloadController` | **Shipped** — in-app 32-chunk ranged downloader (redirect-safe, retries, single-stream fallback), cookies/UA/referrer, MediaStore publish to `Download/Riven/`, folder-browser sheet with open/share/delete, active progress pill; no pause/resume |
| Home / new tab page | Chromium NTP | **Shipped** — minimal Liquid Glass start page: wordmark + single search pill, no dashboard (`home.html`) |
| Share page | Chromium share | **Shipped** |
| Incognito / private tabs | Chromium incognito | **Partial** — private tabs (menu, long-press +, preview card) with dark URL pill, no history, no form autofill, no disk cache; cookies/web storage are shared by WebView and wiped when the last private tab closes (open regular tabs' cookies restored); no isolated cookie jar/process |
| Password manager | Chromium password manager | **Partial** — local vault encrypted with AES-256-GCM via AndroidKeyStore, add/edit/delete, 20-char generator, copy username/password, fill into the visible login form on matching pages; no autofill save prompt, sync, or biometric lock |
| Vertical tabs / sidebar | `CloakExtensionSidePanelContents`, sidebar | **Native spec** — extensions side panel not built |
| Tab groups / tab restore | Chromium | **Native spec** |
| Reader / speedreader | `CLOAK_AUTO_READER`, Brave speedreader, `cloak/browser/markdown` | **Shipped** — heuristic reader overlay, font sizing; markdown viewer not built |
| Markdown viewer | `CloakMarkdownViewer`, `cloak.markdown_reader.*` prefs | **Native spec** |
| Long screenshots | `CloakLongScreenshots…` | **Native spec** |
| QR / barcode scanner | `components/zxing_cpp` | **Native spec** |
| Auto dark / night mode | Chromium | **Native spec** |
| HTTP auth / client certs | Chromium | **Native spec** |

## Privacy and Shields

| Feature | Reference evidence | Riven status |
|---|---|---|
| Network ad/tracker blocking | `brave_shields`, `ad_block_service`, custom filters | **Partial** — ABP-syntax engine: `||`, `|`, `*`, `^`, `@@`, type/party/domain/match-case options; popup/csp/redirect/rewrite ignored |
| Cosmetic filtering | `cosmetic_filters` | **Partial** — hide/exception rules, generic + site-specific; procedural selectors and `+js(...)` ignored |
| Scriptlet injection | Brave scriptlets / `inject_resources` | **Native spec** |
| Filter list subscriptions + updater | `components/brave_shields`, component updater | **Partial** — bundled starter list, custom rules, one remote import (max 8 MB), manual remove; no auto-update |
| Per-site Shields controls | `CloakShieldsSettings`, shields panel | **Partial** — global toggle + counters; no per-site allowlist yet |
| Individual block-list toggles | `brave_shields` filter list manager | **Shipped** — built-in / custom / imported / cosmetic / master network switch, each with live rule counts |
| Fingerprint farbling | `CloakFarblingLevel`, `CloakScrubWebGPUAdapterInfo`, `CloakRoundTimeStamps`, `CloakSessionCache`, `CloakBlockScreenFingerprinting` | **Native spec** — WebView does not expose enough hooks for clean farbling |
| Debounce / bounce tracking protection | `components/debounce` | **Native spec** |
| De-AMP | `de_amp` | **Native spec** |
| HTTPS upgrades | `https_upgrade_exceptions` | **Native spec** |
| Ephemeral / forget-first-party storage | `CloakEphemeralStorage…`, `CloakForgetFirstPartyStorage…`, `CloakCleanupSessionCookiesOnSessionRestore` | **Native spec** |
| Clear-on-exit | Chromium | **Native spec** |
| Cookie / site settings UI | Chromium settings | **Native spec** |
| Global Privacy Control / DNT | Brave | **Native spec** |

## Translation

| Feature | Reference evidence | Riven status |
|---|---|---|
| One-tap page translate | `CLOAK_AUTO_TRANSLATE`, `CloakAutoTranslate`, `CloakTranslateController` | **Shipped** — walks text nodes, batches translation, replaces in place, restores originals |
| Language picker | Chromium translate | **Shipped** — 19 targets, remembers last choice |
| Auto-translate on foreign pages | `CLOAK_AUTO_TRANSLATE` | **Native spec** — manual trigger today |
| Offline / on-device translation | none | **Native spec** — remote endpoint today |
| Translate selected text / selection popup | Chromium | **Native spec** |

## Extensions

| Feature | Reference evidence | Riven status |
|---|---|---|
| Install ZIP / CRX packages | `CloakExtensionsBridge`, `extension_policy`, `inject_resources` | **Shipped** — manifest parsing, safe extraction, CRX→ZIP offset detection |
| Chrome Web Store install | Chromium Web Store / CWS update service | **Partial** — paste a store link or 32-char ID; fetches the signed CRX from `clients2.google.com/service/update2/crx`, resolves `__MSG_*` names from `_locales`; content scripts + CSS only, no background worker/popup |
| Extensions top-bar button | Chromium extensions menu | **Shipped** — puzzle-circle button with installed-count badge opens the Extensions sheet |
| Content scripts + CSS | Chromium extension pipeline | **Shipped** — Chrome match patterns, `run_at` recorded (all run at idle) |
| Userscripts | — (Quetta-style bonus) | **Shipped** — `.user.js` metadata parsing, match/include, install & inject |
| `chrome.storage` shim | Chromium `chrome.*` | **Shipped** — `storage.local` get/set via page localStorage, Promise + callback |
| `chrome.runtime` / `chrome.i18n` shim | Chromium | **Partial** — `sendMessage` no-op, `getURL`, `getMessage`, `getUILanguage` |
| Extension enable/disable, uninstall | Chromium | **Shipped** |
| MV3 service workers | Chromium | **Native spec** — not executed |
| Declarative Net Request / webRequest | Chromium | **Native spec** |
| Extension action popups / options pages | Chromium | **Native spec** |
| Side panel, background fetch, native messaging | Chromium | **Native spec** |
| CRX signature verification / update checks | `update.quetta.net/extensions`, policy component | **Dropped** for now — no signature trust, install only what the user picks |
| Bundled component extensions | `Quetta Ad Block Component extension`, etc. | **Dropped** — functionality built in instead |

## Media, archives, files

| Feature | Reference evidence | Riven status |
|---|---|---|
| M3U8 / HLS sniffing | `CloakM3u8SnifferEnabled`, `components/m3u8_sniffer` | **Shipped** — passive URL/type detection for HLS, DASH, direct media |
| Media download toolbar | `CLOAK_SHOW_MEDIA_TOOLBAR`, `CLOAK_SHOW_VIDEO_MENU`, FFmpeg bridge | **Partial** — auto-detection surfaces a floating pill above the nav bar when the current page has streams; tap to download/copy/open detected URLs; no in-page toolbar |
| In-app DevTools + remote debugging | Chromium DevTools | **Partial** — per-tab console capture (log/info/warn/error, uncaught errors, rejections), JS eval prompt, Clear; Settings toggles WebView remote debugging for desktop Chrome via `chrome://inspect` |
| HLS/DASH → MP4 remux | `libquettaffmpeg.so` (`FFmpegBridge`) | **Native spec** — no bundled FFmpeg |
| Background video playback | `CLOAK_BACKGROUND_VIDEO_PLAY` | **Native spec** |
| ZIP extraction | `QuettaArchiveBridge`, `components/archive`, `SizeLimitDispatcher` | **Shipped** — safe extraction to `Download/Riven/<archive>/`, caps: 1000 entries, 150 MB/file, 300 MB total, zip-slip blocked |
| RAR / 7z / tar | not evidenced | **Native spec** |
| MOBI → EPUB | `libmobi_jni.so` (`MobiNative`) | **Native spec** |
| EPUB reader | inferred from MOBI converter | **Native spec** |
| PDF viewing | Chromium PDF viewer | **Partial** — delegated to WebView/system handling |

## Services, accounts, extras

| Feature | Reference evidence | Riven status |
|---|---|---|
| Account / sync | `account.quetta.net`, `online-sync.quetta.net`, `components/account`, `brave_sync` | **Dropped** — no accounts, no sync, no cloud |
| Email masking / autofill | `Quetta Email Mask Autofill`, `Quetta Email Rules` | **Native spec** — could be added as a local extension later |
| Built-in mail client | `components/mail` (JMAP), `email_sanitizer` | **Dropped** — out of scope for a browser |
| Remote search suggestions / sites search | `qt.quetta.net/sites_search`, `variations_seed` | **Dropped** — no remote config or search telemetry |
| Favicon proxy | `f.quetta.net/favicon` | **Dropped** — no third-party favicon fetching |
| Crash reporting / analytics | `cloak_crash`, `mixpanel_sdk`, Crashlytics | **Dropped** — no telemetry |
| Firebase / GMS / Play Core | base manifest components | **Dropped** |
| Custom user agent | `Quetta User Agent` | **Partial** — appends `Riven/0.3`; no UA switcher UI |
| Default browser role | Chromium intent filters | **Partial** — handles `VIEW` for http/https, not `http` authentication or `web+` schemes |
| Autofill / passwords | Chromium + GMS | **Native spec** — WebView autofill only |
| Proxy settings | Chromium | **Native spec** |
| Ad-block debug info | `brave://adblock`-style pages | **Partial** — Shields dialog shows rule counts and session blocks |


## 0.4.0 — reference UI + in-app store (implemented)

| Screen | Status | Notes |
|---|---|---|
| Home (dark mountain/starfield, giant wordmark, shortcut grid, tune button, chevron) | Done | `home.html`; 4 wallpapers; shortcuts = bookmarks or defaults |
| Engine selection dropdown (logo/name/domain/check) | Done | Native `showEnginePopup()` from tune button / lead pill on home |
| Bottom-sheet menu (4 tiles, default-browser row, passwords, settings, extras, 5-icon pill) | Done | Native `showMenu()` with rounded sheet + pill |
| Settings full-screen (3 sections, grouped cards) | Done | `riven://settings`; wired to real prefs, block lists, passwords, clear data, default browser, invite |
| Riven Extensions store (grid, search, install) | Done | `riven://store` + `WebStore` live CWS search/detail/CRX install |
| Extension manager (`riven://extensions`) | Done | `extensions.html`: toggle/remove/file install/search; Update shows honest notice (reinstall from store) |
| DevTools full tab (`devtools://`) | Done (subset) | Console live + eval, Elements snapshot, Network timings, Application storage, Security info; Lighthouse/Sources/Performance/Memory placeholders |
| Linux VM engine instead of Android WebView | **Not implemented** | Engine plan documented in `docs/architecture.md#engine-plan--linux-vm`; requires external rootfs/Chromium download pipeline |
| Native `chrome.storage` sync / extension service workers | Not implemented | Extension API shim remains content-script oriented |
