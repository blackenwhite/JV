---
name: verify-search-logs
description: "Verify the Week 7 search-log prototype: start Elasticsearch and Kibana with Compose, wait for readiness, run SearchLogCheck, read the 14-invariant report, and delete only search-logs-verify. Use when asked to verify search logs, rerun the Kibana check, refresh the report, or clean the verify index."
---

# Verify search logs

The check drives real Elasticsearch and writes a report. The report is the proof; a compiling class is not.

Repo root: `/Users/nabajyotimajumdar/F/JV`. Compose file: `projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week7/searchlog/docker-compose.yml`. Report: `projects/system-design-arpit-bh/week7/search-logs/search-log-check-report.txt`.

## 1. Start Compose

Start Docker Desktop, then:

```sh
cd /Users/nabajyotimajumdar/F/JV/projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week7/searchlog
docker compose up -d
```

Done when `docker compose ps` shows both containers running.

## 2. Confirm readiness

```sh
curl -fs 'http://127.0.0.1:9200/_cluster/health?pretty'
curl -s -o /dev/null -w '%{http_code}\n' 'http://127.0.0.1:5601/api/status'
```

Done when cluster health answers and Kibana returns `200`.

## 3. Compile

```sh
cd /Users/nabajyotimajumdar/F/JV
./gradlew :system-design-arpit-bh:classes
```

Done when Gradle reports `BUILD SUCCESSFUL`.

## 4. Run the check

```sh
java -cp projects/system-design-arpit-bh/build/classes/java/main com.nabajyoti.systemdesign.week7.searchlog.SearchLogCheck
```

`SearchLogCheck` deletes and recreates `search-logs-verify`, starts its own HTTP server on an ephemeral port, sends the edge cases and a burst of 50 searches, and exits. It does not need `SearchLogMain` running.

Done when the command exits without an exception.

## 5. Read the report

```sh
cat /Users/nabajyotimajumdar/F/JV/projects/system-design-arpit-bh/week7/search-logs/search-log-check-report.txt
```

Done when all 14 numbered lines read `PASS` and the last line reads `OVERALL PASS`. Report any `FAIL` line verbatim; do not describe the check as passing if one is present.

## 6. Clean the verify index only

```sh
curl -X DELETE 'http://127.0.0.1:9200/search-logs-verify'
```

Done when Elasticsearch returns `{"acknowledged":true}`. Never delete `search-logs`; it holds the Kibana demo data.

## Optional demo server

```sh
java -cp projects/system-design-arpit-bh/build/classes/java/main com.nabajyoti.systemdesign.week7.searchlog.SearchLogMain
```

It serves `search-logs` on port 8080 until you press `Ctrl+C`.

See [FEATURE-MAP.md](FEATURE-MAP.md) for the class layout and data flow.
