# At-least-once delivery with idempotent board overwrites

Flink checkpointing gives at-least-once delivery into Redis. A failure can replay the last board writes, and Redis shares no transaction with Flink's checkpoints. The sink therefore replaces `top:5m` and `top:1h` with the current board. It never increments a stored count. A replay writes the same document again. The board stays the ranked top 10.

Dedup by `comment_id` lives in Flink state. A replayed event with a seen `comment_id` does not raise the count. See [ADR 0004](0004-dedup-by-comment-id.md).

## Considered Options

- Increment a Redis score on each event. Rejected because a replayed event adds the count a second time.
- Store every 10-second bucket in Redis and add them at query time. Rejected. The API reads finished boards.
- Exactly-once via a transactional Redis sink. Discussed, not built. It is out of proportion for this exercise.

## Consequences

A quiet restart from a finished checkpoint writes nothing. An incrementing sink can leave the scores unchanged and still be wrong. The acceptance check makes the sink write the board and then fail once, before that progress is checkpointed. Flink runs those events again. The board must end equal to the oracle. A doubled count fails. A later allowed-lateness update changes the count. The next board write stores that later count. The replay has to finish on that later board.
