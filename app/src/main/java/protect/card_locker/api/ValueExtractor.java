package protect.card_locker.api;

import org.json.JSONTokener;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public final class ValueExtractor {
    public static final String JSON_PATH = "JSON_PATH";
    public static final String REGEX = "REGEX";
    public static final String RAW = "RAW";
    public static final int MAX_VALUE_LENGTH = 4096;

    private ValueExtractor() {
    }

    public static void validate(String mode, String expression) {
        if (JSON_PATH.equals(mode)) {
            if (expression == null) {
                throw new IllegalArgumentException("Missing JSON path");
            }
            JsonPath.validate(expression);
        } else if (REGEX.equals(mode)) {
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
            validate(mode, expression);
            Matcher matcher = Pattern.compile(expression).matcher(body);
            if (!matcher.find()) {
                throw new IllegalArgumentException("Regex did not match");
            }
            result = matcher.group(1);
            if (result == null) {
                throw new IllegalArgumentException("Regex group is empty");
            }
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
        if (value instanceof BigInteger) {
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
