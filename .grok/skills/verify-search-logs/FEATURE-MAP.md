# Search logs feature map

One `GET /search?q=...` becomes one `SearchLog`, is posted to Elasticsearch, and is charted in Kibana.

## Data flow

```mermaid
flowchart LR
  request[SearchHttpServer] --> extractor[SearchLogExtractor]
  extractor --> log[SearchLog]
  log --> json[SearchLogJson]
  json --> ingestor[SearchLogIngestor]
  ingestor --> es[(Elasticsearch)]
  es --> kibana[Kibana]
```

`SearchLogCheck` starts its own `SearchHttpServer` against `search-logs-verify`, then reads documents and four aggregations back from Elasticsearch.

## Classes

All under `projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week7/searchlog/`:

| Class | Role |
| --- | --- |
| `SearchLog` | One completed search; 11 flat fields |
| `SearchLogExtractor` | Pure mapping from request strings to `SearchLog` |
| `SearchLogJson` | Flat JSON document with quote and backslash escaping |
| `SearchLogIngestor` | `POST /<index>/_doc?refresh=wait_for` |
| `SearchHttpServer` | `GET /search`, toy title match, 200 on stored log, 503 on failed store |
| `SearchLogIndex` | Mapping and idempotent `ensureIndex()` |
| `MiniJson` | Reads Elasticsearch responses in the check |
| `SearchLogCheckRules` | Pure PASS/FAIL rules for 14 invariants |
| `SearchLogCheck` | Live check and report writer |
| `SearchLogMain` | Demo server on port 8080 into `search-logs` |

## Indexes

- `search-logs` is the Kibana demo. The check never deletes it.
- `search-logs-verify` is the check's index. The check deletes and recreates it, and cleanup deletes only it.

## Artifacts

- Compose file: `projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week7/searchlog/docker-compose.yml`
- Report: `projects/system-design-arpit-bh/week7/search-logs/search-log-check-report.txt`

## Verification skill

[SKILL.md](SKILL.md) starts Compose, checks readiness, compiles, runs `SearchLogCheck`, reads the report, and deletes only `search-logs-verify`.
