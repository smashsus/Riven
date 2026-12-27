# Riven architecture

Riven is a single-activity Android app built directly on `android.webkit.WebView` with a thin Java feature layer and a few injected page scripts. No third-party libraries, no Gradle plugins, no network services owned by the project.

## Process-wide objects

`RivenApp` (Application) owns one instance of each service:

| Object | Backing store | Role |
|---|---|---|
| `Prefs` | `SharedPreferences("riven_prefs")` | settings + extension enable flags |
| `AdBlocker` | assets `filters.txt`, `SharedPreferences`, files `extra_filters.txt` | filter parsing and matching |
| `ExtensionManager` | `filesDir/extensions/<id>/` | installed extension files + metadata |
| `ArchiveManager` | MediaStore Downloads | ZIP extraction |
| `MediaSniffer` | in-memory (250 items) | detected media URLs, per-page lookup |
| `Downloader` | `filesDir/downloads/` staging + `downloads.json`, MediaStore `Download/Riven/` | 32-chunk downloads + history |
| `HistoryStore` | SQLite `riven.db` | history + bookmarks |

`MainActivity` reads them from `RivenApp.get()`. Two lightweight helpers are owned directly by `MainActivity`: `PasswordStore` (`filesDir/passwords.json` + AndroidKeyStore AES key) and the static `SearchEngines` registry (`Prefs.search_engine` index + `search_engines_custom` JSON).

## Search engines

`SearchEngines` exposes `all(prefs)` = 9 built-ins (Google, DuckDuckGo, Bing, Brave, Startpage, Ecosia, Qwant, Yahoo, Wikipedia) followed by user-defined engines stored as `[{name, template}]` in `Prefs.customSearchEngines()`. Each engine has a URL template containing `%s` (or `{query}`/`%q`). `normalizeTemplate()` prepends `https://` when missing and rejects templates without a query placeholder or with whitespace; duplicate built-in names are suffixed. `normalizeInput(prefs, raw)` passes the selected engine's rendered search URL into `UrlUtils.normalizeInput(raw, searchUrl)`, which still handles scheme-qualified URLs, bare hosts (`https://`, `http://` for localhost/IPs) and everything else as a search. Removing a custom engine adjusts the persisted index so the selection stays valid.

## Password manager

`PasswordStore` keeps a JSON array in `filesDir/passwords.json`: `{id, site, username, pass}` where `pass` is `base64(iv):base64(ciphertext)` from AES-256-GCM. The 256-bit key lives in AndroidKeyStore under alias `riven_passwords_key` and is generated on first save (`KeyGenParameterSpec`, GCM, no padding). `save()` encrypts, assigns a monotonic id and atomically rewrites via a `.tmp` file; `list()` decrypts each entry; `forHost(host)` normalizes sites (strip scheme/path/port/`www.`) and matches exact or parent domains. Because `allowBackup=false` and the key is non-exportable, the vault cannot be copied off-device or restored after reinstall.

Filling is user-initiated from the Passwords sheet: `fillPasswordOnPage()` runs an injected function that locates the first `input[type=password]`, finds the nearest preceding visible text/email/tel input in the same form, sets values through the native `value` setter (so React/Vue controlled inputs notice) and dispatches bubbling `input` and `change` events, then focuses the password field. Nothing is exposed to page JS automatically — a hostile page cannot pull credentials through the bridge.

## Request flow

```
WebView.loadUrl
   │
   ├─ shouldInterceptRequest (IO thread)
   │     ├─ MediaSniffer.observe(url, null, pageUrl)
   │     ├─ detected media → mainHandler.post(updateMediaChip)
   │     ├─ main frame → pass through
   │     └─ AdBlocker.shouldBlock(url, pageUrl, false, accept)
   │            allow rules first → block rules → 204 WebResourceResponse
   │
   ├─ onPageStarted   reset tab.blocked, show progress, update badge + media chip
   ├─ onPageCommitVisible  evaluateJavascript(devtools.js)
   │
   ├─ onPageFinished
   │     ├─ evaluateJavascript(devtools.js) (console hook, idempotent)
   │     ├─ inject translate.js + reader.js (idempotent guards)
   │     ├─ extensionManager.buildInjectionJs(url)      → evaluateJavascript
   │     ├─ adBlocker.cosmeticCss(url) + extension CSS  → one <style id="__riven_css">
   │     ├─ updateShield / updateMediaChip inside the current tab
   │     └─ HistoryStore.addHistory on background thread
   │
   ├─ WebChromeClient: progress, title, file chooser (SAF)
   └─ DownloadListener → downloader.enqueue(url, fileName, mime, UA, cookie, referer)
```

Main-frame navigations are never blocked by the network engine. The WebView's network thread calls `shouldInterceptRequest` off the UI thread; `AdBlocker` guards its indexes with a single lock and counts blocks with an `AtomicInteger`. Tab counters are incremented on the WebView thread and the badge is repainted via the main `Handler`.

## AdBlocker

ABP filter parsing produces two indexes:

- `blockIndex` and `allowIndex`: `Map<token, List<Rule>>`, where `token` is the longest alphanumeric run (≥ 4 chars) in the pattern. Requests first look up the generic bucket (`""`) and then only the token buckets whose token is a substring of the lowercased URL. This keeps typical page loads at tens of rule checks rather than thousands.
- Cosmetic maps: `cosmeticHide` / `cosmeticAllow` keyed by domain, with generic lists for rules without a domain part and `\u0001<domain>` keys storing exclusions (`~example.com##.ad`).

Rule matching order: `types` / `notTypes` bitset, third-party/first-party, page-domain includes/excludes, then compiled regex. Allowed rules win over blocks. Rule syntax:

- `||host^` compiles to `^[a-z][a-z0-9+.-]*://([^/?#]*\.)?host(?:[^A-Za-z0-9_.%-]|$)`.
- `|` anchors start/end, `*` → `.*`, `^` → separator class.
- Options parsed: `third-party`/`3p`/`~third-party`, `domain=a|~b`, `match-case`, `script`, `image`, `stylesheet`/`css`, `xmlhttprequest`/`xhr`, `subdocument`/`frame`, `media`, `font`, `websocket`, `object`, `ping`/`beacon`, `other`, `document`/`doc`, and negations. Others are ignored.
- Resource type is approximated from the `Accept` header, since WebView's API does not expose `resourceType`.

Cosmetic CSS is capped at 60 KB per page; selectors longer than 500 chars and anything containing braces are rejected to prevent injection into the `<style>` block.

Imported lists are stored as `filesDir/extra_filters.txt` (8 MB max) and parsed on every reload; malformed lines are skipped silently. Loading and parsing happen on the calling thread (app start or after import), which is acceptable for the starter list but noticeable with multi-megabyte EasyList imports.

Each source is independently switchable via `Prefs` (`block_builtin`, `block_custom`, `block_imported`, `cosmetic_enabled`) plus the master `adblock_enabled` switch. `reload()` conditionally parses each list and records per-list rule counts (`builtinRules`, `customRules`, `importedRules`) exposed to the *Block lists & toggles* sheet; toggling a list saves the pref and reloads indexes. The counters are live counts of currently loaded rules.

## ExtensionManager

Install paths:

1. `installArchive(byte[])`: strips a CRX header by locating the first `PK\x03\x04`, reads the ZIP into memory with limits (400 files, 8 MB/file, 30 MB total), rejects traversal entries and writes to `filesDir/extensions/<id>/`.
2. `installUserscriptSource(...)`: parses the `==UserScript==` header and treats the script file itself as the content script.
3. `installBundledSample()` / `installBundledUserscript()`: same pipeline from assets.
4. `installFromChromeWebStore(id)`: `extractStoreId` accepts a Chrome Web Store URL or a bare 32-char `[a-p]` ID; downloads the CRX from `https://clients2.google.com/service/update2/crx?response=redirect&prodversion=124.0.0.0&acceptformat=crx2,crx3&x=id%3D<id>%26uc` (40 MB cap, `Accept-Encoding: identity`), then calls `installArchive`. Installed extensions record `defaultLocale`; the display name is resolved by `localize()` from `_locales/<default>/messages.json` when the manifest uses `__MSG_key__`.

Manifest parsing reads `name`, `version`, `description`, `manifest_version` and `content_scripts[].{matches,js,css,run_at}`. Match patterns are compiled to Java regexes: scheme wildcard, `*.domain` subdomain wildcard, port tolerant, glob path.

Injection builds one JS string per page: optional shim (once) then each matching file wrapped in an IIFE with try/catch. The shim provides `chrome.storage.local` (backed by the page's `localStorage` key `__riven_ext_storage__`), `chrome.runtime.sendMessage/getURL/onMessage`, and `chrome.i18n.getMessage/getUILanguage`.

All content scripts currently run at page-finish time regardless of declared `run_at`; `document_start` semantics are not honored yet.

## Translation

Flow: menu → language → `window.__rivenTranslatePage(lang)` → script collects visible text nodes (max 90, 2–1200 chars, skips code/pre/form/editable/non-Latin-only nodes, deduplicates text) → `RivenNative.translate(reqId, lang, textsJson)` → `RivenBridge` spawns a daemon thread, calls `TranslationManager.translate` per unique text against `translate.googleapis.com/translate_a/single`, then posts `window.__rivenTranslateResult(reqId, resultsJson)` back. The page script replaces occurrences in original nodes and saves originals for restore.

The bridge is the only JavaScript interface exposed to web content, and it exposes `translate`, `search` (ignored unless the active tab is the home page), `log` (console capture for DevTools) and `version`. Note that any page can call `RivenNative.translate` to send arbitrary text to the translation endpoint and `log` to add lines to its tab's DevTools buffer; treat the bridge as public, not secret-bearing.

## Downloader

`Downloader` (singleton on `RivenApp`) replaces the system DownloadManager:

- `enqueue(url, fileName, mime, userAgent, cookie, referer)` creates an `Entry` (status queued), saves history to `filesDir/downloads/downloads.json` and starts a worker on a per-entry thread.
- **Probe**: sends `GET` with `Range: bytes=0-0`. `206` → parse total from `Content-Range`, ranged mode; `200` → single-stream mode reusing that response; `416` → empty-range/single fallback.
- **Ranged mode**: splits `[0, total)` into up to `CHUNKS = 32` contiguous ranges across a fixed thread pool; each worker retries up to 3 times with a fresh connection and writes with positional `FileChannel.write(ByteBuffer, position)` into `filesDir/downloads/<id>.part`, guarded by a shared lock for the downloaded-bytes counter. Any chunk failure cancels the others and fails the entry.
- **Single-stream mode**: one connection streams sequentially into the part file; used when Range is unsupported, length is unknown, or the file is tiny (below 2 × 32 KB).
- **Redirects**: `openFollowing` follows up to 8 redirects manually (`setInstanceFollowRedirects(false)`), setting UA/Cookie/Referer/Range on every hop so headers survive cross-host redirects.
- **Publish**: on completion the staged file is inserted into MediaStore `Downloads` with `RELATIVE_PATH=Download/Riven/`, `IS_PENDING=1`, copied, then `IS_PENDING=0` cleared. Failure/cancel deletes the staging file.
- **Cancel / delete**: `cancel(entry)` sets the flag and disconnects every active connection in `entry.active`; `remove(entry)` also deletes the MediaStore row and any staging file.

The Downloads sheet (`showDownloadsDialog`) is a directory browser: it queries MediaStore `Downloads` for `RELATIVE_PATH LIKE 'Download/Riven/%'` and reconstructs folders from the path prefixes, with an Up row and a folder stack. Active transfers are listed above the folder with progress bar, chunk/byte meta and Cancel. A `Downloader.Listener` on `MainActivity` refreshes the chip, sheet rows and directory cache as entries progress; finished downloads show a completion toast.

## DevTools

`WebView.setWebContentsDebuggingEnabled(prefs.devtoolsEnabled())` is applied at startup, on every new WebView and when the Settings toggle changes. `devtools.js` wraps `console.log/info/warn/error/debug`, `window.onerror` and `unhandledrejection`, formatting arguments (Errors use their stack, objects are `JSON.stringify`'d, capped at 2000 chars) and calling `RivenNative.log(level, text)`. `RivenBridge.log` posts to `MainActivity.onConsoleLog`, which appends `[level] msg` to the owning tab's `logs` (max 300 entries) and live-refreshes the DevTools sheet if it is open.

The in-app DevTools sheet shows a status line (remote debugging on/off + how to attach Chrome), a scrollable monospace console, a prompt that `evaluateJavascript`s input in the tab and logs the returned value (`› js` / `← result`), Clear and Close. It is a console/evaluator only; DOM, sources and network inspection require desktop Chrome over `chrome://inspect` with remote debugging enabled.

## ArchiveManager

Streams a `ZipInputStream` into MediaStore `Downloads` with `RELATIVE_PATH=Download/Riven/<archive>/<entry dir>`. Each file is inserted with `IS_PENDING=1`, written, then cleared. Limits: 1,000 entries, 150 MB per file, 300 MB total. Entry names are normalized and any `..` segment rejects the entry. On failure the pending row is deleted. Extraction runs on a background thread from the file picker callback.

Because MediaStore owns the files, Riven needs no `WRITE_EXTERNAL_STORAGE`/`MANAGE_EXTERNAL_STORAGE` permission.

## Reader, sandboxing and page CSS

`reader.js` picks the highest-scoring `article`/`main`/content container (text length + paragraph bonus), clones it, strips chrome (`nav`, `header`, `footer`, `aside`, forms, ads, comments, etc.), absolutizes links, and renders an isolated overlay with sticky toolbar, A-/A+ sizing and Escape support. Injected scripts run in the page's main world (WebView offers no isolated worlds), so a hostile page can observe or tamper with them; this is a known WebView limitation.

## Storage schema

```sql
history(id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL, title TEXT, ts INTEGER NOT NULL)
bookmarks(url TEXT PRIMARY KEY, title TEXT, ts INTEGER NOT NULL)
```

Only `http`/`https` URLs are stored. `Prefs` holds adblock/cosmetic toggles, per-list switches (`block_builtin`, `block_custom`, `block_imported`), search engine index, last translate language, per-extension enable flags, custom filters and the `devtools` toggle.

## Media auto-detection

`MediaSniffer.observe(url, mime, pageUrl)` runs in `shouldInterceptRequest` and records candidates (HLS `.m3u8`, DASH `.mpd`, direct video/audio, playlist lookalikes) tagged with the page URL. `countForPage(pageUrl)` returns matching items by URL or same host. `MainActivity.updateMediaChip()` shows the floating `media_chip` above the nav bar when the current tab's page has at least one item; it is refreshed on tab select, page start/finish, each detected media request and on Clear. Tapping the chip opens the detected media list (download / copy URL / open), so there is no permanent "media sniffer" feature card; the Menu still exposes *Detected media* as an explicit entry.

## Tabs and incognito

Each `Tab` owns a `WebView`, URL/title/host, per-page block count, console buffer and an `incognito` flag. `createTab(url, select, incognito)` builds the WebView through `configureWebView(web, incognito)`:

- Normal tabs: shared CookieManager, DOM storage and database, disk cache, form data saving.
- Incognito tabs: `setSaveFormData(false)`, `LOAD_NO_CACHE`, database disabled, dark background; `onPageFinished` skips `HistoryStore.addHistory`. Selecting a tab calls `applyTabChrome()`, which switches the URL pill between `bg_glass_pill` and `bg_pill_dark` (white text/icon/hint, "Search privately or enter URL"). The Tabs preview rail marks private cards and adds a private-tab placeholder card; the tab label appends "· N private".

WebView has a single process-wide cookie jar and web-storage pool, so private tabs cannot be isolated at the network layer. `closeTab` detects when the last incognito tab closes and calls `clearPrivateData()`: it snapshots cookies of open regular tabs, calls `CookieManager.removeAllCookies`, restores those cookies, deletes all WebStorage data, clears WebViewDatabase form/auth data and clears disk caches. This is an approximation (regular tabs' localStorage is wiped and cookies for non-open sites are lost) and is documented as a WebView limitation.

## Window chrome, full-bleed page and fullscreen

The layout follows Chromium/Firefox Android: `browser_container` has no margins, radius, clip or elevation — the WebView fills the full width between the top toolbar and the floating nav pill, edge to edge. Normal mode sets status/navigation bar colours to `page` and uses `fitsSystemWindows=true` on the root. `toggleImmersive()` (Menu → Fullscreen) hides `top_bar`, `nav_bar`, progress and overlay pills (GONE, so the WebView expands into the freed space), sets `rootLayout.setFitsSystemWindows(false)` and applies `IMMERSIVE_STICKY | FULLSCREEN | HIDE_NAVIGATION | LAYOUT_*`; Back exits immersive first. `RivenChrome.onShowCustomView/onHideCustomView` attach the HTML5 fullscreen video view over the root layout and reuse `updateChromeMode()` (driven by `immersive || fullscreenView != null`). `onWindowFocusChanged` re-applies the immersive flags.

## UI

A single `activity_main.xml` in the Liquid Glass style (see `docs/design.md`): a `FrameLayout` root holding a vertical `LinearLayout` (compact top toolbar with circular shields button, glass URL pill, circular new-tab (+) and extensions (puzzle) buttons with an installed-count badge; 2 dp progress bar; full-bleed white `browser_container` with weight 1; floating 58 dp glass nav pill with Back, Forward, Home, Tabs, Menu), plus two overlay pills above the nav bar: `download_chip` and `media_chip` (both hidden by default). Home is the only nav item that receives the selected pill; Back/Forward dim when unavailable; the Tabs label shows the tab count when > 1.

The top-bar **+** calls `createTab(null, true)`; the **puzzle** calls `showExtensionsDialog()`. The Tabs button opens the thumbnail preview rail (`captureTabPreview` scales `WebView.capturePicture()` onto a white bitmap). The Extensions sheet's *Add extension* leads to Chrome Web Store install, file import or bundled samples.

All feature menus use `GlassDialog.Builder` instead of `AlertDialog`: a rounded translucent panel with a bold title, optional message/custom view, scrollable rows and pill actions. The builder implements only the methods Riven calls (`setTitle`, `setMessage`, `setItems`, `setSingleChoiceItems`, `setView`, `setPositive/Negative/NeutralButton`, `show`), so MainActivity code stays almost identical to the framework dialog version. Three-action dialogs stack their buttons; one or two actions sit in a row.

The home page is a minimal static HTML start page — ambient backdrop, "New tab" eyebrow, oversized Riven wordmark and one glass search pill. Its only JS is the pill submit handler, which calls `RivenNative.search(query)`:

- `search(query)` → routes through the omnibox normaliser and chosen search engine, only from the home page.
- `translate(reqId, lang, textsJson)` → the existing translation bridge.
- `log(level, message)` → tab console buffer for DevTools.

The old dashboard `open(action)` and `stats()` bridge methods were removed along with the dashboard content; navigation and tools live in native chrome instead.

## Build

`scripts/build.sh` performs the classic four steps: `aapt2 compile/link` with generated `R.java`, `javac` against `android.jar`, `d8` to dex, then package + `zipalign` + `apksigner`. There is no dependency resolution and no resource shrinking, so builds are fast and reproducible on any machine with SDK build-tools.


## Internal pages, bridge and DevTools (0.4.0)

Riven bundles five asset pages under `assets/riven/`: `home.html`, `settings.html`, `extensions.html`, `store.html` and `devtools.html`. Pseudo-URLs are resolved in `MainActivity.resolveUrl()`: `riven://home`, `riven://settings`, `riven://extensions`, `riven://store` (with optional `?q=`), and any `devtools://...` URL map to those assets. `shouldOverrideUrlLoading()` intercepts the pseudo-schemes for links, and `navigateFromOmnibox()` accepts them directly. `isFullPage()` hides the floating address pill for settings/store/devtools; Home tints the root, status bar and navigation bar `#030814`.

`RivenBridge` exposes `pageData(page)` and `pageAction(action, arg)` in addition to translate/search/log/version. The bridge methods run on a WebView background thread; `pageData` hops to the UI thread with a `CountDownLatch` (2 s cap) because both trust checks and data reads touch WebView/UI state. **Security:** every data/action call is rejected unless `web.getUrl()` starts with `file:///android_asset/riven/` at the moment of the call. A web page that somehow reaches the bridge only gets `translate`, `log`, `search` and `version`.

- `homeData()`: wallpaper, shortcut visibility, selected engine, up to 8 bookmarks as shortcuts.
- `settingsData()`: engine list + index, every `Prefs` toggle, rule/cosmetic counts, extension/password/bookmark/history counts, imported-list state.
- `extensionsData()`: `ExtensionManager.describe()` per extension (id, name, version, description, enabled, script count, manifest version, userscript flag).
- `devtoolsData()`: target URL/title/host/incognito/blocked count and the target tab's console ring buffer.

Actions cover opening URLs/internal pages, back/home/search, engine popup/selection, `setting=key=value` (reloads the shield engine where needed), clear data, passwords, block lists, custom/imported filters, store search/detail/install, extension toggle/remove/file install, DevTools eval/query/console/elements/network/application/info/show-target, share, tabs, find, about, downloads, translate, reader, toast, fullscreen, default-browser settings and invite.

### WebStore

`WebStore` is dependency-free (`HttpURLConnection` + regex). Requests use a desktop Chrome 124 UA with `?hl=en`; the store redirects mobile UAs to `/unsupported`. Search goes to `/search/<query>?hl=en`; browse to `/category/extensions?hl=en`. Parsing splits on `data-item-id="<32-char [a-p] id>"` and reads within each card: `href="./detail/<slug>/<id>"`, name from `<h2>` or `<p class="GzKZcb" title=...>`, icon `<img>` carrying class `kWgbMe`/`JfY1vd` (the `src` precedes the class on the same tag), publisher and rating spans. Detail pages fill description/og:image; installs reuse `ExtensionManager.installFromChromeWebStore(id)` (clients2 update2 CRX endpoint, CRX3→ZIP, manifest parsing, content-script injection). Network calls for search/detail/install run on daemon threads and return via `window.__rivenStoreResult / __rivenStoreDetail / __rivenStoreInstalled`.

### DevTools page

`openDevtoolsFor(target)` creates a new tab, registers `devtoolsTargets.put(devtoolsWeb, targetWeb)` before loading `devtools.html`, and selects it. The page polls `pageData('devtools')` every 900 ms for live logs/status; `devtoolsQuery(kind)` and `devtoolsEval(code)` call `evaluateJavascript` on the target WebView and relay results back through `window.__rivenDevtoolsData(kind, payload)`. Elements returns a 30 KB DOM snapshot, Network returns `performance.getEntriesByType('resource')`, Application returns URL/title/cookie/storage keys, Console captures `devtools.js` output plus evaluated results. Lighthouse, Sources, Performance and Memory tabs are explanatory placeholders pointing at desktop `chrome://inspect` where a full front-end is required. The legacy native DevTools dialog code remains for compatibility but the menu now opens the page.

## Engine plan — Linux VM

Riven 0.4.0 still uses Android's system WebView for rendering. The requested “Linux VM instead of Android Runtime” engine is **not implemented and not faked**:

- Shipping a working Linux VM browser requires a userland (Debian/Ubuntu rootfs, ~200–400 MB unpacked), a PRoot/proot-distro-style loader or a real hypervisor (Android 13+ `pKVM`/AVF is not available on minSdk 29 devices), plus a Chromium build for the guest architecture (another ~150–300 MB) and an X/Wayland/VNC or headless-surface forwarding path into the Android view. None of these fit the current ~1 MB Gradle-free APK with no third-party dependencies.
- A Termux-hosted proot rootfs on a developer device is not reachable from an ordinary app sandbox: Riven cannot read another app's private `files/usr` tree, and `proot` needs a bundled executable plus an extracted rootfs in Riven's own data dir.
- Feasible staged path if this becomes the priority:
  1. **Engine abstraction**: route `Tab` rendering behind an `Engine` interface with the current WebView implementation; add a second local endpoint (loopback HTTP/WebSocket) for a companion runtime.
  2. **Companion runtime**: package a small bootstrap that downloads a pinned rootfs + Chromium tarball on first run (with hash/signature checks), unpacks into `filesDir/engine/`, and starts `proot` via a bundled native executable or an imported Termux binary. The APK stays small; first-run download is large and x86/ARM64 specific.
  3. **Display bridge**: Chromium headless with CDP; forward screencast frames and input events over the loopback endpoint into an Android Surface/Canvas view, or run a local noVNC-style client in the existing WebView as an interim.
  4. **Security**: the Linux engine runs as the app UID either way; keep the same Shields/extension hooks by injecting via CDP, and never expose the loopback endpoint beyond 127.0.0.1.

Until step 1–3 exist, `docs/architecture.md` and the README state plainly that the engine is Android WebView.
