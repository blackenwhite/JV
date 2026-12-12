package com.nabajyoti.systemdesign.week7.searchlog;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

public final class SearchHttpServer {
    private static final List<String> TITLES = List.of(
            "Kibana basics",
            "Kubernetes in production",
            "Search logs with Elasticsearch",
            "Java HTTP server",
            "Bloom filter notes");

    private final SearchLogIngestor ingestor;
    private final HttpServer server;

    public SearchHttpServer(SearchLogIngestor ingestor, int port) throws IOException {
        this.ingestor = ingestor;
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        this.server.createContext("/search", this::handleSearch);
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handleSearch(HttpExchange exchange) throws IOException {
        int status = handle(exchange);
        exchange.sendResponseHeaders(status, -1);
        exchange.close();
    }

    private int handle(HttpExchange exchange) {
        if (!"GET".equals(exchange.getRequestMethod())) {
            return 405;
        }
        String query = queryParameter(exchange.getRequestURI().getRawQuery());
        long started = System.nanoTime();
        int resultCount = countMatches(query);
        long latencyMillis = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);

        SearchLog log = SearchLogExtractor.extract(
                Instant.now(),
                exchange.getRequestMethod(),
                exchange.getRequestURI().getPath(),
                query,
                exchange.getRequestHeaders().getFirst("X-Forwarded-For"),
                exchange.getRemoteAddress().getAddress().getHostAddress(),
                exchange.getRequestHeaders().getFirst("User-Agent"),
                exchange.getRequestHeaders().getFirst("Referer"),
                exchange.getRequestHeaders().getFirst("Accept-Language"),
                200,
                latencyMillis,
                resultCount);
        try {
            ingestor.ingest(log);
            return 200;
        } catch (IllegalStateException e) {
            return 503;
        }
    }

    private static int countMatches(String query) {
        if (query == null || query.isBlank()) {
            return 0;
        }
        String needle = query.toLowerCase(Locale.ROOT);
        return (int) TITLES.stream()
                .filter(title -> title.toLowerCase(Locale.ROOT).contains(needle))
                .count();
    }

    private static String queryParameter(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return "";
        }
        for (String pair : rawQuery.split("&")) {
            int equals = pair.indexOf('=');
            if (equals >= 0 && "q".equals(pair.substring(0, equals))) {
                return URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8);
            }
        }
        return "";
    }
}
