package protect.card_locker.webauth;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WebAuthStorage {
    public static final class Data {
        public final LinkedHashMap<String, String> localStorage;
        public final LinkedHashMap<String, String> sessionStorage;

        Data(LinkedHashMap<String, String> localStorage,
             LinkedHashMap<String, String> sessionStorage) {
            this.localStorage = localStorage;
            this.sessionStorage = sessionStorage;
        }
    }

    private WebAuthStorage() {
    }

    public static String buildExtractScript() {
        return "(function(){try{var l={},s={};"
                + "for(var i=0,n=window.localStorage.length;i<n;i++){"
                + "var k=window.localStorage.key(i);"
                + "if(k!==null){l[k]=window.localStorage.getItem(k);}}"
                + "for(var j=0,m=window.sessionStorage.length;j<m;j++){"
                + "var q=window.sessionStorage.key(j);"
                + "if(q!==null){s[q]=window.sessionStorage.getItem(q);}}"
                + "return JSON.stringify({ok:true,localStorage:l,sessionStorage:s});"
                + "}catch(e){return JSON.stringify({ok:false});}})()";
    }

    public static Data parseExtractResult(@Nullable String rawResult) throws WebAuthException {
        String innerJson = decodeJsStringResult(rawResult);
        try {
            JSONTokener tokener = new JSONTokener(innerJson);
            Object parsed = tokener.nextValue();
            if (!(parsed instanceof JSONObject) || tokener.nextClean() != 0) {
                throw new WebAuthException("Invalid storage data");
            }
            JSONObject root = (JSONObject) parsed;
            if (!root.optBoolean("ok", false)) {
                throw new WebAuthException("Storage unavailable");
            }
            LinkedHashMap<String, String> local =
                    parseStorageObject(root.optJSONObject("localStorage"), "localStorage");
            LinkedHashMap<String, String> session =
                    parseStorageObject(root.optJSONObject("sessionStorage"), "sessionStorage");
            return new Data(local, session);
        } catch (WebAuthException e) {
            throw e;
        } catch (Exception e) {
            throw new WebAuthException("Invalid storage data");
        }
    }

    public static String buildApplyScript(WebAuthSnapshot snapshot) throws WebAuthException {
        try {
            JSONObject payload = new JSONObject();
            payload.put("localStorage", storageToJson(snapshot.localStorage));
            payload.put("sessionStorage", storageToJson(snapshot.sessionStorage));
            String json = payload.toString();
            if (json.getBytes(StandardCharsets.UTF_8).length > WebAuthSnapshot.MAX_SNAPSHOT_BYTES) {
                throw new WebAuthException("Storage data too large", true);
            }
            return "(function(d){try{var l=d.localStorage,s=d.sessionStorage;"
                    + "var lk=Object.keys(l),i;"
                    + "for(i=0;i<lk.length;i++){window.localStorage.setItem(lk[i],l[lk[i]]);}"
                    + "var sk=Object.keys(s);"
                    + "for(i=0;i<sk.length;i++){window.sessionStorage.setItem(sk[i],s[sk[i]]);}"
                    + "return 'ok';"
                    + "}catch(e){return 'error';}})(JSON.parse(" + JSONObject.quote(json) + "))";
        } catch (JSONException e) {
            throw new WebAuthException("Could not serialize storage");
        }
    }

    public static boolean parseApplyResult(@Nullable String rawResult) {
        try {
            return "ok".equals(decodeJsStringResult(rawResult));
        } catch (WebAuthException e) {
            return false;
        }
    }

    public static List<String> parseCookiePairs(@Nullable String cookieHeader) {
        ArrayList<String> pairs = new ArrayList<>();
        if (cookieHeader == null || cookieHeader.isEmpty()) {
            return pairs;
        }
        String[] parts = cookieHeader.split(";");
        for (String rawPart : parts) {
            if (rawPart.indexOf('\r') >= 0 || rawPart.indexOf('\n') >= 0) {
                continue;
            }
            String pair = rawPart.trim();
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            String name = pair.substring(0, equals).trim();
            String value = pair.substring(equals + 1);
            if (name.isEmpty() || !isCookieToken(name) || containsControl(value)) {
                continue;
            }
            pairs.add(name + "=" + value);
        }
        return pairs;
    }

    public static String cookieSetValue(String pair) {
        return cookieSetValue(pair, true);
    }

    public static String cookieSetValue(String pair, @Nullable String url) {
        return cookieSetValue(pair, url != null && url.toLowerCase(java.util.Locale.ROOT).startsWith("https://"));
    }

    public static String cookieSetValue(String pair, boolean secure) {
        String lower = pair.toLowerCase(java.util.Locale.ROOT);
        StringBuilder value = new StringBuilder(pair);
        if (!secure && lower.contains("; secure")) {
            String cleaned = value.toString().replaceAll("(?i);\\s*secure\\b", "");
            value = new StringBuilder(cleaned);
            lower = cleaned.toLowerCase(java.util.Locale.ROOT);
        }
        if (!lower.contains("; path=")) {
            value.append("; Path=/");
        }
        if (secure && !lower.contains("; secure")) {
            value.append("; Secure");
        }
        return value.toString();
    }

    public static String serializeCookieSnapshot(@Nullable String cookieHeader, @Nullable String url) {
        StringBuilder builder = new StringBuilder();
        for (String pair : parseCookiePairs(cookieHeader)) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(cookieSetValue(pair, url));
        }
        return builder.toString();
    }

    public static List<String> parseCookieEntries(@Nullable String cookies, @Nullable String url) {
        List<String> entries = new ArrayList<>();
        if (cookies == null || cookies.trim().isEmpty()) {
            return entries;
        }
        for (String line : cookies.split("\n")) {
            for (String rawToken : line.split(";")) {
                String token = rawToken.trim();
                if (token.isEmpty()) {
                    continue;
                }
                if (isCookieAttribute(token)) {
                    if (!entries.isEmpty()) {
                        int last = entries.size() - 1;
                        entries.set(last, entries.get(last) + "; " + token);
                    }
                    continue;
                }
                int equals = token.indexOf('=');
                if (equals <= 0) {
                    continue;
                }
                String name = token.substring(0, equals).trim();
                String value = token.substring(equals + 1);
                if (!name.isEmpty() && isCookieToken(name) && !containsControl(value)) {
                    entries.add(name + "=" + value);
                }
            }
        }
        List<String> result = new ArrayList<>();
        for (String entry : entries) {
            result.add(cookieSetValue(entry, url));
        }
        return result;
    }

    private static boolean isCookieAttribute(String token) {
        String lower = token.toLowerCase(java.util.Locale.ROOT);
        return lower.equals("secure")
                || lower.equals("httponly")
                || lower.startsWith("path=")
                || lower.startsWith("domain=")
                || lower.startsWith("expires=")
                || lower.startsWith("max-age=")
                || lower.startsWith("samesite=");
    }

    private static LinkedHashMap<String, String> parseStorageObject(
            @Nullable JSONObject object, String label)
            throws WebAuthException, JSONException {
        if (object == null) {
            throw new WebAuthException("Missing " + label);
        }
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = object.get(key);
            if (!(value instanceof String)) {
                throw new WebAuthException("Invalid storage value");
            }
            result.put(key, (String) value);
        }
        int bytes = storageToJson(result).toString().getBytes(StandardCharsets.UTF_8).length;
        if (bytes > WebAuthSnapshot.MAX_STORAGE_BYTES) {
            throw new WebAuthException("Storage too large", true);
        }
        return result;
    }

    private static JSONObject storageToJson(Map<String, String> storage) throws JSONException {
        JSONObject object = new JSONObject();
        for (Map.Entry<String, String> entry : storage.entrySet()) {
            object.put(entry.getKey(), entry.getValue());
        }
        return object;
    }

    private static String decodeJsStringResult(@Nullable String rawResult) throws WebAuthException {
        if (rawResult == null || rawResult.trim().isEmpty()) {
            throw new WebAuthException("Empty script result");
        }
        String trimmed = rawResult.trim();
        if (!trimmed.startsWith("\"") || !trimmed.endsWith("\"")) {
            throw new WebAuthException("Script result is not a JSON string");
        }
        try {
            JSONTokener tokener = new JSONTokener(trimmed);
            Object outer = tokener.nextValue();
            if (!(outer instanceof String) || tokener.nextClean() != 0) {
                throw new WebAuthException("Invalid script result");
            }
            return (String) outer;
        } catch (WebAuthException e) {
            throw e;
        } catch (Exception e) {
            throw new WebAuthException("Invalid script result");
        }
    }

    private static boolean isCookieToken(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c >= 0x7f || c == ';' || c == ',' || c == '=') {
                return false;
            }
        }
        return true;
    }

    private static boolean containsControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return true;
            }
        }
        return false;
    }
}
