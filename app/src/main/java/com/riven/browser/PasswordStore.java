package com.riven.browser;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Local password vault. Passwords are encrypted with an AES-256-GCM key held in
 * AndroidKeyStore; metadata and ciphertext live in filesDir/passwords.json.
 * Nothing leaves the device and the vault is never backed up (allowBackup=false).
 */
public final class PasswordStore {
    private static final String FILE = "passwords.json";
    private static final String KEY_ALIAS = "riven_passwords_key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    public static final class Entry {
        public int id;
        public String site = "";
        public String username = "";
        public String password = "";
    }

    private final Context context;
    private final File file;

    public PasswordStore(Context context) {
        this.context = context.getApplicationContext();
        this.file = new File(this.context.getFilesDir(), FILE);
    }

    public synchronized List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : rawList()) {
            e.password = decryptSafe(e.password);
            out.add(e);
        }
        return out;
    }

    /** Entries whose saved site matches the given host (exact host or parent domain). */
    public synchronized List<Entry> forHost(String host) {
        String h = host == null ? "" : host.toLowerCase(Locale.US);
        List<Entry> matches = new ArrayList<>();
        if (h.isEmpty()) return matches;
        for (Entry e : list()) {
            String site = normalizeSite(e.site);
            if (site.isEmpty()) continue;
            if (site.equals(h) || h.endsWith("." + site) || site.endsWith("." + h)) matches.add(e);
        }
        return matches;
    }

    public synchronized boolean save(Entry entry) {
        if (entry == null || entry.site.trim().isEmpty() || entry.password.isEmpty()) return false;
        List<Entry> raw = rawList();
        String enc = encryptSafe(entry.password);
        if (enc == null) return false;
        Entry target = null;
        for (Entry e : raw) {
            if (entry.id > 0 && e.id == entry.id) {
                target = e;
                break;
            }
        }
        if (target == null) {
            target = new Entry();
            int max = 0;
            for (Entry e : raw) max = Math.max(max, e.id);
            target.id = max + 1;
            raw.add(target);
        }
        target.site = entry.site.trim();
        target.username = entry.username == null ? "" : entry.username.trim();
        target.password = enc;
        entry.id = target.id;
        return persist(raw);
    }

    public synchronized boolean delete(int id) {
        List<Entry> raw = rawList();
        boolean removed = false;
        for (int i = raw.size() - 1; i >= 0; i--) {
            if (raw.get(i).id == id) {
                raw.remove(i);
                removed = true;
            }
        }
        if (!removed) return false;
        return persist(raw);
    }

    public static String normalizeSite(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.US);
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        int at = s.lastIndexOf('@');
        if (at >= 0) s = s.substring(at + 1);
        int colon = s.indexOf(':');
        if (colon >= 0) s = s.substring(0, colon);
        if (s.startsWith("www.")) s = s.substring(4);
        return s;
    }

    public static String generatePassword() {
        final String upper = "ABCDEFGHJKLMNPQRSTUVWXYZ";
        final String lower = "abcdefghijkmnopqrstuvwxyz";
        final String digits = "23456789";
        final String symbols = "!@#$%^&*-_=+?";
        String all = upper + lower + digits + symbols;
        SecureRandom rnd = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        sb.append(upper.charAt(rnd.nextInt(upper.length())));
        sb.append(lower.charAt(rnd.nextInt(lower.length())));
        sb.append(digits.charAt(rnd.nextInt(digits.length())));
        sb.append(symbols.charAt(rnd.nextInt(symbols.length())));
        for (int i = 4; i < 20; i++) sb.append(all.charAt(rnd.nextInt(all.length())));
        // Fisher-Yates shuffle
        for (int i = sb.length() - 1; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            char t = sb.charAt(i);
            sb.setCharAt(i, sb.charAt(j));
            sb.setCharAt(j, t);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------- storage

    private List<Entry> rawList() {
        List<Entry> out = new ArrayList<>();
        if (!file.exists()) return out;
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buf = new byte[Math.min(4 * 1024 * 1024, Math.max(1024, (int) file.length()))];
            int len = 0;
            int n;
            while (len < buf.length && (n = in.read(buf, len, buf.length - len)) > 0) len += n;
            JSONArray arr = new JSONArray(new String(buf, 0, len, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Entry e = new Entry();
                e.id = o.optInt("id", 0);
                e.site = o.optString("site", "");
                e.username = o.optString("username", "");
                e.password = o.optString("pass", "");
                if (e.id > 0) out.add(e);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private boolean persist(List<Entry> raw) {
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : raw) {
                JSONObject o = new JSONObject();
                o.put("id", e.id);
                o.put("site", e.site);
                o.put("username", e.username);
                o.put("pass", e.password);
                arr.put(o);
            }
            File tmp = new File(file.getParentFile(), FILE + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            }
            if (!tmp.renameTo(file)) {
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // -------------------------------------------------------------- crypto

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        kg.init(spec);
        return kg.generateKey();
    }

    private static String encryptSafe(String plain) {
        try {
            Cipher c = Cipher.getInstance(TRANSFORMATION);
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private static String decryptSafe(String blob) {
        if (blob == null || blob.isEmpty()) return "";
        try {
            int sep = blob.indexOf(':');
            if (sep <= 0) return "";
            byte[] iv = Base64.decode(blob.substring(0, sep), Base64.NO_WRAP);
            byte[] ct = Base64.decode(blob.substring(sep + 1), Base64.NO_WRAP);
            Cipher c = Cipher.getInstance(TRANSFORMATION);
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
