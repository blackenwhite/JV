# Key selects the partition

The producer supplies a topic, a key, and a value. A stable hash of the key, modulo the topic's partition count, selects the partition. The same key stays on the same partition, so those records share one order. Letting the producer pass a partition number was the other option. We rejected that so routing lives in one place.
