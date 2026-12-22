# Windows live in the query layer, not in Flink

The API answers **Top-K** over the last 5 minutes and the last hour. Flink keeps one 1-minute tumbling window, keyed by post id, and writes each closed **Minute bucket** to Redis. The API reads minute `M`, the latest minute whose end the watermark has passed, and never later than the minute of the newest event. It sums the buckets from `M-4` through `M` for the short window, and from `M-59` through `M` for the hour, then ranks. One set of buckets answers both windows. An empty minute still holds its place and adds zero, so a quiet minute does not pull an older minute into the window.

## Considered Options

- Flink-side sliding windows of 5 minutes and 1 hour, with top-K computed in the job. Rejected for this exercise because it hides the aggregation inside the framework and leaves Redis as a cache. Kept as a stretch comparison once the main pipeline works.
- A separate aggregator for the hour. Rejected. A tumbling hour would update about once an hour. A sliding hour is the heavier job this decision already parked.

## Consequences

The open minute stays outside the window while comments are still arriving, so the counts trail the newest events by less than one minute. When the check's input ends, the final watermark closes the minute of the newest event, and that minute is inside the window. The API must tolerate a bucket that fires and then gets rewritten during the 5 seconds of allowed lateness. The API reads `M` from Redis. It does not use the wall clock, and it does not use whichever minute keys happen to exist.
