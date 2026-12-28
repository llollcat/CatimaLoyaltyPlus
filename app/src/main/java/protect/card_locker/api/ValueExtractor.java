package protect.card_locker.api;

import org.json.JSONTokener;

import java.math.BigDecimal;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public final class ValueExtractor {
    public static final String JSON_PATH = "JSON_PATH";
    public static final String REGEX = "REGEX";
    public static final String RAW = "RAW";
    public static final int MAX_VALUE_LENGTH = 4096;
    private static final long REGEX_TIMEOUT_MS = 2000L;
    private static final ExecutorService REGEX_EXECUTOR = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "ValueExtractorRegex");
        thread.setDaemon(true);
        return thread;
    });

    private ValueExtractor() {
    }

    public static void validate(String mode, String expression) {
        if (JSON_PATH.equals(mode)) {
            if (expression == null) {
                throw new IllegalArgumentException("Missing JSON path");
            }
            JsonPath.validate(expression);
        } else if (REGEX.equals(mode)) {
            compileRegex(expression);
        } else if (!RAW.equals(mode)) {
            throw new IllegalArgumentException("Unknown extraction mode");
        }
    }

    public static String extract(String mode, String expression, String body) {
        if (body == null) {
            throw new IllegalArgumentException("Missing body");
        }
        String result;
        if (JSON_PATH.equals(mode)) {
            validate(mode, expression);
            Object root;
            try {
                root = new JSONTokener(body).nextValue();
            } catch (Exception e) {
                throw new IllegalArgumentException("Invalid JSON response");
            }
            Object value = JsonPath.evaluate(root, expression);
            result = scalarToString(value);
        } else if (REGEX.equals(mode)) {
            Pattern pattern = compileRegex(expression);
            result = matchRegex(pattern, body);
        } else if (RAW.equals(mode)) {
            result = body;
        } else {
            throw new IllegalArgumentException("Unknown extraction mode");
        }
        result = result.trim();
        if (result.isEmpty() || result.length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("Extracted value has invalid length");
        }
        return result;
    }

    private static Pattern compileRegex(String expression) {
        if (expression == null) {
            throw new IllegalArgumentException("Missing regex");
        }
        Pattern pattern;
        try {
            pattern = Pattern.compile(expression);
        } catch (PatternSyntaxException e) {
            throw new IllegalArgumentException("Invalid regex");
        }
        if (pattern.matcher("").groupCount() < 1) {
            throw new IllegalArgumentException("Regex must contain a capturing group");
        }
        return pattern;
    }

    private static String matchRegex(Pattern pattern, String body) {
        Future<String> future = REGEX_EXECUTOR.submit(() -> {
            Matcher matcher = pattern.matcher(body);
            if (!matcher.find()) {
                throw new IllegalArgumentException("Regex did not match");
            }
            String group = matcher.group(1);
            if (group == null) {
                throw new IllegalArgumentException("Regex group is empty");
            }
            return group;
        });
        try {
            return future.get(REGEX_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new IllegalArgumentException("Regex timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new IllegalArgumentException("Regex interrupted");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IllegalArgumentException) {
                throw (IllegalArgumentException) e.getCause();
            }
            throw new IllegalArgumentException("Regex failed");
        }
    }

    private static String scalarToString(Object value) {
        if (value instanceof String) {
            return (String) value;
        }
        if (value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return value.toString();
        }
        if (value instanceof BigDecimal) {
            return ((BigDecimal) value).stripTrailingZeros().toPlainString();
        }
        if (value instanceof Double || value instanceof Float) {
            double d = ((Number) value).doubleValue();
            if (!Double.isFinite(d)) {
                throw new IllegalArgumentException("Non-finite number");
            }
            if (d == Math.rint(d) && Math.abs(d) <= 9007199254740992L) {
                return String.valueOf((long) d);
            }
            return String.valueOf(value);
        }
        throw new IllegalArgumentException("JSON path result is not a scalar");
    }
}
