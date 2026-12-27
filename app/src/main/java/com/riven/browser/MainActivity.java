package com.riven.browser;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MainActivity extends Activity {
    private static final int REQ_IMPORT_EXTENSION = 1001;
    private static final int REQ_EXTRACT_ZIP = 1002;
    private static final int REQ_FILE_CHOOSER = 1003;

    private static final String[] LANG_CODES = {"hi", "en", "es", "fr", "de", "ar", "zh", "ja", "ko", "ru", "pt", "id", "bn", "ta", "te", "mr", "ur", "tr", "it"};
    private static final String[] LANG_NAMES = {"Hindi", "English", "Spanish", "French", "German", "Arabic", "Chinese", "Japanese", "Korean", "Russian", "Portuguese", "Indonesian", "Bengali", "Tamil", "Telugu", "Marathi", "Urdu", "Turkish", "Italian"};

    private final class Tab {
        final WebView web;
        String url = UrlUtils.HOME_URL;
        String title = "New tab";
        String host = "";
        int blocked = 0;

        Tab(WebView web) {
            this.web = web;
        }
    }

    private Prefs prefs;
    private AdBlocker adBlocker;
    private ExtensionManager extensionManager;
    private ArchiveManager archiveManager;
    private MediaSniffer mediaSniffer;
    private HistoryStore historyStore;

    private EditText urlBar;
    private ProgressBar progress;
    private ImageView shieldIcon;
    private TextView shieldBadge;
    private FrameLayout container;

    private final List<Tab> tabs = new ArrayList<>();
    private final Map<WebView, Tab> tabByWeb = new ConcurrentHashMap<>();
    private Tab current;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ValueCallback<Uri[]> pendingFileCallback;
    private String cachedTranslateJs;
    private String cachedReaderJs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        RivenApp app = RivenApp.get();
        prefs = app.prefs();
        adBlocker = app.adBlocker();
        extensionManager = app.extensionManager();
        archiveManager = app.archiveManager();
        mediaSniffer = app.mediaSniffer();
        historyStore = app.historyStore();

        setContentView(R.layout.activity_main);
        urlBar = findViewById(R.id.url_bar);
        progress = findViewById(R.id.progress);
        shieldIcon = findViewById(R.id.shield_icon);
        shieldBadge = findViewById(R.id.shield_badge);
        container = findViewById(R.id.browser_container);

        urlBar.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_SEARCH) {
                navigateFromOmnibox(urlBar.getText().toString());
                urlBar.clearFocus();
                return true;
            }
            return false;
        });

        findViewById(R.id.btn_back).setOnClickListener(v -> {
            if (current != null && current.web.canGoBack()) current.web.goBack();
        });
        findViewById(R.id.btn_forward).setOnClickListener(v -> {
            if (current != null && current.web.canGoForward()) current.web.goForward();
        });
        findViewById(R.id.btn_home).setOnClickListener(v -> loadHome(current));
        findViewById(R.id.btn_tabs).setOnClickListener(v -> showTabsDialog());
        findViewById(R.id.btn_menu).setOnClickListener(v -> {
            updateNavState();
            showMenu();
        });
        findViewById(R.id.shield_button).setOnClickListener(v -> showShieldsDialog());

        createTab(null, true);
        handleIntent(getIntent());
        updateShield();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        Uri data = intent.getData();
        if (Intent.ACTION_VIEW.equals(action) && data != null) {
            openUrlInCurrent(data.toString());
        }
    }

    // ---------------------------------------------------------------- tabs

    private Tab createTab(String url, boolean select) {
        WebView web = new WebView(this);
        configureWebView(web);
        Tab tab = new Tab(web);
        tabByWeb.put(web, tab);
        container.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.setVisibility(View.GONE);
        tabs.add(tab);
        if (url == null || url.isEmpty()) tab.url = UrlUtils.HOME_URL;
        else tab.url = url;
        web.loadUrl(tab.url);
        if (select || current == null) selectTab(tab);
        return tab;
    }

    private void selectTab(Tab tab) {
        if (tab == null) return;
        if (current != null && current != tab) current.web.setVisibility(View.GONE);
        current = tab;
        tab.web.setVisibility(View.VISIBLE);
        boolean home = isHome(tab.url);
        urlBar.setText(home ? "" : tab.url);
        progress.setVisibility(tab.web.getProgress() < 100 ? View.VISIBLE : View.GONE);
        progress.setProgress(tab.web.getProgress());
        updateShield();
        updateNavState();
    }

    private void updateNavState() {
        boolean home = current != null && isHome(current.url);
        View homeBtn = findViewById(R.id.btn_home);
        if (homeBtn != null) homeBtn.setSelected(home);
        View tabsBtn = findViewById(R.id.btn_tabs);
        if (tabsBtn != null) tabsBtn.setSelected(false);
        boolean canBack = current != null && current.web.canGoBack();
        boolean canForward = current != null && current.web.canGoForward();
        View back = findViewById(R.id.btn_back);
        if (back != null) back.setAlpha(canBack ? 1f : 0.38f);
        View forward = findViewById(R.id.btn_forward);
        if (forward != null) forward.setAlpha(canForward ? 1f : 0.38f);
    }

    private void closeTab(Tab tab) {
        int idx = tabs.indexOf(tab);
        if (idx < 0) return;
        boolean wasCurrent = tab == current;
        tabs.remove(idx);
        tabByWeb.remove(tab.web);
        container.removeView(tab.web);
        tab.web.destroy();
        if (tabs.isEmpty()) {
            current = null;
            createTab(null, true);
        } else if (wasCurrent) {
            selectTab(tabs.get(Math.min(idx, tabs.size() - 1)));
        }
    }

    private boolean isHome(String url) {
        return url == null || url.startsWith("file:///android_asset/");
    }

    private void loadHome(Tab tab) {
        if (tab == null) return;
        tab.url = UrlUtils.HOME_URL;
        tab.web.loadUrl(UrlUtils.HOME_URL);
    }

    private void openUrlInCurrent(String url) {
        if (current == null) {
            createTab(url, true);
        } else {
            current.web.loadUrl(url);
        }
    }

    private void navigateFromOmnibox(String raw) {
        String url = UrlUtils.normalizeInput(raw, prefs.searchEngine());
        openUrlInCurrent(url);
    }

    private Tab tabFor(WebView view) {
        return tabByWeb.get(view);
    }

    private void updateTabCountLabel() {
        // The TABS button label is static; count is shown in the tab switcher dialog title.
    }

    // ------------------------------------------------------------ webview

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView web) {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(s.getUserAgentString() + " Riven/0.1");
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setBackgroundColor(Color.WHITE);
        web.addJavascriptInterface(new RivenBridge(web, this), "RivenNative");
        web.setWebViewClient(new RivenClient());
        web.setWebChromeClient(new RivenChrome());
        web.setFindListener((activeMatchOrdinal, numberOfMatches, isDoneCounting) -> {
            if (isDoneCounting) {
                toast(numberOfMatches > 0
                        ? "Match " + (activeMatchOrdinal + 1) + " of " + numberOfMatches
                        : "No matches found");
            }
        });
        web.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) ->
                handleDownload(url, userAgent, contentDisposition, mimetype, contentLength));
    }

    private final class RivenClient extends WebViewClient {
        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
            Tab tab = tabFor(view);
            if (tab == null || url == null) return;
            tab.url = url;
            tab.host = UrlUtils.host(url);
            tab.blocked = 0;
            if (tab == current) {
                urlBar.setText(isHome(url) ? "" : url);
                progress.setProgress(0);
                progress.setVisibility(View.VISIBLE);
                updateShield();
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            Tab tab = tabFor(view);
            if (tab == null || url == null) return;
            tab.url = url;
            tab.host = UrlUtils.host(url);
            if (tab == current) {
                progress.setVisibility(View.GONE);
                if (!isHome(url) && !urlBar.hasFocus()) urlBar.setText(url);
                updateShield();
                updateNavState();
            }
            if (UrlUtils.isHttp(url)) {
                injectPageFeatures(tab, url);
                if (tab.title == null || tab.title.isEmpty() || tab.title.equals("New tab")) {
                    tab.title = UrlUtils.host(url);
                }
                final String pageUrl = url;
                final String pageTitle = tab.title;
                new Thread(() -> historyStore.addHistory(pageUrl, pageTitle), "riven-history").start();
            }
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            try {
                Uri uri = request.getUrl();
                if (uri == null) return null;
                String url = uri.toString();
                Tab tab = tabFor(view);
                String pageUrl = tab != null ? tab.url : url;
                if (request.isForMainFrame()) {
                    mediaSniffer.observe(url, null, pageUrl);
                    return null;
                }
                mediaSniffer.observe(url, null, pageUrl);
                String accept = null;
                Map<String, String> headers = request.getRequestHeaders();
                if (headers != null) accept = headers.get("Accept");
                final Tab tabRef = tab;
                if (adBlocker.shouldBlock(url, pageUrl, false, accept)) {
                    if (tabRef != null) {
                        tabRef.blocked++;
                        mainHandler.post(() -> {
                            if (tabRef == current) updateShield();
                        });
                    }
                    Map<String, String> h = new HashMap<>();
                    h.put("Cache-Control", "no-store");
                    return new WebResourceResponse("text/plain", "utf-8", 204, "Blocked by Riven",
                            h, new ByteArrayInputStream(new byte[0]));
                }
            } catch (Exception ignored) {
            }
            return null;
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, android.webkit.WebResourceError error) {
            if (request.isForMainFrame()) {
                final String desc = error != null ? String.valueOf(error.getDescription()) : "load error";
                mainHandler.post(() -> toast("Page failed to load: " + desc));
            }
        }
    }

    private final class RivenChrome extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            Tab tab = tabFor(view);
            if (tab != null && tab == current) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }
        }

        @Override
        public void onReceivedTitle(WebView view, String title) {
            Tab tab = tabFor(view);
            if (tab != null && title != null && !title.isEmpty()) tab.title = title;
        }

        @Override
        public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback,
                                         FileChooserParams fileChooserParams) {
            if (pendingFileCallback != null) {
                pendingFileCallback.onReceiveValue(null);
            }
            pendingFileCallback = filePathCallback;
            try {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                startActivityForResult(intent, REQ_FILE_CHOOSER);
            } catch (Exception e) {
                pendingFileCallback = null;
                return false;
            }
            return true;
        }
    }

    // ------------------------------------------------------ page features

    private String loadAsset(String path) {
        try (InputStream in = getAssets().open(path)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toString("UTF-8");
        } catch (IOException e) {
            return "";
        }
    }

    private String translateJs() {
        if (cachedTranslateJs == null) cachedTranslateJs = loadAsset("riven/translate.js");
        return cachedTranslateJs;
    }

    private String readerJs() {
        if (cachedReaderJs == null) cachedReaderJs = loadAsset("riven/reader.js");
        return cachedReaderJs;
    }

    private void injectPageFeatures(final Tab tab, final String url) {
        if (tab == null || tab.web == null) return;
        final WebView web = tab.web;
        // Page helper scripts: translate + reader.
        web.evaluateJavascript(translateJs() + "\n" + readerJs(), null);

        // Extensions and userscripts.
        String extJs = extensionManager.buildInjectionJs(url);
        if (extJs != null) web.evaluateJavascript(extJs, null);

        // Cosmetic ad filters + extension CSS.
        StringBuilder css = new StringBuilder();
        String cosmetic = adBlocker.cosmeticCss(url);
        if (cosmetic != null && !cosmetic.isEmpty()) css.append(cosmetic).append('\n');
        String extCss = extensionManager.buildInjectionCss(url);
        if (extCss != null && !extCss.isEmpty()) css.append(extCss);
        if (css.length() > 0) {
            String js = "(function(){try{var s=document.getElementById('__riven_css');" +
                    "if(!s){s=document.createElement('style');s.id='__riven_css';" +
                    "(document.head||document.documentElement).appendChild(s);}" +
                    "s.textContent=" + JSONObject.quote(css.toString()) + ";}catch(e){}})();";
            web.evaluateJavascript(js, null);
        }
    }

    private void injectTranslate(final Tab tab, final String langCode) {
        if (tab == null) return;
        String js = "(function(){if(!window.__rivenTranslatePage){try{" + translateJs() +
                "}catch(e){}}if(window.__rivenTranslatePage){window.__rivenTranslatePage(" +
                JSONObject.quote(langCode) + ");}})();";
        tab.web.evaluateJavascript(js, null);
    }

    private void showTranslateDialog() {
        final Tab tab = current;
        if (tab == null) return;
        String last = prefs.lastTranslateLang();
        int checked = 0;
        for (int i = 0; i < LANG_CODES.length; i++) {
            if (LANG_CODES[i].equals(last)) { checked = i; break; }
        }
        GlassDialog.Builder b = new GlassDialog.Builder(this);
        b.setTitle("Translate page");
        b.setSingleChoiceItems(LANG_NAMES, checked, (d, which) -> {
            prefs.setLastTranslateLang(LANG_CODES[which]);
            injectTranslate(tab, LANG_CODES[which]);
            d.dismiss();
        });
        b.setNeutralButton("Restore original", (d, w) ->
                tab.web.evaluateJavascript("window.__rivenRestore&&window.__rivenRestore();", null));
        b.setNegativeButton("Cancel", null);
        b.show();
    }

    private void showReaderMode() {
        final Tab tab = current;
        if (tab == null) return;
        String js = "(function(){if(!window.__rivenReaderToggle){try{" + readerJs() +
                "}catch(e){}}if(window.__rivenReaderToggle){window.__rivenReaderToggle();}})();";
        tab.web.evaluateJavascript(js, null);
    }

    private void showFindDialog() {
        final Tab tab = current;
        if (tab == null) return;
        EditText input = new EditText(this);
        input.setHint("Find in page");
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(true);
        int pad = dp(18);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, dp(4), pad, 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new GlassDialog.Builder(this)
                .setTitle("Find in page")
                .setView(wrap)
                .setPositiveButton("Find", (d, w) -> {
                    String q = input.getText().toString();
                    if (!q.isEmpty()) {
                        tab.web.clearMatches();
                        tab.web.findAllAsync(q);
                    }
                })
                .setNeutralButton("Clear", (d, w) -> tab.web.clearMatches())
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ------------------------------------------------------------- shields

    private void updateShield() {
        if (shieldBadge == null || shieldIcon == null) return;
        boolean on = adBlocker.isEnabled();
        int blocked = current == null ? 0 : current.blocked;
        if (!on) {
            shieldIcon.setImageTintList(ColorStateList.valueOf(getColor(R.color.ink_faint)));
            shieldBadge.setVisibility(View.GONE);
            return;
        }
        shieldIcon.setImageTintList(ColorStateList.valueOf(
                blocked > 0 ? getColor(R.color.accent) : getColor(R.color.ink)));
        if (blocked > 0) {
            shieldBadge.setText(blocked > 99 ? "99" : String.valueOf(blocked));
            shieldBadge.setVisibility(View.VISIBLE);
        } else {
            shieldBadge.setVisibility(View.GONE);
        }
    }

    /** Called by the home page's tool cards via RivenNative.open(). */
    public void handleHomeAction(String action) {
        if (action == null || current == null || !isHome(current.url)) return;
        switch (action) {
            case "shields": showShieldsDialog(); break;
            case "extensions": showExtensionsDialog(); break;
            case "zip": pickZip(); break;
            case "sniffer": showMediaDialog(); break;
            case "history": showHistoryDialog(); break;
            case "bookmarks": showBookmarksDialog(); break;
            case "settings": showSettingsDialog(); break;
            case "tabs": showTabsDialog(); break;
            case "menu": showMenu(); break;
            case "translate": showTranslateDialog(); break;
            case "reader": showReaderMode(); break;
            default: break;
        }
    }

    public void searchFromHome(String query) {
        if (query == null || query.trim().isEmpty()) return;
        if (current == null || !isHome(current.url)) return;
        navigateFromOmnibox(query);
    }

    /** Small stats snapshot for the home dashboard. */
    public String statsJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("blocked", adBlocker.totalBlocked());
            o.put("rules", adBlocker.ruleCount());
            o.put("cosmetic", adBlocker.cosmeticCount());
            o.put("extensions", extensionManager.list().size());
            o.put("shields", adBlocker.isEnabled());
            o.put("version", "0.1.0");
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    private void showShieldsDialog() {
        final String host = current == null ? "" : current.host;
        int pageBlocked = current == null ? 0 : current.blocked;
        String msg = "Page: " + (host.isEmpty() ? "—" : host) + "\n"
                + "Blocked on this page: " + pageBlocked + "\n"
                + "Blocked this session: " + adBlocker.totalBlocked() + "\n"
                + "Network rules loaded: " + adBlocker.ruleCount() + "\n"
                + "Cosmetic rules loaded: " + adBlocker.cosmeticCount() + "\n\n"
                + "Network blocking: " + (adBlocker.isEnabled() ? "ON" : "OFF") + "\n"
                + "Cosmetic hiding: " + (prefs.cosmeticEnabled() ? "ON" : "OFF");
        new GlassDialog.Builder(this)
                .setTitle("Riven Shields")
                .setMessage(msg)
                .setPositiveButton("Close", null)
                .setNeutralButton(adBlocker.isEnabled() ? "Turn off on all sites" : "Turn on", (d, w) -> {
                    adBlocker.setEnabled(!adBlocker.isEnabled());
                    updateShield();
                    toast(adBlocker.isEnabled() ? "Ad blocking enabled" : "Ad blocking disabled");
                })
                .setNegativeButton("Reset counter", (d, w) -> {
                    adBlocker.resetCount();
                    if (current != null) current.blocked = 0;
                    updateShield();
                })
                .show();
    }

    // ---------------------------------------------------------- extensions

    private void showExtensionsDialog() {
        final List<ExtensionManager.Extension> list = extensionManager.list();
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            ExtensionManager.Extension e = list.get(i);
            labels[i] = e.name + "  v" + e.version + "\n"
                    + (extensionManager.isEnabled(e) ? "ON" : "OFF")
                    + (e.userscript ? " · userscript" : " · MV" + e.manifestVersion)
                    + (e.description.isEmpty() ? "" : " · " + e.description);
        }
        GlassDialog.Builder b = new GlassDialog.Builder(this);
        b.setTitle("Extensions (" + list.size() + ")");
        if (list.isEmpty()) {
            b.setMessage("No extensions installed.\n\nImport a .zip/.crx (MV3 content scripts) or a .user.js userscript, or install the bundled samples.");
        } else {
            b.setItems(labels, (d, which) -> showExtensionActions(list.get(which)));
        }
        b.setNeutralButton("Samples", (d, w) -> installSamples());
        b.setPositiveButton("Import file", (d, w) -> pickExtensionFile());
        b.setNegativeButton("Close", null);
        b.show();
    }

    private void showExtensionActions(final ExtensionManager.Extension ext) {
        boolean enabled = extensionManager.isEnabled(ext);
        String[] actions = {enabled ? "Disable" : "Enable", "Uninstall", "Cancel"};
        new GlassDialog.Builder(this)
                .setTitle(ext.name)
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        extensionManager.setEnabled(ext, !enabled);
                        toast(ext.name + (enabled ? " disabled" : " enabled"));
                        showExtensionsDialog();
                    } else if (which == 1) {
                        extensionManager.uninstall(ext);
                        toast("Uninstalled " + ext.name);
                        showExtensionsDialog();
                    }
                })
                .show();
    }

    private void installSamples() {
        new Thread(() -> {
            try {
                ExtensionManager.Extension a = extensionManager.installBundledSample();
                ExtensionManager.Extension b = extensionManager.installBundledUserscript();
                mainHandler.post(() -> {
                    toast("Installed: " + a.name + " + " + b.name);
                    showExtensionsDialog();
                });
            } catch (Exception e) {
                mainHandler.post(() -> toast("Sample install failed: " + e.getMessage()));
            }
        }, "riven-ext-sample").start();
    }

    private void pickExtensionFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_IMPORT_EXTENSION);
        } catch (Exception e) {
            toast("No file picker available");
        }
    }

    private void installExtensionFromUri(final Uri uri) {
        new Thread(() -> {
            try {
                String name = displayName(uri);
                byte[] data = readAllLimited(getContentResolver().openInputStream(uri), 20 * 1024 * 1024);
                ExtensionManager.Extension ext;
                if (name.toLowerCase(Locale.US).endsWith(".js") || name.toLowerCase(Locale.US).endsWith(".user.js")) {
                    String source = new String(data, StandardCharsets.UTF_8);
                    if (!source.contains("==UserScript==")) {
                        throw new IOException("Not a userscript (missing ==UserScript== header)");
                    }
                    ext = extensionManager.installUserscriptSource(source, name);
                } else {
                    ext = extensionManager.installArchive(data);
                }
                mainHandler.post(() -> {
                    toast("Installed " + ext.name + " v" + ext.version);
                    showExtensionsDialog();
                });
            } catch (Exception e) {
                mainHandler.post(() -> toast("Import failed: " + e.getMessage()));
            }
        }, "riven-ext-import").start();
    }

    // ------------------------------------------------------------- archive

    private void pickZip() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_EXTRACT_ZIP);
        } catch (Exception e) {
            toast("No file picker available");
        }
    }

    private void extractZipFromUri(final Uri uri) {
        toast("Extracting archive…");
        new Thread(() -> {
            String name = displayName(uri);
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("Cannot open file");
                final ArchiveManager.Result result = archiveManager.extract(in, name);
                mainHandler.post(() -> {
                    StringBuilder msg = new StringBuilder();
                    msg.append("Extracted ").append(result.files).append(" file(s), ")
                            .append(humanSize(result.bytes)).append(".\n\nSaved to:\n")
                            .append(result.displayFolder).append('\n');
                    if (result.skipped > 0) msg.append("\nSkipped: ").append(result.skipped);
                    if (!result.errors.isEmpty()) {
                        msg.append("\n\nIssues:\n");
                        for (int i = 0; i < Math.min(5, result.errors.size()); i++) {
                            msg.append("• ").append(result.errors.get(i)).append('\n');
                        }
                    }
                    new GlassDialog.Builder(this)
                            .setTitle("Archive extracted")
                            .setMessage(msg.toString())
                            .setPositiveButton("OK", null)
                            .show();
                });
            } catch (Exception e) {
                mainHandler.post(() -> toast("Extraction failed: " + e.getMessage()));
            }
        }, "riven-unzip").start();
    }

    private String displayName(Uri uri) {
        String name = null;
        try (android.database.Cursor c = getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) {
        }
        if (name == null || name.isEmpty()) {
            name = uri.getLastPathSegment();
            if (name == null) name = "file";
        }
        return name;
    }

    private static byte[] readAllLimited(InputStream in, int max) throws IOException {
        if (in == null) throw new IOException("Cannot open file");
        try (InputStream input = in) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = input.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > max) throw new IOException("File too large (limit " + humanSize(max) + ")");
            }
            return bos.toByteArray();
        }
    }

    // ----------------------------------------------------- media, history

    private void showMediaDialog() {
        final List<MediaSniffer.Item> items = mediaSniffer.snapshot();
        if (items.isEmpty()) {
            new GlassDialog.Builder(this)
                    .setTitle("Media sniffer")
                    .setMessage("No media streams detected yet.\n\nPlay a video or open a page with HLS (.m3u8), DASH (.mpd), MP4 or audio links and they will show up here.")
                    .setPositiveButton("OK", null)
                    .setNeutralButton("Clear", (d, w) -> {
                        mediaSniffer.clear();
                        toast("Sniffer list cleared");
                    })
                    .show();
            return;
        }
        String[] labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            MediaSniffer.Item it = items.get(i);
            labels[i] = it.type + "  ·  " + UrlUtils.host(it.url) + "\n" + truncate(it.url, 80);
        }
        new GlassDialog.Builder(this)
                .setTitle("Media sniffer (" + items.size() + ")")
                .setItems(labels, (d, which) -> showMediaActions(items.get(which)))
                .setNeutralButton("Clear", (d, w) -> {
                    mediaSniffer.clear();
                    toast("Sniffer list cleared");
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showMediaActions(final MediaSniffer.Item item) {
        String[] actions = {"Download with Riven", "Copy URL", "Open in this tab", "Open in new tab"};
        new GlassDialog.Builder(this)
                .setTitle(item.type)
                .setItems(actions, (d, which) -> {
                    switch (which) {
                        case 0:
                            handleDownload(item.url, null, null, null, -1);
                            break;
                        case 1:
                            copyToClipboard(item.url);
                            break;
                        case 2:
                            openUrlInCurrent(item.url);
                            break;
                        case 3:
                            createTab(item.url, true);
                            break;
                        default:
                            break;
                    }
                })
                .show();
    }

    private void showHistoryDialog() {
        final List<HistoryStore.Entry> entries = historyStore.history(200);
        if (entries.isEmpty()) {
            toast("History is empty");
            return;
        }
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            HistoryStore.Entry e = entries.get(i);
            labels[i] = (e.title == null || e.title.isEmpty() ? e.url : e.title) + "\n" + truncate(e.url, 80);
        }
        new GlassDialog.Builder(this)
                .setTitle("History")
                .setItems(labels, (d, which) -> openUrlInCurrent(entries.get(which).url))
                .setNeutralButton("Clear all", (d, w) -> {
                    historyStore.clearHistory();
                    toast("History cleared");
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showBookmarksDialog() {
        final List<HistoryStore.Entry> entries = historyStore.bookmarks();
        GlassDialog.Builder b = new GlassDialog.Builder(this);
        if (entries.isEmpty()) {
            b.setTitle("Bookmarks");
            b.setMessage("No bookmarks yet.");
        } else {
            String[] labels = new String[entries.size()];
            for (int i = 0; i < entries.size(); i++) {
                HistoryStore.Entry e = entries.get(i);
                labels[i] = (e.title == null || e.title.isEmpty() ? e.url : e.title) + "\n" + truncate(e.url, 80);
            }
            b.setTitle("Bookmarks (" + entries.size() + ")");
            b.setItems(labels, (d, which) -> showBookmarkActions(entries.get(which)));
        }
        b.setNeutralButton("Add current page", (d, w) -> {
            Tab t = current;
            if (t != null && UrlUtils.isHttp(t.url)) {
                historyStore.addBookmark(t.url, t.title);
                toast("Bookmarked: " + t.title);
            } else {
                toast("Open a web page first");
            }
        });
        b.setNegativeButton("Close", null);
        b.show();
    }

    private void showBookmarkActions(final HistoryStore.Entry entry) {
        String[] actions = {"Open", "Delete", "Cancel"};
        new GlassDialog.Builder(this)
                .setTitle(entry.title == null ? entry.url : entry.title)
                .setItems(actions, (d, which) -> {
                    if (which == 0) openUrlInCurrent(entry.url);
                    else if (which == 1) {
                        historyStore.removeBookmark(entry.url);
                        toast("Bookmark removed");
                        showBookmarksDialog();
                    }
                })
                .show();
    }

    private void copyToClipboard(String text) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Riven", text));
            toast("Copied to clipboard");
        }
    }

    // ------------------------------------------------------------ settings

    private void showSettingsDialog() {
        final String[] items = {
                "Search engine: " + UrlUtils.engineName(prefs.searchEngine()),
                "Ad blocking (network): " + (adBlocker.isEnabled() ? "ON" : "OFF"),
                "Cosmetic filtering (hide ads): " + (prefs.cosmeticEnabled() ? "ON" : "OFF"),
                "Edit custom filters",
                "Import filter list from URL",
                "Remove imported filter list",
                "Shields info (" + adBlocker.ruleCount() + " network / " + adBlocker.cosmeticCount() + " cosmetic rules)"
        };
        new GlassDialog.Builder(this)
                .setTitle("Settings")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0:
                            prefs.setSearchEngine((prefs.searchEngine() + 1) % 4);
                            showSettingsDialog();
                            break;
                        case 1:
                            adBlocker.setEnabled(!adBlocker.isEnabled());
                            updateShield();
                            showSettingsDialog();
                            break;
                        case 2:
                            prefs.setCosmeticEnabled(!prefs.cosmeticEnabled());
                            showSettingsDialog();
                            break;
                        case 3:
                            showCustomFiltersDialog();
                            break;
                        case 4:
                            showImportFilterListDialog();
                            break;
                        case 5:
                            removeImportedFilters();
                            break;
                        case 6:
                            showShieldsDialog();
                            break;
                        default:
                            break;
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showCustomFiltersDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(8);
        input.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        input.setText(prefs.customFilters());
        input.setHint("||ads.example.com^\nexample.com##.sponsored\n@@||example.com/ads.js$script");
        int pad = dp(16);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, dp(4), pad, 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240)));
        new GlassDialog.Builder(this)
                .setTitle("Custom filters (ABP syntax)")
                .setView(wrap)
                .setPositiveButton("Save", (d, w) -> {
                    adBlocker.setCustomFilters(input.getText().toString());
                    toast("Saved · " + adBlocker.ruleCount() + " network / " + adBlocker.cosmeticCount() + " cosmetic rules");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showImportFilterListDialog() {
        final EditText input = new EditText(this);
        input.setHint("https://easylist.to/easylist/easylist.txt");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);
        final String current = input.getText().toString();
        int pad = dp(18);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, dp(4), pad, 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new GlassDialog.Builder(this)
                .setTitle("Import filter list")
                .setMessage("Downloads an ABP-format filter list (max 8 MB) and merges it into Riven Shields. Large lists may slow page loads.")
                .setView(wrap)
                .setPositiveButton("Import", (d, w) -> {
                    String url = input.getText().toString().trim();
                    if (!url.isEmpty()) importFilterList(url);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void importFilterList(final String urlText) {
        toast("Downloading filter list…");
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlText);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", "Riven/0.1");
                int code = conn.getResponseCode();
                if (code != 200) throw new IOException("HTTP " + code);
                byte[] data = readAllLimited(conn.getInputStream(), 8 * 1024 * 1024);
                String text = new String(data, StandardCharsets.UTF_8);
                File out = new File(getFilesDir(), "extra_filters.txt");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(data);
                }
                adBlocker.reload();
                final int rules = adBlocker.ruleCount();
                final int cos = adBlocker.cosmeticCount();
                mainHandler.post(() -> toast("Filter list imported · " + rules + " network / " + cos + " cosmetic rules"));
            } catch (Exception e) {
                mainHandler.post(() -> toast("Import failed: " + e.getMessage()));
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "riven-filter-import").start();
    }

    private void removeImportedFilters() {
        File f = new File(getFilesDir(), "extra_filters.txt");
        if (f.exists()) f.delete();
        adBlocker.reload();
        toast("Imported filter list removed");
    }

    // ------------------------------------------------------------ downloads

    private void handleDownload(String url, String userAgent, String contentDisposition, String mimetype, long contentLength) {
        if (url == null) return;
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            toast("blob:/data: downloads are not supported yet — use the page's own download button");
            return;
        }
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) {
                toast("Download manager unavailable");
                return;
            }
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            String fileName = StudioSafeName(URLUtil.guessFileName(url, contentDisposition, mimetype));
            if (userAgent != null && !userAgent.isEmpty()) req.addRequestHeader("User-Agent", userAgent);
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.isEmpty()) req.addRequestHeader("Cookie", cookie);
            String ref = current != null ? current.url : null;
            if (UrlUtils.isHttp(ref)) req.addRequestHeader("Referer", ref);
            if (mimetype != null && !mimetype.isEmpty()) req.setMimeType(mimetype);
            req.setTitle(fileName);
            req.setDescription("Riven download");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Riven/" + fileName);
            dm.enqueue(req);
            toast("Download started: " + fileName);
        } catch (Exception e) {
            toast("Download failed: " + e.getMessage());
        }
    }

    private static String StudioSafeName(String guessed) {
        if (guessed == null || guessed.isEmpty()) return "download.bin";
        return guessed.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
    }

    // ----------------------------------------------------------------- menu

    private void showMenu() {
        final String[] items = {
                "New tab",
                "Tabs",
                "Translate page",
                "Reader mode",
                "Find in page",
                "Media sniffer",
                "Extensions",
                "Extract ZIP archive",
                "Bookmarks",
                "History",
                "Downloads",
                "Share this page",
                "Settings",
                "About Riven"
        };
        new GlassDialog.Builder(this)
                .setTitle("Riven")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: createTab(null, true); break;
                        case 1: showTabsDialog(); break;
                        case 2: showTranslateDialog(); break;
                        case 3: showReaderMode(); break;
                        case 4: showFindDialog(); break;
                        case 5: showMediaDialog(); break;
                        case 6: showExtensionsDialog(); break;
                        case 7: pickZip(); break;
                        case 8: showBookmarksDialog(); break;
                        case 9: showHistoryDialog(); break;
                        case 10: openDownloadsUi(); break;
                        case 11: shareCurrentPage(); break;
                        case 12: showSettingsDialog(); break;
                        case 13: showAboutDialog(); break;
                        default: break;
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showTabsDialog() {
        String[] labels = new String[tabs.size()];
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            labels[i] = (t == current ? "● " : "○ ") + (isHome(t.url) ? "Riven home" : t.title)
                    + "\n" + (isHome(t.url) ? "file:///android_asset/riven/home.html" : truncate(t.url, 70));
        }
        new GlassDialog.Builder(this)
                .setTitle("Tabs (" + tabs.size() + ")")
                .setItems(labels, (d, which) -> selectTab(tabs.get(which)))
                .setNeutralButton("New tab", (d, w) -> createTab(null, true))
                .setPositiveButton("Close current", (d, w) -> {
                    if (current != null) closeTab(current);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openDownloadsUi() {
        try {
            startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
        } catch (Exception e) {
            toast("Downloads UI unavailable");
        }
    }

    private void shareCurrentPage() {
        if (current == null || !UrlUtils.isHttp(current.url)) {
            toast("Nothing to share");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, current.title);
        send.putExtra(Intent.EXTRA_TEXT, current.title + "\n" + current.url);
        try {
            startActivity(Intent.createChooser(send, "Share page"));
        } catch (Exception e) {
            toast("No share target");
        }
    }

    private void showAboutDialog() {
        String msg = "Riven 0.1.0\n"
                + "A privacy-first, feature-packed Android browser.\n\n"
                + "Built-in features: ad blocking, translate, extensions and userscripts, ZIP extraction, reader mode, media sniffer, tabs, history, bookmarks and downloads.\n\n"
                + "Riven is an independent clean-room project. It is not affiliated with or endorsed by any other browser vendor.";
        new GlassDialog.Builder(this)
                .setTitle("About Riven")
                .setMessage(msg)
                .setPositiveButton("Close", null)
                .setNeutralButton("Project repository", (d, w) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/smashsus/Riven")));
                    } catch (Exception ignored) {
                    }
                })
                .show();
    }

    // --------------------------------------------------------- lifecycle/ui

    @Override
    public void onBackPressed() {
        if (current != null && current.web.canGoBack()) {
            current.web.goBack();
        } else if (tabs.size() > 1) {
            showTabsDialog();
        } else if (current != null && !isHome(current.url)) {
            loadHome(current);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE_CHOOSER) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
            if (pendingFileCallback != null) {
                pendingFileCallback.onReceiveValue(result);
                pendingFileCallback = null;
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_IMPORT_EXTENSION) {
            installExtensionFromUri(uri);
        } else if (requestCode == REQ_EXTRACT_ZIP) {
            extractZipFromUri(uri);
        }
    }

    @Override
    protected void onDestroy() {
        for (Tab t : new ArrayList<>(tabs)) {
            try {
                container.removeView(t.web);
                t.web.destroy();
            } catch (Exception ignored) {
            }
        }
        tabs.clear();
        tabByWeb.clear();
        super.onDestroy();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
