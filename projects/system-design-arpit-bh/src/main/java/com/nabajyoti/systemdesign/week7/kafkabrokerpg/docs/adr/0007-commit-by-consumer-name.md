# Commit by consumer name

Each consumer name has one committed offset per partition, stored in Postgres. That offset is the next offset the name has finished. Callers that share a name share the stored position. The log keeps the records. This prototype does not stop two callers with the same name from reading at the same time. A consumer group that assigns partitions to members and rebalances was the other option. Membership and rebalance are a second system.
