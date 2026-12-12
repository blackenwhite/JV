package com.nabajyoti.systemdesign.week7.searchlog;

import java.time.Instant;

public final class SearchLogExtractor {
    private SearchLogExtractor() {
    }

    public static SearchLog extract(
            Instant timestamp,
            String method,
            String path,
            String query,
            String xForwardedFor,
            String socketAddress,
            String userAgent,
            String referer,
            String acceptLanguage,
            int status,
            long latencyMillis,
            int resultCount) {
        return new SearchLog(
                timestamp,
                emptyWhenNull(method),
                emptyWhenNull(path),
                normalizedQuery(query),
                clientAddress(xForwardedFor, socketAddress),
                emptyWhenNull(userAgent),
                emptyWhenNull(referer),
                emptyWhenNull(acceptLanguage),
                status,
                latencyMillis,
                resultCount
        );
    }

    private static String emptyWhenNull(String value) {
        return value == null ? "" : value;
    }

    private static String normalizedQuery(String query) {
        return query == null || query.isBlank() ? "" : query;
    }

    private static String clientAddress(String xForwardedFor, String socketAddress) {
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            int comma = xForwardedFor.indexOf(',');
            String firstHop = comma < 0 ? xForwardedFor : xForwardedFor.substring(0, comma);
            return firstHop.strip();
        }
        return emptyWhenNull(socketAddress);
    }
}