package protect.card_locker.webauth;

import android.net.Uri;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class WebAuthSnapshot {
    public static final int MAX_FILE_BYTES = 4 * 1024 * 1024;
    public static final int MAX_STORAGE_BYTES = 512 * 1024;
    public static final int MAX_SNAPSHOT_BYTES = 1024 * 1024;

    public final String origin;
    public final String url;
    public final String exportedAt;
    public final String cookies;
    public final LinkedHashMap<String, String> localStorage;
    public final LinkedHashMap<String, String> sessionStorage;

    public WebAuthSnapshot(String origin, String url, String exportedAt, String cookies,
                           Map<String, String> localStorage, Map<String, String> sessionStorage)
            throws WebAuthException {
        this.origin = normalizeOrigin(origin);
        validateUrl(url);
        if (!this.origin.equals(normalizeOrigin(url))) {
            throw new WebAuthException("Origin does not match URL");
        }
        if (exportedAt == null || exportedAt.isEmpty()) {
            throw new WebAuthException("Missing exportedAt");
        }
        if (cookies == null) {
            throw new WebAuthException("Missing cookies");
        }
        this.url = url;
        this.exportedAt = exportedAt;
        this.cookies = cookies;
        this.localStorage = copyStorage(localStorage);
        this.sessionStorage = copyStorage(sessionStorage);
        validateLimits();
    }

    private static LinkedHashMap<String, String> copyStorage(@Nullable Map<String, String> source)
            throws WebAuthException {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        if (source == null) {
            return result;
        }
        for (Map.Entry<String, String> entry : source.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new WebAuthException("Invalid storage entry");
            }
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    public byte[] toJsonBytes() throws WebAuthException {
        validateLimits();
        try {
            JSONObject root = new JSONObject();
            root.put("origin", origin);
            root.put("url", url);
            root.put("exportedAt", exportedAt);
            root.put("cookies", cookies);
            root.put("localStorage", storageToJson(localStorage));
            root.put("sessionStorage", storageToJson(sessionStorage));
            return root.toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            throw new WebAuthException("Could not serialize login snapshot");
        }
    }

    public static WebAuthSnapshot parse(byte[] bytes) throws WebAuthException {
        if (bytes == null) {
            throw new WebAuthException("Missing snapshot");
        }
        if (bytes.length > MAX_SNAPSHOT_BYTES) {
            throw new WebAuthException("Snapshot too large", true);
        }
        try {
            String text = new String(bytes, StandardCharsets.UTF_8);
            JSONTokener tokener = new JSONTokener(text);
            Object parsed = tokener.nextValue();
            if (!(parsed instanceof JSONObject) || tokener.nextClean() != 0) {
                throw new WebAuthException("Invalid snapshot");
            }
            JSONObject root = (JSONObject) parsed;
            String origin = root.getString("origin");
            String url = root.getString("url");
            String exportedAt = root.getString("exportedAt");
            String cookies = root.getString("cookies");
            JSONObject local = root.getJSONObject("localStorage");
            JSONObject session = root.getJSONObject("sessionStorage");
            LinkedHashMap<String, String> localStorage = storageFromJson(local);
            LinkedHashMap<String, String> sessionStorage = storageFromJson(session);
            return new WebAuthSnapshot(origin, url, exportedAt, cookies, localStorage, sessionStorage);
        } catch (WebAuthException e) {
            throw e;
        } catch (Exception e) {
            throw new WebAuthException("Invalid snapshot");
        }
    }

    private void validateLimits() throws WebAuthException {
        try {
            int localBytes = storageToJson(localStorage).toString().getBytes(StandardCharsets.UTF_8).length;
            int sessionBytes = storageToJson(sessionStorage).toString().getBytes(StandardCharsets.UTF_8).length;
            if (localBytes > MAX_STORAGE_BYTES || sessionBytes > MAX_STORAGE_BYTES) {
                throw new WebAuthException("Storage too large", true);
            }
            if (toJsonRootBytes() > MAX_SNAPSHOT_BYTES) {
                throw new WebAuthException("Snapshot too large", true);
            }
        } catch (JSONException e) {
            throw new WebAuthException("Invalid storage data");
        }
    }

    private int toJsonRootBytes() throws JSONException {
        JSONObject root = new JSONObject();
        root.put("origin", origin);
        root.put("url", url);
        root.put("exportedAt", exportedAt);
        root.put("cookies", cookies);
        root.put("localStorage", storageToJson(localStorage));
        root.put("sessionStorage", storageToJson(sessionStorage));
        return root.toString().getBytes(StandardCharsets.UTF_8).length;
    }

    private static JSONObject storageToJson(Map<String, String> storage) throws JSONException {
        JSONObject object = new JSONObject();
        for (Map.Entry<String, String> entry : storage.entrySet()) {
            object.put(entry.getKey(), entry.getValue());
        }
        return object;
    }

    private static LinkedHashMap<String, String> storageFromJson(JSONObject object) throws JSONException {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = object.get(key);
            if (!(value instanceof String)) {
                throw new JSONException("Storage values must be strings");
            }
            result.put(key, (String) value);
        }
        return result;
    }

    public static String normalizeOrigin(@Nullable String url) throws WebAuthException {
        validateUrl(url);
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        boolean defaultPort = (port == -1)
                || ("http".equals(scheme) && port == 80)
                || ("https".equals(scheme) && port == 443);
        return scheme + "://" + host + (defaultPort ? "" : ":" + port);
    }

    @Nullable
    public static String tryNormalizeOrigin(@Nullable String url) {
        try {
            return normalizeOrigin(url);
        } catch (WebAuthException e) {
            return null;
        }
    }

    private static void validateUrl(@Nullable String url) throws WebAuthException {
        if (url == null || url.isEmpty()) {
            throw new WebAuthException("Empty URL");
        }
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (Character.isWhitespace(c) || c < 0x20 || c == 0x7f) {
                throw new WebAuthException("Invalid URL");
            }
        }
        Uri uri;
        try {
            uri = Uri.parse(url);
        } catch (RuntimeException e) {
            throw new WebAuthException("Invalid URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null
                || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new WebAuthException("Invalid URL scheme");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new WebAuthException("Missing host");
        }
    }
}
