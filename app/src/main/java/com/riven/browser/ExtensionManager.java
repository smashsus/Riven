package com.riven.browser;

import android.content.Context;
import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Lightweight extension runtime for Riven.
 *
 * Loads unpacked Chromium-style MV2/MV3 packages (zip or crx) and userscripts and injects
 * their declared content scripts into matching pages. Supported manifest surface:
 * name/version/description/manifest_version, content_scripts[matches, js, css, run_at].
 * Background service workers and privileged chrome.* APIs are not executed; a small
 * chrome.storage / chrome.runtime shim is provided to content scripts.
 */
public final class ExtensionManager {
    public static final class ContentScript {
        public final List<String> matches = new ArrayList<>();
        public final List<String> js = new ArrayList<>();
        public final List<String> css = new ArrayList<>();
        public String runAt = "document_idle";
    }

    public static final class Extension {
        public String id = "";
        public String name = "";
        public String version = "";
        public String description = "";
        public String defaultLocale = "";
        public int manifestVersion = 3;
        public boolean userscript = false;
        public final List<ContentScript> scripts = new ArrayList<>();
    }

    private static final int MAX_FILES = 400;
    private static final int MAX_TOTAL_BYTES = 30 * 1024 * 1024;
    private static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_CRX_BYTES = 40 * 1024 * 1024;
    private static final Pattern STORE_ID = Pattern.compile("(?<![a-p])[a-p]{32}(?![a-p])");

    private final Context appContext;
    private final Prefs prefs;
    private final List<Extension> installed = new ArrayList<>();
    private final Map<String, Pattern> patternCache = new LinkedHashMap<>();

    public ExtensionManager(Context context, Prefs prefs) {
        this.appContext = context.getApplicationContext();
        this.prefs = prefs;
        loadInstalled();
    }

    private File extensionsDir() {
        File dir = new File(appContext.getFilesDir(), "extensions");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public synchronized void loadInstalled() {
        installed.clear();
        File[] dirs = extensionsDir().listFiles();
        if (dirs == null) return;
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            File meta = new File(d, "riven-extension.json");
            if (!meta.isFile()) continue;
            try {
                String json = readText(meta);
                Extension ext = fromJson(new JSONObject(json));
                if (ext != null) installed.add(ext);
            } catch (Exception ignored) {
            }
        }
    }

    public synchronized List<Extension> list() {
        return new ArrayList<>(installed);
    }

    public boolean isEnabled(Extension ext) {
        return prefs.extensionEnabled(ext.id, true);
    }

    /** Serialises an installed extension for the riven://extensions page. */
    public JSONObject describe(Extension ext) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", ext.id);
            o.put("name", ext.name == null || ext.name.isEmpty() ? "Unnamed extension" : ext.name);
            o.put("version", ext.version);
            o.put("description", ext.description == null ? "" : ext.description);
            o.put("userscript", ext.userscript);
            o.put("enabled", isEnabled(ext));
            int scripts = 0;
            for (ContentScript cs : ext.scripts) scripts += cs.js.size();
            o.put("scripts", scripts);
            o.put("manifestVersion", ext.manifestVersion);
        } catch (Exception ignored) {
        }
        return o;
    }

    public void setEnabled(Extension ext, boolean enabled) {
        prefs.setExtensionEnabled(ext.id, enabled);
    }

    public synchronized void uninstall(Extension ext) {
        deleteRecursive(new File(extensionsDir(), ext.id));
        installed.remove(ext);
    }

    /** Installs an extension from a .zip or .crx byte array. Returns the installed extension. */
    public Extension installArchive(byte[] data) throws IOException {
        byte[] zip = data;
        if (data.length > 4 && data[0] == 'C' && data[1] == 'r' && data[2] == '2' && data[3] == '4') {
            int offset = indexOf(data, new byte[]{'P', 'K', 3, 4}, 4);
            if (offset < 0) throw new IOException("CRX archive does not contain a ZIP payload");
            zip = new byte[data.length - offset];
            System.arraycopy(data, offset, zip, 0, zip.length);
        }
        Map<String, byte[]> files = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            int count = 0;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = sanitizeEntryName(entry.getName());
                if (name.isEmpty()) continue;
                if (++count > MAX_FILES) throw new IOException("Archive has too many files");
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = zis.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    total += n;
                    if (bos.size() > MAX_FILE_BYTES || total > MAX_TOTAL_BYTES) {
                        throw new IOException("Archive too large");
                    }
                }
                files.put(name, bos.toByteArray());
            }
        }
        return installFiles(files);
    }

    /** Installs the bundled starter extension from assets. */
    public Extension installBundledSample() throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        AssetManager am = appContext.getAssets();
        String base = "riven/sample-extension/";
        for (String name : new String[]{"manifest.json", "content.js", "content.css"}) {
            try (InputStream in = am.open(base + name)) {
                files.put(name, readAll(in));
            }
        }
        return installFiles(files);
    }

    /** Installs the bundled demo userscript. */
    public Extension installBundledUserscript() throws IOException {
        AssetManager am = appContext.getAssets();
        String source;
        try (InputStream in = am.open("riven/userscripts/riven-demo.user.js")) {
            source = new String(readAll(in), StandardCharsets.UTF_8);
        }
        return installUserscriptSource(source, "riven-demo.user.js");
    }

    /** Extracts a 32-character Chrome Web Store extension id from a URL or raw id. */
    public static String extractStoreId(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = STORE_ID.matcher(text.trim());
        return m.find() ? m.group() : null;
    }

    /**
     * Installs an extension straight from the Chrome Web Store by fetching its CRX from
     * Google's update service. Content scripts in the CRX are installed; extensions that
     * depend on a background service worker or popup-only UI will install but stay inert.
     * Runs blocking network I/O; call from a background thread.
     */
    public Extension installFromChromeWebStore(String idOrUrl) throws IOException {
        String id = extractStoreId(idOrUrl);
        if (id == null) throw new IOException("No Chrome Web Store extension id found (expected 32 letters a-p)");
        String endpoint = "https://clients2.google.com/service/update2/crx?response=redirect"
                + "&prodversion=124.0.0.0&acceptformat=crx2,crx3&x=id%3D" + id + "%26uc";
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Riven/0.3 Chrome/124.0.0.0");
            conn.setRequestProperty("Accept-Encoding", "identity");
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("Chrome Web Store returned HTTP " + code);
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > MAX_CRX_BYTES) throw new IOException("CRX larger than " + (MAX_CRX_BYTES / (1024 * 1024)) + " MB");
            }
            in.close();
            return installArchive(bos.toByteArray());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public Extension installUserscriptSource(String source, String fileName) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        String safe = fileName.replaceAll("[^A-Za-z0-9._-]", "_");
        if (!safe.endsWith(".js")) safe = safe + ".user.js";
        files.put(safe, source.getBytes(StandardCharsets.UTF_8));
        return installFiles(files);
    }

    private Extension installFiles(Map<String, byte[]> files) throws IOException {
        Extension ext;
        byte[] manifestBytes = files.get("manifest.json");
        if (manifestBytes != null) {
            try {
                ext = parseManifest(new String(manifestBytes, StandardCharsets.UTF_8));
            } catch (JSONException e) {
                throw new IOException("Invalid manifest.json: " + e.getMessage());
            }
        } else {
            ext = null;
            String scriptFile = null;
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                if (e.getKey().toLowerCase(Locale.US).endsWith(".js")) {
                    ext = parseUserscript(new String(e.getValue(), StandardCharsets.UTF_8));
                    if (ext != null) {
                        scriptFile = e.getKey();
                        break;
                    }
                }
            }
            if (ext == null || ext.scripts.isEmpty()) {
                throw new IOException("No manifest.json or userscript found in archive");
            }
            if (scriptFile != null) ext.scripts.get(0).js.add(scriptFile);
        }
        ext.name = localize(ext.name, ext.defaultLocale, files);
        ext.description = localize(ext.description, ext.defaultLocale, files);
        if (ext.name.isEmpty()) ext.name = "Unnamed extension";
        ext.id = makeId(ext.name + "@" + ext.version + "@" + ext.userscript);
        File dir = new File(extensionsDir(), ext.id);
        deleteRecursive(dir);
        if (!dir.mkdirs()) throw new IOException("Could not create extension directory");
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            File out = new File(dir, e.getKey());
            String canonicalDir = dir.getCanonicalPath();
            if (!out.getCanonicalPath().startsWith(canonicalDir + File.separator)) {
                throw new IOException("Unsafe file path in extension: " + e.getKey());
            }
            File parent = out.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(e.getValue());
            }
        }
        try (FileOutputStream fos = new FileOutputStream(new File(dir, "riven-extension.json"))) {
            fos.write(toJson(ext).toString().getBytes(StandardCharsets.UTF_8));
        }
        prefs.setExtensionEnabled(ext.id, true);
        final Extension installedExt = ext;
        synchronized (this) {
            installed.removeIf(x -> x.id.equals(installedExt.id));
            installed.add(installedExt);
        }
        return installedExt;
    }

    private static Extension parseManifest(String json) throws JSONException {
        JSONObject m = new JSONObject(json);
        Extension ext = new Extension();
        ext.name = m.optString("name", "Unnamed extension");
        ext.version = m.optString("version", "0");
        ext.description = m.optString("description", "");
        ext.defaultLocale = m.optString("default_locale", "");
        ext.manifestVersion = m.optInt("manifest_version", 3);
        JSONArray cs = m.optJSONArray("content_scripts");
        if (cs != null) {
            for (int i = 0; i < cs.length(); i++) {
                JSONObject o = cs.getJSONObject(i);
                ContentScript script = new ContentScript();
                collectStrings(o.optJSONArray("matches"), script.matches);
                collectStrings(o.optJSONArray("js"), script.js);
                collectStrings(o.optJSONArray("css"), script.css);
                script.runAt = o.optString("run_at", "document_idle");
                ext.scripts.add(script);
            }
        }
        return ext;
    }

    /** Resolves Chrome i18n placeholders (__MSG_key__) from _locales/<default_locale>/messages.json. */
    private static String localize(String value, String defaultLocale, Map<String, byte[]> files) {
        if (value == null || !value.startsWith("__MSG_") || !value.endsWith("__") || value.length() < 9) {
            return value == null ? "" : value;
        }
        String key = value.substring(6, value.length() - 2);
        String[] locales = defaultLocale != null && !defaultLocale.isEmpty()
                ? new String[]{defaultLocale, "en", "en_US"}
                : new String[]{"en", "en_US"};
        for (String locale : locales) {
            byte[] raw = files.get("_locales/" + locale + "/messages.json");
            if (raw == null) continue;
            try {
                JSONObject msgs = new JSONObject(new String(raw, StandardCharsets.UTF_8));
                JSONObject entry = msgs.optJSONObject(key);
                if (entry == null) entry = msgs.optJSONObject(key.toLowerCase(Locale.US));
                if (entry != null) {
                    String msg = entry.optString("message", "");
                    if (!msg.isEmpty()) return msg;
                }
            } catch (Exception ignored) {
            }
        }
        return value;
    }

    private static void collectStrings(JSONArray arr, List<String> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (!s.isEmpty()) out.add(s);
        }
    }

    private static Extension parseUserscript(String source) {
        String[] lines = source.split("\\r?\\n");
        if (lines.length == 0) return null;
        boolean inHeader = false;
        String name = null, version = "1.0", description = "";
        List<String> matches = new ArrayList<>();
        String runAt = "document_idle";
        for (String raw : lines) {
            String line = raw.trim();
            if (line.contains("==UserScript==")) { inHeader = true; continue; }
            if (line.contains("==/UserScript==")) break;
            if (!inHeader) continue;
            if (line.startsWith("//")) line = line.substring(2).trim();
            if (!line.startsWith("@")) continue;
            int sp = line.indexOf(' ');
            if (sp < 0) continue;
            String key = line.substring(1, sp).trim();
            String value = line.substring(sp + 1).trim();
            switch (key) {
                case "name": name = value; break;
                case "version": version = value; break;
                case "description": description = value; break;
                case "match":
                case "include":
                    if (!value.isEmpty() && !(value.startsWith("/") && value.endsWith("/"))) {
                        matches.add(value.equals("*") ? "<all_urls>" : value);
                    }
                    break;
                case "run-at":
                    if (value.contains("document-start")) runAt = "document_start";
                    else if (value.contains("document-end")) runAt = "document_end";
                    break;
                default: break;
            }
        }
        if (name == null && matches.isEmpty()) return null;
        if (name == null) name = "Userscript";
        if (matches.isEmpty()) matches.add("<all_urls>");
        Extension ext = new Extension();
        ext.name = name;
        ext.version = version;
        ext.description = description;
        ext.userscript = true;
        ContentScript cs = new ContentScript();
        cs.matches.addAll(matches);
        cs.runAt = runAt;
        // The raw userscript file in the archive is injected by file extension ".js".
        ext.scripts.add(cs);
        return ext;
    }

    /** Returns JS to inject into a finished page, or null when nothing applies. */
    public synchronized String buildInjectionJs(String pageUrl) {
        StringBuilder sb = new StringBuilder();
        boolean shimAdded = false;
        for (Extension ext : installed) {
            if (!isEnabled(ext)) continue;
            File dir = new File(extensionsDir(), ext.id);
            if (!dir.isDirectory()) continue;
            for (ContentScript cs : ext.scripts) {
                if (!matchesAny(cs.matches, pageUrl)) continue;
                for (String jsPath : cs.js) {
                    if (jsPath.toLowerCase(Locale.US).endsWith(".css")) continue;
                    File f = new File(dir, sanitizeEntryName(jsPath));
                    if (!f.isFile()) continue;
                    String code;
                    try {
                        code = readText(f);
                    } catch (IOException e) {
                        continue;
                    }
                    if (!shimAdded) {
                        sb.append(SHIM_JS);
                        shimAdded = true;
                    }
                    sb.append("\n;(function(){try{\n").append(code).append("\n}catch(e){console.warn('[Riven] extension error:',e);}})();\n");
                }
            }
        }
        return shimAdded ? sb.toString() : null;
    }

    /** Returns CSS to inject into a finished page, or null when nothing applies. */
    public synchronized String buildInjectionCss(String pageUrl) {
        StringBuilder sb = new StringBuilder();
        for (Extension ext : installed) {
            if (!isEnabled(ext)) continue;
            File dir = new File(extensionsDir(), ext.id);
            if (!dir.isDirectory()) continue;
            for (ContentScript cs : ext.scripts) {
                if (!matchesAny(cs.matches, pageUrl)) continue;
                for (String cssPath : cs.css) {
                    File f = new File(dir, sanitizeEntryName(cssPath));
                    if (!f.isFile()) continue;
                    try {
                        sb.append(readText(f)).append('\n');
                    } catch (IOException ignored) {
                    }
                }
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** URL pattern matching: Chrome match patterns plus <all_urls>. */
    public synchronized boolean matchesAny(List<String> patterns, String url) {
        if (url == null) return false;
        for (String p : patterns) {
            Pattern regex = compiledPattern(p);
            if (regex != null && regex.matcher(url).matches()) return true;
        }
        return false;
    }

    private Pattern compiledPattern(String pattern) {
        Pattern cached = patternCache.get(pattern);
        if (cached != null) return cached;
        Pattern compiled = compilePattern(pattern);
        if (compiled != null) patternCache.put(pattern, compiled);
        return compiled;
    }

    private static Pattern compilePattern(String pattern) {
        if (pattern == null) return null;
        String p = pattern.trim();
        if (p.equals("<all_urls>") || p.equals("*")) {
            return Pattern.compile("^(https?|file)://.*$");
        }
        int sep = p.indexOf("://");
        if (sep < 0) return null;
        String scheme = p.substring(0, sep);
        String rest = p.substring(sep + 3);
        int slash = rest.indexOf('/');
        String host;
        String path;
        if (slash < 0) {
            host = rest;
            path = "/*";
        } else {
            host = rest.substring(0, slash);
            path = rest.substring(slash);
        }
        int at = host.indexOf('@');
        if (at >= 0) host = host.substring(at + 1);
        // strip port (ports are not part of match patterns)
        int colon = host.lastIndexOf(':');
        if (colon >= 0) host = host.substring(0, colon);
        host = host.toLowerCase(Locale.US);

        StringBuilder rx = new StringBuilder("^");
        if (scheme.equals("*")) rx.append("https?");
        else rx.append(Pattern.quote(scheme));
        rx.append("://");
        if (host.equals("*")) {
            rx.append("[^/]+");
        } else if (host.startsWith("*.")) {
            rx.append("([^/]+\\.)?").append(Pattern.quote(host.substring(2)));
        } else {
            rx.append(Pattern.quote(host));
        }
        rx.append("(:\\d+)?");
        // path glob: * = any chars
        rx.append(globToRegex(path));
        rx.append("$");
        try {
            return Pattern.compile(rx.toString(), Pattern.CASE_INSENSITIVE);
        } catch (Exception e) {
            return null;
        }
    }

    private static String globToRegex(String glob) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') sb.append(".*");
            else if (c == '?') sb.append('.');
            else {
                if (".[](){}^$+\\|".indexOf(c) >= 0) sb.append('\\');
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String SHIM_JS =
            ";window.chrome=window.chrome||{};" +
            "if(!chrome.storage){chrome.storage={local:{" +
            "get:function(keys,cb){var o={};try{var p='__riven_ext_storage__';" +
            "var all=JSON.parse(localStorage.getItem(p)||'{}');" +
            "if(keys===null||keys===undefined){o=all;}" +
            "else if(typeof keys==='string'){if(keys in all)o[keys]=all[keys];}" +
            "else if(Array.isArray(keys)){keys.forEach(function(k){if(k in all)o[k]=all[k];});}" +
            "else{Object.keys(keys).forEach(function(k){o[k]=(k in all)?all[k]:keys[k];});}" +
            "}catch(e){} if(cb)try{cb(o);}catch(e){} return Promise.resolve(o);}," +
            "set:function(obj,cb){try{var p='__riven_ext_storage__';" +
            "var all=JSON.parse(localStorage.getItem(p)||'{}');" +
            "Object.keys(obj).forEach(function(k){all[k]=obj[k];});" +
            "localStorage.setItem(p,JSON.stringify(all));}catch(e){} if(cb)try{cb();}catch(e){} return Promise.resolve();}" +
            "}};}" +
            "if(!chrome.runtime){chrome.runtime={sendMessage:function(){},getURL:function(p){return p;},onMessage:{addListener:function(){}}};}" +
            "if(!chrome.i18n){chrome.i18n={getMessage:function(k){return k;},getUILanguage:function(){return navigator.language;}};}" +
            "if(!chrome.runtime.onMessage){chrome.runtime.onMessage={addListener:function(){}};}" +
            "if(!chrome.runtime.sendMessage){chrome.runtime.sendMessage=function(){};}\n";

    private static JSONObject toJson(Extension ext) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", ext.id);
            o.put("name", ext.name);
            o.put("version", ext.version);
            o.put("description", ext.description);
            o.put("defaultLocale", ext.defaultLocale);
            o.put("manifestVersion", ext.manifestVersion);
            o.put("userscript", ext.userscript);
            JSONArray arr = new JSONArray();
            for (ContentScript cs : ext.scripts) {
                JSONObject so = new JSONObject();
                so.put("matches", new JSONArray(cs.matches));
                so.put("js", new JSONArray(cs.js));
                so.put("css", new JSONArray(cs.css));
                so.put("runAt", cs.runAt);
                arr.put(so);
            }
            o.put("scripts", arr);
        } catch (JSONException ignored) {
        }
        return o;
    }

    private static Extension fromJson(JSONObject o) {
        try {
            Extension ext = new Extension();
            ext.id = o.getString("id");
            ext.name = o.optString("name", "Unnamed extension");
            ext.version = o.optString("version", "0");
            ext.description = o.optString("description", "");
            ext.defaultLocale = o.optString("defaultLocale", "");
            ext.manifestVersion = o.optInt("manifestVersion", 3);
            ext.userscript = o.optBoolean("userscript", false);
            JSONArray arr = o.optJSONArray("scripts");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject so = arr.getJSONObject(i);
                    ContentScript cs = new ContentScript();
                    collectStrings(so.optJSONArray("matches"), cs.matches);
                    collectStrings(so.optJSONArray("js"), cs.js);
                    collectStrings(so.optJSONArray("css"), cs.css);
                    cs.runAt = so.optString("runAt", "document_idle");
                    ext.scripts.add(cs);
                }
            }
            return ext;
        } catch (Exception e) {
            return null;
        }
    }

    private static String sanitizeEntryName(String name) {
        if (name == null) return "";
        String n = name.replace('\\', '/');
        while (n.startsWith("/")) n = n.substring(1);
        // drop "./" and reject traversal
        if (n.contains("../") || n.equals("..") || n.contains("/..")) return "";
        return n;
    }

    private static String makeId(String seed) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(seed.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return "ext" + Math.abs(seed.hashCode());
        }
    }

    private static int indexOf(byte[] data, byte[] needle, int from) {
        outer:
        for (int i = from; i <= data.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static String readText(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            return new String(readAll(in), StandardCharsets.UTF_8);
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) deleteRecursive(c);
        }
        f.delete();
    }
}
