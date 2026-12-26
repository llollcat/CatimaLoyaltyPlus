package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class WebAuthResetTest {
    @Test
    public void cookieNamesParsesHeaderAndSkipsDuplicates() {
        List<String> names = WebAuthReset.cookieNames(" sid=abc; theme=dark; sid=xyz; =bad");
        assertEquals(Arrays.asList("sid", "theme"), names);
        assertTrue(WebAuthReset.cookieNames(null).isEmpty());
        assertTrue(WebAuthReset.cookieNames("").isEmpty());
    }

    @Test
    public void cookiePathsCoversUrlHierarchyAndRoot() {
        List<String> paths = WebAuthReset.cookiePaths("https://example.com/app/login/page");
        assertEquals(Arrays.asList("/", "/app/login/page", "/app/login", "/app"), paths);
        assertEquals(Arrays.asList("/"), WebAuthReset.cookiePaths(null));
    }

    @Test
    public void expiredCookieUsesMaxAgeZeroAndSafePath() {
        String cookie = WebAuthReset.expiredCookie("sid", "/app");
        assertTrue(cookie.startsWith("sid=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/app"));
        assertTrue(WebAuthReset.expiredCookie("sid", "bad").endsWith("Path=/"));
    }

    @Test
    public void clearStorageScriptClearsBothStorages() {
        String script = WebAuthReset.clearStorageScript();
        assertTrue(script.contains("localStorage.clear()"));
        assertTrue(script.contains("sessionStorage.clear()"));
    }
}
