# Append returns after commit

The append call returns the partition and offset only after the insert transaction commits. The caller can then treat the record as stored. Returning before commit was the other option. That is faster, and a crash could still drop a record the caller had been told was stored.
