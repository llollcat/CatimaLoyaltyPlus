package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class WebCardConfigTest {
    @Test
    public void selectorsJsonRoundTripPreservesOrder() {
        List<String> selectors = Arrays.asList(
                "body > div:nth-of-type(1)",
                "body > main:nth-of-type(2) > section:nth-of-type(1) > div:nth-of-type(3)");
        String json = WebCardConfig.selectorsToJson(selectors);
        assertEquals(selectors, WebCardConfig.selectorsFromJson(json));
        assertTrue(WebCardConfig.selectorsFromJson(null).isEmpty());
        assertTrue(WebCardConfig.selectorsFromJson("").isEmpty());
        assertTrue(WebCardConfig.selectorsFromJson("not json").isEmpty());
        assertTrue(WebCardConfig.selectorsFromJson("{}").isEmpty());
    }

    @Test
    public void validatesSelectors() {
        assertTrue(WebCardConfig.isValidSelector("body > div:nth-of-type(1)"));
        assertTrue(WebCardConfig.isValidSelector("body > custom-tag:nth-of-type(12) > a:nth-of-type(2)"));

        assertFalse(WebCardConfig.isValidSelector(null));
        assertFalse(WebCardConfig.isValidSelector(""));
        assertFalse(WebCardConfig.isValidSelector("body"));
        assertFalse(WebCardConfig.isValidSelector("body > div"));
        assertFalse(WebCardConfig.isValidSelector("html > body > div:nth-of-type(1)"));
        assertFalse(WebCardConfig.isValidSelector("body > DIV:nth-of-type(1)"));
        assertFalse(WebCardConfig.isValidSelector("body > div:nth-of-type()"));
        assertFalse(WebCardConfig.isValidSelector("body > div:nth-of-type(1) "));
        assertTrue(WebCardConfig.isValidSelector("body > div:nth-of-type(1) > span:nth-of-type(2)"));
        assertFalse(WebCardConfig.isValidSelector("body>div:nth-of-type(1)"));
        assertFalse(WebCardConfig.isValidSelector("body > _bad:nth-of-type(1)"));
    }

    @Test
    public void enforcesSelectorLengthAndCountLimits() {
        StringBuilder selector = new StringBuilder("body > div:nth-of-type(1)");
        while (selector.length() < WebCardConfig.MAX_SELECTOR_LENGTH) {
            selector.append(" > a:nth-of-type(1)");
        }
        String tooLong = selector.toString();
        assertTrue(tooLong.length() > WebCardConfig.MAX_SELECTOR_LENGTH);
        assertFalse(WebCardConfig.isValidSelector(tooLong));

        StringBuilder exact = new StringBuilder("body > div:nth-of-type(1)");
        while (exact.length() + " > a:nth-of-type(1)".length() <= WebCardConfig.MAX_SELECTOR_LENGTH) {
            exact.append(" > a:nth-of-type(1)");
        }
        String over = exact.toString();
        if (over.length() <= WebCardConfig.MAX_SELECTOR_LENGTH) {
            over = over + "xxxx";
        }
        assertFalse(WebCardConfig.isValidSelector(over));

        List<String> maxList = new ArrayList<>();
        for (int i = 0; i < WebCardConfig.MAX_SELECTORS; i++) {
            maxList.add("body > div:nth-of-type(" + (i + 1) + ")");
        }
        assertTrue(WebCardConfig.isValidSelectorList(maxList));
        assertTrue(WebCardConfig.isValidSelectorList(Collections.<String>emptyList()));
        assertFalse(WebCardConfig.isValidSelectorList(null));
        maxList.add("body > div:nth-of-type(51)");
        assertFalse(WebCardConfig.isValidSelectorList(maxList));
    }

    @Test
    public void validatesWebUrls() {
        assertTrue(WebCardConfig.isValidUrl("http://example.com"));
        assertTrue(WebCardConfig.isValidUrl("https://example.com/path?q=1#fragment"));
        assertFalse(WebCardConfig.isValidUrl(null));
        assertFalse(WebCardConfig.isValidUrl(""));
        assertFalse(WebCardConfig.isValidUrl("ftp://example.com"));
        assertFalse(WebCardConfig.isValidUrl("file:///sdcard/card.html"));
        assertFalse(WebCardConfig.isValidUrl("javascript:alert(1)"));
        assertFalse(WebCardConfig.isValidUrl("data:text/html,hi"));
        assertFalse(WebCardConfig.isValidUrl("https://"));
        assertFalse(WebCardConfig.isValidUrl("https:///path"));
        assertFalse(WebCardConfig.isValidUrl("http:// example.com"));
        assertFalse(WebCardConfig.isValidUrl("example.com"));
        assertFalse(WebCardConfig.isValidUrl("content://example.com"));
    }
}
