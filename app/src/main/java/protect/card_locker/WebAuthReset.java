package protect.card_locker;

import androidx.annotation.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class WebAuthReset {
    private static final String EXPIRED_DATE = "Thu, 01 Jan 1970 00:00:00 GMT";

    private WebAuthReset() {
    }

    public static List<String> cookieNames(@Nullable String cookieHeader) {
        List<String> names = new ArrayList<>();
        if (cookieHeader == null || cookieHeader.isEmpty()) {
            return names;
        }
        for (String pair : cookieHeader.split(";")) {
            int equals = pair.indexOf('=');
            String name = (equals >= 0 ? pair.substring(0, equals) : pair).trim();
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
        String safePath = path != null && path.startsWith("/") ? path : "/";
        return name + "=; Max-Age=0; Expires=" + EXPIRED_DATE + "; Path=" + safePath;
    }

    public static String clearStorageScript() {
        return "(function(){try{localStorage.clear();sessionStorage.clear();return 'ok';}"
                + "catch(e){return 'error';}})()";
    }
}
