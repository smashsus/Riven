package com.riven.browser;

import android.net.Uri;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** URL normalisation and small host helpers. */
public final class UrlUtils {
    private UrlUtils() {}

    public static final String HOME_URL = "file:///android_asset/riven/home.html";

    public static String searchUrl(String query, int engine) {
        String q = URLEncoder.encode(query, StandardCharsets.UTF_8);
        switch (engine) {
            case 1:
                return "https://duckduckgo.com/?q=" + q;
            case 2:
                return "https://www.bing.com/search?q=" + q;
            case 3:
                return "https://search.brave.com/search?q=" + q;
            case 0:
            default:
                return "https://www.google.com/search?q=" + q;
        }
    }

    public static String engineName(int engine) {
        switch (engine) {
            case 1: return "DuckDuckGo";
            case 2: return "Bing";
            case 3: return "Brave";
            default: return "Google";
        }
    }

    /** Turns whatever the user typed in the omnibox into a loadable URL. */
    public static String normalizeInput(String raw, int engine) {
        if (raw == null) return HOME_URL;
        String input = raw.trim();
        if (input.isEmpty()) return HOME_URL;

        String lower = input.toLowerCase(Locale.US);
        if (lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("file://") || lower.startsWith("about:")
                || lower.startsWith("data:") || lower.startsWith("view-source:")) {
            return input;
        }
        if (input.startsWith("javascript:")) {
            return searchUrl(input, engine);
        }

        boolean hasSpace = input.matches(".*\\s+.*");
        boolean looksLikeHost = !hasSpace && input.matches("^[A-Za-z0-9.-]+(:\\d+)?(/.*)?$")
                && (input.contains(".") || input.startsWith("localhost"));
        if (looksLikeHost) {
            boolean local = input.startsWith("localhost") || input.matches("^\\d{1,3}(\\.\\d{1,3}){3}.*");
            return (local ? "http://" : "https://") + input;
        }
        return searchUrl(input, engine);
    }

    public static String host(String url) {
        if (url == null) return "";
        try {
            Uri uri = Uri.parse(url);
            String h = uri.getHost();
            return h == null ? "" : h.toLowerCase(Locale.US);
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean isHttp(String url) {
        if (url == null) return false;
        String l = url.toLowerCase(Locale.US);
        return l.startsWith("http://") || l.startsWith("https://");
    }

    public static boolean isThirdParty(String pageHost, String requestHost) {
        if (pageHost == null || requestHost == null || pageHost.isEmpty() || requestHost.isEmpty()) {
            return false;
        }
        String a = pageHost.toLowerCase(Locale.US);
        String b = requestHost.toLowerCase(Locale.US);
        if (a.equals(b)) return false;
        return !(a.endsWith("." + b) || b.endsWith("." + a));
    }

    public static String fileNameFromUrl(String url, String fallback) {
        try {
            String path = Uri.parse(url).getLastPathSegment();
            if (path != null && !path.isEmpty()) {
                int q = path.indexOf('?');
                if (q >= 0) path = path.substring(0, q);
                path = path.replaceAll("[\\\\/:*?\"<>|]", "_");
                if (!path.isEmpty()) return path;
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }
}
