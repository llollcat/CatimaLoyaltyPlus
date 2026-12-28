package protect.card_locker.webauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;

@RunWith(RobolectricTestRunner.class)
public class WebAuthSnapshotTest {
    private static LinkedHashMap<String, String> map(String... values) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) {
            result.put(values[i], values[i + 1]);
        }
        return result;
    }

    @Test
    public void roundTripAndNormalizesOrigin() throws Exception {
        LinkedHashMap<String, String> local = map("token", "abc", "empty", "");
        LinkedHashMap<String, String> session = map("one", "two");
        WebAuthSnapshot snapshot = new WebAuthSnapshot(
                "HTTPS://Example.COM:443/login",
                "https://example.com/login?x=1#top",
                "2026-01-02T03:04:05.000Z",
                "sid=123; other=value",
                local, session);
        assertEquals("https://example.com", snapshot.origin);

        byte[] json = snapshot.toJsonBytes();
        WebAuthSnapshot parsed = WebAuthSnapshot.parse(json);
        assertEquals(snapshot.origin, parsed.origin);
        assertEquals(snapshot.url, parsed.url);
        assertEquals(snapshot.exportedAt, parsed.exportedAt);
        assertEquals(snapshot.cookies, parsed.cookies);
        assertEquals(local, parsed.localStorage);
        assertEquals(session, parsed.sessionStorage);

        JSONObject serialized = new JSONObject(new String(json, StandardCharsets.UTF_8));
        assertEquals("https://example.com", serialized.getString("origin"));
        assertEquals("sid=123; other=value", serialized.getString("cookies"));
    }

    @Test
    public void normalizesOrigins() throws Exception {
        assertEquals("https://example.com",
                WebAuthSnapshot.normalizeOrigin("HTTPS://Example.COM:443/a/b"));
        assertEquals("http://example.com:8080",
                WebAuthSnapshot.normalizeOrigin("http://example.com:8080/x"));
        assertEquals("http://example.com",
                WebAuthSnapshot.tryNormalizeOrigin("http://example.com:80/x"));
        assertEquals("https://example.com:8443",
                WebAuthSnapshot.tryNormalizeOrigin("https://example.com:8443/x"));
        assertEquals(null, WebAuthSnapshot.tryNormalizeOrigin("ftp://example.com"));
        assertEquals(null, WebAuthSnapshot.tryNormalizeOrigin("file:///tmp/x"));
        assertEquals(null, WebAuthSnapshot.tryNormalizeOrigin("https://"));
        assertEquals(null, WebAuthSnapshot.tryNormalizeOrigin("https:///path"));
        assertEquals(null, WebAuthSnapshot.tryNormalizeOrigin("https://example.com/a b"));
        assertEquals(null, WebAuthSnapshot.tryNormalizeOrigin(""));
        assertEquals(null, WebAuthSnapshot.tryNormalizeOrigin(null));
    }

    @Test
    public void rejectsInvalidFields() throws Exception {
        String origin = "https://example.com";
        String url = "https://example.com/";
        String time = "2026-01-02T03:04:05.000Z";
        assertSnapshotFails(null, url, time, "", map(), map());
        assertSnapshotFails("ftp://example.com", url, time, "", map(), map());
        assertSnapshotFails(origin, null, time, "", map(), map());
        assertSnapshotFails(origin, "https://", time, "", map(), map());
        assertSnapshotFails(origin, url, null, "", map(), map());
        assertSnapshotFails(origin, url, "", "", map(), map());
        assertSnapshotFails(origin, url, time, null, map(), map());
        assertSnapshotFails(origin, "https://other.example.com/", time, "", map(), map());
        LinkedHashMap<String, String> nullValue = new LinkedHashMap<>();
        nullValue.put("a", null);
        assertSnapshotFails(origin, url, time, "", nullValue, map());
    }

    @Test
    public void enforcesStorageAndSnapshotLimits() throws Exception {
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i <= WebAuthSnapshot.MAX_STORAGE_BYTES; i++) {
            huge.append('a');
        }
        try {
            new WebAuthSnapshot("https://example.com", "https://example.com/",
                    "2026-01-02T03:04:05.000Z", "", map("big", huge.toString()), map());
            fail("Expected limit failure");
        } catch (WebAuthException e) {
            assertTrue(e.limitExceeded);
        }

        String almost = huge.substring(0, WebAuthSnapshot.MAX_STORAGE_BYTES - 20);
        try {
            new WebAuthSnapshot("https://example.com", "https://example.com/",
                    "2026-01-02T03:04:05.000Z", "",
                    map("a", almost), map("b", almost));
            fail("Expected snapshot limit failure");
        } catch (WebAuthException e) {
            assertTrue(e.limitExceeded);
        }

        byte[] oversized = new byte[WebAuthSnapshot.MAX_SNAPSHOT_BYTES + 1];
        Arrays.fill(oversized, (byte) ' ');
        try {
            WebAuthSnapshot.parse(oversized);
            fail("Expected snapshot limit failure");
        } catch (WebAuthException e) {
            assertTrue(e.limitExceeded);
        }
    }

    @Test
    public void rejectsMalformedSnapshots() throws Exception {
        assertParseFails("not json".getBytes(StandardCharsets.UTF_8));
        assertParseFails("{}".getBytes(StandardCharsets.UTF_8));
        assertParseFails("[]".getBytes(StandardCharsets.UTF_8));
        assertParseFails("{\"origin\":\"https://example.com\"} trailing"
                .getBytes(StandardCharsets.UTF_8));

        JSONObject valid = new JSONObject();
        valid.put("origin", "https://example.com");
        valid.put("url", "https://example.com/");
        valid.put("exportedAt", "2026-01-02T03:04:05.000Z");
        valid.put("cookies", "");
        valid.put("localStorage", new JSONObject());
        valid.put("sessionStorage", new JSONObject());
        WebAuthSnapshot.parse(valid.toString().getBytes(StandardCharsets.UTF_8));

        JSONObject nonString = new JSONObject(valid.toString());
        nonString.getJSONObject("localStorage").put("a", 1);
        assertParseFails(nonString.toString().getBytes(StandardCharsets.UTF_8));

        JSONObject missing = new JSONObject(valid.toString());
        missing.remove("sessionStorage");
        assertParseFails(missing.toString().getBytes(StandardCharsets.UTF_8));

        assertParseFails(null);
        assertParseFails(new byte[0]);
    }

    private static void assertSnapshotFails(String origin, String url, String time, String cookies,
                                            LinkedHashMap<String, String> local,
                                            LinkedHashMap<String, String> session)
            throws Exception {
        try {
            new WebAuthSnapshot(origin, url, time, cookies, local, session);
            fail("Expected failure");
        } catch (WebAuthException expected) {
            // Expected.
        }
    }

    private static void assertParseFails(byte[] bytes) throws Exception {
        try {
            WebAuthSnapshot.parse(bytes);
            fail("Expected failure");
        } catch (WebAuthException expected) {
            // Expected.
        }
    }
}