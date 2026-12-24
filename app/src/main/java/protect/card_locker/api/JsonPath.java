package protect.card_locker.api;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class JsonPath {
    private JsonPath() {
    }

    public static void validate(String expression) {
        parse(expression);
    }

    public static Object evaluate(Object root, String expression) {
        Object current = root;
        for (Object token : parse(expression)) {
            if (token instanceof String) {
                if (!(current instanceof JSONObject)) {
                    throw new IllegalArgumentException("JSON path expects an object");
                }
                JSONObject object = (JSONObject) current;
                String key = (String) token;
                if (!object.has(key)) {
                    throw new IllegalArgumentException("JSON path key not found");
                }
                current = object.opt(key);
            } else {
                if (!(current instanceof JSONArray)) {
                    throw new IllegalArgumentException("JSON path expects an array");
                }
                JSONArray array = (JSONArray) current;
                int index = (Integer) token;
                if (index < 0 || index >= array.length()) {
                    throw new IllegalArgumentException("JSON path index out of range");
                }
                current = array.opt(index);
            }
        }
        return current;
    }

    private static List<Object> parse(String expression) {
        if (expression == null || expression.isEmpty()) {
            throw new IllegalArgumentException("Empty JSON path");
        }
        if (expression.charAt(0) != '$') {
            throw new IllegalArgumentException("JSON path must start with $");
        }
        List<Object> tokens = new ArrayList<>();
        int i = 1;
        while (i < expression.length()) {
            char c = expression.charAt(i);
            if (c == '.') {
                i++;
                int start = i;
                while (i < expression.length() && expression.charAt(i) != '.' && expression.charAt(i) != '[') {
                    i++;
                }
                if (i == start) {
                    throw new IllegalArgumentException("Empty JSON path key");
                }
                tokens.add(expression.substring(start, i));
            } else if (c == '[') {
                i++;
                int start = i;
                while (i < expression.length() && Character.isDigit(expression.charAt(i))) {
                    i++;
                }
                if (i == start || i >= expression.length() || expression.charAt(i) != ']') {
                    throw new IllegalArgumentException("Invalid JSON path index");
                }
                try {
                    tokens.add(Integer.parseInt(expression.substring(start, i)));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Invalid JSON path index");
                }
                i++;
            } else {
                throw new IllegalArgumentException("Invalid JSON path");
            }
        }
        return tokens;
    }
}
