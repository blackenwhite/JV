# The live job and the check use two source configs

One Java job runs in two configs. The live config reads unbounded Kafka. Its watermark strategy uses 5 seconds of out-of-orderness and 30 seconds of idleness, and that strategy is passed to `fromSource`. The live producer keys events by `post_id` on 3 partitions. At about 50 comments a second, a healthy partition does not go idle. A partition quiet for 30 seconds drops out of the watermark, and the other partitions can close buckets. A comment that returns after that wait is late only if its bucket has already passed the 5 seconds of allowed lateness.

The check config publishes the scenario first, keyed by `post_id`, and records each partition's end offset. The job then starts with `KafkaSource.setBounded` on those offsets, in streaming runtime mode, with no idleness. Events spread across partitions by `post_id`. When every partition reaches its end offset, Flink emits the final watermark and closes the remaining buckets, including the bucket of the newest kept event.

## Considered Options

- Unkeyed live traffic, so `keyBy(post_id)` is a shuffle. Rejected for this redesign. Keying by `post_id` keeps one post on one partition and one Flink task, which makes local top 10 plus merge exact.
- Write the whole check scenario to one partition. Rejected. A `post_id` key chooses the partition.
- Trailer comments that advance every partition. Rejected because a trailer is another event, and the count would include it.
- Heartbeats on the live job. Rejected for the same reason.
- Idleness on the check. Rejected because idleness uses the wall clock, so a faster or slower replay can change which comments look late.
- Batch execution mode. Rejected because it ignores the watermark strategy. The bucket would fire only at the end, and the 5-second update and the late comment would not show up.
- `latest()` as the check bound. Rejected because it freezes the end at job start and ignores records written after that.

## Consequences

Allowed lateness of 5 seconds stays on the bucket in both configs. The check does not turn on idleness. The live job does not use a bounded source. A late comment has to sit in the scenario after some earlier record has already pushed the watermark past that bucket's end plus 5 seconds. The final watermark closes open buckets. It does not turn the last record into a late comment.
