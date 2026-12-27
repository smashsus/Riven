# Reverse-engineering notes

This document records how the reference APK was analyzed and which findings shaped Riven. It is descriptive research: no reference code, resources, native libraries or endpoints are copied into this repository.

## Sample

| Property | Value |
|---|---|
| File | `Quetta 2.2.2.apk` (read-only reference, not redistributed) |
| Size | 238 MB |
| SHA-256 | `e06bc39f262d0ade2b65cc4c75d3267e557de85783b2f1f37fdb7fb3a3c621e7` |
| Package | `net.quetta.browser` |
| Version | `2.2.2` (code `1560095`) |
| SDK | min 29, target 37 |
| ABI | `arm64-v8a` only |
| Application class | `org.chromium.chrome.browser.base.SplitChromeApplication` |

### Splits are missing

The APK's manifest declares `requiredSplitTypes="chrome__module,on_demand__module"` but contains none of the split APKs. It is a **base split only**:

- No launcher activity, no browser UI activities, no Quetta-specific Java classes.
- `classes.dex` is 4.9 MB / 7,646 classes, almost entirely Chromium base + Google Mobile Services glue.
- The Java feature code (`Cloak*`, `Quetta*` bridges, archive/extension/mail glue) lives in the missing `chrome__module`/`on_demand__module` dex files.
- What *is* present and highly informative: `libchrome.so` (206 MB), `libquettaffmpeg.so`, `libmobi_jni.so`, all resources and assets.

Consequence: full decompilation of the feature layer was not possible from this sample. Feature discovery relied on native strings, JNI exports, component path strings, resource names and the manifest.

## Tooling

- `aapt2 dump` / `apktool 3.0.3` for the manifest and resource table.
- `jadx 1.5.1` for `classes.dex` (~38 MB of sources, 10 recoverable errors; confirms absence of feature classes).
- `strings` over `libchrome.so`, `libmobi_jni.so`, `libquettaffmpeg.so` and dex files, followed by targeted grepping.
- No dynamic execution of the reference APK; no device or emulator was used.

## Packaging and components

- 40 sandboxed + 10 privileged Chromium process services.
- Providers: `ChromeFileProvider`, `DownloadFileProvider`, `PdfContentProvider`, `ChromeBrowserProvider`, etc.
- Firebase, GMS and Play Core components are wired into the base.
- Permissions requested: internet, network state, location, camera, microphone, notifications, `QUERY_ALL_PACKAGES`, NFC, Bluetooth, `REQUEST_INSTALL_PACKAGES`, credentials, and more.
- Assets are stock Chromium (`chrome_100_percent.pak`, `icudtl.dat`, `resources.pak`, V8 snapshots, `webapk8.dex`, privacy-sandbox attestations). No custom Quetta web assets.
- `resources.arsc` contains ~4,892 resource entries; most string keys were renamed/obfuscated in the sample and the visible strings are Chromium policy text. Feature names come from native code, not resources.

## Lineage

Three layers, in order:

1. **Chromium for Android** — base application, process model, components, pak assets.
2. **Brave** — adblock/shields stack and several component updaters. Direct evidence in `libchrome.so`: `brave_shields`, `brave_sync`, `cosmetic_filters`, `body_sniffer`, `de_amp`, `debounce`, `webcompat_exceptions`, `ad_block_service`, `inject_resources`, `speedreader`.
3. **Cloak (SafeBrowser)** — the rebrand layer. Source paths embedded in `libchrome.so` start with `../../cloak/…` (117 unique paths), and Java package references use `com.safebrowser.cloak.*` / `org.chromium.cloak.*`. "Cloak" appears in feature flags, prefs and class names; "Quetta" is the store-facing brand.

### Cloak component paths found in `libchrome.so`

| Path prefix | Count | Guessed role |
|---|---|---|
| `cloak/components/brave_shields` | 20 | adblock, subscriptions, cosmetic filters, scriptlets |
| `cloak/components/zxing_cpp` | 14 | QR/barcode scanning |
| `cloak/chromium/components` | 12 | vendored Chromium components |
| `cloak/components/mail` | 10 | built-in JMAP mail client |
| `cloak/chromium/chrome` | 7 | browser-layer hooks |
| `cloak/browser/markdown` | 4 | markdown viewer |
| `cloak/components/mixpanel_sdk` | 3 | analytics (Mixpanel) |
| `cloak/components/url_sanitizer`, `email_sanitizer`, `inject_resources`, `extension_policy`, `content_settings`, `cloak_crash`, `archive`, `account`, `m3u8_sniffer` | 1–2 each | supporting services |

Other components present in native strings: `components/extension_policy`, `components/mail`, `components/email_sanitizer`, `components/inject_resources`, `components/debounce`, `components/cosmetic_filters`, `components/body_sniffer`, `components/zxing_cpp`, `components/m3u8_sniffer`, `components/archive`, `components/account`, `components/sync`, `components/offline_pages`, `components/https_upgrade_exceptions`, `components/webcompat`, `components/profile_http_client`.

## Custom native bridges

### Archive: `libchrome.so`

```
JNI_QuettaArchiveBridge_Process
  (Lcom/safebrowser/cloak/archive/QuettaArchiveBridge$EntryVisitor;JLjava/lang/String;ZJZJJZJ)I
  (Lcom/safebrowser/cloak/archive/QuettaArchiveBridge$EntryVisitor;JJLjava/lang/String;)I
  (Lcom/safebrowser/cloak/archive/QuettaArchiveBridge$ProgressObserver;JJLjava/lang/String;)V
  (Lcom/safebrowser/cloak/archive/QuettaArchiveBridge$ResultObserver;JJJ)V
  (Lcom/safebrowser/cloak/archive/QuettaArchiveBridge$ResultObserver;Ljava/lang/String;I)Z
  (Lcom/safebrowser/cloak/archive/QuettaArchiveBridge$SizeLimitDispatcher;Ljava/lang/String;IJJJJJJLorg/chromium/base/Callback;)V
```

A streaming archive processor backed by `components/archive`, with entry callbacks, progress/result observers and a size-limit dispatcher. Riven reimplements the concept in Java (`ArchiveManager`) with equivalent safeguards.

### FFmpeg: `libquettaffmpeg.so`

```
Java_net_quetta_ffmpeg_FFmpegBridge_nativeCancel
Java_net_quetta_ffmpeg_FFmpegBridge_nativeExecute
Java_net_quetta_ffmpeg_FFmpegBridge_nativeExecuteForResult
Java_net_quetta_ffmpeg_FFmpegBridge_nativeVersion
```

A full FFmpeg binary exposed to Java via JNI. Likely used for HLS/DASH remuxing and media conversion. Not reproduced in Riven 0.1.0.

### MOBI: `libmobi_jni.so`

```
Java_net_quetta_browser_reader_importer_MobiNative_nativeConvertToEpub
```

Converts MOBI/AZW ebooks to EPUB for the in-app reader importer. Not reproduced in Riven 0.1.0.

### Other JNI hooks in `libchrome.so`

- `com.safebrowser.cloak.account.AccountManagerBridge`
- `com.safebrowser.cloak.glide.ChromiumImageDecoder`
- `com.safebrowser.cloak.archive.QuettaArchiveBridge` (above)
- `QuettaM3u8SnifferEnabled` — feature flag for the passive M3U8 sniffer in `components/m3u8_sniffer` (`core/passive_interceptor.cc`).

## Feature flags and prefs

Strings embedded in `libchrome.so` expose the shape of the Cloak feature set:

- **Reader / content**: `CLOAK_AUTO_READER`, `CloakAutoReader`, `CloakMarkdownViewer`, `cloak.markdown_reader.fit_width`, `cloak.markdown_reader.font_size_percent`.
- **Translation**: `CLOAK_AUTO_TRANSLATE`, `CloakAutoTranslate`, `CloakTranslateController`.
- **Extensions**: `CloakExtensionsBridge`, `CloakExtensionSidePanelContents`, "Quetta Extension Policy", "Quetta Inject Resources Updater".
- **Media**: `CLOAK_BACKGROUND_VIDEO_PLAY`, `CLOAK_SHOW_MEDIA_TOOLBAR`, `CLOAK_SHOW_VIDEO_MENU`, `CloakM3u8SnifferEnabled`.
- **Shields**: `CloakShieldsSettings`, Brave ad-block service + subscriptions + custom filters.
- **Anti-fingerprinting**: `CloakFarblingLevel`, `CloakScrubWebGPUAdapterInfo`, `CloakRoundTimeStamps`, `CloakSessionCache`, `CloakBlockScreenFingerprinting`.
- **Storage hygiene**: `CloakEphemeralStorage…`, `CloakForgetFirstPartyStorage…`, `CloakCleanupSessionCookiesOnSessionRestore`.
- **Misc**: `CLOAK_OPENAPP`, `CloakDebounce`, `CloakLongScreenshots…`, `CloakDownloadController`, "Quetta User Agent", "Quetta Local Data Files Updater".

Other component names: "Quetta Shields", "Quetta Ad Block Component extension", "Quetta Email Mask Autofill", "Quetta Email Rules", "Quetta Sync", "Quetta Email" (JMAP), "Quetta Extension Policy".

## Network endpoints

All recovered from `libchrome.so` strings. Riven calls **none** of them.

| Endpoint | Likely purpose |
|---|---|
| `https://qt.quetta.net/sites_search` | remote sites/search suggestions |
| `https://qt.quetta.net/variations_seed` | remote feature flags |
| `https://f.quetta.net/favicon?url=` | favicon proxy |
| `https://f.quetta.net/extension_icon?id=` | extension icon proxy |
| `https://update.quetta.net/extensions` | extension component updates |
| `https://update.quetta.net/v2/items/%s:fetchItemSnippet` | extension store snippets |
| `https://online-sync.quetta.net/v2/` | sync |
| `https://test-sync.quetta.net/v2/` | sync staging |
| `https://account.quetta.net/account/` | account service |
| `https://account.quetta.net/mailboxes` | mail mailboxes |
| `https://support.quetta.net/en/articles/8831769-how-to-manage-cookies-in-quetta` | help link |
| `014cf46b15656d012d470c88c8b6749c@cr.quetta.net/2` | crash-reporting DSN |
| `mx.quetta.email`, `quetta.email`, `quetta-browser` (Firebase), `quetta-extension` | mail/Firebase identifiers |
| Header `X-Quetta-Header: android/Quetta/<version>` | service auth/version header |
| Domains `com.quetta.net`, `quetta.invalid`, `quetta.net` | allowlist/WebView internals |

The base dex also references `com.safebrowser.cloak.downloads` as a broadcast action in `PlatformUtil` and endpoint usages scattered in a few obfuscated classes, consistent with the feature Java living in the missing splits.

## Reading of the architecture

- **Engine**: Chromium content layer with Brave's ad-block engine and Cloak's C++ patches compiled into the monolith `libchrome.so`.
- **UI**: Java `Cloak*` activities/fragments in the missing `chrome__module` split, communicating with native via JNI bridges.
- **Extensions**: Brave/Chromium extension system (`extension_policy`, `inject_resources`) plus a side-panel host, with update checks against `update.quetta.net`.
- **Media**: passive M3U8 sniffing in the network stack; FFmpeg JNI for downloads/conversion; media toolbar flags.
- **Reading**: reader mode + speedreader + markdown viewer + MOBI importer.
- **Services**: account/sync/mail/crash/analytics are first-party hosted services; Mixpanel SDK is embedded in native.

## Privacy observations

The reference includes several things Riven deliberately does **not**:

- Mixpanel SDK, Crashlytics-style DSN, remote variations seed and remote sites search.
- Firebase/GMS/Play Core in the base manifest.
- Account, sync and mail endpoints tied to vendor domains.
- Broad permissions (`QUERY_ALL_PACKAGES`, location, contacts-adjacent credentials, install packages, NFC/Bluetooth) that a WebView browser does not need.

## Clean-room boundary

Riven was written from the feature inventory above and public web standards (ABP filter syntax, Chrome extension match patterns, WebView APIs). No proprietary code, decompiled source, native binaries, icons, resources or Quetta endpoints were copied. The product is named **Riven** throughout, uses package `com.riven.browser`, and has no affiliation with the reference vendor.
