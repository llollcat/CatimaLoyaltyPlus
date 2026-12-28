package protect.card_locker;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Locale;

public final class FaviconFetcher {
    private static final int MAX_ICON_BYTES = 512 * 1024;
    private static final int MAX_ICON_DIMENSION = 512;
    private static final int TIMEOUT_MS = 5000;

    private FaviconFetcher() {
    }

    @Nullable
    public static String iconUrl(@Nullable String pageUrl) {
        if (pageUrl == null || pageUrl.isEmpty()) {
            return null;
        }
        URI uri;
        try {
            uri = new URI(pageUrl);
        } catch (URISyntaxException e) {
            return null;
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null) {
            return null;
        }
        String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
            return null;
        }
        int port = uri.getPort();
        StringBuilder builder = new StringBuilder();
        builder.append(lowerScheme).append("://").append(host);
        if (port != -1) {
            builder.append(':').append(port);
        }
        return builder.append("/favicon.ico").toString();
    }

    @Nullable
    public static Bitmap fetch(@Nullable String pageUrl) {
        String iconUrl = iconUrl(pageUrl);
        if (iconUrl == null) {
            return null;
        }
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(iconUrl).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "image/*");
            int responseCode = connection.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                return null;
            }
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (output.size() + read > MAX_ICON_BYTES) {
                        return null;
                    }
                    output.write(buffer, 0, read);
                }
                byte[] bytes = output.toByteArray();
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return null;
                }
                BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
                int sampleSize = 1;
                while (Math.max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize)
                        > MAX_ICON_DIMENSION) {
                    sampleSize *= 2;
                }
                decodeOptions.inSampleSize = sampleSize;
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, decodeOptions);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
