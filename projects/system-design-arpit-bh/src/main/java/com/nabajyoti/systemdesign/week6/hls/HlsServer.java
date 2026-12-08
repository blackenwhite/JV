package com.nabajyoti.systemdesign.week6.hls;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

public final class HlsServer implements AutoCloseable {
    private final Path mediaDirectory;
    private final int port;
    private HttpServer server;

    public HlsServer(Path mediaDirectory, int port) {
        this.mediaDirectory = Objects.requireNonNull(mediaDirectory, "mediaDirectory")
                .toAbsolutePath()
                .normalize();

        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 0 and 65535");
        }

        this.port = port;
    }

    public int start() throws IOException {
        if (server != null) {
            throw new IllegalStateException("Server has already started");
        }
        if (!Files.isDirectory(mediaDirectory)) {
            throw new IllegalArgumentException("Media directory does not exist: " + mediaDirectory);
        }

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", this::handleRequest);
        server.start();

        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        try {
            exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");

            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                exchange.sendResponseHeaders(405, -1);
                return;
            }

            String requestPath = exchange.getRequestURI().getPath();
            Path mediaRoot = mediaDirectory.toRealPath();
            Path requestedFile = mediaRoot.resolve(requestPath.substring(1)).normalize();

            if (!requestedFile.startsWith(mediaRoot) || !Files.isRegularFile(requestedFile)) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }

            Path realFile = requestedFile.toRealPath();
            if (!realFile.startsWith(mediaRoot)) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }

            exchange.getResponseHeaders().set("Content-Type", contentType(realFile));
            exchange.sendResponseHeaders(200, Files.size(realFile));

            try (OutputStream responseBody = exchange.getResponseBody()) {
                Files.copy(realFile, responseBody);
            }
        } finally {
            exchange.close();
        }
    }

    private String contentType(Path file) {
        String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);

        if (fileName.endsWith(".m3u8")) {
            return "application/vnd.apple.mpegurl";
        }
        if (fileName.endsWith(".ts")) {
            return "video/mp2t";
        }

        return "application/octet-stream";
    }
}
