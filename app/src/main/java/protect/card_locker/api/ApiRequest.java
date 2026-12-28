package protect.card_locker.api;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ApiRequest {
    public static final int MAX_HEADERS = 30;
    public static final int MAX_BODY_BYTES = 64 * 1024;

    private static final Set<String> FORBIDDEN_HEADERS = new HashSet<>(Arrays.asList(
            "host", "content-length", "connection", "transfer-encoding", "upgrade", "accept-encoding"));
    private static final String TOKEN_SPECIALS = "!#$%&'*+-.^_`|~";

    public final String method;
    public final String url;
    public final LinkedHashMap<String, String> headers;
    @Nullable
    public final String body;

    public ApiRequest(String method, String url, @Nullable Map<String, String> headers, @Nullable String body) {
        if (!"GET".equals(method) && !"POST".equals(method)) {
            throw new IllegalArgumentException("Unsupported method");
        }
        validateUrl(url);
        LinkedHashMap<String, String> copiedHeaders = new LinkedHashMap<>();
        if (headers != null) {
            if (headers.size() > MAX_HEADERS) {
                throw new IllegalArgumentException("Too many headers");
            }
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                validateHeaderName(entry.getKey());
                validateHeaderValue(entry.getValue());
                for (String existing : copiedHeaders.keySet()) {
                    if (existing.equalsIgnoreCase(entry.getKey())) {
                        throw new IllegalArgumentException("Duplicate header");
                    }
                }
                copiedHeaders.put(entry.getKey(), entry.getValue());
            }
        }
        if (!"POST".equals(method) && body != null) {
            throw new IllegalArgumentException("Body is only allowed for POST");
        }
        if (body != null && body.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            throw new IllegalArgumentException("Body too large");
        }
        this.method = method;
        this.url = url;
        this.headers = copiedHeaders;
        this.body = body;
    }

    public static void validateUrl(@Nullable String url) {
        if (url == null || url.isEmpty()) {
            throw new IllegalArgumentException("Empty URL");
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid URL");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("URL must use https");
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("URL must not contain userinfo");
        }
        String host = uri.getHost();
        if (host == null || host.trim().isEmpty()) {
            throw new IllegalArgumentException("URL must contain a host");
        }
    }

    public static void validateHeaderName(@Nullable String name) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Empty header name");
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean alphaNumeric = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
            if (!alphaNumeric && TOKEN_SPECIALS.indexOf(c) < 0) {
                throw new IllegalArgumentException("Invalid header name");
            }
        }
        if (FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Forbidden header");
        }
    }

    public static void validateHeaderValue(@Nullable String value) {
        if (value == null) {
            throw new IllegalArgumentException("Null header value");
        }
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("Invalid header value");
        }
    }

    public static LinkedHashMap<String, String> parseHeaderLines(@Nullable String input) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        if (input == null || input.trim().isEmpty()) {
            return result;
        }
        String[] lines = input.split("\r?\n", -1);
        for (String line : lines) {
            if (line.trim().isEmpty()) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new IllegalArgumentException("Invalid header line");
            }
            String name = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            validateHeaderName(name);
            validateHeaderValue(value);
            for (String existing : result.keySet()) {
                if (existing.equalsIgnoreCase(name)) {
                    throw new IllegalArgumentException("Duplicate header");
                }
            }
            result.put(name, value);
            if (result.size() > MAX_HEADERS) {
                throw new IllegalArgumentException("Too many headers");
            }
        }
        return result;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("method", method);
        object.put("url", url);
        JSONObject headerObject = new JSONObject();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            headerObject.put(entry.getKey(), entry.getValue());
        }
        object.put("headers", headerObject);
        if (body != null) {
            object.put("body", body);
        }
        return object;
    }

    public static ApiRequest fromJson(JSONObject object) throws JSONException {
        String method = object.getString("method");
        String url = object.getString("url");
        JSONObject headerObject = object.getJSONObject("headers");
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        Iterator<String> keys = headerObject.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            headers.put(key, headerObject.getString(key));
        }
        String body = object.has("body") && !object.isNull("body") ? object.getString("body") : null;
        return new ApiRequest(method, url, headers, body);
    }
}
