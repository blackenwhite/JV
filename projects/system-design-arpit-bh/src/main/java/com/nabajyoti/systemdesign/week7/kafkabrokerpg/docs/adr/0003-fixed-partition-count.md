# Fixed partition count

A topic is created with a fixed number of partitions. That number does not change later. Order is per partition. This prototype does not copy a partition onto a follower broker. Adding partitions later, and Kafka-style replication, were the other options. Both are larger than the ordering idea we want to learn.
