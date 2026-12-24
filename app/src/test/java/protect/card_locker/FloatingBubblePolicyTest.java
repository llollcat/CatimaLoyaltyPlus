package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class FloatingBubblePolicyTest {
    @Test
    public void showsOnlyOverSelectedApps() {
        Set<String> selected = new HashSet<>();
        selected.add("com.example.shop");
        assertTrue(FloatingBubblePolicy.shouldShow(false, true, true, true,
                "com.example.shop", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, true, true,
                "com.example.other", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(true, true, true, true,
                "com.example.shop", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, true, true,
                "com.example.shop", "protect.card_locker", Collections.emptySet()));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, false, true,
                "com.example.shop", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, true, false,
                "com.example.shop", "protect.card_locker", selected));
        assertFalse(FloatingBubblePolicy.shouldShow(false, true, true, true,
                null, "protect.card_locker", selected));
    }

    @Test
    public void dismissZoneIsBottomCenter() {
        assertTrue(FloatingBubblePolicy.isInDismissZone(500f, 1800f, 1000, 2000));
        assertFalse(FloatingBubblePolicy.isInDismissZone(100f, 1800f, 1000, 2000));
        assertFalse(FloatingBubblePolicy.isInDismissZone(500f, 500f, 1000, 2000));
    }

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
