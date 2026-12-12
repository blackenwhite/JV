package com.nabajyoti.systemdesign.week7.searchlog;

import java.time.Instant;

public record SearchLog(
        Instant timestamp,
        String method,
        String path,
        String query,
        String clientAddress,
        String userAgent,
        String referer,
        String acceptLanguage,
        int status,
        long latencyMillis,
        int resultCount) {
}