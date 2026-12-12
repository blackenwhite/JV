package com.nabajyoti.systemdesign.week7.searchlog;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchHttpServerTest {

    private static HttpServer standInStore(AtomicReference<String> body, int status) throws IOException {
        HttpServer store = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        store.createContext("/", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        store.start();
        return store;
    }

    private static SearchLogIngestor ingestorFor(HttpServer store) {
        return new SearchLogIngestor(
                "http://127.0.0.1:" + store.getAddress().getPort(), "search-logs");
    }

    private static String field(String json, String key) {
        Matcher matcher = Pattern.compile("\"" + key + "\":(\"[^\"]*\"|[0-9]+)").matcher(json);
        assertTrue(matcher.find(), "missing field " + key);
        String value = matcher.group(1);
        return value.startsWith("\"") ? value.substring(1, value.length() - 1) : value;
    }

    // A GET with a query stores one log with the request facts and returns 200.
    @Test
    void successfulSearchStoresOneLogAndReturns200() throws IOException, InterruptedException {
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer store = standInStore(body, 201);
        SearchHttpServer app = new SearchHttpServer(ingestorFor(store), 0);
        app.start();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://127.0.0.1:" + app.port() + "/search?q=kibana"))
                    .header("X-Forwarded-For", "198.51.100.7, 10.0.0.1")
                    .header("User-Agent", "test-agent")
                    .header("Referer", "https://ref.example")
                    .header("Accept-Language", "en-GB")
                    .GET()
                    .build();

            assertEquals(200, HttpClient.newHttpClient()
                    .send(request, BodyHandlers.discarding()).statusCode());

            String doc = body.get();
            assertEquals("/search", field(doc, "path"));
            assertEquals("kibana", field(doc, "query"));
            assertEquals("198.51.100.7", field(doc, "clientAddress"));
            assertEquals("test-agent", field(doc, "userAgent"));
            assertEquals("https://ref.example", field(doc, "referer"));
            assertEquals("en-GB", field(doc, "acceptLanguage"));
            assertEquals("200", field(doc, "status"));
            assertEquals("1", field(doc, "resultCount"));
            assertTrue(Long.parseLong(field(doc, "latencyMillis")) >= 0L);
        } finally {
            app.stop();
            store.stop(0);
        }
    }

    // A blank query is stored as empty with zero results, and missing headers stay empty fields.
    @Test
    void blankQueryAndMissingHeadersAreStoredAsEmpty() throws IOException, InterruptedException {
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer store = standInStore(body, 201);
        SearchHttpServer app = new SearchHttpServer(ingestorFor(store), 0);
        app.start();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://127.0.0.1:" + app.port() + "/search"))
                    .header("User-Agent", "")
                    .GET()
                    .build();

            assertEquals(200, HttpClient.newHttpClient()
                    .send(request, BodyHandlers.discarding()).statusCode());

            String doc = body.get();
            assertEquals("", field(doc, "query"));
            assertEquals("0", field(doc, "resultCount"));
            assertEquals("127.0.0.1", field(doc, "clientAddress"));
            assertEquals("", field(doc, "userAgent"));
            assertEquals("", field(doc, "referer"));
            assertEquals("", field(doc, "acceptLanguage"));
        } finally {
            app.stop();
            store.stop(0);
        }
    }

    // When the store rejects the document the search returns 503.
    @Test
    void rejectedStoreReturns503() throws IOException, InterruptedException {
        HttpServer store = standInStore(new AtomicReference<>(), 503);
        SearchHttpServer app = new SearchHttpServer(ingestorFor(store), 0);
        app.start();
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://127.0.0.1:" + app.port() + "/search?q=kibana"))
                    .GET()
                    .build();

            assertEquals(503, HttpClient.newHttpClient()
                    .send(request, BodyHandlers.discarding()).statusCode());
        } finally {
            app.stop();
            store.stop(0);
        }
    }
}
