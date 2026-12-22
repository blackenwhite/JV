# At-least-once delivery with idempotent absolute writes

Flink checkpointing gives at-least-once delivery into Redis. A failure can replay the last window emissions, and Redis shares no transaction with Flink's checkpoints. The sink therefore writes the absolute count of a minute bucket with `ZADD`, and never an increment. A replay writes the same score again. The score stays the count.

## Considered Options

- `ZINCRBY` on each emitted event. Rejected because a replayed emission adds the count a second time.
- Exactly-once via a transactional Redis sink. Discussed, not built. It is out of proportion for this exercise.

## Consequences

A quiet restart from a finished checkpoint writes nothing, so an incrementing sink can leave the scores unchanged and still be wrong. The acceptance check makes the sink write the absolute score and then fail once, before that progress is checkpointed. Flink runs those events again. The score must end equal to the oracle count. Twice that count fails. A later allowed-lateness write stores a new absolute count for the same post and the same minute. The replay has to finish on that later count.
