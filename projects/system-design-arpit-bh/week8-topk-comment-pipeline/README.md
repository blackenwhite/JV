# week8 - Top-K comment pipeline (Kafka + Flink + Redis)

**Goal**: learn how Kafka, Flink, and Redis behave together. Comment events on posts are counted in Flink. Flink ranks the last 5 minutes and the last hour, then writes those two boards to Redis. The query API only reads the boards. Nothing here is graded. The point is to watch event time, watermarks, state, and data structures, and to break them on purpose.

## Architecture

```
event generator (Python)
        |  JSON comment events
        v
Kafka topic "events"        (3 partitions, key = post_id, 1 day retention)
        |
        v
Flink job (Java, event time)
  dedup by comment_id
  keyBy(post_id) -> 10-second buckets -> running 5-minute and 1-hour sums
        |  each task ranks its local top 10 for each window
        |  one merger builds the global top 10 for each window
        |  late comments -> Kafka topic "late-comments"
        v
Redis
  SET top:5m   {window_end, rows: [{post_id, count}, ...]}
  SET top:1h   {window_end, rows: [{post_id, count}, ...]}
        |
        v
Query API (FastAPI)
  GET /top?window=5m|1h   ->  {window_end, rows: [{post_id, count}, ...]}
```

## Design decisions

- **Event time.** Windows use `created_at`. The watermark strategy is Flink's bounded out-of-orderness of 5 seconds. Allowed lateness is 5 seconds after a 10-second bucket ends. A comment that arrives after that is a late comment. It goes to `late-comments` and does not change a count. See the glossary for the names of these terms.
- **Windows and ranking live in Flink.** See [ADR 0001](docs/adr/0001-windows-and-top-k-in-flink.md). Flink keeps 10-second buckets, running 5-minute and 1-hour sums, and the top 10 for each window. Redis stores the finished boards. The API reads them.
- **Dedup by `comment_id`.** See [ADR 0004](docs/adr/0004-dedup-by-comment-id.md). The same comment counts once. Flink keeps seen `comment_id` values for 1 hour plus 5 seconds.
- **At-least-once delivery, overwrite writes.** See [ADR 0002](docs/adr/0002-at-least-once-idempotent-sink.md). Checkpointing is on. The sink replaces `top:5m` and `top:1h`. It does not increment.
- **Two source configs.** See [ADR 0003](docs/adr/0003-live-and-check-use-two-source-configs.md). The live job is unbounded and uses 30-second idleness. The check is bounded to recorded end offsets, stays in streaming mode, and leaves idleness off.
- **Kafka.** The producer keys each event by `post_id`, so one post stays on one partition. Flink also keys by `post_id`. Each post's full count lives on one task, so a local top 10 plus a merge is the exact global top 10.
- **Closed 10-second buckets only.** The 5-minute window is the last 30 closed buckets. The hour is the last 360 closed buckets. An empty bucket still holds its place and adds zero. While comments are still arriving, the open bucket stays out. The boards are about 15 seconds behind the newest events, plus processing time.

## Redis

Flink writes two keys.

- `top:5m` holds the current 5-minute board.
- `top:1h` holds the current hour board.

Each value is one JSON document:

```json
{
  "window_end": "2026-12-21T10:32:10.000Z",
  "rows": [
    {"post_id": "p-000002", "count": 5},
    {"post_id": "p-000001", "count": 5}
  ]
}
```

`window_end` is the end of the newest closed 10-second bucket in that window. `rows` has at most 10 posts, already ranked. Higher count comes first. The same count puts the smaller post id first. If fewer than 10 posts have a count, `rows` is the shorter list.

One `SET` replaces the whole document. A replay writes the same document again.

If a key is missing, the API returns `{"window_end": null, "rows": []}`.

The API does not add buckets and does not rank. `k` is fixed at 10, because Redis stores only the top 10.

## Event schema

```json
{
  "event_id": "uuid",
  "comment_id": "uuid",
  "post_id": "p-000123",
  "user_id": "u-0042",
  "created_at": "2026-12-21T10:31:05.123Z",
  "text_len": 87
}
```

`text_len` is ignored. Ranking uses the count of unique comments. A second event with the same `comment_id` does not count again. Post ids are zero-padded, so string order matches numeric order.

The live generator runs at about 50 comments a second, with a Zipf post distribution. It emits some events out of order within 5 seconds, some in the 5 seconds after a 10-second bucket closes, and some after allowed lateness, so a bucket can close, update, and set a late comment aside. The check uses a scenario file. The scenario places those cases in a known order.

## Planned layout

```
week8-topk-comment-pipeline/
├── docker-compose.yml      # Kafka, kafka-ui, Flink JM/TM, Redis, generator, API
├── Makefile                # up, down, logs, reset, check
├── generator/              # Python event generator
├── flink-job/              # Java DataStream job (Gradle)
├── api/                    # FastAPI query service
├── scenarios/              # deterministic replay scenario files
├── check/                  # acceptance script and independent oracle
├── docs/adr/
├── GLOSSARY.md
└── README.md
```

Everything runs in one compose file. Source is bind-mounted. Images rebuild only when dependencies change. Versions are pinned in the compose file.

The files under `topk/` and `tests/` still follow the old minute-bucket design. They are leftover teaching code. They are not the pipeline.

## How to run

```
make up
docker compose exec redis redis-cli
redis-cli GET top:5m
redis-cli GET top:1h
curl 'http://localhost:8000/top?window=5m'
curl 'http://localhost:8000/top?window=1h'
```

`make up` starts the live config. Flink UI is on `:8081`. kafka-ui is on `:8080`.

`make reset` wipes local Kafka, local Redis, and local Flink checkpoints. Replaying the scenario builds them again.

## How to check

`make check` fails when the pipeline is wrong and passes when it is right.

The old check rules are withdrawn. The new scenario files and acceptance script are not written yet. After they exist, freeze them before implementation. Any later change needs the owner's OK.

The new check does this:

1. Publish the scenario to `events`, keyed by `post_id`. Record each partition's end offset.
2. Start the Java job in streaming mode, bounded to those offsets, with no idleness. Wait until the job finishes the input.
3. Compute the oracle from the scenario file, not from the job. Drop a repeated `comment_id`. Place each kept comment in its 10-second UTC bucket. The 5-minute list covers the last 30 closed buckets. The hour list covers the last 360 closed buckets. A missing bucket adds zero. Higher count comes first. The same count puts the smaller post id first. Keep at most 10 posts.
4. Assert that `GET /top` for both windows matches those lists, post id and count, in order, and that `window_end` matches the newest closed bucket.
5. The scenario contains one comment after a bucket's end and before the extra 5 seconds. That comment is inside the count. It contains one comment after those 5 seconds. That comment is absent from the count and present on `late-comments`.
6. The sink writes the board, then fails once before that progress is checkpointed. Flink runs those events again. The board ends equal to the oracle. A doubled count fails.

These results look fine and are still wrong, and the check rejects them:

- The update-band comment is dropped. The ranking looks normal and is short.
- A repeated comment is counted twice.
- The empty bucket is skipped, so an older bucket slides into the window.
- The sink adds on the second write. A clean restart would hide that. This replay does not.

Before the work is called done, a later session runs `make check` against the final diff. A failure means the API, the late topic, or the replayed board disagrees with those files.

## Out of scope

- Exactly-once delivery into Redis. Discussed in ADR 0002, not built.
- Query-layer windows and API-side ranking.
- A stored minute pile in Redis.
- Counting a repeated `comment_id` twice.
- Likes, sums, and ranking by anything other than count.
- A variable `k` on the API.
- Auth, HA, multi-node, persistence beyond the two board keys, and monitoring beyond the UIs.
- Comment content analysis.

## Learning log

| Date | Found out | Evidence |
|------|-----------|----------|
| 22 Dec 2026 | Query-layer minute buckets were replaced. Flink now owns 10-second buckets, unique-comment counts, and the top 10 boards. | README, GLOSSARY, ADR 0001 to ADR 0004 |
