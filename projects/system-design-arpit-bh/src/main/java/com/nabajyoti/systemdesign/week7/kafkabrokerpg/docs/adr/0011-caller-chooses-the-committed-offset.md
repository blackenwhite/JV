# The caller chooses the committed offset

A commit stores the offset the caller sends for that consumer name and partition. The broker does not check that a read reached that offset. The caller can store an earlier offset and read old records again, or store a later offset and skip. Checking the number against the log was the other option. That check would block both rewind and skip.
