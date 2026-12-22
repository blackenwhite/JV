# Windows and top-K live in Flink, not in the query layer

Flink answers **Top-K** over the last 5 minutes and the last hour. It deduplicates by `comment_id`, keys by post id, and counts unique comments in 10-second **Buckets**. It keeps a running sum for the last 30 closed buckets and the last 360 closed buckets. Each task ranks its local top 10 for each window. One merger builds the global top 10. Every 10 seconds Flink overwrites the two Redis **Boards**. The API reads those boards. It does not add buckets and does not rank.

Kafka is keyed by `post_id`, and Flink also keys by `post_id`. One post's full count lives on one task. A post that misses its task's top 10 cannot enter the global top 10. The merge is exact.

## Considered Options

- Store 1-minute buckets in Redis and let the API add and rank. Rejected. The board asks for a sliding 5-minute window and a sliding hour. The finished top 10 can be computed in Flink and served from Redis.
- Keep query-layer ranking and only cache the result. Rejected for this redesign. Ranking stays in one place, the Flink job.
- Rank 10-second buckets as a third board. Rejected. The API serves the 5-minute board and the hour board.

## Consequences

The open 10-second bucket stays outside the window while comments are still arriving. The boards trail the newest events by about 15 seconds, plus processing time: 10 seconds for the bucket to end, plus 5 seconds of allowed lateness. When the check's input ends, the final watermark closes the bucket of the newest kept event, and that bucket is inside the window. A bucket can close and then get rewritten during allowed lateness. The next board write uses the new count. The API reads Redis. It does not use the wall clock.
