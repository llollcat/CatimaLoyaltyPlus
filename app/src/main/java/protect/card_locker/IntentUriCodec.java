package protect.card_locker;

import android.content.Intent;

import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;

public final class IntentUriCodec {
    public static final int MAX_URI_BYTES = 16 * 1024;

    private IntentUriCodec() {
    }

    public static Intent decode(String uri) {
        if (uri == null || uri.trim().isEmpty()) {
            throw new IllegalArgumentException("Empty Intent URI");
        }
        if (uri.getBytes(StandardCharsets.UTF_8).length > MAX_URI_BYTES) {
            throw new IllegalArgumentException("Intent URI too long");
        }
        try {
            return sanitize(Intent.parseUri(uri, Intent.URI_INTENT_SCHEME | Intent.URI_ALLOW_UNSAFE));
        } catch (URISyntaxException | RuntimeException e) {
            throw new IllegalArgumentException("Invalid Intent URI", e);
        }
    }

    public static String encode(Intent intent) {
        return sanitize(intent).toUri(Intent.URI_INTENT_SCHEME);
    }

    public static Intent sanitize(Intent intent) {
        return intent;
    }
}
