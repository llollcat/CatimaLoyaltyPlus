package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class FaviconFetcherTest {
    @Test
    public void faviconUrlUsesOrigin() {
        assertEquals("https://example.com/favicon.ico",
                FaviconFetcher.iconUrl("https://example.com/path?x=1"));
        assertEquals("http://example.com:8080/favicon.ico",
                FaviconFetcher.iconUrl("http://example.com:8080/path"));
        assertNull(FaviconFetcher.iconUrl("ftp://example.com/file"));
        assertNull(FaviconFetcher.iconUrl(null));
    }
}
