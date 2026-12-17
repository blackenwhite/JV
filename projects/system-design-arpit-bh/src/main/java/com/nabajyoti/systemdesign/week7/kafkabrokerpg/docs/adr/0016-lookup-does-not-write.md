# Lookup does not write

A lookup of an existing partition with no stored offset returns 0 and inserts no row. The row is written when the caller commits. Inserting 0 on the first lookup was the other option. A lookup would then create durable state for a name that never committed.
