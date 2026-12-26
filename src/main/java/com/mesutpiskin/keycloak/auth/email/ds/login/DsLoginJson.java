package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tiny JSON writer and reader for login-stats lines. Values are strings or
 * numbers. Nested objects are not used.
 */
final class DsLoginJson {

    private DsLoginJson() {
    }

    static String object(Map<String, String> fields) {
        StringBuilder out = new StringBuilder();
        out.append('{');
        boolean first = true;
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append(quote(entry.getKey())).append(':');
            String value = entry.getValue();
            if (value != null && number(value)) {
                out.append(value);
            } else {
                out.append(quote(value == null ? "" : value));
            }
        }
        out.append('}');
        return out.toString();
    }

    static Map<String, String> parseObject(String json) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (json == null) {
            return fields;
        }
        String text = json.trim();
        if (text.startsWith("{") && text.contains("\"message\"")) {
            String message = stringField(text, "message");
            if (message != null && message.trim().startsWith("{")) {
                text = message.trim();
            }
        }
        if (!text.startsWith("{") || !text.endsWith("}")) {
            return fields;
        }
        int i = 1;
        while (i < text.length() - 1) {
            i = skip(text, i);
            if (i >= text.length() - 1 || text.charAt(i) == '}') {
                break;
            }
            if (text.charAt(i) != '"') {
                break;
            }
            Parse key = readString(text, i);
            i = skip(text, key.next);
            if (i >= text.length() || text.charAt(i) != ':') {
                break;
            }
            i = skip(text, i + 1);
            Parse value = readValue(text, i);
            fields.put(key.value, value.value);
            i = skip(text, value.next);
            if (i < text.length() && text.charAt(i) == ',') {
                i++;
            }
        }
        return fields;
    }

    static String stringField(String json, String key) {
        Map<String, String> fields = parseFlat(json);
        return fields.get(key);
    }

    private static Map<String, String> parseFlat(String json) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (json == null) {
            return fields;
        }
        String text = json.trim();
        if (!text.startsWith("{") || !text.endsWith("}")) {
            return fields;
        }
        int i = 1;
        while (i < text.length() - 1) {
            i = skip(text, i);
            if (i >= text.length() - 1 || text.charAt(i) == '}') {
                break;
            }
            if (text.charAt(i) != '"') {
                break;
            }
            Parse key = readString(text, i);
            i = skip(text, key.next);
            if (i >= text.length() || text.charAt(i) != ':') {
                break;
            }
            i = skip(text, i + 1);
            Parse value = readValue(text, i);
            fields.put(key.value, value.value);
            i = skip(text, value.next);
            if (i < text.length() && text.charAt(i) == ',') {
                i++;
            }
        }
        return fields;
    }

    private static Parse readValue(String text, int start) {
        if (start >= text.length()) {
            return new Parse("", start);
        }
        if (text.charAt(start) == '"') {
            return readString(text, start);
        }
        int i = start;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == ',' || c == '}' || Character.isWhitespace(c)) {
                break;
            }
            i++;
        }
        return new Parse(text.substring(start, i), i);
    }

    private static Parse readString(String text, int start) {
        StringBuilder out = new StringBuilder();
        int i = start + 1;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char next = text.charAt(i + 1);
                switch (next) {
                    case '"', '\\', '/' -> out.append(next);
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> {
                        if (i + 5 < text.length()) {
                            try {
                                out.append((char) Integer.parseInt(text.substring(i + 2, i + 6), 16));
                                i += 6;
                                continue;
                            } catch (NumberFormatException ignored) {
                                out.append('u');
                            }
                        } else {
                            out.append('u');
                        }
                    }
                    default -> out.append(next);
                }
                i += 2;
                continue;
            }
            if (c == '"') {
                return new Parse(out.toString(), i + 1);
            }
            out.append(c);
            i++;
        }
        return new Parse(out.toString(), i);
    }

    private static int skip(String text, int i) {
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean number(String value) {
        if (value.isEmpty()) {
            return false;
        }
        int i = 0;
        if (value.charAt(0) == '-') {
            i++;
        }
        boolean digit = false;
        boolean dot = false;
        for (; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '.' && !dot) {
                dot = true;
                continue;
            }
            if (c < '0' || c > '9') {
                return false;
            }
            digit = true;
        }
        return digit;
    }

    static String quote(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    private record Parse(String value, int next) {
    }
}
