package com.nabajyoti.systemdesign.week7.searchlog;

public final class SearchLogMain {
    private SearchLogMain() {
    }

    public static void main(String[] args) throws Exception {
        SearchLogIngestor ingestor =
                new SearchLogIngestor("http://127.0.0.1:9200", "search-logs");
        SearchHttpServer server = new SearchHttpServer(ingestor, 8080);
        server.start();
        System.out.println("Search service on http://127.0.0.1:8080/search?q=kibana");
    }
}
