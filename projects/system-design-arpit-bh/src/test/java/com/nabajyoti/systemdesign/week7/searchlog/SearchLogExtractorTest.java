package com.nabajyoti.systemdesign.week7.searchlog;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SearchLogExtractorTest {

    // A normal search keeps the request facts and the computed status, latency and result count.
    @Test
    void normalSearchKeepsRequestAndComputedFacts() {
        Instant now = Instant.parse("2026-01-02T03:04:05Z");

        SearchLog log = SearchLogExtractor.extract(
                now, "GET", "/search", "kibana",
                null, "127.0.0.1:8080",
                "Mozilla/5.0", "https://example.com", "en-US",
                200, 12L, 3);

        assertEquals(now, log.timestamp());
        assertEquals("GET", log.method());
        assertEquals("/search", log.path());
        assertEquals("kibana", log.query());
        assertEquals("127.0.0.1:8080", log.clientAddress());
        assertEquals("Mozilla/5.0", log.userAgent());
        assertEquals("https://example.com", log.referer());
        assertEquals("en-US", log.acceptLanguage());
        assertEquals(200, log.status());
        assertEquals(12L, log.latencyMillis());
        assertEquals(3, log.resultCount());
    }

    // A missing or blank q is stored as an empty query with a zero result count.
    @Test
    void blankQueryIsStoredAsEmptyStringWithZeroResults() {
        Instant now = Instant.parse("2026-01-02T03:04:05Z");

        SearchLog missing = SearchLogExtractor.extract(
                now, "GET", "/search", null,
                null, "127.0.0.1", null, null, null, 200, 1L, 0);
        SearchLog blank = SearchLogExtractor.extract(
                now, "GET", "/search", "   ",
                null, "127.0.0.1", null, null, null, 200, 1L, 0);

        assertEquals("", missing.query());
        assertEquals("", blank.query());
        assertEquals(0, missing.resultCount());
        assertEquals(0, blank.resultCount());
    }

    // The first X-Forwarded-For hop wins over the socket address.
    @Test
    void firstForwardedForHopIsTheClientAddress() {
        SearchLog log = SearchLogExtractor.extract(
                Instant.parse("2026-01-02T03:04:05Z"), "GET", "/search", "x",
                "203.0.113.9, 10.0.0.1, 10.0.0.2", "127.0.0.1:8080",
                null, null, null, 200, 1L, 0);

        assertEquals("203.0.113.9", log.clientAddress());
    }

    // Missing user agent, referer and accept-language are stored as empty strings.
    @Test
    void missingHeadersAreStoredAsEmptyStrings() {
        SearchLog log = SearchLogExtractor.extract(
                Instant.parse("2026-01-02T03:04:05Z"), "GET", "/search", "x",
                null, "127.0.0.1", null, null, null, 200, 1L, 0);

        assertEquals("", log.userAgent());
        assertEquals("", log.referer());
        assertEquals("", log.acceptLanguage());
        assertEquals("127.0.0.1", log.clientAddress());
    }
}