package com.riven.browser;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Riven Shields: ABP-syntax network + cosmetic filter engine.
 *
 * Network syntax: ||host^, |prefix, suffix|, * wildcards, ^ separator, @@ exceptions,
 * options third-party / ~third-party, domain=a.com|~b.com, script, image, stylesheet,
 * xmlhttprequest, subdocument, media, font, websocket, object, ping, other, match-case
 * and their ~negations. Unsupported options are ignored.
 * Cosmetic syntax: example.com##.ad, ##.generic-ad, example.com#@#.ad.
 */
public final class AdBlocker {
    public static final int TYPE_DOCUMENT = 1;
    public static final int TYPE_SUBDOCUMENT = 2;
    public static final int TYPE_SCRIPT = 4;
    public static final int TYPE_IMAGE = 8;
    public static final int TYPE_STYLESHEET = 16;
    public static final int TYPE_XHR = 32;
    public static final int TYPE_MEDIA = 64;
    public static final int TYPE_FONT = 128;
    public static final int TYPE_WEBSOCKET = 256;
    public static final int TYPE_OBJECT = 512;
    public static final int TYPE_PING = 1024;
    public static final int TYPE_OTHER = 2048;
    private static final String EXCLUDE_PREFIX = "\u0001";

    private static final class Rule {
        Pattern regex;
        boolean allow;
        boolean caseSensitive;
        int types;
        int notTypes;
        boolean thirdPartyOnly;
        boolean firstPartyOnly;
        final Set<String> includeDomains = new HashSet<>();
        final Set<String> excludeDomains = new HashSet<>();
        String token;
    }

    private final Context appContext;
    private final Prefs prefs;
    private final Object lock = new Object();

    private Map<String, List<Rule>> blockIndex = new HashMap<>();
    private Map<String, List<Rule>> allowIndex = new HashMap<>();
    private final Map<String, List<String>> cosmeticHide = new HashMap<>();
    private final Map<String, List<String>> cosmeticAllow = new HashMap<>();
    private final List<String> genericHide = new ArrayList<>();
    private final List<String> genericAllow = new ArrayList<>();

    private final AtomicInteger totalBlocked = new AtomicInteger();
    private volatile boolean enabled = true;
    private volatile int networkRuleCount = 0;
    private volatile int cosmeticRuleCount = 0;
    private volatile int builtinRules = 0;
    private volatile int customRules = 0;
    private volatile int importedRules = 0;

    public AdBlocker(Context context, Prefs prefs) {
        this.appContext = context.getApplicationContext();
        this.prefs = prefs;
        reload();
    }

    /** Reloads built-in list, user custom filters and any imported list stored on disk. */
    public void reload() {
        synchronized (lock) {
            blockIndex = new HashMap<>();
            allowIndex = new HashMap<>();
            cosmeticHide.clear();
            cosmeticAllow.clear();
            genericHide.clear();
            genericAllow.clear();
            networkRuleCount = 0;
            cosmeticRuleCount = 0;

            builtinRules = 0;
            customRules = 0;
            importedRules = 0;
            if (prefs.blockBuiltin()) builtinRules = loadAsset("riven/filters.txt");
            if (prefs.blockCustom()) {
                String custom = prefs.customFilters();
                if (custom != null && !custom.trim().isEmpty()) {
                    customRules = loadSource(new ByteArrayInputStream(custom.getBytes(StandardCharsets.UTF_8)));
                }
            }
            File extra = new File(appContext.getFilesDir(), "extra_filters.txt");
            if (prefs.blockImported() && extra.isFile() && extra.length() < 8L * 1024 * 1024) {
                try (InputStream in = new FileInputStream(extra)) {
                    importedRules = loadSource(in);
                } catch (IOException ignored) {
                }
            }
            enabled = prefs.adblockEnabled();
        }
    }

    public boolean builtinEnabled() { return prefs.blockBuiltin(); }
    public boolean customEnabled() { return prefs.blockCustom(); }
    public boolean importedEnabled() { return prefs.blockImported(); }

    public void setBuiltinEnabled(boolean on) { prefs.setBlockBuiltin(on); reload(); }
    public void setCustomEnabled(boolean on) { prefs.setBlockCustom(on); reload(); }
    public void setImportedEnabled(boolean on) { prefs.setBlockImported(on); reload(); }

    public int builtinRuleCount() { return builtinRules; }
    public int customRuleCount() { return customRules; }
    public int importedRuleCount() { return importedRules; }

    public void setEnabled(boolean on) {
        enabled = on;
        prefs.setAdblockEnabled(on);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int ruleCount() {
        return networkRuleCount;
    }

    public int cosmeticCount() {
        return cosmeticRuleCount;
    }

    public int totalBlocked() {
        return totalBlocked.get();
    }

    public void resetCount() {
        totalBlocked.set(0);
    }

    private int loadAsset(String path) {
        try {
            AssetManager am = appContext.getAssets();
            try (InputStream in = am.open(path)) {
                return loadSource(in);
            }
        } catch (IOException ignored) {
            return 0;
        }
    }

    private void loadString(String text) {
        if (text == null || text.trim().isEmpty()) return;
        loadSource(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    /** Parses a filter list and merges it into the engine. Returns rules added. */
    public int addFilterList(String content) {
        synchronized (lock) {
            if (content == null || content.trim().isEmpty()) return 0;
            return loadSource(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
        }
    }

    public void setCustomFilters(String filters) {
        prefs.setCustomFilters(filters);
        reload();
    }

    private int loadSource(InputStream in) {
        int added = 0;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (parseLine(line)) added++;
            }
        } catch (IOException ignored) {
        }
        return added;
    }

    private boolean parseLine(String raw) {
        if (raw == null) return false;
        String line = raw.trim();
        if (line.isEmpty() || line.startsWith("!") || line.startsWith("[Adblock")) return false;
        if (line.contains("#@#") || line.contains("##") || line.contains("#?#")) {
            synchronized (lock) {
                return cosmeticAdd(line);
            }
        }
        if (line.contains("#$#") || line.contains("#%#")) return false;

        boolean allow = false;
        if (line.startsWith("@@")) {
            allow = true;
            line = line.substring(2);
        }
        String patternPart = line;
        String optionsPart = "";
        int dollar = line.lastIndexOf('$');
        if (dollar > 0 && dollar < line.length() - 1) {
            String tail = line.substring(dollar + 1);
            if (tail.matches("[A-Za-z0-9_~=,.|\\-]+")) {
                patternPart = line.substring(0, dollar);
                optionsPart = tail;
            }
        }
        if (patternPart.isEmpty() || patternPart.equals("*")) return false;

        Rule rule = new Rule();
        rule.allow = allow;
        boolean matchCase = false;

        if (!optionsPart.isEmpty()) {
            for (String optRaw : optionsPart.split(",")) {
                String opt = optRaw.trim();
                if (opt.isEmpty()) continue;
                boolean neg = opt.startsWith("~");
                if (neg) opt = opt.substring(1);
                String lower = opt.toLowerCase(Locale.US);
                if (lower.equals("third-party") || lower.equals("3p")) {
                    if (!neg) rule.thirdPartyOnly = true;
                    else rule.firstPartyOnly = true;
                } else if (lower.startsWith("domain=")) {
                    for (String d : opt.substring(7).split("\\|")) {
                        d = d.trim().toLowerCase(Locale.US);
                        if (d.isEmpty()) continue;
                        if (d.startsWith("~")) rule.excludeDomains.add(d.substring(1));
                        else rule.includeDomains.add(d);
                    }
                } else if (lower.equals("match-case")) {
                    if (!neg) matchCase = true;
                } else if (lower.equals("document") || lower.equals("doc")) {
                    rule.types |= TYPE_DOCUMENT;
                } else if (lower.equals("important")) {
                    // Prioritised in real engines; our allow-before-block order already handles most cases.
                } else {
                    int bit = typeBit(lower);
                    if (bit != 0) {
                        if (neg) rule.notTypes |= bit;
                        else rule.types |= bit;
                    }
                    // popup, csp, redirect, rewrite, elemhide, generichide, etc. are ignored.
                }
            }
        }

        rule.caseSensitive = matchCase;
        Pattern regex = compilePattern(patternPart, !matchCase);
        if (regex == null) return false;
        rule.regex = regex;
        rule.token = extractToken(patternPart);
        Map<String, List<Rule>> index = allow ? allowIndex : blockIndex;
        String key = rule.token == null ? "" : rule.token;
        List<Rule> list = index.get(key);
        if (list == null) {
            list = new ArrayList<>();
            index.put(key, list);
        }
        list.add(rule);
        networkRuleCount++;
        return true;
    }

    private boolean cosmeticAdd(String line) {
        int idx;
        boolean exception;
        if ((idx = line.indexOf("#@#")) >= 0) {
            exception = true;
        } else if ((idx = line.indexOf("##")) >= 0) {
            exception = false;
        } else {
            return false;
        }
        int sepLen = exception ? 3 : 2;
        String domainsPart = line.substring(0, idx).trim();
        String selector = line.substring(idx + sepLen).trim();
        if (selector.isEmpty() || selector.contains("{") || selector.contains("}")
                || selector.contains("</style")) return false;
        if (selector.equals("body") || selector.equals("html") || selector.startsWith("+js(")) return false;

        List<String> include = new ArrayList<>();
        List<String> exclude = new ArrayList<>();
        if (domainsPart.isEmpty()) {
            include.add("");
        } else {
            for (String d : domainsPart.split(",")) {
                d = d.trim().toLowerCase(Locale.US);
                if (d.isEmpty()) continue;
                if (d.startsWith("~")) exclude.add(d.substring(1));
                else include.add(d);
            }
            if (include.isEmpty()) include.add("");
        }
        Map<String, List<String>> hideBucket = exception ? cosmeticAllow : cosmeticHide;
        for (String d : include) {
            if (d.isEmpty()) {
                (exception ? genericAllow : genericHide).add(selector);
            } else {
                List<String> list = hideBucket.get(d);
                if (list == null) {
                    list = new ArrayList<>();
                    hideBucket.put(d, list);
                }
                list.add(selector);
            }
            for (String ex : exclude) {
                String key = EXCLUDE_PREFIX + ex;
                List<String> exList = hideBucket.get(key);
                if (exList == null) {
                    exList = new ArrayList<>();
                    hideBucket.put(key, exList);
                }
                exList.add(selector);
            }
        }
        if (!exception) cosmeticRuleCount++;
        return true;
    }

    private static int typeBit(String name) {
        switch (name) {
            case "script": return TYPE_SCRIPT;
            case "image": return TYPE_IMAGE;
            case "stylesheet": case "css": return TYPE_STYLESHEET;
            case "xmlhttprequest": case "xhr": return TYPE_XHR;
            case "subdocument": case "frame": return TYPE_SUBDOCUMENT;
            case "media": return TYPE_MEDIA;
            case "font": return TYPE_FONT;
            case "websocket": return TYPE_WEBSOCKET;
            case "object": return TYPE_OBJECT;
            case "ping": case "beacon": return TYPE_PING;
            case "other": return TYPE_OTHER;
            default: return 0;
        }
    }

    private static Pattern compilePattern(String pattern, boolean ignoreCase) {
        boolean domainAnchor = pattern.startsWith("||");
        boolean startAnchor = !domainAnchor && pattern.startsWith("|");
        boolean endAnchor = pattern.endsWith("|") && !pattern.endsWith("\\|");
        String p = pattern;
        if (domainAnchor) p = p.substring(2);
        else if (startAnchor) p = p.substring(1);
        if (endAnchor) p = p.substring(0, p.length() - 1);

        StringBuilder sb = new StringBuilder();
        if (domainAnchor) {
            sb.append("^[a-z][a-z0-9+.-]*://([^/?#]*\\.)?");
        } else if (startAnchor) {
            sb.append("^");
        }
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            switch (c) {
                case '*':
                    sb.append(".*");
                    break;
                case '^':
                    sb.append("(?:[^A-Za-z0-9_.%\\-]|$)");
                    break;
                case '\\':
                    if (i + 1 < p.length()) sb.append(Pattern.quote(String.valueOf(p.charAt(++i))));
                    else sb.append("\\\\");
                    break;
                default:
                    if (".[](){}?+$|".indexOf(c) >= 0) sb.append('\\');
                    sb.append(c);
            }
        }
        if (endAnchor) sb.append("$");
        int flags = ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
        try {
            return Pattern.compile(sb.toString(), flags);
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractToken(String pattern) {
        String lower = pattern.toLowerCase(Locale.US);
        String best = null;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i <= lower.length(); i++) {
            char c = i < lower.length() ? lower.charAt(i) : ' ';
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                cur.append(c);
            } else {
                if (cur.length() >= 4) {
                    String t = cur.toString();
                    if (!t.equals("http") && !t.equals("https") && !t.equals("www") && !t.equals("com")) {
                        if (best == null || t.length() > best.length()) best = t;
                    }
                }
                cur.setLength(0);
            }
        }
        return best;
    }

    private static int resourceType(boolean mainFrame, String accept) {
        if (mainFrame) return TYPE_DOCUMENT;
        String a = accept == null ? "" : accept.toLowerCase(Locale.US);
        if (a.startsWith("image/")) return TYPE_IMAGE;
        if (a.startsWith("text/css")) return TYPE_STYLESHEET;
        if (a.startsWith("font/") || a.contains("font")) return TYPE_FONT;
        if (a.startsWith("video/") || a.startsWith("audio/")) return TYPE_MEDIA;
        if (a.startsWith("text/html")) return TYPE_SUBDOCUMENT;
        return TYPE_XHR;
    }

    private static boolean ruleMatches(Rule r, String urlLower, String urlOriginal, String pageHost,
                                       String requestHost, int type) {
        if (r.types != 0 && (r.types & type) == 0) return false;
        if ((r.notTypes & type) != 0) return false;
        boolean thirdParty = UrlUtils.isThirdParty(pageHost, requestHost);
        if (r.thirdPartyOnly && !thirdParty) return false;
        if (r.firstPartyOnly && thirdParty) return false;

        String page = pageHost == null ? "" : pageHost.toLowerCase(Locale.US);
        if (!r.includeDomains.isEmpty()) {
            boolean ok = false;
            for (String d : r.includeDomains) {
                if (domainMatches(page, d)) { ok = true; break; }
            }
            if (!ok) return false;
        }
        for (String d : r.excludeDomains) {
            if (domainMatches(page, d)) return false;
        }
        String hay = r.caseSensitive ? urlOriginal : urlLower;
        return r.regex.matcher(hay).find();
    }

    private static boolean domainMatches(String host, String pattern) {
        if (pattern.isEmpty()) return true;
        String h = host.toLowerCase(Locale.US);
        String p = pattern.toLowerCase(Locale.US);
        if (p.startsWith("*.")) p = p.substring(2);
        return h.equals(p) || h.endsWith("." + p);
    }

    private static boolean anyMatch(Map<String, List<Rule>> index, String urlLower, String urlOriginal,
                                    String pageHost, String requestHost, int type) {
        List<Rule> generic = index.get("");
        if (generic != null) {
            for (Rule r : generic) {
                if (ruleMatches(r, urlLower, urlOriginal, pageHost, requestHost, type)) return true;
            }
        }
        for (Map.Entry<String, List<Rule>> e : index.entrySet()) {
            String token = e.getKey();
            if (token.isEmpty() || !urlLower.contains(token)) continue;
            for (Rule r : e.getValue()) {
                if (ruleMatches(r, urlLower, urlOriginal, pageHost, requestHost, type)) return true;
            }
        }
        return false;
    }

    /** Network decision for subresource requests. Main-frame navigations are never blocked. */
    public boolean shouldBlock(String url, String pageUrl, boolean isMainFrame, String acceptHeader) {
        if (!enabled || !UrlUtils.isHttp(url) || isMainFrame) return false;
        String pageHost = UrlUtils.host(pageUrl);
        String requestHost = UrlUtils.host(url);
        int type = resourceType(false, acceptHeader);
        String urlLower = url.toLowerCase(Locale.US);
        boolean blocked;
        synchronized (lock) {
            if (anyMatch(allowIndex, urlLower, url, pageHost, requestHost, type)) return false;
            blocked = anyMatch(blockIndex, urlLower, url, pageHost, requestHost, type);
        }
        if (blocked) totalBlocked.incrementAndGet();
        return blocked;
    }

    /** Cosmetic CSS for a page host, or empty string. */
    public String cosmeticCss(String pageUrl) {
        if (!enabled || !prefs.cosmeticEnabled()) return "";
        String host = UrlUtils.host(pageUrl);
        if (host.isEmpty()) return "";
        Set<String> selectors = new LinkedHashSet<>();
        Set<String> excluded = new HashSet<>();
        synchronized (lock) {
            selectors.addAll(genericHide);
            excluded.addAll(genericAllow);
            for (Map.Entry<String, List<String>> e : cosmeticHide.entrySet()) {
                String key = e.getKey();
                if (key.startsWith(EXCLUDE_PREFIX)) continue;
                if (domainMatches(host, key)) selectors.addAll(e.getValue());
            }
            for (Map.Entry<String, List<String>> e : cosmeticHide.entrySet()) {
                String key = e.getKey();
                if (key.startsWith(EXCLUDE_PREFIX) && domainMatches(host, key.substring(1))) {
                    excluded.addAll(e.getValue());
                }
            }
            for (Map.Entry<String, List<String>> e : cosmeticAllow.entrySet()) {
                String key = e.getKey();
                if (key.startsWith(EXCLUDE_PREFIX)) continue;
                if (domainMatches(host, key)) excluded.addAll(e.getValue());
            }
        }
        selectors.removeAll(excluded);
        if (selectors.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String sel : selectors) {
            String s = sel.trim();
            if (s.isEmpty() || s.length() > 500) continue;
            sb.append(s).append("{display:none!important}\n");
            if (sb.length() > 60_000) break;
        }
        return sb.toString();
    }
}
