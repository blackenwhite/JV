package com.nabajyoti.systemdesign.week7.searchlog;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class SearchLogCheck {
    private static final String ES = "http://127.0.0.1:9200";
    private static final String VERIFY = "search-logs-verify";
    private static final String DEMO = "search-logs";
    private static final int BURST = 50;
    private static final String QUOTED_QUERY = "\"hi\"\\now";
    private static final Path REPORT = Path.of(
            "/Users/nabajyotimajumdar/F/JV/projects/system-design-arpit-bh/"
                    + "week7/search-logs/search-log-check-report.txt");

    private final HttpClient client = HttpClient.newHttpClient();

    public static void main(String[] args) throws Exception {
        new SearchLogCheck().run();
    }

    private void run() throws Exception {
        request("DELETE", ES + "/" + VERIFY, null);
        SearchLogIndex index = new SearchLogIndex(ES, VERIFY);
        index.ensureIndex();
        index.ensureIndex();
        boolean setupTwice = true;
        boolean mappingFirst = mappingHasExpectedTypes() && count() == 0;

        SearchHttpServer app = new SearchHttpServer(new SearchLogIngestor(ES, VERIFY), 0);
        app.start();
        int accepted;
        int burstAccepted;
        int failedStatus;
        long countBeforeFailed;
        long countAfterFailed;
        long countBeforeBurst;
        long countAfterBurst;
        try {
            String base = "http://127.0.0.1:" + app.port() + "/search";
            accepted = ok(get(base + "?q=kibana",
                    "X-Forwarded-For", "198.51.100.7, 10.0.0.1",
                    "User-Agent", "test-agent",
                    "Referer", "https://ref.example",
                    "Accept-Language", "en-GB"));
            accepted += ok(get(base, "User-Agent", ""));
            accepted += ok(get(base + "?q=%22hi%22%5Cnow"));
            accepted += ok(get(base + "?q=twice"));
            accepted += ok(get(base + "?q=twice"));

            countBeforeFailed = count();
            SearchHttpServer badApp = new SearchHttpServer(
                    new SearchLogIngestor("http://127.0.0.1:9201", VERIFY), 0);
            badApp.start();
            try {
                failedStatus = get("http://127.0.0.1:" + badApp.port() + "/search?q=fail");
            } finally {
                badApp.stop();
            }
            countAfterFailed = count();

            countBeforeBurst = count();
            burstAccepted = 0;
            for (int i = 0; i < BURST; i++) {
                burstAccepted += ok(get(base + "?q=burst"));
            }
            countAfterBurst = count();
        } finally {
            app.stop();
        }

        long finalCount = count();
        List<Map<String, Object>> docs = docs();
        Map<String, Object> normal = find(docs, "query", "kibana");
        Map<String, Object> blank = find(docs, "query", "");
        Map<String, Object> quoted = find(docs, "query", QUOTED_QUERY);
        int twiceCount = findAll(docs, "query", "twice").size();

        boolean blankQuery = blank != null && MiniJson.number(blank.get("resultCount")) == 0;
        boolean sameFacts = normal != null
                && "198.51.100.7".equals(MiniJson.string(normal.get("clientAddress")))
                && "test-agent".equals(MiniJson.string(normal.get("userAgent")))
                && "https://ref.example".equals(MiniJson.string(normal.get("referer")))
                && "en-GB".equals(MiniJson.string(normal.get("acceptLanguage")))
                && MiniJson.number(normal.get("status")) == 200
                && MiniJson.number(normal.get("resultCount")) == 1;
        boolean clientAddressRule = normal != null
                && "198.51.100.7".equals(MiniJson.string(normal.get("clientAddress")))
                && blank != null && "127.0.0.1".equals(MiniJson.string(blank.get("clientAddress")));
        boolean emptyHeaders = blank != null
                && "".equals(MiniJson.string(blank.get("userAgent")))
                && "".equals(MiniJson.string(blank.get("referer")))
                && "".equals(MiniJson.string(blank.get("acceptLanguage")));
        boolean statusAndLatency = docs.stream().allMatch(doc ->
                MiniJson.number(doc.get("status")) == 200
                        && MiniJson.number(doc.get("latencyMillis")) >= 0);

        SearchLogCheckRules.CheckFacts facts = new SearchLogCheckRules.CheckFacts(
                finalCount == accepted + burstAccepted,
                sameFacts,
                blankQuery,
                quoted != null,
                clientAddressRule,
                emptyHeaders,
                statusAndLatency,
                failedStatus == 503 && countAfterFailed == countBeforeFailed,
                twiceCount,
                mappingFirst,
                setupTwice,
                BURST,
                (int) (countAfterBurst - countBeforeBurst),
                head(ES + "/" + DEMO) == 200,
                aggregationCount());

        List<SearchLogCheckRules.Result> results = SearchLogCheckRules.evaluate(facts);
        StringBuilder report = new StringBuilder("SearchLogCheck report\n");
        for (SearchLogCheckRules.Result result : results) {
            report.append(result.passed() ? "PASS " : "FAIL ")
                    .append(result.number()).append(" ")
                    .append(result.name()).append("\n");
        }
        report.append(results.stream().allMatch(SearchLogCheckRules.Result::passed)
                ? "OVERALL PASS\n" : "OVERALL FAIL\n");
        System.out.print(report);
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, report.toString());
    }

    private int ok(int status) {
        return status == 200 ? 1 : 0;
    }

    private int get(String url, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).GET();
        for (int i = 0; i < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private int head(String url) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url)).HEAD().build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private String request(String method, String url, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url));
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString()).body();
    }

    private long count() throws Exception {
        String json = request("GET", ES + "/" + VERIFY + "/_count", null);
        return MiniJson.number(MiniJson.object(MiniJson.parse(json)).get("count"));
    }

    private List<Map<String, Object>> docs() throws Exception {
        String json = request("GET", ES + "/" + VERIFY + "/_search?size=100", null);
        Map<String, Object> root = MiniJson.object(MiniJson.parse(json));
        List<Object> hits = MiniJson.array(MiniJson.object(root.get("hits")).get("hits"));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object hit : hits) {
            out.add(MiniJson.object(MiniJson.object(hit).get("_source")));
        }
        return out;
    }

    private static Map<String, Object> find(List<Map<String, Object>> docs, String field, String value) {
        for (Map<String, Object> doc : docs) {
            if (value.equals(MiniJson.string(doc.get(field)))) {
                return doc;
            }
        }
        return null;
    }

    private static List<Map<String, Object>> findAll(
            List<Map<String, Object>> docs, String field, String value) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> doc : docs) {
            if (value.equals(MiniJson.string(doc.get(field)))) {
                out.add(doc);
            }
        }
        return out;
    }

    private boolean mappingHasExpectedTypes() throws Exception {
        String json = request("GET", ES + "/" + VERIFY + "/_mapping", null);
        Map<String, Object> root = MiniJson.object(MiniJson.parse(json));
        Map<String, Object> props = MiniJson.object(
                MiniJson.object(MiniJson.object(root.get(VERIFY)).get("mappings")).get("properties"));
        return "date".equals(type(props, "timestamp"))
                && "keyword".equals(type(props, "query"))
                && "keyword".equals(type(props, "userAgent"))
                && "integer".equals(type(props, "status"))
                && "long".equals(type(props, "latencyMillis"))
                && "integer".equals(type(props, "resultCount"));
    }

    private static String type(Map<String, Object> props, String field) {
        return MiniJson.string(MiniJson.object(props.get(field)).get("type"));
    }

    private int aggregationCount() throws Exception {
        String aggBody = "{\"size\":0,\"aggs\":{"
                + "\"over_time\":{\"date_histogram\":{\"field\":\"timestamp\",\"fixed_interval\":\"1m\"}},"
                + "\"top_queries\":{\"terms\":{\"field\":\"query\",\"size\":10}},"
                + "\"status_split\":{\"terms\":{\"field\":\"status\",\"size\":10}},"
                + "\"latency\":{\"stats\":{\"field\":\"latencyMillis\"}}"
                + "}}";
        String json = request("POST", ES + "/" + VERIFY + "/_search", aggBody);
        Map<String, Object> root = MiniJson.object(MiniJson.parse(json));
        Object aggregations = root.get("aggregations");
        if (!(aggregations instanceof Map<?, ?>)) {
            throw new IllegalStateException("aggregation query failed: " + json);
        }
        return MiniJson.object(aggregations).size();
    }
}
