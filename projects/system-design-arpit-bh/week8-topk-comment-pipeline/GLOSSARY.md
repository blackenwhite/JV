# Top-K comment pipeline

A learning exercise that counts unique comments per post in 10-second buckets and publishes the hottest posts for the last 5 minutes and the last hour.

## Language

**Post**:
A content item that comments attach to. The entity ranked by **Top-K**.
_Avoid_: page, item

**Comment**:
A user's reply to a **Post**. An **Event** carries one **Comment**. The same **Comment** can arrive more than once. Only the first kept **Event** for that **Comment** changes **Count**.
_Avoid_: message, reply

**Event**:
One delivery of a comment creation. The unit that flows from the generator through Kafka and Flink. Two **Events** can carry the same **Comment**.
_Avoid_: record, message

**Count**:
How many unique **Comments** for a **Post** fell in the **Buckets** of a **Window**. A second **Event** for the same **Comment** does not count again.
_Avoid_: event deliveries, hits, total

**Bucket**:
The 10-second slice of event time a **Count** is grouped into. It starts on a UTC 10-second boundary, includes that instant, and ends at the next 10-second boundary. A **Window** is a run of closed **Buckets**.
_Avoid_: slot, interval, minute bucket

**Window**:
The last 30 or last 360 closed **Buckets**, ending at the latest **Bucket** whose end the **Watermark** has passed, and never later than the **Bucket** of the newest kept **Event**. An empty **Bucket** still holds its place and adds nothing to **Count**. While comments are still arriving, the open **Bucket** stays outside the **Window**. When the input has ended, the **Bucket** of the newest kept **Event** is closed and inside the **Window**.
_Avoid_: range, period, partial bucket

**Top-K**:
The 10 **Posts** with the highest **Count** in a **Window**. The same **Count** ranks the smaller post id first. `k` is fixed at 10.
_Avoid_: leaderboard, ranking list, likes, sum

**Board**:
The ranked **Top-K** for one **Window**, plus that **Window**'s end time. Flink writes one **Board** for 5 minutes and one **Board** for 1 hour.
_Avoid_: cache, snapshot, leaderboard

**Watermark**:
Flink's estimate that no **Event** older than it will arrive. A **Bucket** first closes when the **Watermark** passes its end, and it still accepts **Events** during **Allowed lateness**.
_Avoid_: cutoff, deadline

**Allowed lateness**:
The 5 seconds after a **Bucket** ends during which an **Event** for that **Bucket** still updates its **Count**.
_Avoid_: grace period, delay tolerance

**Late comment**:
An **Event** that arrives after its **Bucket**'s **Allowed lateness**. It is outside every **Window**'s **Count** and is set aside.
_Avoid_: dropped event, straggler
