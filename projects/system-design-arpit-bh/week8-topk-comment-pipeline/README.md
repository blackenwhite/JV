# week8 - Top-K comment pipeline (Kafka + Flink + Redis)

**Goal**: learn how Kafka, Flink, and Redis behave together. Comment events on posts are counted per minute in Flink. A query API ranks posts over the last 5 minutes and the last hour. Nothing here is graded. The point is to watch event time, watermarks, state, and data structures, and to break them on purpose.

## Architecture

```
event generator (Python)
        |  JSON comment events
        v
Kafka topic "events"        (3 partitions, no key, 1 day retention)
        |
        v
Flink job (Java, event time)
  keyBy(post_id) -> 1-min tumbling window -> count
        |  first emission when the watermark passes the minute end
        |  a later emission if an event arrives during allowed lateness
        |  late comments -> Kafka topic "late-comments"
        v
Redis
  ZADD top:{yyyyMMddHHmm}  post_id -> count     (expires at minute start + 2h)
  SET  closed-through      M                    (UTC minute, yyyyMMddHHmm)
        |
        v
Query API (FastAPI)
  GET /top?k=10&window=5m|1h   ->  [{post_id, count}]
```

## Design decisions

- **Event time.** Windows use `created_at`. The watermark strategy is Flink's bounded out-of-orderness of 5 seconds. Allowed lateness is 5 seconds after the minute ends. A comment that arrives after that is a late comment. It goes to `late-comments` and does not change a count. See the glossary for the names of these terms.
- **Windows live in the query layer.** See [ADR 0001](docs/adr/0001-windows-in-query-layer.md). Flink writes closed minute buckets. The API merges 5 or 60 of them and ranks. There is one aggregator.
- **At-least-once delivery, absolute writes.** See [ADR 0002](docs/adr/0002-at-least-once-idempotent-sink.md). Checkpointing is on. The sink writes the count with `ZADD`. It does not increment.
- **Two source configs.** See [ADR 0003](docs/adr/0003-live-and-check-use-two-source-configs.md). The live job is unbounded and uses 30-second idleness. The check is bounded to recorded end offsets, stays in streaming mode, and leaves idleness off.
- **Kafka.** The live producer sends unkeyed events to 3 partitions, so `keyBy(post_id)` is a real regroup. A later run keyed by `post_id` is a separate experiment.
- **Closed minutes only.** The API reads `M` from `closed-through`. The short window is `M-4` through `M`. The hour is `M-59` through `M`. A missing minute adds zero. While comments are still arriving, the open minute stays out. The API numbers are up to about one minute behind the newest events.

## Redis

Each closed minute is one sorted set. The key is the UTC minute start, `top:yyyyMMddHHmm`. An event at `10:32:00.000` belongs to `10:32`. An event at `10:31:59.999` belongs to `10:31`. The member is the post id. The score is the absolute count. A replay writes that same score again.

The key expires at that minute's start plus 2 hours. A later write leaves that expiry in place.

The API unions the minute keys for one query and sorts the result itself. Higher count comes first. The same count puts the smaller post id first. A 5-minute query and an hour query can run at the same time. Each query unions its own keys.

If `closed-through` is missing, the API returns `[]`. If fewer than `k` posts have a count, the API returns the shorter list.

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

`text_len` is ignored. Ranking uses the count of events. A second event with the same `comment_id` counts again. Post ids are zero-padded, so string order matches numeric order.

The live generator runs at about 50 comments a second, with a Zipf post distribution. It emits some events out of order within 5 seconds, some in the 5 seconds after a minute closes, and some after allowed lateness, so a window can fire, update, and set a late comment aside. The check uses a scenario file. The scenario places those cases in a known order.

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

## How to run

```
make up
docker compose exec redis redis-cli
redis-cli GET closed-through
redis-cli --scan --pattern 'top:*'
curl 'http://localhost:8000/top?k=10&window=5m'
curl 'http://localhost:8000/top?k=10&window=1h'
```

`make up` starts the live config. Flink UI is on `:8081`. kafka-ui is on `:8080`.

`make reset` wipes local Kafka, local Redis, and local Flink checkpoints. Replaying the scenario builds them again.

## How to check

`make check` fails when the pipeline is wrong and passes when it is right.

1. Publish the scenario to one partition of `events`. Leave the other two partitions empty. Record each partition's end offset.
2. Start the Java job in streaming mode, bounded to those offsets, with no idleness. Wait until the job finishes the input.
3. Compute the oracle from the scenario file, not from the job. `M` is the minute of the newest event. The 5-minute list covers `M-4` through `M`. The hour list covers `M-59` through `M`. A missing minute adds zero. An event at `10:32:00.000` belongs to `10:32`. The same comment delivered twice counts as 2. Higher count comes first. The same count puts the smaller post id first.
4. Assert that `GET /top` for both windows matches those lists, post id and count, in order.
5. The scenario contains one comment after the watermark has passed its minute's end and before the extra 5 seconds. That comment is inside the count. It contains one comment after those 5 seconds. That comment is absent from the count and present on `late-comments`.
6. The sink writes the absolute score, then fails once before that progress is checkpointed. Flink runs those events again. The score ends equal to the oracle count. Twice that count fails.

These results look fine and are still wrong, and the check rejects them:

- The update-band comment is dropped. The ranking looks normal and is short.
- A repeated comment is counted once.
- The empty minute is skipped, so an older minute slides into the window.
- The sink adds on the second write. A clean restart would hide that. This replay does not.

The acceptance script and the scenario files are frozen before implementation. The session that writes the job does not edit them to get a green run. Any change needs the owner's OK. Before the work is called done, a later session runs `make check` against the final diff. A failure means the API, the late topic, or the replayed score disagrees with those files.

## Out of scope

- Exactly-once delivery into Redis. Discussed in ADR 0002, not built.
- Flink-side sliding windows and top-K. Stretch comparison, ADR 0001.
- A second aggregator for the hour.
- Deduplicating a repeated `comment_id`.
- Likes, sums, and ranking by anything other than count.
- Auth, HA, multi-node, persistence beyond the TTL, and monitoring beyond the UIs.
- Comment content analysis.

## Learning log

| Date | Found out | Evidence |
|------|-----------|----------|
|      |           |          |
