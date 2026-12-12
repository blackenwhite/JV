package com.nabajyoti.systemdesign.week7.searchlog;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchLogIndexTest {

    // Grouped text fields are keywords, timestamp is a date, and the three counters are numbers.
    @Test
    void mappingUsesKeywordsDateAndNumbers() {
        String mapping = new SearchLogIndex("http://127.0.0.1:9200", "search-logs").mapping();

        assertTrue(mapping.contains("\"timestamp\":{\"type\":\"date\"}"));
        assertTrue(mapping.contains("\"method\":{\"type\":\"keyword\"}"));
        assertTrue(mapping.contains("\"path\":{\"type\":\"keyword\"}"));
        assertTrue(mapping.contains("\"query\":{\"type\":\"keyword\"}"));
        assertTrue(mapping.contains("\"clientAddress\":{\"type\":\"keyword\"}"));
        assertTrue(mapping.contains("\"userAgent\":{\"type\":\"keyword\"}"));
        assertTrue(mapping.contains("\"referer\":{\"type\":\"keyword\"}"));
        assertTrue(mapping.contains("\"acceptLanguage\":{\"type\":\"keyword\"}"));
        assertTrue(mapping.contains("\"status\":{\"type\":\"integer\"}"));
        assertTrue(mapping.contains("\"latencyMillis\":{\"type\":\"long\"}"));
        assertTrue(mapping.contains("\"resultCount\":{\"type\":\"integer\"}"));
    }

    // Setup creates an absent index once and leaves an existing index untouched on a second run.
    @Test
    void setupCreatesIndexOnlyWhenAbsent() throws IOException {
        AtomicBoolean exists = new AtomicBoolean(false);
        AtomicInteger puts = new AtomicInteger();
        AtomicReference<String> putBody = new AtomicReference<>();
        HttpServer store = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        store.createContext("/", exchange -> {
            if ("HEAD".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(exists.get() ? 200 : 404, -1);
            } else if ("PUT".equals(exchange.getRequestMethod())) {
                puts.incrementAndGet();
                putBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                exists.set(true);
                exchange.sendResponseHeaders(200, -1);
            } else {
                exchange.sendResponseHeaders(405, -1);
            }
            exchange.close();
        });
        store.start();
        try {
            SearchLogIndex index = new SearchLogIndex(
                    "http://127.0.0.1:" + store.getAddress().getPort(), "search-logs");

            index.ensureIndex();
            assertEquals(1, puts.get());
            assertTrue(putBody.get().contains("\"timestamp\":{\"type\":\"date\"}"));

            index.ensureIndex();
            assertEquals(1, puts.get());
        } finally {
            store.stop(0);
        }
    }
}