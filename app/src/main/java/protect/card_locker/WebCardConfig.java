package protect.card_locker;

import android.net.Uri;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class WebCardConfig {
    public static final int MAX_SELECTORS = 50;
    public static final int MAX_SELECTOR_LENGTH = 512;
    private static final Pattern SELECTOR_PATTERN =
            Pattern.compile("^body(?: > [a-z][a-z0-9-]*:nth-of-type\\(\\d+\\))+$");

    public int cardId;
    public String startUrl;
    @Nullable
    public String entryUrl;
    public List<String> keepSelectors = new ArrayList<>();
    public List<String> blockSelectors = new ArrayList<>();
    public List<String> stopSelectors = new ArrayList<>();

    public WebCardConfig(int cardId, String startUrl, @Nullable String entryUrl,
                         List<String> keepSelectors, List<String> blockSelectors) {
        this(cardId, startUrl, entryUrl, keepSelectors, blockSelectors, null);
    }

    public WebCardConfig(int cardId, String startUrl, @Nullable String entryUrl,
                         List<String> keepSelectors, List<String> blockSelectors,
                         @Nullable List<String> stopSelectors) {
        this.cardId = cardId;
        this.startUrl = startUrl;
        this.entryUrl = entryUrl;
        this.keepSelectors = keepSelectors != null ? keepSelectors : new ArrayList<>();
        this.blockSelectors = blockSelectors != null ? blockSelectors : new ArrayList<>();
        this.stopSelectors = stopSelectors != null ? stopSelectors : new ArrayList<>();
    }

    public static boolean isValidUrl(@Nullable String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (Character.isWhitespace(c) || c < 0x20 || c == 0x7f) {
                return false;
            }
        }
        Uri uri;
        try {
            uri = Uri.parse(url);
        } catch (RuntimeException e) {
            return false;
        }
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return false;
        }
        String host = uri.getHost();
        return host != null && !host.isEmpty();
    }

    public static boolean isValidSelector(@Nullable String selector) {
        return selector != null
                && selector.length() <= MAX_SELECTOR_LENGTH
                && SELECTOR_PATTERN.matcher(selector).matches();
    }

    public static boolean isValidSelectorList(@Nullable List<String> selectors) {
        if (selectors == null || selectors.size() > MAX_SELECTORS) {
            return false;
        }
        for (String selector : selectors) {
            if (!isValidSelector(selector)) {
                return false;
            }
        }
        return true;
    }

    public static String selectorsToJson(List<String> selectors) {
        JSONArray array = new JSONArray();
        if (selectors != null) {
            for (String selector : selectors) {
                array.put(selector);
            }
        }
        return array.toString();
    }

    public static List<String> selectorsFromJson(@Nullable String json) {
        List<String> result = new ArrayList<>();
        if (json == null || json.isEmpty()) {
            return result;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                result.add(array.getString(i));
            }
        } catch (JSONException ignored) {
            // Corrupt selector list is treated as empty.
        }
        return result;
    }
}
