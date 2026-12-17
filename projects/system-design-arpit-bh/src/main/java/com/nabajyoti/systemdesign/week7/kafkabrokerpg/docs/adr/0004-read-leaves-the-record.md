# A read leaves the record

A consumer reads from an offset, and the record stays in the log. The other option was a queue that removes a record on read. We rejected the queue so more than one consumer can read the same record, each at its own position.
