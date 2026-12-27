package com.riven.browser;

import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;

/**
 * JS bridge exposed to pages as window.RivenNative.
 * Only translation is exposed; no file or navigation access from page scripts.
 */
public final class RivenBridge {
    private final WeakReference<WebView> webView;

    public RivenBridge(WebView webView) {
        this.webView = new WeakReference<>(webView);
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
    public String version() {
        return "0.1.0";
    }
}
