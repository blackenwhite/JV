package com.nabajyoti.systemdesign.week7.searchlog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class MiniJson {
    private final String text;
    private int at;

    private MiniJson(String text) {
        this.text = text;
    }

    static Object parse(String text) {
        return new MiniJson(text).value();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    static List<Object> array(Object value) {
        return (List<Object>) value;
    }

    static String string(Object value) {
        return value instanceof String s ? s : String.valueOf(value);
    }

    static long number(Object value) {
        return ((Number) value).longValue();
    }

    private Object value() {
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        char c = text.charAt(at);
        return switch (c) {
            case '{' -> objectValue();
            case '[' -> arrayValue();
            case '"' -> stringValue();
            case 't' -> literal("true", Boolean.TRUE);
            case 'f' -> literal("false", Boolean.FALSE);
            case 'n' -> literal("null", null);
            default -> numberValue();
        };
    }

    private Object literal(String word, Object result) {
        if (!text.startsWith(word, at)) {
            throw new IllegalArgumentException("bad literal at " + at);
        }
        at += word.length();
        return result;
    }

    private Map<String, Object> objectValue() {
        Map<String, Object> map = new LinkedHashMap<>();
        at++;
        while (text.charAt(at) != '}') {
            while (Character.isWhitespace(text.charAt(at))) {
                at++;
            }
            String key = stringValue();
            while (Character.isWhitespace(text.charAt(at))) {
                at++;
            }
            if (text.charAt(at++) != ':') {
                throw new IllegalArgumentException("expected colon at " + (at - 1));
            }
            map.put(key, value());
            while (Character.isWhitespace(text.charAt(at))) {
                at++;
            }
            char separator = text.charAt(at++);
            if (separator == '}') {
                return map;
            }
            if (separator != ',') {
                throw new IllegalArgumentException("expected comma at " + (at - 1));
            }
        }
        at++;
        return map;
    }

    private List<Object> arrayValue() {
        List<Object> list = new ArrayList<>();
        at++;
        while (text.charAt(at) != ']') {
            list.add(value());
            while (Character.isWhitespace(text.charAt(at))) {
                at++;
            }
            char separator = text.charAt(at++);
            if (separator == ']') {
                return list;
            }
            if (separator != ',') {
                throw new IllegalArgumentException("expected comma at " + (at - 1));
            }
        }
        at++;
        return list;
    }

    private String stringValue() {
        if (text.charAt(at++) != '"') {
            throw new IllegalArgumentException("expected string at " + (at - 1));
        }
        StringBuilder out = new StringBuilder();
        while (true) {
            char c = text.charAt(at++);
            if (c == '"') {
                return out.toString();
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            char escaped = text.charAt(at++);
            switch (escaped) {
                case '"', '\\', '/' -> out.append(escaped);
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> {
                    out.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                    at += 4;
                }
                default -> throw new IllegalArgumentException("bad escape at " + (at - 1));
            }
        }
    }

    private Object numberValue() {
        int start = at;
        while (at < text.length() && "-+.eE0123456789".indexOf(text.charAt(at)) >= 0) {
            at++;
        }
        String raw = text.substring(start, at);
        if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
            return Double.parseDouble(raw);
        }
        return Long.parseLong(raw);
    }
}
