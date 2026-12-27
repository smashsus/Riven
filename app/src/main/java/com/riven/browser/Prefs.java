package com.riven.browser;

import android.content.Context;
import android.content.SharedPreferences;

/** Small typed wrapper around SharedPreferences for Riven settings. */
public final class Prefs {
    private static final String NAME = "riven_prefs";
    private final SharedPreferences sp;

    public Prefs(Context context) {
        this.sp = context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public boolean adblockEnabled() {
        return sp.getBoolean("adblock_enabled", true);
    }

    public void setAdblockEnabled(boolean enabled) {
        sp.edit().putBoolean("adblock_enabled", enabled).apply();
    }

    public boolean cosmeticEnabled() {
        return sp.getBoolean("cosmetic_enabled", true);
    }

    public void setCosmeticEnabled(boolean enabled) {
        sp.edit().putBoolean("cosmetic_enabled", enabled).apply();
    }

    /** Index into {@link SearchEngines#all(Prefs)}: built-ins first, then custom engines. */
    public int searchEngine() {
        return sp.getInt("search_engine", 0);
    }

    public void setSearchEngine(int engine) {
        sp.edit().putInt("search_engine", engine).apply();
    }

    /** JSON array of user-defined search engines: [{name, template}]. */
    public String customSearchEngines() {
        return sp.getString("search_engines_custom", "[]");
    }

    public void setCustomSearchEngines(String json) {
        sp.edit().putString("search_engines_custom", json == null ? "[]" : json).apply();
    }

    public String lastTranslateLang() {
        return sp.getString("translate_lang", "hi");
    }

    public void setLastTranslateLang(String lang) {
        sp.edit().putString("translate_lang", lang).apply();
    }

    public boolean extensionEnabled(String id, boolean fallback) {
        return sp.getBoolean("ext_enabled_" + id, fallback);
    }

    public void setExtensionEnabled(String id, boolean enabled) {
        sp.edit().putBoolean("ext_enabled_" + id, enabled).apply();
    }

    public String customFilters() {
        return sp.getString("custom_filters", "");
    }

    public void setCustomFilters(String filters) {
        sp.edit().putString("custom_filters", filters == null ? "" : filters).apply();
    }

    public boolean readerDark() {
        return sp.getBoolean("reader_dark", true);
    }

    public void setReaderDark(boolean dark) {
        sp.edit().putBoolean("reader_dark", dark).apply();
    }

    // ---- block lists (individually togglable) ----

    public boolean blockBuiltin() {
        return sp.getBoolean("block_builtin", true);
    }

    public void setBlockBuiltin(boolean enabled) {
        sp.edit().putBoolean("block_builtin", enabled).apply();
    }

    public boolean blockCustom() {
        return sp.getBoolean("block_custom", true);
    }

    public void setBlockCustom(boolean enabled) {
        sp.edit().putBoolean("block_custom", enabled).apply();
    }

    public boolean blockImported() {
        return sp.getBoolean("block_imported", true);
    }

    public void setBlockImported(boolean enabled) {
        sp.edit().putBoolean("block_imported", enabled).apply();
    }

    // ---- devtools ----

    public boolean devtoolsEnabled() {
        return sp.getBoolean("devtools_enabled", true);
    }

    public void setDevtoolsEnabled(boolean enabled) {
        sp.edit().putBoolean("devtools_enabled", enabled).apply();
    }

    // ---- home appearance ----

    public String wallpaper() {
        return sp.getString("home_wallpaper", "mountain");
    }

    public void setWallpaper(String name) {
        sp.edit().putString("home_wallpaper", name == null ? "mountain" : name).apply();
    }

    public boolean showShortcuts() {
        return sp.getBoolean("home_shortcuts", true);
    }

    public void setShowShortcuts(boolean show) {
        sp.edit().putBoolean("home_shortcuts", show).apply();
    }

    public boolean notificationsEnabled() {
        return sp.getBoolean("notifications_enabled", true);
    }

    public void setNotificationsEnabled(boolean enabled) {
        sp.edit().putBoolean("notifications_enabled", enabled).apply();
    }
}
