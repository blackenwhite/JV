# Tests use real Postgres

The broker tests use a real Postgres database started with Docker Compose.

Postgres is part of the broker contract because it stores topics, records, committed offsets, and assigns offsets inside transactions. H2 is not used as a substitute because its SQL, transaction, locking, and type behavior can differ from Postgres.

Testcontainers with a disposable real Postgres instance is a possible future improvement, but it is outside the scope of this learning prototype. For now, tests use the shared Docker Compose Postgres instance and unique topic names.