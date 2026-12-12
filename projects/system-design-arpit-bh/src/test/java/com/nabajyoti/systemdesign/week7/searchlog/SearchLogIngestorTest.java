package com.nabajyoti.systemdesign.week7.searchlog;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SearchLogIngestorTest {

    private record CapturedRequest(String method, String target, String contentType, String body) {
    }

    private static SearchLog sampleLog() {
        return new SearchLog(
                Instant.parse("2026-01-02T03:04:05Z"),
                "GET", "/search", "kibana",
                "203.0.113.9", "Mozilla/5.0", "https://example.com", "en-US",
                200, 12L, 3);
    }

    // A successful post sends the flat document to the _doc path with refresh=wait_for and a JSON content type.
    @Test
    void postSendsDocumentToDocPathWithJsonContentType() throws IOException {
        AtomicReference<CapturedRequest> captured = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            captured.set(new CapturedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            exchange.sendResponseHeaders(201, -1);
            exchange.close();
        });
        server.start();
        try {
            SearchLogIngestor ingestor = new SearchLogIngestor(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "search-logs");

            ingestor.ingest(sampleLog());

            String expectedBody =
                    "{\"timestamp\":\"2026-01-02T03:04:05Z\",\"method\":\"GET\",\"path\":\"/search\","
                            + "\"query\":\"kibana\",\"clientAddress\":\"203.0.113.9\","
                            + "\"userAgent\":\"Mozilla/5.0\",\"referer\":\"https://example.com\","
                            + "\"acceptLanguage\":\"en-US\",\"status\":200,\"latencyMillis\":12,"
                            + "\"resultCount\":3}";
            CapturedRequest request = captured.get();
            assertEquals("POST", request.method());
            assertEquals("/search-logs/_doc?refresh=wait_for", request.target());
            assertEquals("application/json", request.contentType());
            assertEquals(expectedBody, request.body());
        } finally {
            server.stop(0);
        }
    }

    // A non-success response from the store fails the call.
    @Test
    void nonSuccessStatusFailsTheCall() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
        try {
            SearchLogIngestor ingestor = new SearchLogIngestor(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "search-logs");

            assertThrows(IllegalStateException.class, () -> ingestor.ingest(sampleLog()));
        } finally {
            server.stop(0);
        }
    }
}
