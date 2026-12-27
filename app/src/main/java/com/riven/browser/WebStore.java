package com.riven.browser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal Chrome Web Store client. The store serves a server-rendered listing to a
 * desktop Chrome UA and an "unsupported browser" page to mobile UAs, so requests
 * here always use the desktop UA. No HTML parser dependency: the markup carries
 * stable data-item-id attributes and per-card icon/name fields.
 */
public final class WebStore {
    private WebStore() {}

    public static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    public static final String BASE = "https://chromewebstore.google.com";

    public static final class Item {
        public String id = "";
        public String name = "";
        public String icon = "";
        public String publisher = "";
        public String rating = "";
        public String slug = "";
        public String description = "";
    }

    private static final Pattern ITEM = Pattern.compile("data-item-id=\"([a-p]{32})\"");
    private static final Pattern HREF = Pattern.compile("href=\"\\.?/?detail/([^/\"?#]+)/([a-p]{32})");
    private static final Pattern H2 = Pattern.compile("<h2[^>]*>(.*?)</h2>", Pattern.DOTALL);
    private static final Pattern P_TITLE = Pattern.compile("<p[^>]*class=\"GzKZcb\"[^>]*title=\"([^\"]+)\"");
    private static final Pattern ICON_A = Pattern.compile("class=\"kWgbMe\"");
    private static final Pattern ICON_B = Pattern.compile("class=\"JfY1vd\"");
    private static final Pattern SRC = Pattern.compile("src=\"([^\"]+)\"");
    private static final Pattern PUB = Pattern.compile("<span class=\"cJI8ee[^\"]*\">([^<]*)</span>");
    private static final Pattern RATING = Pattern.compile("<span class=\"Vq0ZA\">([^<]*)</span>");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern META_DESC = Pattern.compile(
            "<meta[^>]+(?:name|property)=\"(?:description|og:description)\"[^>]+content=\"([^\"]*)\"");
    private static final Pattern OG_IMAGE = Pattern.compile(
            "<meta[^>]+property=\"og:image\"[^>]+content=\"([^\"]*)\"");

    public static String searchUrl(String query) {
        return BASE + "/search/" + URLEncoder.encode(query == null ? "" : query, StandardCharsets.UTF_8) + "?hl=en";
    }

    public static String categoryUrl(String path) {
        return BASE + "/category/extensions" + (path == null || path.isEmpty() ? "" : "/" + path) + "?hl=en";
    }

    public static List<Item> search(String query) throws IOException {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return browse();
        return parseListing(fetch(searchUrl(q)));
    }

    public static List<Item> browse() throws IOException {
        return parseListing(fetch(categoryUrl("")));
    }

    public static List<Item> parseListing(String html) {
        List<Item> out = new ArrayList<>();
        if (html == null || html.isEmpty()) return out;
        Map<String, Boolean> seen = new LinkedHashMap<>();
        Matcher m = ITEM.matcher(html);
        int last = -1;
        List<int[]> spans = new ArrayList<>();
        while (m.find()) {
            spans.add(new int[]{m.start(), m.end()});
        }
        for (int i = 0; i < spans.size(); i++) {
            int[] cur = spans.get(i);
            int start = cur[0];
            int end = i + 1 < spans.size() ? spans.get(i + 1)[0] : Math.min(html.length(), start + 12000);
            String id = html.substring(cur[1] - 33, cur[1] - 1);
            if (seen.containsKey(id)) continue;
            seen.put(id, Boolean.TRUE);
            String chunk = html.substring(start, Math.min(end, start + 12000));
            Item item = new Item();
            item.id = id;
            Matcher href = HREF.matcher(chunk);
            if (href.find()) {
                item.slug = href.group(1);
                if (href.group(2).equals(id)) item.id = id;
            }
            item.name = parseName(chunk);
            item.icon = parseIcon(chunk);
            Matcher pub = PUB.matcher(chunk);
            if (pub.find()) item.publisher = pub.group(1);
            Matcher rating = RATING.matcher(chunk);
            if (rating.find()) item.rating = rating.group(1);
            if (!item.name.isEmpty()) out.add(item);
        }
        return out;
    }

    private static String parseName(String chunk) {
        Matcher h2 = H2.matcher(chunk);
        if (h2.find()) {
            String n = unescape(TAG.matcher(h2.group(1)).replaceAll("")).trim();
            if (!n.isEmpty()) return n;
        }
        Matcher p = P_TITLE.matcher(chunk);
        if (p.find()) return unescape(p.group(1)).trim();
        return "";
    }

    private static String parseIcon(String chunk) {
        for (Pattern pat : new Pattern[]{ICON_A, ICON_B}) {
            Matcher cls = pat.matcher(chunk);
            if (cls.find()) {
                // The src precedes the class attribute on the same <img> tag.
                int tagStart = chunk.lastIndexOf("<img", cls.start());
                if (tagStart >= 0) {
                    String tag = chunk.substring(tagStart, Math.min(chunk.length(), cls.end() + 200));
                    Matcher src = SRC.matcher(tag);
                    if (src.find()) return src.group(1);
                }
            }
        }
        return "";
    }

    /** Fetches a detail page and fills description (and icon when missing). */
    public static Item detail(Item item) throws IOException {
        if (item == null || item.id.isEmpty()) return item;
        String html = fetch(BASE + "/detail/" + (item.slug.isEmpty() ? "_" : item.slug) + "/" + item.id + "?hl=en");
        if (item.name.isEmpty()) {
            Matcher t = Pattern.compile("<title>([^<]*)</title>").matcher(html);
            if (t.find()) {
                String n = unescape(t.group(1)).trim();
                int dash = n.lastIndexOf(" - Chrome Web Store");
                if (dash > 0) n = n.substring(0, dash);
                item.name = n;
            }
        }
        Matcher d = META_DESC.matcher(html);
        if (d.find()) item.description = unescape(d.group(1));
        if (item.icon.isEmpty()) {
            Matcher img = OG_IMAGE.matcher(html);
            if (img.find()) item.icon = img.group(1);
        }
        return item;
    }

    /** Downloads the installable CRX via the same update endpoint Chrome uses. */
    public static byte[] downloadCrx(String id) throws IOException {
        if (id == null || !id.matches("[a-p]{32}")) throw new IOException("Invalid extension id");
        String url = "https://clients2.google.com/service/update2/crx?response=redirect&prodversion=124.0"
                + "&acceptformat=crx2,crx3&x=id%3D" + id + "%26uc";
        HttpURLConnection c = open(url);
        try {
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("CRX redirect missing");
                c = open(loc);
            }
            if (c.getResponseCode() != 200) throw new IOException("CRX download failed (" + c.getResponseCode() + ")");
            try (InputStream in = c.getInputStream()) {
                return readLimited(in, 40 * 1024 * 1024);
            }
        } finally {
            try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    private static String fetch(String url) throws IOException {
        HttpURLConnection c = open(url);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("Web Store returned HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 3 * 1024 * 1024) break;
                    bos.write(buf, 0, n);
                }
                return bos.toString("UTF-8");
            }
        } finally {
            try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", DESKTOP_UA);
        c.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        return c;
    }

    private static byte[] readLimited(InputStream in, int max) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (bos.size() + n > max) throw new IOException("File too large");
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    public static String unescape(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").replace("&#x2F;", "/");
    }
}
