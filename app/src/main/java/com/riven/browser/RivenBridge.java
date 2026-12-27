package com.riven.browser;

import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * JS bridge exposed to pages as window.RivenNative.
 *
 * Only Riven's bundled pages (file:///android_asset/riven/*) may read page data
 * or invoke actions; MainActivity verifies the bridge page URL on the UI thread.
 */
public final class RivenBridge {
    private final WeakReference<WebView> webView;
    private final WeakReference<MainActivity> activity;

    public RivenBridge(WebView webView, MainActivity activity) {
        this.webView = new WeakReference<>(webView);
        this.activity = activity == null ? null : new WeakReference<>(activity);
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
        final MainActivity a = activity == null ? null : activity.get();
        if (a == null) return;
        a.runOnUiThread(() -> a.searchFromHome(query));
    }

    /** Console capture for the in-app DevTools page. */
    @JavascriptInterface
    public void log(final String level, final String message) {
        final MainActivity a = activity == null ? null : activity.get();
        final WebView view = webView.get();
        if (a == null || view == null) return;
        a.runOnUiThread(() -> a.onConsoleLog(view, level, message));
    }

    /** Synchronous JSON snapshot used to render Riven's bundled pages. */
    @JavascriptInterface
    public String pageData(final String page) {
        final MainActivity a = activity == null ? null : activity.get();
        final WebView w = webView.get();
        if (a == null || w == null) return "{}";
        final AtomicReference<String> out = new AtomicReference<>("{}");
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            return a.pageData(w, page);
        }
        final CountDownLatch latch = new CountDownLatch(1);
        a.runOnUiThread(() -> {
            try {
                out.set(a.pageData(w, page));
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        return out.get();
    }

    /** Asynchronous action invocation from a bundled page. */
    @JavascriptInterface
    public void pageAction(final String action, final String arg) {
        final MainActivity a = activity == null ? null : activity.get();
        final WebView w = webView.get();
        if (a == null || w == null) return;
        a.runOnUiThread(() -> a.pageAction(w, action, arg == null ? "" : arg));
    }

    @JavascriptInterface
    public String version() {
        return "0.4.0";
    }
}
