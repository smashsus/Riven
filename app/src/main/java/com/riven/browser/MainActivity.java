package com.riven.browser;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Picture;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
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
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebViewDatabase;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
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

    private static final int BASE_UI_FLAGS = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;

    private static final int IMMERSIVE_FLAGS = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;

    private static final String[] LANG_CODES = {"hi", "en", "es", "fr", "de", "ar", "zh", "ja", "ko", "ru", "pt", "id", "bn", "ta", "te", "mr", "ur", "tr", "it"};
    private static final String[] LANG_NAMES = {"Hindi", "English", "Spanish", "French", "German", "Arabic", "Chinese", "Japanese", "Korean", "Russian", "Portuguese", "Indonesian", "Bengali", "Tamil", "Telugu", "Marathi", "Urdu", "Turkish", "Italian"};

    private final class Tab {
        final WebView web;
        String url = UrlUtils.HOME_URL;
        String title = "New tab";
        String host = "";
        int blocked = 0;
        boolean incognito = false;
        final List<String> logs = new ArrayList<>();

        Tab(WebView web) {
            this.web = web;
        }
    }

    private static final class DirFile {
        String name;
        String relPath;
        String mime;
        String uri;
        long size;
        long date;
    }

    private Prefs prefs;
    private AdBlocker adBlocker;
    private ExtensionManager extensionManager;
    private ArchiveManager archiveManager;
    private MediaSniffer mediaSniffer;
    private HistoryStore historyStore;
    private Downloader downloader;
    private PasswordStore passwordStore;

    private FrameLayout rootLayout;
    private LinearLayout topBar;
    private LinearLayout navBar;
    private LinearLayout urlPill;
    private ImageView urlIcon;
    private EditText urlBar;
    private ProgressBar progress;
    private TextView shieldBadge;
    private TextView mediaChip;
    private TextView downloadChip;
    private TextView engineBadge;
    private TextView tabCount;
    private FrameLayout container;

    // Internal pages (riven://, devtools://) and DevTools targets.
    private final Map<WebView, WebView> devtoolsTargets = new ConcurrentHashMap<>();
    private boolean settingsPageReturnToHome;

    // Fullscreen / immersive state
    private boolean immersive;
    private View fullscreenView;
    private WebChromeClient.CustomViewCallback fullscreenCallback;

    private final List<Tab> tabs = new ArrayList<>();
    private final Map<WebView, Tab> tabByWeb = new ConcurrentHashMap<>();
    private Tab current;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ValueCallback<Uri[]> pendingFileCallback;
    private String cachedTranslateJs;
    private String cachedReaderJs;
    private String cachedDevtoolsJs;

    // Downloads directory preview state
    private boolean downloadsDialogShowing;
    private LinearLayout downloadsList;
    private String downloadsDir = "Download/Riven/";
    private List<DirFile> dirCache = new ArrayList<>();

    // In-app DevTools state
    private boolean devtoolsShowing;
    private LinearLayout devtoolsList;
    private ScrollView devtoolsScroll;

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
        downloader = app.downloader();
        passwordStore = new PasswordStore(this);
        WebView.setWebContentsDebuggingEnabled(prefs.devtoolsEnabled());

        setContentView(R.layout.activity_main);
        rootLayout = findViewById(R.id.root);
        topBar = findViewById(R.id.top_bar);
        navBar = findViewById(R.id.nav_bar);
        urlPill = findViewById(R.id.url_pill);
        urlIcon = findViewById(R.id.url_icon);
        urlBar = findViewById(R.id.url_bar);
        progress = findViewById(R.id.progress);
        shieldBadge = findViewById(R.id.shield_badge);
        mediaChip = findViewById(R.id.media_chip);
        downloadChip = findViewById(R.id.download_chip);
        engineBadge = findViewById(R.id.engine_badge);
        tabCount = findViewById(R.id.tab_count);
        container = findViewById(R.id.browser_container);
        setupWindowChrome();

        downloader.setListener(new Downloader.Listener() {
            @Override
            public void onDownloadsChanged() {
                updateDownloadChip();
                if (downloadsDialogShowing) refreshDownloadsRows();
            }

            @Override
            public void onDownloadFinished(Downloader.Entry entry) {
                if (entry.status == Downloader.STATUS_DONE) {
                    toast("Downloaded: " + entry.fileName + " · " + humanSize(entry.totalBytes));
                } else if (entry.status == Downloader.STATUS_FAILED) {
                    toast("Download failed: " + (entry.error == null || entry.error.isEmpty() ? entry.fileName : entry.error));
                }
                reloadDownloadsDirCache();
                if (downloadsDialogShowing) refreshDownloadsRows();
                updateDownloadChip();
            }
        });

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
        findViewById(R.id.btn_refresh).setOnClickListener(v -> {
            if (current != null) current.web.reload();
        });
        findViewById(R.id.btn_extensions_bottom).setOnClickListener(v -> openInternal("riven://extensions"));
        findViewById(R.id.tab_count).setOnClickListener(v -> showTabsDialog());
        View kebab = findViewById(R.id.btn_kebab);
        kebab.setOnClickListener(v -> {
            updateNavState();
            showMenu();
        });
        findViewById(R.id.lead_btn).setOnClickListener(v -> {
            if (current != null && isHome(current.url)) {
                showEnginePopup();
            } else {
                showShieldsDialog();
            }
        });
        findViewById(R.id.btn_extensions).setOnClickListener(v -> openInternal("riven://extensions"));
        mediaChip.setOnClickListener(v -> showMediaDialog());
        downloadChip.setOnClickListener(v -> showDownloadsDialog());

        createTab(null, true);
        handleIntent(getIntent());
        updateShield();
        updateExtensionBadge();
        updateMediaChip();
        updateDownloadChip();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    // ---------------------------------------------------- window / chrome

    @SuppressWarnings("deprecation")
    private void setupWindowChrome() {
        // Normal mode keeps the status/navigation bars in the page colour so the
        // full-bleed page sits cleanly between the toolbars.
        getWindow().setStatusBarColor(getColor(R.color.page));
        getWindow().setNavigationBarColor(getColor(R.color.page));
        getWindow().getDecorView().setSystemUiVisibility(BASE_UI_FLAGS);
        rootLayout.setFitsSystemWindows(true);
    }

    @SuppressWarnings("deprecation")
    private void updateChromeMode() {
        boolean hidden = immersive || fullscreenView != null;
        int vis = hidden ? View.GONE : View.VISIBLE;
        topBar.setVisibility(hidden || (current != null && isFullPage(current.url)) ? View.GONE : View.VISIBLE);
        navBar.setVisibility(hidden || current == null || isInternal(current.url) ? View.GONE : View.VISIBLE);
        if (hidden) {
            progress.setVisibility(View.GONE);
            mediaChip.setVisibility(View.GONE);
            downloadChip.setVisibility(View.GONE);
        } else {
            updateMediaChip();
            updateDownloadChip();
            boolean loading = current != null && current.web.getProgress() < 100;
            progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        rootLayout.setFitsSystemWindows(!hidden);
        if (hidden) {
            getWindow().getDecorView().setSystemUiVisibility(IMMERSIVE_FLAGS);
        } else {
            applyPageTheme(current != null ? current.url : null);
        }
        rootLayout.requestApplyInsets();
        rootLayout.requestLayout();
    }

    private void toggleImmersive() {
        immersive = !immersive;
        updateChromeMode();
        if (immersive) toast("Fullscreen · swipe from edge or press Back to exit");
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && (immersive || fullscreenView != null)) {
            getWindow().getDecorView().setSystemUiVisibility(IMMERSIVE_FLAGS);
        }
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
        return createTab(url, select, false);
    }

    private Tab createTab(String url, boolean select, boolean incognito) {
        WebView web = new WebView(this);
        configureWebView(web, incognito);
        Tab tab = new Tab(web);
        tab.incognito = incognito;
        tabByWeb.put(web, tab);
        container.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.setVisibility(View.GONE);
        tabs.add(tab);
        if (url == null || url.isEmpty()) tab.url = UrlUtils.HOME_URL;
        else tab.url = url;
        web.loadUrl(tab.url);
        updateTabCountLabel();
        if (select || current == null) selectTab(tab);
        return tab;
    }

    private void selectTab(Tab tab) {
        if (tab == null) return;
        if (current != null && current != tab) current.web.setVisibility(View.GONE);
        current = tab;
        tab.web.setVisibility(View.VISIBLE);
        boolean internal = isInternal(tab.url);
        urlBar.setText(internal ? "" : tab.url);
        progress.setVisibility(tab.web.getProgress() < 100 && !internal ? View.VISIBLE : View.GONE);
        progress.setProgress(tab.web.getProgress());
        applyTabChrome(tab);
        updateShield();
        updateNavState();
        updateMediaChip();
    }

    /** Signals private browsing on the URL pill and omnibox hint. */
    private void applyTabChrome(Tab tab) {
        boolean priv = tab != null && tab.incognito;
        if (urlPill != null) {
            urlPill.setBackgroundResource(priv ? R.drawable.bg_url_pill_private : R.drawable.bg_url_pill);
        }
        int ink = getColor(R.color.ink);
        int white = Color.WHITE;
        int hintPriv = Color.parseColor("#B3FFFFFF");
        urlBar.setTextColor(priv ? white : ink);
        urlBar.setHintTextColor(priv ? hintPriv : getColor(R.color.ink_soft));
        urlBar.setHint(priv ? getString(R.string.url_hint_private) : getString(R.string.url_hint));
        if (urlIcon != null) {
            urlIcon.setImageTintList(ColorStateList.valueOf(priv ? hintPriv : getColor(R.color.ink)));
        }
        if (current == tab && isInternal(tab.url)) urlBar.setText("");
        updateTabCountLabel();
        if (current == tab) applyPageTheme(tab.url);
    }

    private void updateNavState() {
        boolean internal = current == null || isInternal(current.url);
        if (navBar != null && !immersive && fullscreenView == null) {
            navBar.setVisibility(internal ? View.GONE : View.VISIBLE);
        }
        View homeBtn = findViewById(R.id.btn_home);
        if (homeBtn != null) homeBtn.setSelected(current != null && isHome(current.url));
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
        boolean wasIncognito = tab.incognito;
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
        if (wasIncognito && !hasIncognitoTabs()) {
            clearPrivateData();
        }
        updateTabCountLabel();
        updateMediaChip();
    }

    private boolean hasIncognitoTabs() {
        for (Tab t : tabs) if (t.incognito) return true;
        return false;
    }

    /**
     * Called when the last private tab closes. WebView's cookie jar and web storage
     * are process-wide, so private data cannot be isolated per tab: Riven clears
     * cookies, localStorage/IndexedDB, form data and HTTP auth for the app, then
     * restores the cookies of regular tabs that are still open.
     */
    private void clearPrivateData() {
        final CookieManager cm = CookieManager.getInstance();
        final List<String> savedUrls = new ArrayList<>();
        final List<String> savedCookies = new ArrayList<>();
        for (Tab t : tabs) {
            if (t.incognito || !UrlUtils.isHttp(t.url)) continue;
            try {
                String c = cm.getCookie(t.url);
                if (c != null && !c.isEmpty()) {
                    savedUrls.add(t.url);
                    savedCookies.add(c);
                }
            } catch (Exception ignored) {
            }
        }
        try {
            cm.removeAllCookies(result -> {
                for (int i = 0; i < savedUrls.size(); i++) {
                    try {
                        cm.setCookie(savedUrls.get(i), savedCookies.get(i));
                    } catch (Exception ignored) {
                    }
                }
                cm.flush();
            });
        } catch (Exception ignored) {
        }
        try {
            WebStorage.getInstance().deleteAllData();
        } catch (Exception ignored) {
        }
        try {
            WebViewDatabase db = WebViewDatabase.getInstance(this);
            db.clearFormData();
            db.clearHttpAuthUsernamePassword();
            db.clearUsernamePassword();
        } catch (Exception ignored) {
        }
        for (Tab t : tabs) {
            if (!t.incognito) {
                try {
                    t.web.clearCache(true);
                } catch (Exception ignored) {
                }
            }
        }
        toast("Private tabs closed · browsing data cleared");
    }

    private boolean isHome(String url) {
        return url == null || url.isEmpty() || url.equals(UrlUtils.HOME_URL);
    }

    /** True for pages bundled by Riven: home, settings, store, extensions, devtools. */
    private boolean isInternal(String url) {
        if (url == null) return true;
        return url.equals(UrlUtils.HOME_URL) || url.startsWith("file:///android_asset/riven/")
                || url.startsWith("riven://") || url.startsWith("devtools://");
    }

    /** Pages that fill the window without the floating browser pill. */
    private boolean isFullPage(String url) {
        return url != null && (url.contains("assets/riven/settings.html")
                || url.contains("assets/riven/store.html")
                || url.contains("assets/riven/devtools.html"));
    }

    /** Tints system bars and root background to match the current page. */
    @SuppressWarnings("deprecation")
    private void applyPageTheme(String url) {
        if (immersive || fullscreenView != null) return;
        boolean dark = isHome(url);
        int bg = dark ? Color.parseColor("#030814") : getColor(R.color.page);
        if (rootLayout != null) rootLayout.setBackgroundColor(bg);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        int flags = dark
                ? (BASE_UI_FLAGS & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
                : BASE_UI_FLAGS;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        if (topBar != null) topBar.setVisibility(isFullPage(url) ? View.GONE : View.VISIBLE);
    }

    /** Maps riven:// and devtools:// pseudo-URLs to bundled asset pages. */
    private String resolveUrl(String raw) {
        if (raw == null) return UrlUtils.HOME_URL;
        String u = raw.trim();
        if (u.startsWith("riven://")) {
            String rest = u.substring("riven://".length());
            String host = rest;
            int q = rest.indexOf('?');
            String query = q >= 0 ? rest.substring(q) : "";
            if (q >= 0) host = rest.substring(0, q);
            int slash = host.indexOf('/');
            if (slash >= 0) {
                query = host.substring(slash) + query;
                host = host.substring(0, slash);
            }
            host = host.toLowerCase(Locale.US);
            if (host.equals("settings")) return "file:///android_asset/riven/settings.html" + query;
            if (host.equals("extensions")) return "file:///android_asset/riven/extensions.html" + query;
            if (host.equals("store")) return "file:///android_asset/riven/store.html" + query;
            return UrlUtils.HOME_URL;
        }
        if (u.startsWith("devtools://")) {
            return "file:///android_asset/riven/devtools.html";
        }
        return u;
    }

    private void loadHome(Tab tab) {
        if (tab == null) return;
        tab.url = UrlUtils.HOME_URL;
        tab.web.loadUrl(UrlUtils.HOME_URL);
    }

    /** Opens a riven:// page in the current tab. */
    private void openInternal(String url) {
        openUrlInCurrent(resolveUrl(url));
    }

    private void openUrlInCurrent(String rawUrl) {
        String url = resolveUrl(rawUrl);
        if (current == null) {
            createTab(url, true);
        } else {
            current.web.loadUrl(url);
        }
    }

    private void navigateFromOmnibox(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.startsWith("riven://") || trimmed.startsWith("devtools://")) {
            openUrlInCurrent(trimmed);
            return;
        }
        String url = SearchEngines.normalizeInput(prefs, trimmed);
        openUrlInCurrent(url);
    }

    private Tab tabFor(WebView view) {
        return tabByWeb.get(view);
    }

    private void updateTabCountLabel() {
        if (tabCount != null) {
            tabCount.setText(String.valueOf(Math.max(1, tabs.size())));
            tabCount.setSelected(current != null && current.incognito);
        }
    }

    private void updateExtensionBadge() {
        updateEngineBadge();
    }

    /** The leading pill slot: selected engine initial on home, shield glyph on sites. */
    private void updateEngineBadge() {
        if (engineBadge == null) return;
        engineBadge.setVisibility(View.GONE);
        SearchEngines.Engine e = SearchEngines.selected(prefs);
        engineBadge.setText(e.name == null || e.name.isEmpty() ? "G" : e.name.substring(0, 1).toUpperCase(Locale.US));
    }

    // ------------------------------------------------- auto media detection

    private void updateMediaChip() {
        if (mediaChip == null) return;
        int count = current == null ? 0 : mediaSniffer.countForPage(current.url);
        if (count > 0 && current != null && !isHome(current.url)) {
            mediaChip.setText("▶ " + count + (count == 1 ? " media stream" : " media streams") + " · tap to view");
            mediaChip.setVisibility(View.VISIBLE);
        } else {
            mediaChip.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------ download chip

    private void updateDownloadChip() {
        if (downloadChip == null) return;
        Downloader.Entry active = null;
        int activeCount = 0;
        for (Downloader.Entry e : downloader.entries()) {
            if (e.status == Downloader.STATUS_QUEUED || e.status == Downloader.STATUS_RUNNING) {
                activeCount++;
                if (active == null) active = e;
            }
        }
        if (active == null) {
            downloadChip.setVisibility(View.GONE);
            return;
        }
        int pct = active.totalBytes > 0
                ? (int) Math.min(100, active.downloadedBytes * 100 / active.totalBytes)
                : 0;
        String chunks = active.chunkCount > 1 ? " · " + active.chunkCount + " chunks" : "";
        String more = activeCount > 1 ? "  +" + (activeCount - 1) : "";
        downloadChip.setText(pct + "%  " + active.fileName + chunks + more);
        downloadChip.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------ webview

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView web, boolean incognito) {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(!incognito);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(s.getUserAgentString() + " Riven/0.4");
        if (incognito) {
            // Best-effort per-tab privacy: no form autofill, no disk cache.
            // Cookies and web storage are shared by WebView and wiped when the
            // last private tab closes (see clearPrivateData).
            s.setSaveFormData(false);
            s.setCacheMode(WebSettings.LOAD_NO_CACHE);
            web.setBackgroundColor(Color.parseColor("#15161A"));
        }
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setBackgroundColor(incognito ? Color.parseColor("#15161A") : Color.WHITE);
        web.setWebContentsDebuggingEnabled(prefs.devtoolsEnabled());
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
                boolean internal = isInternal(url);
                urlBar.setText(internal ? "" : url);
                progress.setProgress(0);
                progress.setVisibility(internal ? View.GONE : View.VISIBLE);
                updateShield();
                updateMediaChip();
                updateNavState();
                applyPageTheme(url);
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (uri == null) return false;
            String url = uri.toString();
            if (url.startsWith("riven://") || url.startsWith("devtools://")) {
                openInternal(resolveUrl(url));
                return true;
            }
            return false;
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            if (UrlUtils.isHttp(url)) view.evaluateJavascript(devtoolsJs(), null);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            Tab tab = tabFor(view);
            if (tab == null || url == null) return;
            tab.url = url;
            tab.host = UrlUtils.host(url);
            if (tab == current) {
                progress.setVisibility(View.GONE);
                if (!isInternal(url) && !urlBar.hasFocus()) urlBar.setText(url);
                updateShield();
                updateNavState();
                updateMediaChip();
                applyPageTheme(url);
            }
            if (UrlUtils.isHttp(url)) {
                view.evaluateJavascript(devtoolsJs(), null);
                injectPageFeatures(tab, url);
                if (tab.title == null || tab.title.isEmpty() || tab.title.equals("New tab")) {
                    tab.title = UrlUtils.host(url);
                }
                if (!tab.incognito) {
                    final String pageUrl = url;
                    final String pageTitle = tab.title;
                    new Thread(() -> historyStore.addHistory(pageUrl, pageTitle), "riven-history").start();
                }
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
                if (MediaSniffer.detect(url, null) != null) mainHandler.post(() -> updateMediaChip());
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
        public void onShowCustomView(View view, CustomViewCallback callback) {
            if (fullscreenView != null) {
                callback.onCustomViewHidden();
                return;
            }
            fullscreenView = view;
            fullscreenCallback = callback;
            rootLayout.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            updateChromeMode();
        }

        @Override
        public void onHideCustomView() {
            if (fullscreenView == null) return;
            rootLayout.removeView(fullscreenView);
            fullscreenView = null;
            if (fullscreenCallback != null) {
                fullscreenCallback.onCustomViewHidden();
                fullscreenCallback = null;
            }
            updateChromeMode();
        }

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

    private String devtoolsJs() {
        if (cachedDevtoolsJs == null) cachedDevtoolsJs = loadAsset("riven/devtools.js");
        return cachedDevtoolsJs;
    }

    /** Console line forwarded from a page's devtools hook. Runs on the UI thread. */
    public void onConsoleLog(WebView web, String level, String message) {
        Tab tab = tabFor(web);
        if (tab == null) return;
        String lvl = level == null || level.isEmpty() ? "log" : level;
        String msg = message == null ? "" : message;
        synchronized (tab.logs) {
            if (tab.logs.size() >= 300) tab.logs.remove(0);
            tab.logs.add("[" + lvl + "] " + msg);
        }
        if (devtoolsShowing && tab == current) renderConsole(tab);
        for (Map.Entry<WebView, WebView> e : devtoolsTargets.entrySet()) {
            if (e.getValue() == web) {
                final WebView dev = e.getKey();
                dev.post(() -> dev.evaluateJavascript(
                        "window.__rivenDevtoolsLog && window.__rivenDevtoolsLog("
                                + JSONObject.quote(lvl) + "," + JSONObject.quote(msg) + ");", null));
            }
        }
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
        if (urlIcon != null) {
            boolean priv = current != null && current.incognito;
            urlIcon.setImageResource(R.drawable.ic_shield);
            urlIcon.setImageTintList(ColorStateList.valueOf(priv ? Color.WHITE : getColor(R.color.ink)));
        }
        if (shieldBadge == null) return;
        boolean on = adBlocker.isEnabled();
        int blocked = current == null ? 0 : current.blocked;
        if (!on || blocked <= 0) {
            shieldBadge.setVisibility(View.GONE);
            return;
        }
        shieldBadge.setText(blocked > 99 ? "99" : String.valueOf(blocked));
        shieldBadge.setVisibility(View.VISIBLE);
    }

    public void searchFromHome(String query) {
        if (query == null || query.trim().isEmpty()) return;
        if (current == null || !isHome(current.url)) return;
        navigateFromOmnibox(query);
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
        final String[] actions = {
                "Block lists & toggles",
                adBlocker.isEnabled() ? "Turn off all blocking" : "Turn on blocking",
                "Reset counters"
        };
        new GlassDialog.Builder(this)
                .setTitle("Riven Shields")
                .setMessage(msg)
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        showBlockListsDialog();
                    } else if (which == 1) {
                        adBlocker.setEnabled(!adBlocker.isEnabled());
                        updateShield();
                        toast(adBlocker.isEnabled() ? "Ad blocking enabled" : "Ad blocking disabled");
                    } else if (which == 2) {
                        adBlocker.resetCount();
                        if (current != null) current.blocked = 0;
                        updateShield();
                        toast("Counters reset");
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    /** Individually togglable block lists / listeners. */
    private void showBlockListsDialog() {
        final String[] items = {
                (adBlocker.builtinEnabled() ? "ON  ·  " : "OFF  ·  ") + "Built-in filter list — "
                        + adBlocker.builtinRuleCount() + " rules",
                (adBlocker.customEnabled() ? "ON  ·  " : "OFF  ·  ") + "Custom filters — "
                        + adBlocker.customRuleCount() + " rules",
                (adBlocker.importedEnabled() ? "ON  ·  " : "OFF  ·  ") + "Imported filter list — "
                        + adBlocker.importedRuleCount() + " rules",
                (prefs.cosmeticEnabled() ? "ON  ·  " : "OFF  ·  ") + "Hide ad placeholders (cosmetic) — "
                        + adBlocker.cosmeticCount() + " rules",
                (adBlocker.isEnabled() ? "ON  ·  " : "OFF  ·  ") + "Network blocking (master)"
        };
        new GlassDialog.Builder(this)
                .setTitle("Block lists & toggles")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: adBlocker.setBuiltinEnabled(!adBlocker.builtinEnabled()); break;
                        case 1: adBlocker.setCustomEnabled(!adBlocker.customEnabled()); break;
                        case 2: adBlocker.setImportedEnabled(!adBlocker.importedEnabled()); break;
                        case 3: prefs.setCosmeticEnabled(!prefs.cosmeticEnabled()); break;
                        case 4: adBlocker.setEnabled(!adBlocker.isEnabled()); break;
                        default: break;
                    }
                    updateShield();
                    showBlockListsDialog();
                })
                .setNegativeButton("Close", null)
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
            b.setMessage("No extensions installed.\n\nInstall content-script extensions straight from the Chrome Web Store, import a .zip/.crx/.user.js, or install the bundled samples.");
        } else {
            b.setItems(labels, (d, which) -> showExtensionActions(list.get(which)));
        }
        b.setPositiveButton("Add extension", (d, w) -> showAddExtensionDialog());
        b.setNegativeButton("Close", null);
        b.show();
    }

    private void showAddExtensionDialog() {
        final String[] items = {
                "Install from Chrome Web Store",
                "Import .zip / .crx / .user.js",
                "Install bundled samples"
        };
        new GlassDialog.Builder(this)
                .setTitle("Add extension")
                .setItems(items, (d, which) -> {
                    if (which == 0) showWebStoreDialog();
                    else if (which == 1) pickExtensionFile();
                    else if (which == 2) installSamples();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showWebStoreDialog() {
        final EditText input = new EditText(this);
        input.setHint("chromewebstore.google.com/detail/… or extension ID");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);
        input.setTextSize(14);
        input.setBackgroundResource(R.drawable.bg_input_pill);
        int pad = dp(13);
        input.setPadding(pad, pad, pad, pad);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(2), dp(4), dp(2), 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new GlassDialog.Builder(this)
                .setTitle("Chrome Web Store")
                .setMessage("Paste a Chrome Web Store link or the 32-character extension ID. Riven fetches the signed CRX from Google's update service and installs its content scripts and CSS.\n\nExtensions that depend on a background service worker, popup UI or privileged chrome.* APIs will install but cannot run their background logic.")
                .setView(wrap)
                .setPositiveButton("Install", (d, w) -> {
                    String text = input.getText().toString().trim();
                    if (!text.isEmpty()) installFromWebStore(text);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void installFromWebStore(final String input) {
        String id = ExtensionManager.extractStoreId(input);
        if (id == null) {
            toast("That is not a valid Chrome Web Store link or extension ID");
            return;
        }
        toast("Fetching extension from Chrome Web Store…");
        new Thread(() -> {
            try {
                ExtensionManager.Extension ext = extensionManager.installFromChromeWebStore(id);
                mainHandler.post(() -> {
                    updateExtensionBadge();
                    toast("Installed " + ext.name + " v" + ext.version);
                    showExtensionsDialog();
                });
            } catch (Exception e) {
                mainHandler.post(() -> toast("Install failed: " + e.getMessage()));
            }
        }, "riven-cws-install").start();
    }

    private void showExtensionActions(final ExtensionManager.Extension ext) {
        boolean enabled = extensionManager.isEnabled(ext);
        String[] actions = {enabled ? "Disable" : "Enable", "Uninstall", "Cancel"};
        new GlassDialog.Builder(this)
                .setTitle(ext.name)
                .setMessage("Version " + ext.version + (ext.userscript ? " · userscript" : " · Manifest V" + ext.manifestVersion)
                        + (ext.description.isEmpty() ? "" : "\n" + ext.description))
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        extensionManager.setEnabled(ext, !enabled);
                        toast(ext.name + (enabled ? " disabled" : " enabled"));
                        updateExtensionBadge();
                        refreshInternalPage("extensions.html");
                    } else if (which == 1) {
                        extensionManager.uninstall(ext);
                        toast("Uninstalled " + ext.name);
                        updateExtensionBadge();
                        refreshInternalPage("extensions.html");
                    }
                })
                .show();
    }

    private void refreshInternalPage(String asset) {
        for (Tab t : tabs) {
            if (t.url != null && t.url.contains("assets/riven/" + asset)) {
                t.web.evaluateJavascript("window.__rivenRefresh && window.__rivenRefresh();", null);
            }
        }
    }

    private void installSamples() {
        new Thread(() -> {
            try {
                ExtensionManager.Extension a = extensionManager.installBundledSample();
                ExtensionManager.Extension b = extensionManager.installBundledUserscript();
                mainHandler.post(() -> {
                    updateExtensionBadge();
                    toast("Installed: " + a.name + " + " + b.name);
                    refreshInternalPage("extensions.html");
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
                    updateExtensionBadge();
                    toast("Installed " + ext.name + " v" + ext.version);
                    refreshInternalPage("extensions.html");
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
                    .setTitle("Detected media")
                    .setMessage("No media streams detected yet.\n\nRiven watches network requests automatically; when a page loads HLS (.m3u8), DASH (.mpd), MP4 or audio, a floating pill appears above the navigation bar.")
                    .setPositiveButton("OK", null)
                    .setNeutralButton("Clear", (d, w) -> {
                        mediaSniffer.clear();
                        updateMediaChip();
                        toast("Media list cleared");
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
                .setTitle("Detected media (" + items.size() + ")")
                .setItems(labels, (d, which) -> showMediaActions(items.get(which)))
                .setNeutralButton("Clear", (d, w) -> {
                    mediaSniffer.clear();
                    updateMediaChip();
                    toast("Media list cleared");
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
        openInternal("riven://settings");
    }

    // ----------------------------------------------------- search engines

    private void showSearchEngineDialog() {
        final List<SearchEngines.Engine> engines = SearchEngines.all(prefs);
        final String[] labels = new String[engines.size()];
        for (int i = 0; i < engines.size(); i++) {
            SearchEngines.Engine e = engines.get(i);
            labels[i] = e.name + (e.custom ? "  ·  custom" : "") + "\n" + truncate(e.template, 64);
        }
        final int selected = SearchEngines.selectedIndex(prefs);
        final boolean hasCustom = engines.size() > SearchEngines.builtinCount();
        GlassDialog.Builder b = new GlassDialog.Builder(this)
                .setTitle("Search engine")
                .setSingleChoiceItems(labels, selected, (d, which) -> {
                    prefs.setSearchEngine(which);
                    toast("Search engine: " + SearchEngines.all(prefs).get(which).name);
                })
                .setPositiveButton("Add engine", (d, w) -> showAddSearchEngineDialog())
                .setNegativeButton("Close", null);
        if (hasCustom) {
            b.setNeutralButton("Remove custom", (d, w) -> showRemoveSearchEngineDialog());
        }
        b.show();
    }

    private void showAddSearchEngineDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditText nameInput = pillInput("Engine name", InputType.TYPE_CLASS_TEXT, false);
        final EditText tplInput = pillInput("https://example.com/search?q=%s", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, false);
        box.addView(nameInput);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(8);
        box.addView(tplInput, tlp);
        new GlassDialog.Builder(this)
                .setTitle("Add search engine")
                .setMessage("Search URL template — use %s (or {query}) where the search terms go. It must start with http:// or https://.")
                .setView(box)
                .setPositiveButton("Add", (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    String tpl = tplInput.getText().toString().trim();
                    int idx = SearchEngines.addCustom(prefs, name, tpl);
                    if (idx < 0) {
                        toast("Enter a name and a URL containing %s");
                        return;
                    }
                    prefs.setSearchEngine(idx);
                    toast("Added " + SearchEngines.all(prefs).get(idx).name);
                    showSearchEngineDialog();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showRemoveSearchEngineDialog() {
        final List<SearchEngines.Engine> all = SearchEngines.all(prefs);
        int customCount = all.size() - SearchEngines.builtinCount();
        if (customCount <= 0) return;
        final String[] names = new String[customCount];
        for (int i = 0; i < customCount; i++) names[i] = all.get(SearchEngines.builtinCount() + i).name;
        new GlassDialog.Builder(this)
                .setTitle("Remove custom engine")
                .setItems(names, (d, which) -> {
                    SearchEngines.removeCustom(prefs, which);
                    toast("Removed " + names[which]);
                    showSearchEngineDialog();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText pillInput(String hint, int inputType, boolean password) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setInputType(inputType | (password ? InputType.TYPE_TEXT_VARIATION_PASSWORD : 0));
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        input.setTypeface(getResources().getFont(R.font.inter));
        input.setTextColor(getColor(R.color.ink));
        input.setHintTextColor(getColor(R.color.ink_faint));
        input.setBackgroundResource(R.drawable.bg_input_pill);
        int pad = dp(13);
        input.setPadding(pad, pad, pad, pad);
        return input;
    }

    // --------------------------------------------------- password manager

    private void showPasswordsDialog() {
        final List<PasswordStore.Entry> entries = passwordStore.list();
        final List<PasswordStore.Entry> matches = current == null || !UrlUtils.isHttp(current.url)
                ? new ArrayList<>() : passwordStore.forHost(UrlUtils.host(current.url));
        GlassDialog.Builder b = new GlassDialog.Builder(this)
                .setTitle("Passwords (" + entries.size() + " saved)")
                .setPositiveButton("Add password", (d, w) -> showPasswordEditDialog(null))
                .setNegativeButton("Close", null);
        if (entries.isEmpty()) {
            b.setMessage("No saved passwords yet.\n\nPasswords are encrypted with an AES-256-GCM key kept in AndroidKeyStore and never leave this device. Fill them on a login page from this sheet.");
        } else {
            String[] labels = new String[entries.size()];
            for (int i = 0; i < entries.size(); i++) {
                PasswordStore.Entry e = entries.get(i);
                boolean match = false;
                for (PasswordStore.Entry m : matches) if (m.id == e.id) { match = true; break; }
                labels[i] = (match ? "● " : "") + e.site
                        + (e.username.isEmpty() ? "" : "  ·  " + e.username)
                        + (match ? "\nMatches this page" : "");
            }
            b.setItems(labels, (d, which) -> showPasswordActions(entries.get(which)));
        }
        b.show();
    }

    private void showPasswordActions(final PasswordStore.Entry entry) {
        final boolean canFill = current != null && UrlUtils.isHttp(current.url);
        final String[] actions = {
                canFill ? "Fill on this page" : "Fill (open a login page first)",
                "Copy username",
                "Copy password",
                "Edit",
                "Delete",
                "Cancel"
        };
        new GlassDialog.Builder(this)
                .setTitle(entry.site)
                .setMessage("Username: " + (entry.username.isEmpty() ? "—" : entry.username)
                        + "\nPassword: " + (entry.password.isEmpty() ? "(unavailable)" : "••••••••••••"))
                .setItems(actions, (d, which) -> {
                    switch (which) {
                        case 0:
                            if (canFill) fillPasswordOnPage(entry);
                            break;
                        case 1:
                            if (!entry.username.isEmpty()) copyToClipboard(entry.username);
                            else toast("No username saved");
                            break;
                        case 2:
                            if (!entry.password.isEmpty()) copyToClipboard(entry.password);
                            else toast("Password unavailable");
                            break;
                        case 3:
                            showPasswordEditDialog(entry);
                            break;
                        case 4:
                            if (passwordStore.delete(entry.id)) {
                                toast("Deleted " + entry.site);
                                showPasswordsDialog();
                            } else {
                                toast("Delete failed");
                            }
                            break;
                        default:
                            break;
                    }
                })
                .show();
    }

    private void showPasswordEditDialog(final PasswordStore.Entry existing) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditText siteInput = pillInput("Site (e.g. github.com)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, false);
        final EditText userInput = pillInput("Username or email", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, false);
        final EditText passInput = pillInput("Password", InputType.TYPE_CLASS_TEXT, true);
        if (existing != null) {
            siteInput.setText(existing.site);
            userInput.setText(existing.username);
            passInput.setText(existing.password);
        }
        box.addView(siteInput);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(8);
        box.addView(userInput, lp2);
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp3.topMargin = dp(8);
        box.addView(passInput, lp3);
        new GlassDialog.Builder(this)
                .setTitle(existing == null ? "Add password" : "Edit password")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String site = siteInput.getText().toString().trim();
                    String user = userInput.getText().toString().trim();
                    String pass = passInput.getText().toString();
                    if (site.isEmpty()) {
                        toast("Site is required");
                        return;
                    }
                    if (pass.isEmpty()) {
                        toast("Password is required");
                        return;
                    }
                    PasswordStore.Entry e = existing == null ? new PasswordStore.Entry() : existing;
                    e.site = site;
                    e.username = user;
                    e.password = pass;
                    if (passwordStore.save(e)) {
                        toast("Saved password for " + site);
                        showPasswordsDialog();
                    } else {
                        toast("Could not encrypt password — not saved");
                    }
                })
                .setNeutralButton("Generate", (d, w) -> passInput.setText(PasswordStore.generatePassword()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void fillPasswordOnPage(final PasswordStore.Entry entry) {
        if (current == null || !UrlUtils.isHttp(current.url)) {
            toast("Open a login page first");
            return;
        }
        if (entry.username.isEmpty() || entry.password.isEmpty()) {
            toast("This entry has no usable credentials");
            return;
        }
        final Tab tab = current;
        String js = "(function(u,p){"
                + "try{"
                + "var pw=document.querySelector('input[type=password]');"
                + "if(!pw){return 'no-password-field';}"
                + "function set(el,v){try{var d=Object.getOwnPropertyDescriptor(el.__proto__,'value');if(d&&d.set)d.set.call(el,v);else el.value=v;}catch(e){el.value=v;}"
                + "el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}"
                + "var user=null;var scope=pw.form||document;var inputs=scope.querySelectorAll('input');"
                + "for(var i=0;i<inputs.length;i++){var el=inputs[i];if(el===pw)break;var t=(el.type||'text').toLowerCase();"
                + "if((t==='text'||t==='email'||t==='tel')&&el.offsetParent!==null)user=el;}"
                + "if(u&&user)set(user,u);set(pw,p);pw.focus();return 'filled';"
                + "}catch(e){return 'error:'+e.message;}"
                + "})(" + JSONObject.quote(entry.username) + "," + JSONObject.quote(entry.password) + ")";
        tab.web.evaluateJavascript(js, value -> {
            if (value != null && value.contains("filled")) toast("Filled credentials for " + entry.site);
            else toast("No login form found on this page");
        });
    }

    private void applyDevtoolsSetting() {
        boolean on = prefs.devtoolsEnabled();
        WebView.setWebContentsDebuggingEnabled(on);
        toast(on ? "DevTools & remote debugging on" : "DevTools & remote debugging off");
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
                .setMessage("Downloads an ABP-format filter list (max 8 MB) into the Imported list. Toggle it under Block lists. Large lists may slow page loads.")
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
                prefs.setBlockImported(true);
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
            String guessed = URLUtil.guessFileName(url, contentDisposition, mimetype);
            String fileName = Downloader.safeFileName(guessed);
            String cookie = CookieManager.getInstance().getCookie(url);
            String ref = current != null ? current.url : null;
            if (!UrlUtils.isHttp(ref)) ref = null;
            Downloader.Entry entry = downloader.enqueue(url, fileName, mimetype, userAgent, cookie, ref);
            toast("Downloading " + entry.fileName + " with up to " + Downloader.CHUNKS + " chunks");
            updateDownloadChip();
        } catch (Exception e) {
            toast("Download failed: " + e.getMessage());
        }
    }

    private void openDownloadsUi() {
        showDownloadsDialog();
    }

    private void showDownloadsDialog() {
        downloadsDialogShowing = true;
        downloadsDir = "Download/Riven/";
        reloadDownloadsDirCache();
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (getResources().getDisplayMetrics().heightPixels * 0.5f)));
        downloadsList = new LinearLayout(this);
        downloadsList.setOrientation(LinearLayout.VERTICAL);
        downloadsList.setPadding(dp(2), dp(2), dp(2), dp(6));
        sv.addView(downloadsList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Dialog d = new GlassDialog.Builder(this)
                .setTitle("Downloads")
                .setView(sv)
                .setPositiveButton("Close", null)
                .setNeutralButton("Clear finished", (dd, w) -> {
                    downloader.clearFinished();
                    showDownloadsDialog();
                })
                .show();
        d.setOnDismissListener(di -> {
            downloadsDialogShowing = false;
            downloadsList = null;
        });
        refreshDownloadsRows();
    }

    private void reloadDownloadsDirCache() {
        dirCache = queryDownloadDir();
    }

    private List<DirFile> queryDownloadDir() {
        List<DirFile> out = new ArrayList<>();
        try (Cursor c = getContentResolver().query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        MediaStore.MediaColumns.SIZE,
                        MediaStore.MediaColumns.DATE_ADDED,
                        MediaStore.MediaColumns.MIME_TYPE
                },
                MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                new String[]{"Download/Riven/%"},
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (c == null) return out;
            while (c.moveToNext()) {
                DirFile f = new DirFile();
                long id = c.getLong(0);
                f.name = c.getString(1);
                f.relPath = c.getString(2);
                if (f.relPath != null && !f.relPath.endsWith("/")) f.relPath += "/";
                f.size = c.getLong(3);
                f.date = c.getLong(4) * 1000L;
                f.mime = c.getString(5);
                if (f.mime == null || f.mime.isEmpty()) f.mime = Downloader.guessMime(f.name);
                f.uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id).toString();
                out.add(f);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTypeface(getResources().getFont(R.font.inter), Typeface.BOLD);
        tv.setLetterSpacing(0.1f);
        tv.setTextColor(getColor(R.color.ink_soft));
        tv.setPadding(dp(6), dp(12), dp(6), dp(5));
        return tv;
    }

    private void refreshDownloadsRows() {
        if (downloadsList == null) return;
        downloadsList.removeAllViews();
        Typeface inter = getResources().getFont(R.font.inter);

        List<Downloader.Entry> active = new ArrayList<>();
        for (Downloader.Entry e : downloader.entries()) {
            if (e.status == Downloader.STATUS_QUEUED || e.status == Downloader.STATUS_RUNNING) active.add(e);
        }
        if (!active.isEmpty()) {
            downloadsList.addView(sectionLabel("ACTIVE"));
            for (Downloader.Entry e : active) downloadsList.addView(activeDownloadRow(e, inter));
        }

        // Directory browser for Download/Riven/
        final String base = "Download/Riven/";
        if (!downloadsDir.startsWith(base)) downloadsDir = base;
        downloadsList.addView(sectionLabel("FOLDER  ·  " + downloadsDir));

        if (!downloadsDir.equals(base)) {
            TextView up = new TextView(this);
            up.setText("↑  Up one folder");
            up.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            up.setTypeface(inter, Typeface.BOLD);
            up.setTextColor(getColor(R.color.accent));
            up.setPadding(dp(12), dp(11), dp(12), dp(11));
            up.setBackgroundResource(R.drawable.bg_row);
            up.setClickable(true);
            String parent = downloadsDir.substring(0, downloadsDir.lastIndexOf('/', downloadsDir.length() - 2) + 1);
            if (!parent.startsWith(base)) parent = base;
            final String parentDir = parent;
            up.setOnClickListener(v -> {
                downloadsDir = parentDir;
                refreshDownloadsRows();
            });
            downloadsList.addView(up);
        }

        java.util.LinkedHashSet<String> subdirs = new java.util.LinkedHashSet<>();
        List<DirFile> files = new ArrayList<>();
        for (DirFile f : dirCache) {
            if (f.relPath == null || !f.relPath.startsWith(downloadsDir)) continue;
            String rest = f.relPath.substring(downloadsDir.length());
            if (rest.isEmpty()) {
                files.add(f);
            } else {
                int slash = rest.indexOf('/');
                String seg = slash >= 0 ? rest.substring(0, slash) : rest;
                if (!seg.isEmpty()) subdirs.add(seg);
            }
        }
        for (final String dir : subdirs) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(11), dp(12), dp(11));
            row.setBackgroundResource(R.drawable.bg_row);
            TextView tv = new TextView(this);
            tv.setText("▸  " + dir + "/");
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            tv.setTypeface(inter, Typeface.BOLD);
            tv.setTextColor(getColor(R.color.ink));
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                downloadsDir = downloadsDir + dir + "/";
                refreshDownloadsRows();
            });
            downloadsList.addView(row);
        }
        for (final DirFile f : files) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackgroundResource(R.drawable.bg_row);
            TextView name = new TextView(this);
            name.setText(f.name);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            name.setTypeface(inter, Typeface.BOLD);
            name.setTextColor(getColor(R.color.ink));
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            TextView meta = new TextView(this);
            String when = android.text.format.DateFormat.getDateFormat(this).format(new java.util.Date(f.date))
                    + " " + android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(f.date));
            meta.setText(humanSize(f.size) + "  ·  " + when + "  ·  " + f.mime);
            meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            meta.setTypeface(inter);
            meta.setTextColor(getColor(R.color.ink_soft));
            row.addView(name);
            row.addView(meta);
            row.setClickable(true);
            row.setOnClickListener(v -> showFileActions(f));
            downloadsList.addView(row);
        }
        if (active.isEmpty() && subdirs.isEmpty() && files.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("This folder is empty.\n\nDownloads land in Download/Riven/ and are fetched in up to "
                    + Downloader.CHUNKS + " parallel chunks. Extracted archives appear in their own subfolder here.");
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            empty.setTypeface(inter);
            empty.setTextColor(getColor(R.color.ink_soft));
            empty.setLineSpacing(dp(3), 1.15f);
            empty.setPadding(dp(8), dp(10), dp(8), dp(10));
            downloadsList.addView(empty);
        }
    }

    private View activeDownloadRow(final Downloader.Entry e, Typeface inter) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(12), dp(11), dp(12), dp(11));
        row.setBackgroundResource(R.drawable.bg_row);
        long total = e.totalBytes;
        int pct = total > 0 ? (int) Math.min(100, e.downloadedBytes * 100 / total) : 0;
        TextView title = new TextView(this);
        title.setText(e.fileName + "  ·  " + pct + "%");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        title.setTypeface(inter, Typeface.BOLD);
        title.setTextColor(getColor(R.color.ink));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.addView(title);

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(pct * 10);
        bar.setProgressTintList(ColorStateList.valueOf(getColor(R.color.accent)));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#1415161A")));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(5));
        blp.topMargin = dp(7);
        row.addView(bar, blp);

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        TextView meta = new TextView(this);
        String chunks = e.chunkCount > 1 ? (e.chunkCount + " chunks") : "1 stream";
        meta.setText(chunks + "  ·  " + humanSize(e.downloadedBytes) + " / "
                + (total > 0 ? humanSize(total) : "?"));
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        meta.setTypeface(inter);
        meta.setTextColor(getColor(R.color.ink_soft));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mlp.topMargin = dp(6);
        foot.addView(meta, mlp);

        TextView cancel = new TextView(this);
        cancel.setText("Cancel");
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        cancel.setTypeface(inter, Typeface.BOLD);
        cancel.setTextColor(getColor(R.color.ink));
        cancel.setBackgroundResource(R.drawable.bg_small_btn);
        cancel.setPadding(dp(14), dp(7), dp(14), dp(7));
        cancel.setClickable(true);
        cancel.setOnClickListener(v -> {
            downloader.cancel(e);
            updateDownloadChip();
            refreshDownloadsRows();
        });
        foot.addView(cancel);
        row.addView(foot);
        return row;
    }

    private void showFileActions(final DirFile f) {
        String[] actions = {"Open", "Share", "Delete", "Cancel"};
        new GlassDialog.Builder(this)
                .setTitle(f.name)
                .setMessage(humanSize(f.size) + " · " + f.mime + "\n" + f.relPath)
                .setItems(actions, (d, which) -> {
                    if (which == 0) openDirFile(f);
                    else if (which == 1) shareDirFile(f);
                    else if (which == 2) deleteDirFile(f);
                })
                .show();
    }

    private void openDirFile(DirFile f) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.parse(f.uri), f.mime == null || f.mime.isEmpty() ? "*/*" : f.mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            toast("No app can open this file");
        }
    }

    private void shareDirFile(DirFile f) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(f.mime == null || f.mime.isEmpty() ? "*/*" : f.mime);
            send.putExtra(Intent.EXTRA_STREAM, Uri.parse(f.uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Share file"));
        } catch (Exception e) {
            toast("No share target");
        }
    }

    private void deleteDirFile(DirFile f) {
        Uri uri = Uri.parse(f.uri);
        boolean removed = false;
        for (Downloader.Entry e : downloader.entries()) {
            if (uri.toString().equals(e.contentUri)) {
                downloader.remove(e);
                removed = true;
            }
        }
        if (!removed) {
            try {
                getContentResolver().delete(uri, null, null);
            } catch (Exception e) {
                toast("Delete failed: " + e.getMessage());
                return;
            }
            downloader.notifyExternalChange();
        }
        reloadDownloadsDirCache();
        refreshDownloadsRows();
        toast("Deleted " + f.name);
    }

    // ------------------------------------------------------------- devtools

    private void showDevtoolsDialog() {
        final Tab tab = current;
        if (tab == null) return;
        final Typeface inter = getResources().getFont(R.font.inter);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        TextView info = new TextView(this);
        info.setText((prefs.devtoolsEnabled()
                ? "Remote debugging ON · connect Chrome desktop via chrome://inspect over adb."
                : "Remote debugging OFF · enable it in Settings.")
                + "\nConsole output for this tab and a JS prompt that runs in the page.");
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        info.setTypeface(inter);
        info.setTextColor(getColor(R.color.ink_soft));
        info.setLineSpacing(dp(2), 1.15f);
        root.addView(info);

        devtoolsScroll = new ScrollView(this);
        devtoolsList = new LinearLayout(this);
        devtoolsList.setOrientation(LinearLayout.VERTICAL);
        devtoolsList.setPadding(dp(10), dp(10), dp(10), dp(10));
        devtoolsList.setBackgroundResource(R.drawable.bg_input_pill);
        devtoolsScroll.addView(devtoolsList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200));
        slp.topMargin = dp(10);
        root.addView(devtoolsScroll, slp);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = new EditText(this);
        input.setHint("Run JavaScript in this tab…");
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        input.setTypeface(Typeface.MONOSPACE);
        input.setTextColor(getColor(R.color.ink));
        input.setHintTextColor(getColor(R.color.ink_faint));
        input.setBackgroundResource(R.drawable.bg_input_pill);
        int ip = dp(12);
        input.setPadding(ip, ip, ip, ip);
        final TextView run = new TextView(this);
        run.setText("Run");
        run.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        run.setTypeface(inter, Typeface.BOLD);
        run.setTextColor(Color.WHITE);
        run.setBackgroundResource(R.drawable.bg_pill_dark);
        run.setPadding(dp(16), dp(10), dp(16), dp(10));
        run.setClickable(true);
        run.setOnClickListener(v -> {
            final String js = input.getText().toString();
            if (js.trim().isEmpty()) return;
            input.setText("");
            tab.logs.add("› " + js);
            tab.web.evaluateJavascript(js, value -> {
                tab.logs.add("← " + (value == null ? "undefined" : value));
                renderConsole(tab);
            });
            renderConsole(tab);
        });
        input.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                run.performClick();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        inputRow.addView(input, ilp);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.leftMargin = dp(8);
        inputRow.addView(run, rlp);
        LinearLayout.LayoutParams irlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        irlp.topMargin = dp(8);
        root.addView(inputRow, irlp);

        devtoolsShowing = true;
        Dialog d = new GlassDialog.Builder(this)
                .setTitle("DevTools")
                .setView(root)
                .setNeutralButton("Clear", (dd, w) -> {
                    tab.logs.clear();
                    showDevtoolsDialog();
                })
                .setPositiveButton("Close", null)
                .show();
        d.setOnDismissListener(di -> {
            devtoolsShowing = false;
            devtoolsList = null;
            devtoolsScroll = null;
        });
        renderConsole(tab);
    }

    private void renderConsole(Tab tab) {
        if (devtoolsList == null || tab == null) return;
        devtoolsList.removeAllViews();
        Typeface mono = Typeface.MONOSPACE;
        if (tab.logs.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No console output yet.");
            empty.setTypeface(mono);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            empty.setTextColor(getColor(R.color.ink_faint));
            devtoolsList.addView(empty);
        } else {
            for (String line : tab.logs) {
                TextView tv = new TextView(this);
                tv.setText(line);
                tv.setTypeface(mono);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                tv.setLineSpacing(dp(2), 1.1f);
                int color = getColor(R.color.ink);
                if (line.startsWith("[error]")) color = Color.parseColor("#C0392B");
                else if (line.startsWith("[warn]")) color = Color.parseColor("#B7791F");
                else if (line.startsWith("›")) color = getColor(R.color.accent);
                else if (line.startsWith("←")) color = Color.parseColor("#0F8A6C");
                tv.setTextColor(color);
                tv.setPadding(dp(2), dp(2), dp(2), dp(2));
                devtoolsList.addView(tv);
            }
        }
        if (devtoolsScroll != null) devtoolsScroll.post(() -> devtoolsScroll.fullScroll(View.FOCUS_DOWN));
    }

    // ----------------------------------------------------------------- menu

    private void showMenu() {
        final Dialog dialog = new Dialog(this, R.style.DialogTheme);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.bg_sheet);
        sheet.setPadding(dp(12), dp(8), dp(12), dp(12));

        // Drag handle
        View handle = new View(this);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(42), dp(4));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.bottomMargin = dp(10);
        handle.setLayoutParams(hl);
        GradientDrawable hd = new GradientDrawable();
        hd.setColor(Color.parseColor("#D5D5DA"));
        hd.setCornerRadius(dp(3));
        handle.setBackground(hd);
        sheet.addView(handle);

        // White card: 4 tiles + default-browser row + extra row + Settings row
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_sheet_card);
        card.setPadding(dp(12), dp(12), dp(12), dp(10));

        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        String[] tileLabels = {"Favourites", "History", "Downloads", "Playlist"};
        int[] tileIcons = {R.drawable.ic_heart_plus, R.drawable.ic_history, R.drawable.ic_download, R.drawable.ic_play};
        Runnable[] tileActions = {
                this::showBookmarksDialog,
                this::showHistoryDialog,
                () -> showDownloadsDialog(),
                this::showMediaDialog
        };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setBackgroundResource(R.drawable.bg_sheet_tile);
            tile.setPadding(dp(4), dp(14), dp(4), dp(12));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) tl.leftMargin = dp(8);
            tile.setLayoutParams(tl);
            tile.setClickable(true);
            ImageView iv = new ImageView(this);
            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(24), dp(24)));
            iv.setImageResource(tileIcons[i]);
            iv.setImageTintList(ColorStateList.valueOf(getColor(R.color.accent)));
            tile.addView(iv);
            TextView tv = new TextView(this);
            tv.setText(tileLabels[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            tv.setTextColor(getColor(R.color.ink));
            tv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tll = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tll.topMargin = dp(7);
            tile.addView(tv, tll);
            tile.setOnClickListener(v -> {
                dialog.dismiss();
                tileActions[idx].run();
            });
            tiles.addView(tile);
        }
        card.addView(tiles);

        // Tinted default-browser row
        LinearLayout defRow = menuRow("Set Riven as Default Browser", R.drawable.ic_shield, R.drawable.bg_row_accent, true);
        defRow.setOnClickListener(v -> {
            dialog.dismiss();
            openDefaultBrowserSettings();
        });
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.topMargin = dp(12);
        card.addView(defRow, dl);

        LinearLayout extraRow = menuRow("Passwords & autofill", R.drawable.ic_lock, R.drawable.bg_row_light, false);
        extraRow.setOnClickListener(v -> {
            dialog.dismiss();
            showPasswordsDialog();
        });
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        el.topMargin = dp(8);
        card.addView(extraRow, el);

        LinearLayout settingsRow = menuRow("Settings", R.drawable.ic_gear, R.drawable.bg_row_light, false);
        settingsRow.setOnClickListener(v -> {
            dialog.dismiss();
            openInternal("riven://settings");
        });
        card.addView(settingsRow, el);

        sheet.addView(card);

        // Second card: quick actions (extras that used to live in the old list menu)
        LinearLayout extra = new LinearLayout(this);
        extra.setOrientation(LinearLayout.VERTICAL);
        extra.setBackgroundResource(R.drawable.bg_sheet_card);
        extra.setPadding(dp(6), dp(4), dp(6), dp(4));
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        xl.topMargin = dp(10);
        String[] extras = {
                "New tab", "New private tab", "DevTools", "Find in page", "Share this page", "Fullscreen"
        };
        Runnable[] extraActions = {
                () -> createTab(null, true),
                () -> { createTab(null, true, true); toast("Private tab · history and form data are not saved"); },
                this::openDevtoolsFromMenu,
                this::showFindDialog,
                this::shareCurrentPage,
                this::toggleImmersiveForMenu
        };
        for (int i = 0; i < extras.length; i++) {
            final int idx = i;
            TextView row = new TextView(this);
            row.setText(extras[i]);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            row.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            row.setTextColor(getColor(R.color.ink));
            row.setPadding(dp(14), dp(11), dp(14), dp(11));
            row.setOnClickListener(v -> {
                dialog.dismiss();
                extraActions[idx].run();
            });
            extra.addView(row);
        }
        LinearLayout.LayoutParams exlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        exlp.topMargin = dp(10);
        sheet.addView(extra, exlp);

        // Bottom pill: forward, bookmark+, close, extensions, refresh
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setBackgroundResource(R.drawable.bg_nav_white);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(4), dp(2), dp(4), dp(2));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        pl.topMargin = dp(10);
        int[] pillIcons = {R.drawable.ic_arrow_forward, R.drawable.ic_heart_plus, R.drawable.ic_power,
                R.drawable.ic_extensions, R.drawable.ic_refresh};
        Runnable[] pillActions = {
                () -> { if (current != null && current.web.canGoForward()) current.web.goForward(); },
                this::bookmarkCurrentPage,
                this::closeCurrentTabFromMenu,
                () -> openInternal("riven://extensions"),
                () -> { if (current != null) current.web.reload(); }
        };
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            iv.setLayoutParams(il);
            iv.setPadding(dp(15), dp(15), dp(15), dp(15));
            iv.setImageResource(pillIcons[i]);
            iv.setImageTintList(ColorStateList.valueOf(getColor(R.color.ink)));
            if (i == 0 || i == 2) iv.setAlpha(0.42f);
            iv.setOnClickListener(v -> {
                dialog.dismiss();
                pillActions[idx].run();
            });
            pill.addView(iv);
        }
        sheet.addView(pill, pl);

        dialog.setContentView(sheet);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            w.setAttributes(lp);
            w.setDimAmount(0.45f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
        Window sw = dialog.getWindow();
        if (sw != null) {
            sw.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sw.setGravity(Gravity.BOTTOM);
        }
    }

    private LinearLayout menuRow(String label, int iconRes, int bgRes, boolean accent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(bgRes);
        row.setPadding(dp(14), dp(14), dp(14), dp(14));
        ImageView iv = new ImageView(this);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
        iv.setImageResource(iconRes);
        iv.setImageTintList(ColorStateList.valueOf(accent ? getColor(R.color.accent) : getColor(R.color.ink)));
        row.addView(iv);
        TextView tv = new TextView(this);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = dp(12);
        tv.setLayoutParams(tl);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(Typeface.create("sans-serif", accent ? Typeface.BOLD : Typeface.NORMAL));
        tv.setTextColor(accent ? getColor(R.color.accent) : getColor(R.color.ink));
        row.addView(tv);
        ImageView ext = new ImageView(this);
        ext.setLayoutParams(new LinearLayout.LayoutParams(dp(18), dp(18)));
        ext.setImageResource(R.drawable.ic_external);
        ext.setImageTintList(ColorStateList.valueOf(accent ? getColor(R.color.accent) : getColor(R.color.ink_soft)));
        row.addView(ext);
        return row;
    }

    private void openDefaultBrowserSettings() {
        toast("Open Android Settings › Apps › Default apps › Browser app and choose Riven");
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    private void bookmarkCurrentPage() {
        if (current == null || !UrlUtils.isHttp(current.url)) {
            toast("Open a website to bookmark it");
            return;
        }
        String title = current.title == null || current.title.isEmpty() ? current.url : current.title;
        new Thread(() -> {
            historyStore.addBookmark(current.url, title);
            runOnUiThread(() -> toast(historyStore.isBookmarked(current.url) ? "Bookmarked · " + title : "Bookmark failed"));
        }, "riven-bookmark").start();
    }

    private void closeCurrentTabFromMenu() {
        if (current != null) closeTab(current);
    }

    private void toggleImmersiveForMenu() {
        toggleImmersive();
    }

    private void openDevtoolsFromMenu() {
        if (current == null) return;
        openDevtoolsFor(current);
    }

    /** Visual tab switcher: horizontal preview cards with screenshot thumbnails. */
    private void showTabsDialog() {
        final Dialog[] holder = new Dialog[1];
        final Typeface inter = getResources().getFont(R.font.inter);
        final int cardW = dp(146);
        final int previewH = dp(184);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(2), dp(2), dp(2), dp(6));

        for (final Tab tab : new ArrayList<>(tabs)) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(6), dp(6), dp(6), dp(10));
            card.setBackgroundResource(tab == current
                    ? R.drawable.bg_tab_card_active : R.drawable.bg_tab_card);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(10);

            FrameLayout previewWrap = new FrameLayout(this);
            previewWrap.setBackgroundResource(R.drawable.bg_preview);
            previewWrap.setClipToOutline(true);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(captureTabPreview(tab, cardW - dp(12), previewH));
            previewWrap.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, previewH));

            TextView close = new TextView(this);
            close.setText("×");
            close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            close.setTypeface(inter, Typeface.BOLD);
            close.setTextColor(Color.WHITE);
            close.setGravity(Gravity.CENTER);
            close.setIncludeFontPadding(false);
            close.setBackgroundResource(R.drawable.bg_close_circle);
            FrameLayout.LayoutParams xlp = new FrameLayout.LayoutParams(dp(24), dp(24));
            xlp.gravity = Gravity.TOP | Gravity.END;
            xlp.topMargin = dp(6);
            xlp.rightMargin = dp(6);
            close.setClickable(true);
            close.setOnClickListener(v -> {
                boolean wasLast = tabs.size() <= 1;
                if (holder[0] != null) holder[0].dismiss();
                closeTab(tab);
                if (!wasLast) showTabsDialog();
            });
            previewWrap.addView(close, xlp);
            card.addView(previewWrap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, previewH));

            TextView title = new TextView(this);
            String baseTitle = isHome(tab.url) ? "New tab"
                    : (tab.title == null || tab.title.isEmpty() ? tab.host : tab.title);
            title.setText((tab.incognito ? "Incognito · " : "") + baseTitle);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            title.setTypeface(inter, Typeface.BOLD);
            title.setTextColor(tab.incognito ? getColor(R.color.accent) : getColor(R.color.ink));
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(8);
            tlp.leftMargin = dp(4);
            tlp.rightMargin = dp(4);
            card.addView(title, tlp);

            TextView host = new TextView(this);
            host.setText(tab.incognito ? "Private · not saved"
                    : (isHome(tab.url) ? "Riven start" : tab.host));
            host.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            host.setTypeface(inter);
            host.setTextColor(getColor(R.color.ink_soft));
            host.setSingleLine(true);
            host.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = dp(2);
            hlp.leftMargin = dp(4);
            hlp.rightMargin = dp(4);
            card.addView(host, hlp);

            card.setClickable(true);
            card.setOnClickListener(v -> {
                selectTab(tab);
                if (holder[0] != null) holder[0].dismiss();
            });
            row.addView(card, clp);
        }

        // New-tab placeholder card
        LinearLayout add = new LinearLayout(this);
        add.setOrientation(LinearLayout.VERTICAL);
        add.setGravity(Gravity.CENTER);
        add.setBackgroundResource(R.drawable.bg_newtab_card);
        add.setClickable(true);
        TextView plus = new TextView(this);
        plus.setText("+");
        plus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f);
        plus.setTypeface(inter, Typeface.BOLD);
        plus.setTextColor(getColor(R.color.ink_soft));
        plus.setGravity(Gravity.CENTER);
        add.addView(plus);
        TextView addLabel = new TextView(this);
        addLabel.setText("New tab");
        addLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        addLabel.setTypeface(inter, Typeface.BOLD);
        addLabel.setTextColor(getColor(R.color.ink_soft));
        add.addView(addLabel);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(cardW, previewH + dp(62));
        add.setOnClickListener(v -> {
            createTab(null, true);
            if (holder[0] != null) holder[0].dismiss();
        });
        row.addView(add, alp);

        // Private-tab placeholder card
        LinearLayout priv = new LinearLayout(this);
        priv.setOrientation(LinearLayout.VERTICAL);
        priv.setGravity(Gravity.CENTER);
        priv.setBackgroundResource(R.drawable.bg_newtab_card);
        priv.setClickable(true);
        TextView privIcon = new TextView(this);
        privIcon.setText("◐");
        privIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f);
        privIcon.setTypeface(inter, Typeface.BOLD);
        privIcon.setTextColor(getColor(R.color.accent));
        privIcon.setGravity(Gravity.CENTER);
        priv.addView(privIcon);
        TextView privLabel = new TextView(this);
        privLabel.setText("Private tab");
        privLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        privLabel.setTypeface(inter, Typeface.BOLD);
        privLabel.setTextColor(getColor(R.color.ink_soft));
        priv.addView(privLabel);
        priv.setOnClickListener(v -> {
            createTab(null, true, true);
            if (holder[0] != null) holder[0].dismiss();
        });
        row.addView(priv, alp);

        hsv.addView(row);
        int incognitoCount = 0;
        for (Tab t : tabs) if (t.incognito) incognitoCount++;
        String tabTitle = "Tabs (" + tabs.size() + ")"
                + (incognitoCount > 0 ? " · " + incognitoCount + " private" : "");
        Dialog d = new GlassDialog.Builder(this)
                .setTitle(tabTitle)
                .setView(hsv)
                .setNegativeButton("Close", null)
                .show();
        holder[0] = d;
    }

    private Bitmap captureTabPreview(Tab tab, int w, int h) {
        int width = Math.max(1, w);
        int height = Math.max(1, h);
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Color.WHITE);
        try {
            Picture pic = tab.web.capturePicture();
            if (pic != null && pic.getWidth() > 0 && pic.getHeight() > 0) {
                float scale = width / (float) pic.getWidth();
                canvas.save();
                canvas.scale(scale, scale);
                pic.draw(canvas);
                canvas.restore();
            } else {
                int ww = Math.max(1, tab.web.getWidth());
                int wh = Math.max(1, tab.web.getHeight());
                canvas.save();
                canvas.scale(width / (float) ww, height / (float) wh);
                tab.web.draw(canvas);
                canvas.restore();
            }
        } catch (Throwable ignored) {
        }
        return bmp;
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
        String msg = "Riven 0.3.0\n"
                + "A privacy-first, feature-packed Android browser.\n\n"
                + "Built-in features: full-bleed page with immersive fullscreen, incognito tabs, encrypted password manager (AES-256-GCM via AndroidKeyStore), multi-engine search with custom engines, Riven Shields with togglable block lists, Chrome Web Store content-script extensions, 32-chunk in-app downloader with folder preview, visual tab previews, automatic media detection, in-app DevTools, translate, reader mode, ZIP extraction, history and bookmarks.\n\n"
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

    // --------------------------------------------------- engine selection

    private static String engineDomain(String template) {
        try {
            String h = Uri.parse(template).getHost();
            if (h == null || h.isEmpty()) return "";
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) {
            return "";
        }
    }

    /** White rounded dropdown card listing search engines with a checkmark on the active one. */
    private void showEnginePopup() {
        final List<SearchEngines.Engine> engines = SearchEngines.all(prefs);
        final int selected = SearchEngines.selectedIndex(prefs);
        final Dialog dialog = new Dialog(this, R.style.DialogTheme);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_dialog_panel);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));
        int[] colors = {0xFF4285F4, 0xFFDE5833, 0xFF008373, 0xFFFB542B, 0xFF469BFF, 0xFF3CB361, 0xFF5B5BD6, 0xFF6001D2, 0xFF636466};
        for (int i = 0; i < engines.size(); i++) {
            final int idx = i;
            SearchEngines.Engine e = engines.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            GradientDrawable rb = new GradientDrawable();
            rb.setColor(0x00000000);
            rb.setCornerRadius(dp(14));
            row.setBackground(rb);
            row.setOnClickListener(v -> {
                prefs.setSearchEngine(idx);
                dialog.dismiss();
                updateEngineBadge();
                if (current != null && isHome(current.url)) {
                    current.web.evaluateJavascript("window.__rivenRefresh && window.__rivenRefresh();", null);
                }
                toast("Search engine: " + SearchEngines.selected(prefs).name);
                refreshInternalPage("settings.html");
            });
            TextView badge = new TextView(this);
            badge.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
            GradientDrawable cb = new GradientDrawable();
            cb.setShape(GradientDrawable.OVAL);
            cb.setColor(colors[i % colors.length]);
            badge.setBackground(cb);
            badge.setGravity(Gravity.CENTER);
            badge.setText(e.name == null || e.name.isEmpty() ? "?" : e.name.substring(0, 1).toUpperCase(Locale.US));
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            badge.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            row.addView(badge);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tl.leftMargin = dp(12);
            texts.setLayoutParams(tl);
            TextView name = new TextView(this);
            name.setText(e.name);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            name.setTextColor(getColor(R.color.ink));
            texts.addView(name);
            TextView host = new TextView(this);
            host.setText(engineDomain(e.template));
            host.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            host.setTextColor(getColor(R.color.ink_soft));
            texts.addView(host);
            row.addView(texts);
            if (i == selected) {
                TextView check = new TextView(this);
                check.setText("✓");
                check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
                check.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                check.setTextColor(getColor(R.color.accent));
                row.addView(check);
            }
            box.addView(row);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(268), ViewGroup.LayoutParams.WRAP_CONTENT);
        dialog.setContentView(box, bl);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.TOP | Gravity.END);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = dp(288);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.x = dp(10);
            lp.y = dp(64);
            w.setAttributes(lp);
        }
        dialog.show();
    }

    // ------------------------------------------------- internal pages data

    private boolean isTrustedAsset(String url) {
        return url != null && url.startsWith("file:///android_asset/riven/");
    }

    private String homeData() {
        JSONObject o = new JSONObject();
        try {
            o.put("wallpaper", prefs.wallpaper());
            o.put("showShortcuts", prefs.showShortcuts());
            o.put("engine", SearchEngines.selected(prefs).name);
            o.put("engineIndex", SearchEngines.selectedIndex(prefs));
            JSONArray shortcuts = new JSONArray();
            for (HistoryStore.Entry b : historyStore.bookmarks()) {
                JSONObject s = new JSONObject();
                s.put("title", b.title == null || b.title.isEmpty() ? UrlUtils.host(b.url) : b.title);
                s.put("url", b.url);
                s.put("host", UrlUtils.host(b.url));
                shortcuts.put(s);
                if (shortcuts.length() >= 8) break;
            }
            o.put("shortcuts", shortcuts);
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    private String settingsData() {
        JSONObject o = new JSONObject();
        try {
            JSONArray engines = new JSONArray();
            for (SearchEngines.Engine e : SearchEngines.all(prefs)) {
                JSONObject eo = new JSONObject();
                eo.put("name", e.name);
                eo.put("domain", engineDomain(e.template));
                eo.put("custom", e.custom);
                engines.put(eo);
            }
            o.put("engines", engines);
            o.put("engineIndex", SearchEngines.selectedIndex(prefs));
            o.put("engineName", SearchEngines.selected(prefs).name);
            o.put("adblock", adBlocker.isEnabled());
            o.put("blockBuiltin", prefs.blockBuiltin());
            o.put("blockCustom", prefs.blockCustom());
            o.put("blockImported", prefs.blockImported());
            o.put("cosmetic", prefs.cosmeticEnabled());
            o.put("devtools", prefs.devtoolsEnabled());
            o.put("readerDark", prefs.readerDark());
            o.put("wallpaper", prefs.wallpaper());
            o.put("showShortcuts", prefs.showShortcuts());
            o.put("notifications", prefs.notificationsEnabled());
            o.put("rules", adBlocker.ruleCount());
            o.put("cosmeticRules", adBlocker.cosmeticCount());
            o.put("extensions", extensionManager.list().size());
            o.put("passwords", passwordStore.list().size());
            o.put("bookmarks", historyStore.bookmarks().size());
            o.put("history", historyStore.history(500).size());
            o.put("importedFilters", adBlocker.importedRuleCount() > 0);
            o.put("importedRules", adBlocker.importedRuleCount());
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    private String extensionsData() {
        JSONObject o = new JSONObject();
        try {
            JSONArray arr = new JSONArray();
            for (ExtensionManager.Extension e : extensionManager.list()) {
                arr.put(extensionManager.describe(e));
            }
            o.put("extensions", arr);
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    private Tab devtoolsTargetTab(WebView devtoolsWeb) {
        WebView target = devtoolsTargets.get(devtoolsWeb);
        if (target == null) return current;
        Tab t = tabFor(target);
        return t == null ? current : t;
    }

    private String devtoolsData(WebView devtoolsWeb) {
        JSONObject o = new JSONObject();
        try {
            Tab target = devtoolsTargetTab(devtoolsWeb);
            if (target != null) {
                o.put("url", target.url == null ? "" : target.url);
                o.put("title", target.title == null ? "" : target.title);
                o.put("host", target.host == null ? "" : target.host);
                o.put("incognito", target.incognito);
                o.put("blocked", target.blocked);
                JSONArray logs = new JSONArray();
                synchronized (target.logs) {
                    for (String l : target.logs) logs.put(l);
                }
                o.put("logs", logs);
            }
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    /** Called from the JS bridge on the UI thread; the bridge enforces the asset origin. */
    public String pageData(WebView web, String page) {
        if (web == null || !isTrustedAsset(web.getUrl())) return "{}";
        if ("home".equals(page)) return homeData();
        if ("settings".equals(page)) return settingsData();
        if ("extensions".equals(page)) return extensionsData();
        if ("devtools".equals(page)) return devtoolsData(web);
        return "{}";
    }

    public void pageAction(final WebView web, final String action, final String arg) {
        if (web == null || action == null || !isTrustedAsset(web.getUrl())) return;
        String a = arg == null ? "" : arg;
        switch (action) {
            case "open":
                if (isInternal(a) || UrlUtils.isHttp(a)) openUrlInCurrent(a);
                break;
            case "openInternal":
                if (a.startsWith("riven://") || a.startsWith("devtools://")) openInternal(a);
                break;
            case "back":
                if (web.canGoBack()) web.goBack();
                else loadHome(current);
                break;
            case "home":
                loadHome(current);
                break;
            case "search":
                urlBar.setText("");
                navigateFromOmnibox(a);
                break;
            case "enginePopup":
                showEnginePopup();
                break;
            case "setEngine":
                try {
                    int idx = Integer.parseInt(a);
                    if (idx >= 0 && idx < SearchEngines.all(prefs).size()) {
                        prefs.setSearchEngine(idx);
                        updateEngineBadge();
                        if (current != null && isHome(current.url)) {
                            web.evaluateJavascript("window.__rivenRefresh && window.__rivenRefresh();", null);
                        }
                    }
                } catch (Exception ignored) {
                }
                break;
            case "searchEngineDialog":
                showSearchEngineDialog();
                break;
            case "setting":
                applySetting(a);
                if ("devtools".equals(settingKey(a))) applyDevtoolsSetting();
                break;
            case "clearData":
                confirmClearBrowsingData();
                break;
            case "passwords":
                showPasswordsDialog();
                break;
            case "blockLists":
                showBlockListsDialog();
                break;
            case "customFilters":
                showCustomFiltersDialog();
                break;
            case "importFilters":
                showImportFilterListDialog();
                break;
            case "removeImported":
                removeImportedFilters();
                break;
            case "shields":
                showShieldsDialog();
                break;
            case "storeSearch":
                storeSearch(web, a);
                break;
            case "storeInstall":
                storeInstall(web, a);
                break;
            case "storeDetail":
                storeDetail(web, a);
                break;
            case "extToggle":
                extensionToggle(a);
                break;
            case "extRemove":
                extensionRemove(a);
                break;
            case "extInstallFile":
                pickExtensionFile();
                break;
            case "extUpdate":
                toast("Extensions are updated by reinstalling them from Riven Extensions store");
                break;
            case "devtoolsOpen":
                openDevtoolsFor(current);
                break;
            case "devtoolsEval":
                devtoolsEval(web, "eval", a);
                break;
            case "devtoolsQuery":
                devtoolsQuery(web, a);
                break;
            case "devtoolsShowTarget": {
                WebView target = devtoolsTargets.get(web);
                Tab tt = target == null ? null : tabFor(target);
                if (tt != null) selectTab(tt);
                break;
            }
            case "share":
                shareCurrentPage();
                break;
            case "tabs":
                showTabsDialog();
                break;
            case "find":
                showFindDialog();
                break;
            case "about":
                showAboutDialog();
                break;
            case "downloads":
                showDownloadsDialog();
                break;
            case "translate":
                showTranslateDialog();
                break;
            case "reader":
                showReaderMode();
                break;
            case "toast":
                toast(a);
                break;
            case "fullscreen":
                toggleImmersive();
                break;
            case "defaultBrowser":
                openDefaultBrowserSettings();
                break;
            case "invite":
                try {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT, "Riven — a clean, fast Android browser: https://github.com/smashsus/Riven");
                    startActivity(Intent.createChooser(send, "Invite friends"));
                } catch (Exception ignored) {
                }
                break;
            default:
                break;
        }
    }

    private static String settingKey(String kv) {
        int i = kv.indexOf('=');
        return i < 0 ? kv : kv.substring(0, i);
    }

    private void applySetting(String kv) {
        int i = kv.indexOf('=');
        if (i < 0) return;
        String k = kv.substring(0, i);
        String v = kv.substring(i + 1);
        boolean on = "true".equals(v) || "1".equals(v);
        switch (k) {
            case "adblock": prefs.setAdblockEnabled(on); adBlocker.setEnabled(on); updateShield(); break;
            case "cosmetic": prefs.setCosmeticEnabled(on); break;
            case "devtools": prefs.setDevtoolsEnabled(on); break;
            case "readerDark": prefs.setReaderDark(on); break;
            case "blockBuiltin": adBlocker.setBuiltinEnabled(on); break;
            case "blockCustom": adBlocker.setCustomEnabled(on); break;
            case "blockImported": adBlocker.setImportedEnabled(on); break;
            case "notifications": prefs.setNotificationsEnabled(on); break;
            case "shortcuts": prefs.setShowShortcuts(on); refreshHomePages(); break;
            case "wallpaper": prefs.setWallpaper(v); refreshHomePages(); break;
            default: break;
        }
    }

    private void refreshHomePages() {
        for (Tab t : tabs) {
            if (isHome(t.url)) t.web.evaluateJavascript("window.__rivenRefresh && window.__rivenRefresh();", null);
        }
    }

    private void confirmClearBrowsingData() {
        new GlassDialog.Builder(this)
                .setTitle("Clear browsing data")
                .setMessage("Clears history, cookies, site data and cache. Bookmarks, passwords and extensions stay.")
                .setPositiveButton("Clear", (d, w) -> {
                    new Thread(() -> historyStore.clearHistory(), "riven-clear").start();
                    try { CookieManager.getInstance().removeAllCookies(null); } catch (Exception ignored) {}
                    try { WebStorage.getInstance().deleteAllData(); } catch (Exception ignored) {}
                    for (Tab t : tabs) { try { t.web.clearCache(true); } catch (Exception ignored) {} }
                    toast("Browsing data cleared");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // -------------------------------------------------- extensions page

    private void extensionToggle(String id) {
        for (ExtensionManager.Extension e : extensionManager.list()) {
            if (e.id.equals(id)) {
                boolean next = !extensionManager.isEnabled(e);
                extensionManager.setEnabled(e, next);
                updateExtensionBadge();
                toast(e.name + (next ? " enabled" : " disabled"));
                return;
            }
        }
    }

    private void extensionRemove(String id) {
        for (ExtensionManager.Extension e : extensionManager.list()) {
            if (e.id.equals(id)) {
                extensionManager.uninstall(e);
                updateExtensionBadge();
                toast("Removed " + e.name);
                return;
            }
        }
    }

    // ------------------------------------------------------ web store page

    private void storeSearch(final WebView web, final String query) {
        new Thread(() -> {
            String payload;
            try {
                List<WebStore.Item> items = WebStore.search(query);
                payload = storeItemsJson(items);
            } catch (Exception e) {
                payload = "{\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}";
            }
            final String out = payload;
            runOnUiThread(() -> {
                if (web != null) web.evaluateJavascript(
                        "window.__rivenStoreResult && window.__rivenStoreResult(" + JSONObject.quote(out) + ");", null);
            });
        }, "riven-store").start();
    }

    private static String storeItemsJson(List<WebStore.Item> items) {
        JSONArray arr = new JSONArray();
        try {
            for (WebStore.Item it : items) {
                JSONObject o = new JSONObject();
                o.put("id", it.id);
                o.put("name", it.name);
                o.put("icon", it.icon == null ? "" : it.icon);
                o.put("publisher", it.publisher == null ? "" : it.publisher);
                o.put("rating", it.rating == null ? "" : it.rating);
                o.put("slug", it.slug == null ? "" : it.slug);
                arr.put(o);
                if (arr.length() >= 48) break;
            }
            JSONObject out = new JSONObject();
            out.put("items", arr);
            return out.toString();
        } catch (Exception e) {
            return "{\"items\":[]}";
        }
    }

    private void storeDetail(final WebView web, final String itemJson) {
        new Thread(() -> {
            String payload;
            try {
                JSONObject in = new JSONObject(itemJson);
                WebStore.Item item = new WebStore.Item();
                item.id = in.optString("id", "");
                item.slug = in.optString("slug", "");
                item.name = in.optString("name", "");
                item.icon = in.optString("icon", "");
                WebStore.detail(item);
                JSONObject out = new JSONObject();
                out.put("id", item.id);
                out.put("name", item.name);
                out.put("icon", item.icon == null ? "" : item.icon);
                out.put("description", item.description == null ? "" : item.description);
                payload = out.toString();
            } catch (Exception e) {
                payload = "{\"id\":\"\",\"description\":\"\"}";
            }
            final String out = payload;
            runOnUiThread(() -> {
                if (web != null) web.evaluateJavascript(
                        "window.__rivenStoreDetail && window.__rivenStoreDetail(" + JSONObject.quote(out) + ");", null);
            });
        }, "riven-store-detail").start();
    }

    private void storeInstall(final WebView web, final String id) {
        toast("Installing extension…");
        new Thread(() -> {
            String msg;
            boolean ok = false;
            try {
                ExtensionManager.Extension ext = extensionManager.installFromChromeWebStore(id);
                msg = "Installed " + ext.name + " " + ext.version;
                ok = true;
            } catch (Exception e) {
                msg = "Install failed: " + (e.getMessage() == null ? "unknown error" : e.getMessage());
            }
            final boolean fok = ok;
            final String fmsg = msg;
            runOnUiThread(() -> {
                updateExtensionBadge();
                toast(fmsg);
                if (web != null) web.evaluateJavascript(
                        "window.__rivenStoreInstalled && window.__rivenStoreInstalled(" + fok + "," + JSONObject.quote(fmsg) + ");", null);
            });
        }, "riven-store-install").start();
    }

    // ------------------------------------------------- devtools page hooks

    private void openDevtoolsFor(Tab target) {
        if (target == null) return;
        WebView web = new WebView(this);
        configureWebView(web, false);
        Tab tab = new Tab(web);
        tab.url = "devtools://devtools/bundled/devtools_app.html";
        tab.title = "DevTools";
        tabByWeb.put(web, tab);
        devtoolsTargets.put(web, target.web);
        container.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tabs.add(tab);
        web.loadUrl("file:///android_asset/riven/devtools.html");
        updateTabCountLabel();
        selectTab(tab);
    }

    private void devtoolsQuery(final WebView devtoolsWeb, String kind) {
        switch (kind) {
            case "console":
                sendDevtoolsData(devtoolsWeb, "console", devtoolsData(devtoolsWeb));
                break;
            case "elements":
                devtoolsEval(devtoolsWeb, "elements",
                        "(function(){return (document.documentElement?document.documentElement.outerHTML:'').slice(0,30000);})()");
                break;
            case "network":
                devtoolsEval(devtoolsWeb, "network",
                        "(function(){try{return JSON.stringify(performance.getEntriesByType('resource').slice(-80).map(function(e){return {n:e.name,k:e.initiatorType,t:Math.round(e.duration),s:e.transferSize};}));}catch(e){return '[]';}})()");
                break;
            case "application":
                devtoolsEval(devtoolsWeb, "application",
                        "(function(){var o={url:location.href,title:document.title,cookie:document.cookie,ls:[],ss:[]};try{for(var i=0;i<localStorage.length;i++)o.ls.push(localStorage.key(i));}catch(e){}try{for(var j=0;j<sessionStorage.length;j++)o.ss.push(sessionStorage.key(j));}catch(e){}return JSON.stringify(o);})()");
                break;
            case "info":
                sendDevtoolsData(devtoolsWeb, "info", devtoolsData(devtoolsWeb));
                break;
            default:
                break;
        }
    }

    private void devtoolsEval(final WebView devtoolsWeb, final String kind, String code) {
        WebView target = devtoolsTargets.get(devtoolsWeb);
        if (target == null) {
            sendDevtoolsData(devtoolsWeb, kind, "{\"error\":\"No inspected page\"}");
            return;
        }
        final String tag = kind;
        target.evaluateJavascript(code, value -> {
            String payload = value == null ? "null" : value;
            if (tf(tag).equals("eval")) {
                sendDevtoolsRaw(devtoolsWeb, "eval", "{\"result\":" + payload + "}");
            } else {
                sendDevtoolsRaw(devtoolsWeb, tag, "{\"result\":" + payload + "}");
            }
        });
    }

    private static String tf(String s) {
        return s == null ? "" : s;
    }

    private void sendDevtoolsData(WebView devtoolsWeb, String kind, String json) {
        sendDevtoolsRaw(devtoolsWeb, kind, json);
    }

    private void sendDevtoolsRaw(WebView devtoolsWeb, String kind, String payload) {
        if (devtoolsWeb == null) return;
        devtoolsWeb.evaluateJavascript(
                "window.__rivenDevtoolsData && window.__rivenDevtoolsData("
                        + JSONObject.quote(kind) + "," + JSONObject.quote(payload) + ");", null);
    }

    // --------------------------------------------------------- lifecycle/ui

    @Override
    public void onBackPressed() {
        if (fullscreenView != null) {
            // Ask the page to leave element-fullscreen; WebView then calls onHideCustomView.
            if (current != null) current.web.evaluateJavascript(
                    "(function(){var e=document.fullscreenElement||document.webkitFullscreenElement;"
                            + "if(e&&document.exitFullscreen){document.exitFullscreen();return 'x';}"
                            + "if(e&&document.webkitExitFullscreen){document.webkitExitFullscreen();return 'x';}return '';})()",
                    null);
            return;
        }
        if (immersive) {
            toggleImmersive();
            return;
        }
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
        if (downloader != null) downloader.setListener(null);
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
