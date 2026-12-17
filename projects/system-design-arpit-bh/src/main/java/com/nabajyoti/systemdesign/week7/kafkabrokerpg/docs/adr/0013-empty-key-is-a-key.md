# An empty key is a key

Every record has a key. The key may be empty bytes. Every empty key on a topic selects the same partition. A missing key, sent round-robin across partitions, was the other option. Round-robin needs a second routing rule, and those records would not share one order.
