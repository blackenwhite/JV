package com.nabajyoti.systemdesign.week7.searchlog;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SearchLogJsonTest {

    // One flat JSON object carries every SearchLog field with the right JSON types.
    @Test
    void documentIsFlatAndCarriesEveryField() {
        SearchLog log = new SearchLog(
                Instant.parse("2026-01-02T03:04:05Z"),
                "GET", "/search", "kibana",
                "203.0.113.9", "Mozilla/5.0", "https://example.com", "en-US",
                200, 12L, 3);

        assertEquals(
                "{\"timestamp\":\"2026-01-02T03:04:05Z\",\"method\":\"GET\",\"path\":\"/search\","
                        + "\"query\":\"kibana\",\"clientAddress\":\"203.0.113.9\","
                        + "\"userAgent\":\"Mozilla/5.0\",\"referer\":\"https://example.com\","
                        + "\"acceptLanguage\":\"en-US\",\"status\":200,\"latencyMillis\":12,"
                        + "\"resultCount\":3}",
                SearchLogJson.toDocument(log));
    }

    // A quote and a backslash in the query are escaped and survive as the same text.
    @Test
    void quoteAndBackslashInQueryAreEscapedAndPreserved() {
        SearchLog log = new SearchLog(
                Instant.parse("2026-01-02T03:04:05Z"),
                "GET", "/search", "say \"hi\" \\ now",
                "1.2.3.4", "", "", "",
                200, 0L, 0);

        assertEquals(
                "{\"timestamp\":\"2026-01-02T03:04:05Z\",\"method\":\"GET\",\"path\":\"/search\","
                        + "\"query\":\"say \\\"hi\\\" \\\\ now\",\"clientAddress\":\"1.2.3.4\","
                        + "\"userAgent\":\"\",\"referer\":\"\",\"acceptLanguage\":\"\","
                        + "\"status\":200,\"latencyMillis\":0,\"resultCount\":0}",
                SearchLogJson.toDocument(log));
    }
}