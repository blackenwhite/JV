# Postgres rows are the log

Each record is one row in Postgres. On commit, that row is the stored record. The other option was segment files on disk, with Postgres holding only metadata. We rejected files because the point of this prototype is that Postgres is the log.
