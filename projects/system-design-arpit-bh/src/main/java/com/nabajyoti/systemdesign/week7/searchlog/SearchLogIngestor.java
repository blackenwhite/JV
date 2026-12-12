package com.nabajyoti.systemdesign.week7.searchlog;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URI;

public class SearchLogIngestor {
    private final HttpClient client = HttpClient.newHttpClient();
    private final String baseUrl;
    private final String index;

    public SearchLogIngestor(String baseUrl, String index) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.index = index;
    }

    public void ingest(SearchLog log) {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + "/" + index + "/_doc?refresh=wait_for")).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(SearchLogJson.toDocument(log))).build();
        try {
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                throw new IllegalStateException("Elasticsearch rejected the document with status " + status);
            }
        } catch (IOException e) {
            throw new IllegalStateException("failed to reach Elasticsearch", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while posting to Elasticsearch", e);
        }
    }
}
