package com.nabajyoti.systemdesign.week7.searchlog;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

public final class SearchLogIndex {
    private final HttpClient client = HttpClient.newHttpClient();
    private final String baseUrl;
    private final String index;

    public SearchLogIndex(String baseUrl, String index) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.index = index;
    }

    public String mapping() {
        return "{\"mappings\":{\"properties\":{"
                + "\"timestamp\":{\"type\":\"date\"},"
                + "\"method\":{\"type\":\"keyword\"},"
                + "\"path\":{\"type\":\"keyword\"},"
                + "\"query\":{\"type\":\"keyword\"},"
                + "\"clientAddress\":{\"type\":\"keyword\"},"
                + "\"userAgent\":{\"type\":\"keyword\"},"
                + "\"referer\":{\"type\":\"keyword\"},"
                + "\"acceptLanguage\":{\"type\":\"keyword\"},"
                + "\"status\":{\"type\":\"integer\"},"
                + "\"latencyMillis\":{\"type\":\"long\"},"
                + "\"resultCount\":{\"type\":\"integer\"}"
                + "}}}";
    }

    public void ensureIndex() {
        URI target = URI.create(baseUrl + "/" + index);
        HttpRequest head = HttpRequest.newBuilder(target).HEAD().build();
        try {
            HttpResponse<Void> found = client.send(head, HttpResponse.BodyHandlers.discarding());
            if (found.statusCode() == 200) {
                return;
            }
            if (found.statusCode() != 404) {
                throw new IllegalStateException("unexpected HEAD status " + found.statusCode());
            }
            HttpRequest put = HttpRequest.newBuilder(target)
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(mapping()))
                    .build();
            HttpResponse<Void> created = client.send(put, HttpResponse.BodyHandlers.discarding());
            if (created.statusCode() < 200 || created.statusCode() >= 300) {
                throw new IllegalStateException(
                        "failed to create index with status " + created.statusCode());
            }
        } catch (IOException e) {
            throw new IllegalStateException("failed to reach Elasticsearch", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while creating index", e);
        }
    }
}