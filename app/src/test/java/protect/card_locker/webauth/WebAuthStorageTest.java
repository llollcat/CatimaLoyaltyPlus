package protect.card_locker.webauth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class WebAuthStorageTest {
    private static String outerString(String inner) throws Exception {
        return JSONObject.quote(inner);
    }

    @Test
    public void parsesEvaluateJavascriptStringResult() throws Exception {
        JSONObject local = new JSONObject();
        local.put("token", "abc");
        local.put("quoted", "\"x\"");
        JSONObject session = new JSONObject();
        session.put("step", "2");
        JSONObject inner = new JSONObject();
        inner.put("ok", true);
        inner.put("localStorage", local);
        inner.put("sessionStorage", session);

        WebAuthStorage.Data data = WebAuthStorage.parseExtractResult(
                outerString(inner.toString()));
        assertEquals(Arrays.asList("token", "quoted"), Arrays.asList(
                data.localStorage.keySet().toArray(new String[0])));
        assertEquals("abc", data.localStorage.get("token"));
        assertEquals("\"x\"", data.localStorage.get("quoted"));
        assertEquals("2", data.sessionStorage.get("step"));
    }

    @Test
    public void extractionScriptReadsBothStoragesInOneCall() {
        String script = WebAuthStorage.buildExtractScript();
        assertTrue(script.contains("localStorage"));
        assertTrue(script.contains("sessionStorage"));
        assertTrue(script.contains("JSON.stringify"));
    }

    @Test
    public void rejectsMalformedOrFailedStorageResult() throws Exception {
        assertParseFails(null);
        assertParseFails("");
        assertParseFails("null");
        assertParseFails("{}");
        assertParseFails("\"not json\"");

        JSONObject failed = new JSONObject();
        failed.put("ok", false);
        failed.put("localStorage", new JSONObject());
        failed.put("sessionStorage", new JSONObject());
        assertParseFails(outerString(failed.toString()));

        JSONObject missing = new JSONObject();
        missing.put("ok", true);
        missing.put("localStorage", new JSONObject());
        assertParseFails(outerString(missing.toString()));

        JSONObject nonString = new JSONObject();
        nonString.put("ok", true);
        nonString.put("localStorage", new JSONObject().put("a", 1));
        nonString.put("sessionStorage", new JSONObject());
        assertParseFails(outerString(nonString.toString()));

        JSONObject array = new JSONObject();
        array.put("ok", true);
        array.put("localStorage", new JSONArray());
        array.put("sessionStorage", new JSONObject());
        assertParseFails(outerString(array.toString()));
    }

    @Test
    public void rejectsOversizedStorage() throws Exception {
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i <= WebAuthSnapshot.MAX_STORAGE_BYTES; i++) {
            huge.append('a');
        }
        JSONObject local = new JSONObject();
        local.put("big", huge.toString());
        JSONObject inner = new JSONObject();
        inner.put("ok", true);
        inner.put("localStorage", local);
        inner.put("sessionStorage", new JSONObject());
        try {
            WebAuthStorage.parseExtractResult(outerString(inner.toString()));
            fail("Expected limit failure");
        } catch (WebAuthException e) {
            assertTrue(e.limitExceeded);
        }
    }

    @Test
    public void buildApplyScriptUsesQuotedJsonAndMergesKeys() throws Exception {
        LinkedHashMap<String, String> local = new LinkedHashMap<>();
        local.put("a", "value\"with\\slash");
        LinkedHashMap<String, String> session = new LinkedHashMap<>();
        session.put("b", "two");
        WebAuthSnapshot snapshot = new WebAuthSnapshot(
                "https://example.com", "https://example.com/",
                "2026-01-02T03:04:05.000Z", "", local, session);
        String script = WebAuthStorage.buildApplyScript(snapshot);
        assertTrue(script.contains("JSON.parse("));
        assertTrue(script.contains("window.localStorage.setItem"));
        assertTrue(script.contains("window.sessionStorage.setItem"));
        assertFalse(script.contains("Object.assign"));
        assertTrue(script.contains("throw") == false);

        assertTrue(WebAuthStorage.parseApplyResult(JSONObject.quote("ok")));
        assertFalse(WebAuthStorage.parseApplyResult(JSONObject.quote("error")));
        assertFalse(WebAuthStorage.parseApplyResult("\"ok\" trailing"));
        assertFalse(WebAuthStorage.parseApplyResult(null));
        assertFalse(WebAuthStorage.parseApplyResult("ok"));
    }

    @Test
    public void parsesCookieHeaderPairsSafely() {
        List<String> pairs = WebAuthStorage.parseCookiePairs(
                "a=1; b=two=2; malformed; =empty; c=; d=bad\r\n; e=ok");
        assertEquals(Arrays.asList("a=1", "b=two=2", "c=", "e=ok"), pairs);
        assertTrue(WebAuthStorage.parseCookiePairs(null).isEmpty());
        assertTrue(WebAuthStorage.parseCookiePairs("").isEmpty());
        assertTrue(WebAuthStorage.parseCookiePairs(" ; ; ").isEmpty());
        assertEquals("sid=123; Path=/; Secure",
                WebAuthStorage.cookieSetValue("sid=123"));
        assertEquals("sid=123; Path=/",
                WebAuthStorage.cookieSetValue("sid=123", "http://example.com/"));
        assertEquals("sid=123; Path=/; Secure",
                WebAuthStorage.cookieSetValue("sid=123", "https://example.com/"));
        assertEquals("sid=123; Path=/app; Secure",
                WebAuthStorage.cookieSetValue("sid=123; Path=/app", "https://example.com/"));
        assertEquals("sid=123; Path=/app",
                WebAuthStorage.cookieSetValue("sid=123; Path=/app; Secure", "http://example.com/"));
        assertEquals("sid=123; Domain=.example.com; Path=/app; Secure",
                WebAuthStorage.parseCookieEntries(
                        "sid=123; Domain=.example.com; Path=/app; Secure", "https://example.com/").get(0));
        assertEquals(Arrays.asList("a=1; Path=/", "b=2; Path=/"),
                WebAuthStorage.parseCookieEntries("a=1; b=2", "http://example.com/"));
        assertEquals("cookie=1; Path=/; Secure",
                WebAuthStorage.serializeCookieSnapshot("cookie=1", "https://example.com/"));
    }

    private static void assertParseFails(String raw) throws Exception {
        try {
            WebAuthStorage.parseExtractResult(raw);
            fail("Expected failure");
        } catch (WebAuthException expected) {
            // Expected.
        }
    }
}