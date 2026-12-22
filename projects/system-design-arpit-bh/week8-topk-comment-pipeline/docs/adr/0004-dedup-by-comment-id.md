# Count unique comments by comment_id

**Count** is the number of unique comments for a post in a window. Flink keeps seen `comment_id` values and ignores a later **Event** with the same `comment_id`. `event_id` names one delivery. `comment_id` names the comment.

Seen ids stay for 1 hour plus 5 seconds. After that, the comment is outside the hour window.

## Considered Options

- Count every event, including a repeated `comment_id`. Rejected for this redesign. The board ranks unique comments.
- Dedup only by `event_id`. Rejected. That hides a replay of the same delivery. It still counts the same comment twice when two events carry one `comment_id`.

## Consequences

A Kafka or Flink replay of the same comment does not raise **Count**. The oracle drops a repeated `comment_id` before it counts. The old check rule that expected a repeated comment to count as 2 is withdrawn.
