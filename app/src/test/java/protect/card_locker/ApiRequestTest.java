package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import protect.card_locker.api.ApiRequest;

@RunWith(RobolectricTestRunner.class)
public class ApiRequestTest {
    @Test
    public void acceptsHttpsAndRoundTripsJson() throws Exception {
        LinkedHashMap<String, String> headers = ApiRequest.parseHeaderLines(
                "Authorization: Bearer token\nX-Test: value:with:colon\n\n");
        ApiRequest request = new ApiRequest("POST", "https://api.example.com/path?x=1", headers, "{\"a\":1}");

        ApiRequest decoded = ApiRequest.fromJson(request.toJson());

        assertEquals("POST", decoded.method);
        assertEquals("https://api.example.com/path?x=1", decoded.url);
        assertEquals("Bearer token", decoded.headers.get("Authorization"));
        assertEquals("value:with:colon", decoded.headers.get("X-Test"));
        assertEquals(2, decoded.headers.size());
        assertEquals("{\"a\":1}", decoded.body);
    }

    @Test
    public void getRequestAllowsNullBody() throws Exception {
        ApiRequest request = new ApiRequest("GET", "https://example.com", null, null);
        ApiRequest decoded = ApiRequest.fromJson(request.toJson());
        assertEquals("GET", decoded.method);
        assertNull(decoded.body);
        assertEquals(0, decoded.headers.size());
    }

    @Test
    public void rejectsInvalidUrlsAndMethods() {
        assertIllegal(() -> new ApiRequest("GET", "http://example.com", null, null));
        assertIllegal(() -> new ApiRequest("GET", "ftp://example.com", null, null));
        assertIllegal(() -> new ApiRequest("GET", "https://", null, null));
        assertIllegal(() -> new ApiRequest("GET", "/relative", null, null));
        assertIllegal(() -> new ApiRequest("GET", "", null, null));
        assertIllegal(() -> new ApiRequest("GET", null, null, null));
        assertIllegal(() -> new ApiRequest("GET", "https://user:pass@example.com", null, null));
        assertIllegal(() -> new ApiRequest("PUT", "https://example.com", null, null));
        assertIllegal(() -> new ApiRequest("get", "https://example.com", null, null));
        assertIllegal(() -> new ApiRequest("GET", "https://example.com", null, "body"));
    }

    @Test
    public void validatesHeaderNamesAndValues() {
        assertIllegalHeader("Host", "example.com");
        assertIllegalHeader("Content-Length", "10");
        assertIllegalHeader("Connection", "keep-alive");
        assertIllegalHeader("Transfer-Encoding", "chunked");
        assertIllegalHeader("Upgrade", "h2c");
        assertIllegalHeader("Accept-Encoding", "gzip");
        assertIllegalHeader("accept-encoding", "gzip");
        assertIllegalHeader("Bad Header", "x");
        assertIllegalHeader("X-Test", "line\rbreak");
        assertIllegalHeader("X-Test", "line\nbreak");
        assertIllegalHeader("", "value");
        assertIllegal(() -> ApiRequest.parseHeaderLines("NoColon"));
        assertIllegal(() -> ApiRequest.parseHeaderLines(": value"));
        assertIllegal(() -> ApiRequest.parseHeaderLines("Host: example.com"));
    }

    @Test
    public void limitsHeaderCount() {
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        for (int i = 0; i < ApiRequest.MAX_HEADERS; i++) {
            headers.put("X-Header-" + i, "value");
        }
        new ApiRequest("GET", "https://example.com", headers, null);

        headers.put("X-One-Too-Many", "value");
        assertIllegal(() -> new ApiRequest("GET", "https://example.com", headers, null));

        StringBuilder lines = new StringBuilder();
        for (int i = 0; i <= ApiRequest.MAX_HEADERS; i++) {
            lines.append("X-Line-").append(i).append(": value\n");
        }
        assertIllegal(() -> ApiRequest.parseHeaderLines(lines.toString()));
    }

    @Test
    public void limitsPostBodySize() {
        byte[] maxBody = new byte[ApiRequest.MAX_BODY_BYTES];
        for (int i = 0; i < maxBody.length; i++) {
            maxBody[i] = 'a';
        }
        String max = new String(maxBody, StandardCharsets.UTF_8);
        new ApiRequest("POST", "https://example.com", null, max);
        assertIllegal(() -> new ApiRequest("POST", "https://example.com", null, max + "a"));
    }

    private void assertIllegalHeader(String name, String value) {
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        headers.put(name, value);
        assertIllegal(() -> new ApiRequest("GET", "https://example.com", headers, null));
    }

    private void assertIllegal(Runnable runnable) {
        try {
            runnable.run();
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }
}
