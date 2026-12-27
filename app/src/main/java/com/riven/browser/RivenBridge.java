package com.riven.browser;

import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;

/**
 * JS bridge exposed to pages as window.RivenNative.
 * Translation, new-tab search and console logging only; no file or navigation access
 * from arbitrary content (search is ignored unless the new-tab page is active).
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
    public void search(final String query) {
        final MainActivity a = activity.get();
        if (a == null) return;
        a.runOnUiThread(() -> a.searchFromHome(query));
    }

    /** Console capture for the in-app DevTools sheet. */
    @JavascriptInterface
    public void log(final String level, final String message) {
        final MainActivity a = activity.get();
        final WebView view = webView.get();
        if (a == null || view == null) return;
        a.runOnUiThread(() -> a.onConsoleLog(view, level, message));
    }

    @JavascriptInterface
    public String version() {
        return "0.2.0";
    }
}
