# Writes return after commit

Create, delete, and saving a committed offset return only after their Postgres transaction commits. Read and lookup return only rows that are already committed. Append already waits for its insert to commit. Returning a write before commit was the other option. The caller would treat the change as stored when a crash could still drop it.
