package com.riven.browser;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Safe ZIP extractor that writes into public Downloads/Riven/<archive>/ via MediaStore
 * (no storage permissions needed on Android 10+).
 */
public final class ArchiveManager {
    private static final int MAX_ENTRIES = 1000;
    private static final long MAX_TOTAL_BYTES = 300L * 1024 * 1024;
    private static final long MAX_FILE_BYTES = 150L * 1024 * 1024;

    public static final class Result {
        public final String displayFolder;
        public int files;
        public long bytes;
        public int skipped;
        public final List<String> errors = new ArrayList<>();

        Result(String displayFolder) {
            this.displayFolder = displayFolder;
        }
    }

    private final Context appContext;

    public ArchiveManager(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public static String safeName(String raw, String fallback) {
        if (raw == null) return fallback;
        String s = raw.trim();
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        s = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        while (s.startsWith(".")) s = s.substring(1);
        if (s.isEmpty()) return fallback;
        if (s.length() > 80) s = s.substring(0, 80);
        return s;
    }

    /**
     * Extracts a ZIP stream into Download/Riven/&lt;folder&gt;/.
     * Runs on the calling thread; call from a background worker.
     */
    public Result extract(InputStream zipStream, String archiveName) throws IOException {
        String base = safeName(archiveName, "archive");
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        if (base.isEmpty()) base = "archive";
        Result result = new Result("Download/Riven/" + base + "/");

        ContentResolver resolver = appContext.getContentResolver();
        long total = 0;
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(zipStream)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                if (++count > MAX_ENTRIES) {
                    result.errors.add("Stopped: more than " + MAX_ENTRIES + " entries");
                    break;
                }
                String name = sanitize(entry.getName());
                if (name == null) {
                    result.skipped++;
                    continue;
                }
                int slash = name.lastIndexOf('/');
                String fileName = slash >= 0 ? name.substring(slash + 1) : name;
                String subDir = slash >= 0 ? name.substring(0, slash) : "";
                if (fileName.isEmpty()) {
                    result.skipped++;
                    continue;
                }
                String relativePath = Environment.DIRECTORY_DOWNLOADS + "/Riven/" + base + "/"
                        + (subDir.isEmpty() ? "" : subDir + "/");

                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(fileName));
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);
                cv.put(MediaStore.MediaColumns.IS_PENDING, 1);

                Uri uri = null;
                try {
                    uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                } catch (Exception e) {
                    result.errors.add("Cannot create " + name + ": " + e.getMessage());
                }
                if (uri == null) {
                    result.skipped++;
                    continue;
                }
                long written = 0;
                byte[] buf = new byte[16 * 1024];
                try (OutputStream os = resolver.openOutputStream(uri)) {
                    if (os == null) throw new IOException("No output stream");
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        written += n;
                        total += n;
                        if (written > MAX_FILE_BYTES || total > MAX_TOTAL_BYTES) {
                            throw new IOException("Extraction size limit reached");
                        }
                        os.write(buf, 0, n);
                    }
                } catch (Exception e) {
                    result.errors.add("Failed " + name + ": " + e.getMessage());
                    try {
                        resolver.delete(uri, null, null);
                    } catch (Exception ignored) {
                    }
                    if (total > MAX_TOTAL_BYTES) break;
                    continue;
                }
                try {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    resolver.update(uri, done, null, null);
                } catch (Exception ignored) {
                }
                result.files++;
                result.bytes += written;
            }
        }
        return result;
    }

    /** Rejects zip-slip and absolute paths, normalises separators. */
    private static String sanitize(String raw) {
        if (raw == null) return null;
        String name = raw.replace('\\', '/');
        while (name.startsWith("/")) name = name.substring(1);
        if (name.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        for (String part : name.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) return null;
            String clean = part.replaceAll("[\\p{Cntrl}]", "_");
            if (clean.isEmpty()) continue;
            if (out.length() > 0) out.append('/');
            out.append(clean);
        }
        return out.length() == 0 ? null : out.toString();
    }

    private static String mimeOf(String fileName) {
        String ext = MimeTypeMap.getFileExtensionFromUrl(fileName);
        if (ext != null && !ext.isEmpty()) {
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.US));
            if (mime != null) return mime;
        }
        return "application/octet-stream";
    }
}
