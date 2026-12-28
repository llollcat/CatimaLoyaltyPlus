package protect.card_locker.api;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import protect.card_locker.api.ApiHttpClient;
import protect.card_locker.api.ApiRequest;

public class ApiHttpClientTest {
    private static final class FakeConnection extends HttpURLConnection {
        int responseCode = 200;
        InputStream input = new ByteArrayInputStream(new byte[0]);

        FakeConnection(URL url) {
            super(url);
        }

        @Override
        public void connect() {
            connected = true;
        }

        @Override
        public void disconnect() {
        }

        @Override
        public boolean usingProxy() {
            return false;
        }

        @Override
        public int getResponseCode() {
            return responseCode;
        }

        @Override
        public InputStream getInputStream() {
            return input;
        }

        @Override
        public OutputStream getOutputStream() {
            return new ByteArrayOutputStream();
        }
    }

    private static ApiRequest request() {
        return new ApiRequest("GET", "https://example.com/api", null, null);
    }

    @Test
    public void fetchReturnsBodyForSuccess() throws Exception {
        FakeConnection connection = new FakeConnection(new URL("https://example.com/api"));
        connection.input = new ByteArrayInputStream("response-body".getBytes(StandardCharsets.UTF_8));
        String result = ApiHttpClient.fetch(request(), url -> connection);
        assertEquals("response-body", result);
    }

    @Test
    public void fetchReportsHttpStatus() throws Exception {
        FakeConnection connection = new FakeConnection(new URL("https://example.com/api"));
        connection.responseCode = 401;
        try {
            ApiHttpClient.fetch(request(), url -> connection);
            fail("Expected HTTP error");
        } catch (ApiHttpClient.ApiHttpException expected) {
            assertEquals(401, expected.statusCode);
            assertEquals("HTTP 401", expected.getMessage());
        }
    }

    @Test
    public void fetchRejectsRedirect() throws Exception {
        FakeConnection connection = new FakeConnection(new URL("https://example.com/api"));
        connection.responseCode = 302;
        try {
            ApiHttpClient.fetch(request(), url -> connection);
            fail("Expected redirect error");
        } catch (ApiHttpClient.ApiHttpException expected) {
            assertEquals(302, expected.statusCode);
        }
    }

    @Test
    public void fetchKeepsNetworkCause() {
        IOException cause = new IOException("dns failed");
        try {
            ApiHttpClient.fetch(request(), url -> {
                throw cause;
            });
            fail("Expected network error");
        } catch (ApiHttpClient.ApiHttpException expected) {
            assertEquals(0, expected.statusCode);
            assertSame(cause, expected.getCause());
            assertTrue(expected.getMessage().contains("dns failed"));
        }
    }
    @Test
    public void readsResponseWithinLimit() throws Exception {
        byte[] data = new byte[]{'o', 'k'};
        byte[] result = ApiHttpClient.readLimited(new ByteArrayInputStream(data));
        assertEquals(2, result.length);
        assertArrayEquals(data, result);
    }

    @Test
    public void acceptsExactlyMaximumResponse() throws Exception {
        byte[] max = new byte[ApiHttpClient.MAX_RESPONSE_BYTES];
        java.util.Arrays.fill(max, (byte) 'a');
        byte[] result = ApiHttpClient.readLimited(new ByteArrayInputStream(max));
        assertEquals(max.length, result.length);
    }

    @Test
    public void rejectsOversizedResponse() throws Exception {
        byte[] tooLarge = new byte[ApiHttpClient.MAX_RESPONSE_BYTES + 1];
        try {
            ApiHttpClient.readLimited(new ByteArrayInputStream(tooLarge));
            fail("Expected oversized response failure");
        } catch (ApiHttpClient.ApiHttpException expected) {
            // Expected.
        }
    }
}
