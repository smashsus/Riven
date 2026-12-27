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
| `MediaSniffer` | in-memory (250 items) | detected media URLs |
| `HistoryStore` | SQLite `riven.db` | history + bookmarks |

`MainActivity` reads them from `RivenApp.get()`.

## Request flow

```
WebView.loadUrl
   │
   ├─ shouldInterceptRequest (IO thread)
   │     ├─ MediaSniffer.observe(url, null, pageUrl)
   │     ├─ main frame → pass through
   │     └─ AdBlocker.shouldBlock(url, pageUrl, false, accept)
   │            allow rules first → block rules → 204 WebResourceResponse
   │
   ├─ onPageStarted   reset tab.blocked, show progress, update badge
   │
   ├─ onPageFinished
   │     ├─ inject translate.js + reader.js (idempotent guards)
   │     ├─ extensionManager.buildInjectionJs(url)      → evaluateJavascript
   │     ├─ adBlocker.cosmeticCss(url) + extension CSS  → one <style id="__riven_css">
   │     └─ HistoryStore.addHistory on background thread
   │
   └─ WebChromeClient: progress, title, file chooser (SAF)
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

## ExtensionManager

Install paths:

1. `installArchive(byte[])`: strips a CRX header by locating the first `PK\x03\x04`, reads the ZIP into memory with limits (200 files, 4 MB/file, 15 MB total), rejects traversal entries and writes to `filesDir/extensions/<id>/`.
2. `installUserscriptSource(...)`: parses the `==UserScript==` header and treats the script file itself as the content script.
3. `installBundledSample()` / `installBundledUserscript()`: same pipeline from assets.

Manifest parsing reads `name`, `version`, `description`, `manifest_version` and `content_scripts[].{matches,js,css,run_at}`. Match patterns are compiled to Java regexes: scheme wildcard, `*.domain` subdomain wildcard, port tolerant, glob path.

Injection builds one JS string per page: optional shim (once) then each matching file wrapped in an IIFE with try/catch. The shim provides `chrome.storage.local` (backed by the page's `localStorage` key `__riven_ext_storage__`), `chrome.runtime.sendMessage/getURL/onMessage`, and `chrome.i18n.getMessage/getUILanguage`.

All content scripts currently run at page-finish time regardless of declared `run_at`; `document_start` semantics are not honored yet.

## Translation

Flow: menu → language → `window.__rivenTranslatePage(lang)` → script collects visible text nodes (max 90, 2–1200 chars, skips code/pre/form/editable/non-Latin-only nodes, deduplicates text) → `RivenNative.translate(reqId, lang, textsJson)` → `RivenBridge` spawns a daemon thread, calls `TranslationManager.translate` per unique text against `translate.googleapis.com/translate_a/single`, then posts `window.__rivenTranslateResult(reqId, resultsJson)` back. The page script replaces occurrences in original nodes and saves originals for restore.

The bridge is the only JavaScript interface exposed to web content, and it exposes only `translate` and `version`. Note that any page can call `RivenNative.translate` to send arbitrary text to the translation endpoint; treat it as a network oracle, not a secret-bearing API.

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

Only `http`/`https` URLs are stored. `Prefs` holds adblock/cosmetic toggles, search engine index, last translate language, per-extension enable flags and custom filters.

## UI

A single `activity_main.xml` in the Liquid Glass style (see `docs/design.md`): root ambient backdrop, floating header with a circular shields button and a glass URL pill, thin progress bar, the WebView inside a rounded white pane, and a floating 70 dp glass nav pill with five icon+label items (Back, Forward, Home, Tabs, Menu). Home is the only nav item that receives the selected pill; Back/Forward dim when unavailable.

All feature menus use `GlassDialog.Builder` instead of `AlertDialog`: a rounded translucent panel with a bold title, optional message/custom view, scrollable rows and pill actions. The builder implements only the methods Riven calls (`setTitle`, `setMessage`, `setItems`, `setSingleChoiceItems`, `setView`, `setPositive/Negative/NeutralButton`, `show`), so MainActivity code stays almost identical to the framework dialog version. Three-action dialogs stack their buttons; one or two actions sit in a row.

The home page is a static HTML dashboard with a tiny JS layer talking to `RivenNative`:

- `stats()` → JSON `{blocked, rules, cosmetic, extensions, shields, version}` rendered into the stats strip and Shields card subtitle.
- `open(action)` → opens a native sheet, but only while the current tab is the home page.
- `search(query)` → routes through the omnibox normaliser and chosen search engine, only from the home page.
- `translate(reqId, lang, textsJson)` → the existing translation bridge.

Because WebView has no isolated worlds, injected scripts still share the page's main world. `open`/`search` are gated on the active tab being home; `stats` is read-only and safe for any page to call.

## Build

`scripts/build.sh` performs the classic four steps: `aapt2 compile/link` with generated `R.java`, `javac` against `android.jar`, `d8` to dex, then package + `zipalign` + `apksigner`. There is no dependency resolution and no resource shrinking, so builds are fast and reproducible on any machine with SDK build-tools.
