package protect.card_locker;

import androidx.annotation.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import protect.card_locker.webauth.WebAuthStorage;

public final class WebAuthReset {
    private static final String EXPIRED_DATE = "Thu, 01 Jan 1970 00:00:00 GMT";

    private WebAuthReset() {
    }

    public static List<String> cookieNames(@Nullable String cookieHeader) {
        List<String> names = new ArrayList<>();
        for (String pair : WebAuthStorage.parseCookiePairs(cookieHeader)) {
            int equals = pair.indexOf('=');
            String name = equals > 0 ? pair.substring(0, equals).trim() : "";
            if (!name.isEmpty() && !names.contains(name)) {
                names.add(name);
            }
        }
        return names;
    }

    public static List<String> cookiePaths(@Nullable String url) {
        Set<String> paths = new LinkedHashSet<>();
        paths.add("/");
        if (url == null || url.isEmpty()) {
            return new ArrayList<>(paths);
        }
        try {
            String path = new URI(url).getPath();
            if (path != null && path.startsWith("/") && !path.isEmpty()) {
                int end = path.length();
                while (end > 0) {
                    String prefix = path.substring(0, end);
                    if (!prefix.endsWith("/")) {
                        paths.add(prefix);
                    }
                    end = path.lastIndexOf('/', end - 1);
                }
            }
        } catch (URISyntaxException ignored) {
            // Validated http(s) URLs normally parse; root path remains enough as fallback.
        }
        return new ArrayList<>(paths);
    }

    public static String expiredCookie(String name, String path) {
        return expiredCookie(name, path, null);
    }

    public static String expiredCookie(String name, String path, @Nullable String domain) {
        String safePath = path != null && path.startsWith("/") ? path : "/";
        StringBuilder cookie = new StringBuilder(name)
                .append("=; Max-Age=0; Expires=")
                .append(EXPIRED_DATE)
                .append("; Path=")
                .append(safePath);
        if (domain != null && !domain.isEmpty()) {
            cookie.append("; Domain=").append(domain);
        }
        return cookie.toString();
    }
}
