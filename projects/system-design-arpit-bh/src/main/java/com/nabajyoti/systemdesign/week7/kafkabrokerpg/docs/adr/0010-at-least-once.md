# At least once

A consumer that crashes after handling a record and before commit reads that record again. A producer that misses a successful return and retries appends a second record. The broker does not remove those duplicates. Exactly-once delivery was the other option. It needs a way to recognize a retry, which is a larger failure story than this prototype is for.
