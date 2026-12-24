package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import protect.card_locker.api.ValueExtractor;

@RunWith(RobolectricTestRunner.class)
public class ApiCardExtractionTest {
    private static final String JSON = "{\"data\":{\"items\":[{\"code\":\"  ABC123  \",\"count\":7,\"price\":2.5,\"ok\":true,\"none\":null,\"list\":[1,2,3],\"obj\":{\"a\":1}},\"second\"]},\"big\":1234567890123,\"floatInt\":1.0,\"flag\":false}";

    @Test
    public void extractsJsonPathKeysAndArrays() {
        assertEquals("ABC123", extractJson("$.data.items[0].code"));
        assertEquals("7", extractJson("$.data.items[0].count"));
        assertEquals("2.5", extractJson("$.data.items[0].price"));
        assertEquals("true", extractJson("$.data.items[0].ok"));
        assertEquals("false", extractJson("$.flag"));
        assertEquals("1234567890123", extractJson("$.big"));
        assertEquals("1", extractJson("$.floatInt"));
        assertEquals("2", extractJson("$.data.items[0].list[1]"));
        assertEquals("second", ValueExtractor.extract(ValueExtractor.JSON_PATH, "$.data.items[1]", JSON));
    }

    @Test
    public void rejectsInvalidJsonPathAndNonScalars() {
        assertExtractFails(ValueExtractor.JSON_PATH, "$.data.items[0].none", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$.data.items[0].list", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$.data.items[0].obj", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$.data.missing", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$.data.items[9]", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$.data.items", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "data.items", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$.", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$[x]", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$[0", JSON);
        assertExtractFails(ValueExtractor.JSON_PATH, "$.data", "not json");
        assertExtractFails(ValueExtractor.JSON_PATH, "$.data", "{\"data\":");
    }

    @Test
    public void validatesRegexAndReturnsFirstGroup() {
        String body = "first code=AB12, second code=CD34";
        assertEquals("AB12", ValueExtractor.extract(ValueExtractor.REGEX, "code=([A-Z0-9]+)", body));
        assertEquals("AB12", ValueExtractor.extract(ValueExtractor.REGEX, "code=([A-Z0-9]+)", "  code=AB12  "));

        assertExtractFails(ValueExtractor.REGEX, "code=[A-Z0-9]+", body);
        assertExtractFails(ValueExtractor.REGEX, "([", body);
        assertExtractFails(ValueExtractor.REGEX, "missing=([0-9]+)", body);
        assertExtractFails(ValueExtractor.REGEX, "(CD34)", "code=AB12");
    }

    @Test
    public void rawExtractionTrimsAndEnforcesLength() {
        assertEquals("hello", ValueExtractor.extract(ValueExtractor.RAW, null, "  hello \n"));
        assertExtractFails(ValueExtractor.RAW, null, "   ");

        StringBuilder max = new StringBuilder();
        while (max.length() < ValueExtractor.MAX_VALUE_LENGTH) {
            max.append('a');
        }
        assertEquals(max.toString(), ValueExtractor.extract(ValueExtractor.RAW, null, max.toString()));
        assertExtractFails(ValueExtractor.RAW, null, max + "a");
    }

    @Test
    public void rejectsUnknownModeAndInvalidExpressions() {
        assertExtractFails("UNKNOWN", "x", "body");
        assertValidateFails(ValueExtractor.JSON_PATH, "$.");
        assertValidateFails(ValueExtractor.REGEX, "no group");
        assertValidateFails(ValueExtractor.REGEX, "([");
        assertValidateFails("UNKNOWN", "x");
        ValueExtractor.validate(ValueExtractor.RAW, null);
    }

    @Test
    public void limitsExtractedValueLength() {
        StringBuilder longValue = new StringBuilder();
        while (longValue.length() < ValueExtractor.MAX_VALUE_LENGTH) {
            longValue.append('x');
        }
        String body = "{\"code\":\"" + longValue + "\"}";
        assertEquals(longValue.toString(), extractJson("$.code", body));
        String tooLongBody = "{\"code\":\"" + longValue + "x\"}";
        assertExtractFails(ValueExtractor.JSON_PATH, "$.code", tooLongBody);
        assertExtractFails(ValueExtractor.JSON_PATH, "$.code", "{\"code\":\"   \"}");
    }

    private String extractJson(String path) {
        return extractJson(path, JSON);
    }

    private String extractJson(String path, String body) {
        return ValueExtractor.extract(ValueExtractor.JSON_PATH, path, body);
    }

    private void assertExtractFails(String mode, String expression, String body) {
        try {
            ValueExtractor.extract(mode, expression, body);
            fail("Expected extraction failure for mode=" + mode + " expr=" + expression);
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    private void assertValidateFails(String mode, String expression) {
        try {
            ValueExtractor.validate(mode, expression);
            fail("Expected validation failure for mode=" + mode + " expr=" + expression);
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }
}
