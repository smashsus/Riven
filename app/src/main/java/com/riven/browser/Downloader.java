package com.riven.browser;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-app multi-connection downloader (Prism-style): splits a file into up to 32 byte
 * ranges fetched in parallel with HTTP Range requests, writes them into a pre-sized
 * staging file through positional FileChannel writes, then publishes the result to
 * public Download/Riven/ via MediaStore.
 *
 * Servers that ignore Range (200 instead of 206) or omit Content-Length fall back to a
 * single stream. Completed and failed entries are kept as a persisted history.
 */
public final class Downloader {
    public static final int CHUNKS = 32;
    public static final int STATUS_QUEUED = 0;
    public static final int STATUS_RUNNING = 1;
    public static final int STATUS_DONE = 2;
    public static final int STATUS_FAILED = 3;
    public static final int STATUS_CANCELLED = 4;

    private static final String FOLDER = Environment.DIRECTORY_DOWNLOADS + "/Riven/";
    private static final int MAX_HISTORY = 100;
    private static final long THROTTLE_NANOS = 120_000_000L;

    public static final class Entry {
        public final String id;
        public String url = "";
        public String fileName = "";
        public String mime = "";
        public String pageUrl = "";
        public String error = "";
        public String savedPath = "";
        public String contentUri = "";
        public volatile long totalBytes;
        public volatile long downloadedBytes;
        public volatile long createdAt;
        public volatile long finishedAt;
        public volatile int status = STATUS_QUEUED;
        public volatile int chunkCount = 1;
        final AtomicLong downloaded = new AtomicLong();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicLong lastNotify = new AtomicLong(0);
        volatile boolean notifiedDone;
        transient final List<HttpURLConnection> active = Collections.synchronizedList(new ArrayList<>());

        Entry(String id) {
            this.id = id;
        }
    }

    public interface Listener {
        void onDownloadsChanged();
        void onDownloadFinished(Entry entry);
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Entry> entries = Collections.synchronizedList(new ArrayList<>());
    private final ExecutorService control = Executors.newCachedThreadPool();
    private final ExecutorService chunks = Executors.newFixedThreadPool(CHUNKS);
    private volatile Listener listener;

    public Downloader(Context context) {
        this.appContext = context.getApplicationContext();
        loadHistory();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public List<Entry> entries() {
        synchronized (entries) {
            return new ArrayList<>(entries);
        }
    }

    public int activeCount() {
        synchronized (entries) {
            int n = 0;
            for (Entry e : entries) {
                if (e.status == STATUS_QUEUED || e.status == STATUS_RUNNING) n++;
            }
            return n;
        }
    }

    public Entry findById(String id) {
        synchronized (entries) {
            for (Entry e : entries) if (e.id.equals(id)) return e;
        }
        return null;
    }

    /** Starts a download. Returns immediately. */
    public Entry enqueue(final String url, final String fileName, String mime,
                         final String userAgent, final String cookie, final String referer) {
        final Entry entry = new Entry(UUID.randomUUID().toString());
        entry.url = url;
        entry.fileName = safeFileName(fileName);
        entry.mime = mime == null ? "" : mime;
        entry.createdAt = System.currentTimeMillis();
        entry.status = STATUS_QUEUED;
        synchronized (entries) {
            entries.add(0, entry);
            pruneLocked();
        }
        notifyChanged();
        control.execute(() -> runDownload(entry, userAgent, cookie, referer));
        return entry;
    }

    public void cancel(Entry entry) {
        if (entry == null) return;
        if (entry.status != STATUS_QUEUED && entry.status != STATUS_RUNNING) return;
        entry.cancelled.set(true);
        entry.status = STATUS_CANCELLED;
        entry.error = "Cancelled";
        synchronized (entry.active) {
            for (HttpURLConnection c : entry.active) {
                try {
                    c.disconnect();
                } catch (Exception ignored) {
                }
            }
            entry.active.clear();
        }
        deleteQuiet(stagingFile(entry));
        notifyChanged();
    }

    /** Removes an entry from history and deletes its MediaStore item if present. */
    public void remove(Entry entry) {
        if (entry == null) return;
        if (entry.status == STATUS_QUEUED || entry.status == STATUS_RUNNING) {
            cancel(entry);
        }
        entries.remove(entry);
        if (entry.contentUri != null && !entry.contentUri.isEmpty()) {
            try {
                appContext.getContentResolver().delete(Uri.parse(entry.contentUri), null, null);
            } catch (Exception ignored) {
            }
        }
        saveHistory();
        notifyChanged();
    }

    /** Lets the UI refresh after a file was removed outside an entry (e.g. from the folder). */
    public void notifyExternalChange() {
        notifyChanged();
    }

    public void clearFinished() {
        List<Entry> copy = entries();
        for (Entry e : copy) {
            if (e.status != STATUS_QUEUED && e.status != STATUS_RUNNING) entries.remove(e);
        }
        saveHistory();
        notifyChanged();
    }

    // ------------------------------------------------------------ engine

    private void runDownload(final Entry entry, final String userAgent, final String cookie, final String referer) {
        File staging = stagingFile(entry);
        try {
            if (entry.cancelled.get()) throw new CancelledException();
            entry.status = STATUS_RUNNING;
            notifyChanged();

            HttpURLConnection probeConn = openFollowing(entry.url, userAgent, cookie, referer, "bytes=0-0", 0);
            if (probeConn == null) throw new IOException("Invalid URL");
            entry.active.add(probeConn);
            int code = probeConn.getResponseCode();
            boolean rangeOk = false;
            long total = -1;
            HttpURLConnection singleStream = null;
            if (code == 206) {
                String cr = probeConn.getHeaderField("Content-Range");
                total = parseTotalFromContentRange(cr);
                if (total > 0) rangeOk = true;
                entry.active.remove(probeConn);
                probeConn.disconnect();
            } else if (code == 200) {
                total = probeConn.getContentLengthLong();
                singleStream = probeConn;
            } else if (code == 416) {
                total = 0;
                rangeOk = true;
                entry.active.remove(probeConn);
                probeConn.disconnect();
            } else {
                entry.active.remove(probeConn);
                probeConn.disconnect();
                throw new IOException("HTTP " + code);
            }
            if (total == 0) {
                rangeOk = false;
                total = 0;
            }

            if (rangeOk && total > 0) {
                int n = total >= 1024L * 1024L ? CHUNKS : 1;
                entry.chunkCount = n;
                entry.totalBytes = total;
                RandomAccessFile raf = new RandomAccessFile(staging, "rw");
                try (raf) {
                    raf.setLength(total);
                    final FileChannel channel = raf.getChannel();
                    List<Future<Void>> futures = new ArrayList<>();
                    for (int i = 0; i < n; i++) {
                        final long start = total * i / n;
                        final long end = total * (i + 1) / n - 1;
                        futures.add(chunks.submit(() -> fetchRange(entry, channel, start, end, userAgent, cookie, referer)));
                    }
                    for (Future<Void> f : futures) {
                        try {
                            f.get();
                        } catch (ExecutionException ee) {
                            for (Future<Void> other : futures) other.cancel(true);
                            Throwable cause = ee.getCause() == null ? ee : ee.getCause();
                            if (cause instanceof CancelledException || entry.cancelled.get()) throw new CancelledException();
                            throw new IOException(cause.getMessage() == null ? "Chunk failed" : cause.getMessage());
                        }
                    }
                }
                if (entry.cancelled.get()) throw new CancelledException();
                if (staging.length() < total) throw new IOException("Incomplete file (" + staging.length() + "/" + total + ")");
            } else {
                // Single stream fallback: either no range support, unknown length or tiny file.
                entry.chunkCount = 1;
                entry.totalBytes = total;
                try (FileOutputStream fos = new FileOutputStream(staging)) {
                    HttpURLConnection conn = singleStream;
                    if (conn == null) {
                        conn = openFollowing(entry.url, userAgent, cookie, referer, null, 0);
                        if (conn == null) throw new IOException("Invalid URL");
                        entry.active.add(conn);
                        int c2 = conn.getResponseCode();
                        if (c2 < 200 || c2 >= 300) {
                            entry.active.remove(conn);
                            conn.disconnect();
                            throw new IOException("HTTP " + c2);
                        }
                        if (entry.totalBytes <= 0) entry.totalBytes = conn.getContentLengthLong();
                    }
                    try (InputStream in = conn.getInputStream()) {
                        byte[] buf = new byte[64 * 1024];
                        int r;
                        while ((r = in.read(buf)) > 0) {
                            if (entry.cancelled.get()) throw new CancelledException();
                            fos.write(buf, 0, r);
                            entry.downloaded.addAndGet(r);
                            entry.downloadedBytes = entry.downloaded.get();
                            maybeNotify(entry);
                        }
                    } finally {
                        entry.active.remove(conn);
                        conn.disconnect();
                    }
                }
                if (entry.cancelled.get()) throw new CancelledException();
                if (entry.totalBytes <= 0) entry.totalBytes = staging.length();
                if (entry.totalBytes > 0 && staging.length() != entry.totalBytes) {
                    // Content-Length may be compressed size; trust the real file length.
                    entry.totalBytes = staging.length();
                }
                entry.downloaded.set(entry.totalBytes);
                entry.downloadedBytes = entry.totalBytes;
            }
            if (entry.cancelled.get()) throw new CancelledException();
            publish(entry, staging);
            entry.status = STATUS_DONE;
            entry.finishedAt = System.currentTimeMillis();
            entry.error = "";
            deleteQuiet(staging);
            saveHistory();
            notifyChanged();
            notifyFinished(entry);
        } catch (CancelledException ce) {
            entry.status = STATUS_CANCELLED;
            entry.error = "Cancelled";
            deleteQuiet(staging);
            notifyChanged();
        } catch (Exception e) {
            if (entry.cancelled.get()) {
                entry.status = STATUS_CANCELLED;
                entry.error = "Cancelled";
            } else {
                entry.status = STATUS_FAILED;
                entry.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            entry.finishedAt = System.currentTimeMillis();
            deleteQuiet(staging);
            saveHistory();
            notifyChanged();
            notifyFinished(entry);
        }
    }

    private Void fetchRange(Entry entry, FileChannel channel, long start, long end,
                            String userAgent, String cookie, String referer) throws Exception {
        long pos = start;
        int attempts = 0;
        while (pos <= end) {
            if (entry.cancelled.get() || Thread.currentThread().isInterrupted()) throw new CancelledException();
            HttpURLConnection conn = openFollowing(entry.url, userAgent, cookie, referer,
                    "bytes=" + pos + "-" + end, 0);
            if (conn == null) throw new IOException("Invalid URL");
            entry.active.add(conn);
            try {
                int code = conn.getResponseCode();
                if (code != 206 && code != 200) throw new IOException("HTTP " + code);
                try (InputStream in = conn.getInputStream()) {
                    if (code == 200 && pos > 0) {
                        // Server ignored Range on a retry: skip what we already have.
                        long skip = pos;
                        while (skip > 0) {
                            long s = in.skip(skip);
                            if (s <= 0) {
                                if (in.read() < 0) break;
                                s = 1;
                            }
                            skip -= s;
                        }
                    }
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    while (pos <= end && (r = in.read(buf, 0, (int) Math.min(buf.length, end - pos + 1))) > 0) {
                        if (entry.cancelled.get()) throw new CancelledException();
                        ByteBuffer bb = ByteBuffer.wrap(buf, 0, r);
                        long wp = pos;
                        while (bb.hasRemaining()) {
                            int w = channel.write(bb, wp);
                            wp += w;
                        }
                        pos += r;
                        entry.downloaded.addAndGet(r);
                        entry.downloadedBytes = entry.downloaded.get();
                        maybeNotify(entry);
                    }
                }
                attempts = 0;
                if (pos <= end) {
                    // Connection ended early; retry the remaining tail.
                    throw new IOException("Short read");
                }
            } catch (IOException ioe) {
                if (entry.cancelled.get()) throw new CancelledException();
                if (++attempts > 4) throw ioe;
                Thread.sleep(250L * attempts);
            } finally {
                entry.active.remove(conn);
                conn.disconnect();
            }
        }
        return null;
    }

    private void publish(Entry entry, File staging) throws IOException {
        String displayName = uniqueName(entry.fileName);
        entry.fileName = displayName;
        String mime = entry.mime;
        if (mime == null || mime.isEmpty()) mime = guessMime(displayName);
        ContentResolver resolver = appContext.getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new IOException("Could not create file in Downloads/Riven");
        try {
            try (InputStream in = new FileInputStream(staging);
                 OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("No output stream");
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
        } catch (Exception e) {
            try {
                resolver.delete(uri, null, null);
            } catch (Exception ignored) {
            }
            throw new IOException("Saving failed: " + e.getMessage());
        }
        entry.savedPath = FOLDER + displayName;
        entry.contentUri = uri.toString();
    }

    private String uniqueName(String wanted) {
        String name = safeFileName(wanted);
        ContentResolver resolver = appContext.getContentResolver();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int n = 0; n < 100; n++) {
            String candidate = n == 0 ? name : base + " (" + n + ")" + ext;
            boolean exists = false;
            try (Cursor c = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.MediaColumns._ID},
                    MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                    new String[]{candidate, FOLDER}, null)) {
                exists = c != null && c.moveToFirst();
            } catch (Exception ignored) {
            }
            if (!exists) return candidate;
        }
        return System.currentTimeMillis() + "-" + name;
    }

    private File stagingFile(Entry entry) {
        return new File(stagingDir(), entry.id + ".part");
    }

    private File stagingDir() {
        File ext = appContext.getExternalFilesDir("download-staging");
        File dir = ext != null ? ext : new File(appContext.getFilesDir(), "download-staging");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /**
     * Opens a URL following up to 8 redirects manually so Range/UA/Cookie headers survive.
     * All headers (including Range) are set before the request is sent; the returned
     * connection has already received its response headers.
     */
    private HttpURLConnection openFollowing(String url, String userAgent, String cookie, String referer,
                                           String range, int depth) throws IOException {
        if (depth > 8) throw new IOException("Too many redirects");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Accept-Encoding", "identity");
        conn.setRequestProperty("User-Agent", userAgent != null && !userAgent.isEmpty()
                ? userAgent : "Mozilla/5.0 (Linux; Android 14) Riven/0.3");
        if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
        if (referer != null && !referer.isEmpty()) conn.setRequestProperty("Referer", referer);
        if (range != null) conn.setRequestProperty("Range", range);
        int code = conn.getResponseCode();
        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
            String loc = conn.getHeaderField("Location");
            conn.disconnect();
            if (loc == null || loc.isEmpty()) throw new IOException("Redirect without Location");
            String next = new URL(new URL(url), loc).toString();
            return openFollowing(next, userAgent, cookie, referer, range, depth + 1);
        }
        // Caller registers the connection in entry.active and disconnects it.
        return conn;
    }

    private static long parseTotalFromContentRange(String header) {
        if (header == null) return -1;
        int slash = header.lastIndexOf('/');
        if (slash < 0 || slash == header.length() - 1) return -1;
        try {
            return Long.parseLong(header.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void maybeNotify(Entry entry) {
        long now = System.nanoTime();
        long last = entry.lastNotify.get();
        if (now - last > THROTTLE_NANOS && entry.lastNotify.compareAndSet(last, now)) {
            notifyChanged();
        }
    }

    private void notifyChanged() {
        final Listener l = listener;
        if (l == null) return;
        mainHandler.post(l::onDownloadsChanged);
    }

    private void notifyFinished(final Entry entry) {
        final Listener l = listener;
        if (l == null || entry.notifiedDone) return;
        entry.notifiedDone = true;
        mainHandler.post(() -> l.onDownloadFinished(entry));
    }

    // ------------------------------------------------------------ history

    private File historyFile() {
        return new File(appContext.getFilesDir(), "download-history.json");
    }

    private void loadHistory() {
        File f = historyFile();
        if (!f.isFile()) return;
        try {
            String json = new String(readAll(f), StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(json);
            synchronized (entries) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Entry e = new Entry(o.optString("id", UUID.randomUUID().toString()));
                    e.url = o.optString("url", "");
                    e.fileName = o.optString("fileName", "download");
                    e.mime = o.optString("mime", "");
                    e.pageUrl = o.optString("pageUrl", "");
                    e.error = o.optString("error", "");
                    e.savedPath = o.optString("savedPath", "");
                    e.contentUri = o.optString("contentUri", "");
                    e.totalBytes = o.optLong("totalBytes", 0);
                    e.downloadedBytes = o.optLong("downloadedBytes", 0);
                    e.createdAt = o.optLong("createdAt", 0);
                    e.finishedAt = o.optLong("finishedAt", 0);
                    int st = o.optInt("status", STATUS_FAILED);
                    if (st == STATUS_QUEUED || st == STATUS_RUNNING) st = STATUS_FAILED;
                    e.status = st;
                    e.downloaded.set(e.downloadedBytes);
                    e.notifiedDone = true;
                    entries.add(e);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void saveHistory() {
        try {
            JSONArray arr = new JSONArray();
            synchronized (entries) {
                for (Entry e : entries) {
                    if (e.status == STATUS_QUEUED || e.status == STATUS_RUNNING) continue;
                    JSONObject o = new JSONObject();
                    o.put("id", e.id);
                    o.put("url", e.url);
                    o.put("fileName", e.fileName);
                    o.put("mime", e.mime);
                    o.put("pageUrl", e.pageUrl);
                    o.put("error", e.error == null ? "" : e.error);
                    o.put("savedPath", e.savedPath == null ? "" : e.savedPath);
                    o.put("contentUri", e.contentUri == null ? "" : e.contentUri);
                    o.put("totalBytes", e.totalBytes);
                    o.put("downloadedBytes", e.downloadedBytes);
                    o.put("createdAt", e.createdAt);
                    o.put("finishedAt", e.finishedAt);
                    o.put("status", e.status);
                    arr.put(o);
                }
            }
            try (FileOutputStream fos = new FileOutputStream(historyFile())) {
                fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    private void pruneLocked() {
        int finished = 0;
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry e = entries.get(i);
            if (e.status == STATUS_QUEUED || e.status == STATUS_RUNNING) continue;
            finished++;
            if (finished > MAX_HISTORY) entries.remove(i);
        }
    }

    public static String safeFileName(String raw) {
        return ArchiveManager.safeName(raw, "download.bin");
    }

    public static String guessMime(String fileName) {
        if (fileName != null) {
            String ext = MimeTypeMap.getFileExtensionFromUrl(fileName);
            if (ext != null && !ext.isEmpty()) {
                String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.US));
                if (mime != null) return mime;
            }
        }
        return "application/octet-stream";
    }

    private static byte[] readAll(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    private static void deleteQuiet(File f) {
        try {
            if (f != null && f.exists()) f.delete();
        } catch (Exception ignored) {
        }
    }

    private static final class CancelledException extends Exception {
    }
}
