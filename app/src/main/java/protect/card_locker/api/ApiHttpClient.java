package protect.card_locker.api;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class ApiHttpClient {
    public static final int CONNECT_TIMEOUT_MS = 10_000;
    public static final int READ_TIMEOUT_MS = 15_000;
    public static final int MAX_RESPONSE_BYTES = 1024 * 1024;

    private ApiHttpClient() {
    }

    interface ConnectionFactory {
        HttpURLConnection open(URL url) throws IOException;
    }

    public static class ApiHttpException extends IOException {
        public final int statusCode;

        public ApiHttpException(String message) {
            this(message, 0, null);
        }

        public ApiHttpException(String message, Throwable cause) {
            this(message, 0, cause);
        }

        public ApiHttpException(String message, int statusCode, Throwable cause) {
            super(message, cause);
            this.statusCode = statusCode;
        }
    }

    public static String fetch(ApiRequest request) throws ApiHttpException {
        return fetch(request, url -> (HttpURLConnection) url.openConnection());
    }

    static String fetch(ApiRequest request, ConnectionFactory factory) throws ApiHttpException {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(request.url);
            connection = factory.open(url);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod(request.method);
            for (Map.Entry<String, String> header : request.headers.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            if ("POST".equals(request.method)) {
                connection.setDoOutput(true);
                byte[] body = request.body != null
                        ? request.body.getBytes(StandardCharsets.UTF_8)
                        : new byte[0];
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            int code = connection.getResponseCode();
            if (code >= 300 && code <= 399) {
                throw new ApiHttpException("Redirect not allowed", code, null);
            }
            if (code < 200 || code > 299) {
                throw new ApiHttpException("HTTP " + code, code, null);
            }
            try (InputStream input = connection.getInputStream()) {
                return new String(readLimited(input), StandardCharsets.UTF_8);
            }
        } catch (ApiHttpException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiHttpException("Network error: " + e.getMessage(), e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    static byte[] readLimited(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (total > MAX_RESPONSE_BYTES - read) {
                throw new ApiHttpException("Response too large");
            }
            output.write(buffer, 0, read);
            total += read;
        }
        return output.toByteArray();
    }
}
