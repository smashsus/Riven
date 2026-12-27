package com.riven.browser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Passive media sniffer: records streaming and video URLs seen while browsing. */
public final class MediaSniffer {
    public static final class Item {
        public final String url;
        public final String type;
        public final String pageUrl;
        public final long time;

        Item(String url, String type, String pageUrl, long time) {
            this.url = url;
            this.type = type;
            this.pageUrl = pageUrl;
            this.time = time;
        }
    }

    private static final int MAX_ITEMS = 250;
    private final Set<String> seen = Collections.synchronizedSet(new LinkedHashSet<String>());
    private final List<Item> items = Collections.synchronizedList(new ArrayList<Item>());

    /** Returns the detected media type, or null if the URL is not media. */
    public static String detect(String url, String contentType) {
        if (url == null) return null;
        String u = url.toLowerCase(Locale.US);
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.US);
        if (ct.contains("mpegurl") || u.contains(".m3u8")) return "HLS (.m3u8)";
        if (ct.contains("dash+xml") || u.contains(".mpd")) return "DASH (.mpd)";
        if (ct.startsWith("video/") || ct.startsWith("audio/")) return "Media stream";
        int q = u.indexOf('?');
        String path = q >= 0 ? u.substring(0, q) : u;
        if (path.endsWith(".mp4") || path.endsWith(".m4v") || path.endsWith(".webm")
                || path.endsWith(".mkv") || path.endsWith(".mov") || path.endsWith(".ts")
                || path.endsWith(".mp3") || path.endsWith(".m4a") || path.endsWith(".flac")) {
            return "Direct media";
        }
        if (path.endsWith(".m3u")) return "Playlist";
        return null;
    }

    public void observe(String url, String contentType, String pageUrl) {
        String type = detect(url, contentType);
        if (type == null) return;
        // Ignore tiny image-like or manifest noise.
        if (url.startsWith("data:") || url.startsWith("blob:")) return;
        if (!seen.add(url)) return;
        synchronized (items) {
            items.add(0, new Item(url, type, pageUrl, System.currentTimeMillis()));
            while (items.size() > MAX_ITEMS) {
                Item removed = items.remove(items.size() - 1);
                seen.remove(removed.url);
            }
        }
    }

    public List<Item> snapshot() {
        synchronized (items) {
            return new ArrayList<>(items);
        }
    }

    /** Number of detected streams belonging to the given page (same URL or same host). */
    public int countForPage(String pageUrl) {
        if (pageUrl == null || pageUrl.isEmpty()) return 0;
        String host = UrlUtils.host(pageUrl);
        int count = 0;
        synchronized (items) {
            for (Item it : items) {
                if (pageUrl.equals(it.pageUrl)) count++;
                else if (!host.isEmpty() && host.equals(UrlUtils.host(it.pageUrl))) count++;
            }
        }
        return count;
    }

    public void clear() {
        seen.clear();
        items.clear();
    }
}
