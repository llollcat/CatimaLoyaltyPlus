package protect.card_locker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class IntentUriCodecTest {
    @Test
    public void roundTripPreservesIntentFields() {
        Intent original = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/path?q=1"));
        original.setComponent(new ComponentName("com.example", "com.example.Main"));
        original.putExtra("key", "value");

        String encoded = IntentUriCodec.encode(original);
        Intent decoded = IntentUriCodec.decode(encoded);

        assertEquals(Intent.ACTION_VIEW, decoded.getAction());
        assertEquals(Uri.parse("https://example.com/path?q=1"), decoded.getData());
        assertEquals(new ComponentName("com.example", "com.example.Main"), decoded.getComponent());
        assertEquals("value", decoded.getStringExtra("key"));
        assertEquals(encoded, decoded.toUri(Intent.URI_INTENT_SCHEME));
    }

    @Test
    public void decodePreservesGrantFlagsAndOtherFlags() {
        Intent original = new Intent(Intent.ACTION_MAIN);
        original.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        String raw = original.toUri(Intent.URI_INTENT_SCHEME);

        Intent decoded = IntentUriCodec.decode(raw);

        int grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
        assertEquals(grantFlags, decoded.getFlags() & grantFlags);
        assertNotNull(decoded.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Test
    public void emptyAndOversizedUrisAreRejected() {
        assertRejected("");
        assertRejected("   ");

        StringBuilder longUri = new StringBuilder("intent:#Intent;S.data=");
        while (longUri.length() <= IntentUriCodec.MAX_URI_BYTES) {
            longUri.append('a');
        }
        assertRejected(longUri.toString());
    }

    @Test
    public void malformedUriIsRejected() {
        assertRejected("intent:#Intent;S.foo");
        assertRejected("intent:#Intent;foo;end");
    }

    private void assertRejected(String uri) {
        try {
            IntentUriCodec.decode(uri);
            fail("Expected rejection for URI: " + uri);
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }
}
