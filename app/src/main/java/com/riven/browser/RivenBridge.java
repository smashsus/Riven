package com.riven.browser;

import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;

/**
 * JS bridge exposed to pages as window.RivenNative.
 * Translation and home-dashboard actions only; no file or navigation access
 * from arbitrary content (search/open are ignored unless the home page is active).
 */
public final class RivenBridge {
    private final WeakReference<WebView> webView;
    private final WeakReference<MainActivity> activity;

    public RivenBridge(WebView webView, MainActivity activity) {
        this.webView = new WeakReference<>(webView);
        this.activity = new WeakReference<>(activity);
    }

    @JavascriptInterface
    public void translate(final String requestId, final String targetLang, final String textsJson) {
        final WebView view = webView.get();
        if (view == null) return;
        Thread t = new Thread(() -> {
            JSONArray results = new JSONArray();
            try {
                JSONArray texts = new JSONArray(textsJson);
                for (int i = 0; i < texts.length(); i++) {
                    String original = texts.optString(i, "");
                    String translated;
                    try {
                        translated = TranslationManager.translate(original, targetLang);
                    } catch (Exception e) {
                        translated = original;
                    }
                    results.put(translated);
                }
            } catch (Exception ignored) {
            }
            final String callback = "window.__rivenTranslateResult(" + JSONObject.quote(requestId) + ","
                    + JSONObject.quote(results.toString()) + ");";
            final WebView target = webView.get();
            if (target == null) return;
            target.post(() -> target.evaluateJavascript(callback, null));
        }, "riven-translate");
        t.setDaemon(true);
        t.start();
    }

    @JavascriptInterface
    public void open(final String action) {
        final MainActivity a = activity.get();
        if (a == null) return;
        a.runOnUiThread(() -> a.handleHomeAction(action));
    }

    @JavascriptInterface
    public void search(final String query) {
        final MainActivity a = activity.get();
        if (a == null) return;
        a.runOnUiThread(() -> a.searchFromHome(query));
    }

    @JavascriptInterface
    public String stats() {
        final MainActivity a = activity.get();
        return a == null ? "{}" : a.statsJson();
    }

    @JavascriptInterface
    public String version() {
        return "0.1.0";
    }
}
