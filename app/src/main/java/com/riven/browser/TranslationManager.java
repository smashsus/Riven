package com.riven.browser;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Free-form text translation used by the page translator (no API key required). */
public final class TranslationManager {
    private TranslationManager() {}

    private static final String ENDPOINT =
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&dt=t&tl=";

    public static String translate(String text, String targetLang) throws IOException {
        if (text == null || text.trim().isEmpty()) return text == null ? "" : text;
        HttpURLConnection conn = null;
        try {
            URL url = new URL(ENDPOINT + URLEncoder.encode(targetLang, "UTF-8"));
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36 Riven/0.1");
            byte[] body = ("q=" + URLEncoder.encode(text, "UTF-8")).getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body);
            }
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("Translate HTTP " + code);
            String json;
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                json = bos.toString("UTF-8");
            }
            JSONArray root = new JSONArray(json);
            JSONArray segments = root.optJSONArray(0);
            if (segments == null) return text;
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < segments.length(); i++) {
                JSONArray seg = segments.optJSONArray(i);
                if (seg != null) {
                    String piece = seg.optString(0, "");
                    out.append(piece);
                }
            }
            String translated = out.toString();
            return translated.isEmpty() ? text : translated;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Translate failed: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
