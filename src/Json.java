import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Json {
    private final String input;
    private int position;

    private Json(String input) { this.input = input; }

    static Object parse(String input) {
        Json parser = new Json(input);
        Object result = parser.value();
        parser.space();
        if (parser.position != input.length()) throw new IllegalArgumentException("Invalid JSON response");
        return result;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object value) { return (Map<String, Object>) value; }

    @SuppressWarnings("unchecked")
    static List<Object> array(Object value) { return (List<Object>) value; }

    static String string(Map<String, Object> value, String key) { return (String) value.get(key); }
    static int integer(Map<String, Object> value, String key) { return ((Number) value.get(key)).intValue(); }
    static double decimal(Map<String, Object> value, String key) { return ((Number) value.get(key)).doubleValue(); }

    private void space() {
        while (position < input.length() && Character.isWhitespace(input.charAt(position))) position++;
    }

    private Object value() {
        space();
        if (position >= input.length()) throw new IllegalArgumentException("Invalid JSON response");
        char next = input.charAt(position);
        if (next == '{') return object();
        if (next == '[') return array();
        if (next == '"') return string();
        if (next == '-' || Character.isDigit(next)) return number();
        for (String literal : new String[] {"true", "false", "null"}) {
            if (input.startsWith(literal, position)) {
                position += literal.length();
                return literal.equals("null") ? null : literal.equals("true");
            }
        }
        throw new IllegalArgumentException("Invalid JSON response");
    }

    private Map<String, Object> object() {
        Map<String, Object> result = new LinkedHashMap<>();
        position++;
        space();
        if (take('}')) return result;
        do {
            space();
            String key = string();
            require(':');
            result.put(key, value());
            space();
            if (take('}')) return result;
            require(',');
        } while (true);
    }

    private List<Object> array() {
        List<Object> result = new ArrayList<>();
        position++;
        space();
        if (take(']')) return result;
        do {
            result.add(value());
            space();
            if (take(']')) return result;
            require(',');
        } while (true);
    }

    private String string() {
        require('"');
        StringBuilder result = new StringBuilder();
        while (position < input.length()) {
            char c = input.charAt(position++);
            if (c == '"') return result.toString();
            if (c != '\\') { result.append(c); continue; }
            if (position >= input.length()) break;
            char escaped = input.charAt(position++);
            switch (escaped) {
                case '"', '\\', '/' -> result.append(escaped);
                case 'b' -> result.append('\b');
                case 'f' -> result.append('\f');
                case 'n' -> result.append('\n');
                case 'r' -> result.append('\r');
                case 't' -> result.append('\t');
                case 'u' -> {
                    if (position + 4 > input.length()) throw new IllegalArgumentException("Invalid JSON response");
                    result.append((char) Integer.parseInt(input.substring(position, position + 4), 16));
                    position += 4;
                }
                default -> throw new IllegalArgumentException("Invalid JSON response");
            }
        }
        throw new IllegalArgumentException("Invalid JSON response");
    }

    private Number number() {
        int start = position;
        if (input.charAt(position) == '-') position++;
        while (position < input.length() && Character.isDigit(input.charAt(position))) position++;
        if (position < input.length() && input.charAt(position) == '.') {
            position++;
            while (position < input.length() && Character.isDigit(input.charAt(position))) position++;
        }
        if (position < input.length() && (input.charAt(position) == 'e' || input.charAt(position) == 'E')) {
            position++;
            if (position < input.length() && (input.charAt(position) == '+' || input.charAt(position) == '-')) position++;
            while (position < input.length() && Character.isDigit(input.charAt(position))) position++;
        }
        return Double.parseDouble(input.substring(start, position));
    }

    private boolean take(char expected) {
        if (position < input.length() && input.charAt(position) == expected) { position++; return true; }
        return false;
    }

    private void require(char expected) {
        space();
        if (!take(expected)) throw new IllegalArgumentException("Invalid JSON response");
    }
}
