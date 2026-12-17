# Kafka-like log broker

Words for a small broker. Callers append records and read them by position.

## Callers

**Broker**:
The entry point for appending and reading **Records**, and for creating and deleting **Topics**.
_Avoid_: server, cluster, node

**Producer**:
A caller that appends **Records** through the **Broker**.
_Avoid_: publisher, writer, client

**Consumer**:
A caller that reads **Records** from a **Partition** starting at an **Offset** the caller passes, and that stores a **Committed offset** under a **Consumer name**.
_Avoid_: subscriber, reader, worker

**Consumer name**:
The identity under which a **Consumer** keeps one **Committed offset** per **Partition**. The name has at least one character. Names that differ in case are different identities. Callers that share a name share that position.
_Avoid_: group, client id, member id

**Committed offset**:
The next **Offset** a **Consumer name** has finished in one **Partition**.
_Avoid_: cursor, checkpoint, ack

## The log

**Topic**:
A named group of **Partitions**. The name has at least one character. Names that differ in case are different topics.
_Avoid_: stream, channel, queue

**Partition**:
One **Log** within a **Topic**. The partitions of a **Topic** are numbered 0, 1, 2, up to that topic's fixed count.
_Avoid_: shard, lane, queue

**Log**:
The ordered sequence of **Records** in one **Partition**.
_Avoid_: file, segment, table

**Record**:
One entry in a **Log**. It carries a **Key** and a **Value**, and it is not changed after it is appended.
_Avoid_: message, event, row

**Key**:
The bytes on a **Record** that select its **Partition**. Every record has a key. The key may be empty. The same key selects the same **Partition** of a **Topic**.
_Avoid_: routing key, id

**Value**:
The opaque bytes of a **Record**. The bytes may be empty. The **Broker** does not interpret them.
_Avoid_: payload, body, message

**Offset**:
The position of a **Record** in its **Log**. In one **Log** the positions are 0, 1, 2, with no holes.
_Avoid_: index, sequence number, id
