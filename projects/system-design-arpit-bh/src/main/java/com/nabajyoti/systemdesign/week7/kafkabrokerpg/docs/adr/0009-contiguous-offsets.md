# Contiguous offsets from zero

Each partition's offsets are 0, 1, 2, with no holes. A per-partition counter advances in the same transaction as the insert. A rollback moves the counter back. A Postgres sequence was the other option. A sequence is simpler and can leave holes after a rollback. A hole would make the next integer the wrong next record.
