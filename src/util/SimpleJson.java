package util;

import model.Expense;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tiny helper for building and parsing simple JSON without external libraries.
 *
 * Interview note: In larger apps you would use Jackson or Gson,
 * but writing this tiny helper keeps the project dependency-free and
 * shows how JSON works under the hood.
 */
public class SimpleJson {

    /** Escapes special characters so a Java String is safe inside JSON quotes. */
    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"':  sb.append("\\\""); break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                case '\t': sb.append("\\t");  break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    /** Formats a double to 2 decimal places safely using dot decimal separator. */
    public static String formatNumber(double value) {
        return String.format(java.util.Locale.US, "%.2f", value);
    }

    /** Converts a single Expense object into a JSON object string. */
    public static String toJson(Expense e) {
        return "{"
                + "\"id\":" + e.getId() + ","
                + "\"title\":\"" + escape(e.getTitle()) + "\","
                + "\"amount\":" + formatNumber(e.getAmount()) + ","
                + "\"category\":\"" + escape(e.getCategory()) + "\","
                + "\"date\":\"" + escape(e.getDate()) + "\","
                + "\"note\":\"" + escape(e.getNote()) + "\""
                + "}";
    }

    /** Converts a list of Expense objects into a JSON array string. */
    public static String toJsonArray(List<Expense> expenses) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < expenses.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(toJson(expenses.get(i)));
        }
        sb.append("]");
        return sb.toString();
    }

    /** Wraps an error message in a standard JSON object. */
    public static String error(String message) {
        return "{\"error\":\"" + escape(message) + "\"}";
    }

    /** Wraps a simple success message in a JSON object. */
    public static String message(String message) {
        return "{\"message\":\"" + escape(message) + "\"}";
    }

    /**
     * Parses a flat JSON object like:
     * {"title":"Coffee","amount":120.5,"category":"Food","date":"2026-12-27"}
     * into a Map of key -> String value.
     */
    public static Map<String, String> parseObject(String json) {
        Map<String, String> map = new HashMap<>();
        if (json == null) {
            return map;
        }
        String s = json.trim();
        if (!s.startsWith("{") || !s.endsWith("}")) {
            throw new IllegalArgumentException("Invalid JSON object");
        }

        int i = 1;
        int end = s.length() - 1;

        while (i < end) {
            i = skipWhitespace(s, i, end);
            if (i >= end) {
                break;
            }
            if (s.charAt(i) == ',') {
                i++;
                continue;
            }
            if (s.charAt(i) != '"') {
                throw new IllegalArgumentException("Expected string key in JSON");
            }

            // Read key
            ParseResult keyResult = readString(s, i);
            String key = keyResult.value;
            i = skipWhitespace(s, keyResult.nextIndex, end);

            if (i >= end || s.charAt(i) != ':') {
                throw new IllegalArgumentException("Expected ':' after key in JSON");
            }
            i = skipWhitespace(s, i + 1, end);

            // Read value (either quoted string or raw token like number/null/boolean)
            String value;
            if (i < end && s.charAt(i) == '"') {
                ParseResult valResult = readString(s, i);
                value = valResult.value;
                i = valResult.nextIndex;
            } else {
                int start = i;
                while (i < end && s.charAt(i) != ',' && s.charAt(i) != '}') {
                    i++;
                }
                value = s.substring(start, i).trim();
                if ("null".equals(value)) {
                    value = "";
                }
            }

            map.put(key, value);
        }
        return map;
    }

    private static int skipWhitespace(String s, int i, int end) {
        while (i < end && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static ParseResult readString(String s, int startQuote) {
        StringBuilder sb = new StringBuilder();
        int i = startQuote + 1;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                switch (next) {
                    case '"':  sb.append('"');  break;
                    case '\\': sb.append('\\'); break;
                    case '/':  sb.append('/');  break;
                    case 'n':  sb.append('\n'); break;
                    case 'r':  sb.append('\r'); break;
                    case 't':  sb.append('\t'); break;
                    case 'b':  sb.append('\b'); break;
                    case 'f':  sb.append('\f'); break;
                    case 'u':
                        if (i + 5 < s.length()) {
                            String hex = s.substring(i + 2, i + 6);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                                i += 4; // extra 4 chars consumed (plus +2 below = 6 total)
                            } catch (NumberFormatException ex) {
                                sb.append(next);
                            }
                        } else {
                            sb.append(next);
                        }
                        break;
                    default:   sb.append(next); break;
                }
                i += 2;
            } else if (c == '"') {
                return new ParseResult(sb.toString(), i + 1);
            } else {
                sb.append(c);
                i++;
            }
        }
        throw new IllegalArgumentException("Unterminated string in JSON");
    }

    private static class ParseResult {
        final String value;
        final int nextIndex;

        ParseResult(String value, int nextIndex) {
            this.value = value;
            this.nextIndex = nextIndex;
        }
    }
}
