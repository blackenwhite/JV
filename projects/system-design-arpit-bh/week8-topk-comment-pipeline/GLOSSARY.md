# Top-K comment pipeline

A learning exercise that counts comment events per post for one minute at a time and answers which posts are hottest in the last 5 minutes and the last hour.

## Language

**Post**:
A content item that comments attach to. The entity ranked by **Top-K**.
_Avoid_: page, item

**Comment**:
A user's reply to a **Post**. An **Event** carries one **Comment**. The same **Comment** can arrive more than once.
_Avoid_: message, reply

**Event**:
One delivery of a comment creation. The unit that flows from the generator through Kafka and Flink. Two **Events** can carry the same **Comment**.
_Avoid_: record, message

**Count**:
How many **Events** for a **Post** fell in the **Minute buckets** of a **Window**. A second **Event** for the same **Comment** counts again.
_Avoid_: unique comments, hits, total

**Minute bucket**:
The one-minute slice of event time a **Count** is grouped into. It starts on a UTC minute, includes that instant, and ends at the next minute. A **Window** is a run of closed **Minute buckets**.
_Avoid_: slot, interval, window

**Window**:
The last 5 or last 60 closed **Minute buckets**, ending at the latest minute whose end the **Watermark** has passed, and never later than the minute of the newest **Event**. An empty minute still holds its place and adds nothing to **Count**. While comments are still arriving, the open minute stays outside the **Window**. When the input has ended, the minute of the newest **Event** is closed and inside the **Window**.
_Avoid_: range, period, partial minute

**Top-K**:
The K **Posts** with the highest **Count** in a **Window**. The same **Count** ranks the smaller post id first.
_Avoid_: leaderboard, ranking list, likes, sum

**Watermark**:
Flink's estimate that no **Event** older than it will arrive. A **Minute bucket** is first emitted when the **Watermark** passes its end, and it still accepts **Events** during **Allowed lateness**.
_Avoid_: cutoff, deadline

**Allowed lateness**:
The 5 seconds after a **Minute bucket** ends during which an **Event** for that bucket still updates its **Count**.
_Avoid_: grace period, delay tolerance

**Late comment**:
An **Event** that arrives after its **Minute bucket**'s **Allowed lateness**. It is outside every **Window**'s **Count** and is set aside.
_Avoid_: dropped event, straggler
