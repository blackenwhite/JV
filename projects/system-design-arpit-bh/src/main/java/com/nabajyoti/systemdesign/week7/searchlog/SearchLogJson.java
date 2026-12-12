package com.nabajyoti.systemdesign.week7.searchlog;

import java.util.Locale;

public final class SearchLogJson {
    private SearchLogJson() {
    }

    public static String toDocument(SearchLog log) {
        return "{"
                + "\"timestamp\":" + quote(log.timestamp() == null ? "" : log.timestamp().toString()) + ","
                + "\"method\":" + quote(log.method()) + ","
                + "\"path\":" + quote(log.path()) + ","
                + "\"query\":" + quote(log.query()) + ","
                + "\"clientAddress\":" + quote(log.clientAddress()) + ","
                + "\"userAgent\":" + quote(log.userAgent()) + ","
                + "\"referer\":" + quote(log.referer()) + ","
                + "\"acceptLanguage\":" + quote(log.acceptLanguage()) + ","
                + "\"status\":" + log.status() + ","
                + "\"latencyMillis\":" + log.latencyMillis() + ","
                + "\"resultCount\":" + log.resultCount()
                + "}";
    }

    private static String quote(String value) {
        String text = value == null ? "" : value;
        StringBuilder out = new StringBuilder(text.length() + 2);
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }
}