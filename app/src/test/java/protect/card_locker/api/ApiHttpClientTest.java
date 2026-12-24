package protect.card_locker.api;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;

public class ApiHttpClientTest {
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
