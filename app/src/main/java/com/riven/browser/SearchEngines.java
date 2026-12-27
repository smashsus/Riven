package com.riven.browser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Search engine registry: a set of built-in engines plus user-defined engines
 * stored as JSON in {@link Prefs}. Templates use %s or {query} for the encoded query.
 */
public final class SearchEngines {
    private SearchEngines() {}

    public static final class Engine {
        public final String name;
        public final String template;
        public final boolean custom;

        Engine(String name, String template, boolean custom) {
            this.name = name;
            this.template = template;
            this.custom = custom;
        }
    }

    private static final Engine[] BUILTIN = {
            new Engine("Google", "https://www.google.com/search?q=%s", false),
            new Engine("DuckDuckGo", "https://duckduckgo.com/?q=%s", false),
            new Engine("Bing", "https://www.bing.com/search?q=%s", false),
            new Engine("Brave", "https://search.brave.com/search?q=%s", false),
            new Engine("Startpage", "https://www.startpage.com/sp/search?query=%s", false),
            new Engine("Ecosia", "https://www.ecosia.org/search?q=%s", false),
            new Engine("Qwant", "https://www.qwant.com/?q=%s", false),
            new Engine("Yahoo", "https://search.yahoo.com/search?p=%s", false),
            new Engine("Wikipedia", "https://en.wikipedia.org/w/index.php?search=%s", false)
    };

    public static int builtinCount() {
        return BUILTIN.length;
    }

    public static List<Engine> all(Prefs prefs) {
        List<Engine> out = new ArrayList<>();
        for (Engine e : BUILTIN) out.add(e);
        try {
            JSONArray arr = new JSONArray(prefs.customSearchEngines());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "").trim();
                String tpl = o.optString("template", "").trim();
                if (!name.isEmpty() && !tpl.isEmpty()) out.add(new Engine(name, tpl, true));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static int selectedIndex(Prefs prefs) {
        int idx = prefs.searchEngine();
        int count = all(prefs).size();
        if (idx < 0 || idx >= count) return 0;
        return idx;
    }

    public static Engine selected(Prefs prefs) {
        List<Engine> list = all(prefs);
        return list.get(selectedIndex(prefs));
    }

    public static String searchUrl(Prefs prefs, String query) {
        return searchUrl(selected(prefs), query);
    }

    public static String searchUrl(Engine engine, String query) {
        String q = URLEncoder.encode(query == null ? "" : query, StandardCharsets.UTF_8);
        String tpl = engine == null ? "https://www.google.com/search?q=%s" : engine.template;
        if (tpl.contains("{query}")) return tpl.replace("{query}", q);
        if (tpl.contains("%s")) return tpl.replace("%s", q);
        if (tpl.contains("%q")) return tpl.replace("%q", q);
        return tpl + q;
    }

    /** Normalises raw omnibox input using the selected engine for non-URLs. */
    public static String normalizeInput(Prefs prefs, String raw) {
        return UrlUtils.normalizeInput(raw, searchUrl(prefs, raw == null ? "" : raw.trim()));
    }

    /** Validates and normalises a user-supplied search URL template. */
    public static String normalizeTemplate(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.isEmpty()) return null;
        if (!t.startsWith("http://") && !t.startsWith("https://")) t = "https://" + t;
        if (!t.contains("%s") && !t.contains("{query}") && !t.contains("%q")) return null;
        if (!t.matches("^https?://[^\\s]+$")) return null;
        return t;
    }

    /** Adds a custom engine and returns its index in {@link #all(Prefs)}, or -1 on error. */
    public static int addCustom(Prefs prefs, String name, String template) {
        String n = name == null ? "" : name.trim();
        String t = normalizeTemplate(template);
        if (n.isEmpty() || t == null) return -1;
        List<Engine> existing = all(prefs);
        for (Engine e : existing) {
            if (!e.custom && e.name.equalsIgnoreCase(n)) n = n + " (custom)";
        }
        try {
            JSONArray arr = new JSONArray(prefs.customSearchEngines());
            JSONObject o = new JSONObject();
            o.put("name", n);
            o.put("template", t);
            arr.put(o);
            prefs.setCustomSearchEngines(arr.toString());
        } catch (Exception e) {
            return -1;
        }
        return all(prefs).size() - 1;
    }

    /** Removes the custom engine at its position among custom engines (0-based). */
    public static boolean removeCustom(Prefs prefs, int customIndex) {
        try {
            JSONArray arr = new JSONArray(prefs.customSearchEngines());
            if (customIndex < 0 || customIndex >= arr.length()) return false;
            int combined = BUILTIN.length + customIndex;
            arr.remove(customIndex);
            prefs.setCustomSearchEngines(arr.toString());
            int sel = prefs.searchEngine();
            if (sel == combined) prefs.setSearchEngine(0);
            else if (sel > combined) prefs.setSearchEngine(sel - 1);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** True when a site/host looks like a search URL of one of the built-ins (unused helper). */
    public static boolean looksLikeSearch(String url) {
        if (url == null) return false;
        String l = url.toLowerCase(Locale.US);
        for (Engine e : BUILTIN) {
            if (l.contains(e.name.toLowerCase(Locale.US) + ".")) return true;
        }
        return false;
    }
}
