# JV

Java 23 and Gradle monorepo. Each project runs on its own.

## Projects

- `plain-java-app`. Standalone Java application.
- `spring-service`. Spring Boot web application.
- `system-design-arpit-bh`. System design exercises in plain Java. The exercises include a connection pool, a bounded blocking queue, a database sharding prototype, and two-phase commit.

## Commands

```bash
./gradlew :plain-java-app:run
./gradlew :system-design-arpit-bh:run
./gradlew :spring-service:bootRun
./gradlew test
./gradlew build
```

## First-time setup

Install a Java 23 development kit and Gradle 8.14.3 or newer, then generate the committed Gradle Wrapper:

```bash
gradle wrapper --gradle-version 8.14.3
```

After that, use `./gradlew` for all project commands.

Add new projects under `projects/`, then include them in `settings.gradle`.

---

## Database projects

- [PostgreSQL sharding prototype](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week1/db/sharding/prototype/). This prototype routes users across two PostgreSQL shards. Reads are parallel scatter-gather across those shards.
- [PostgreSQL logical and physical sharding lab](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week3/postgressharding/). The lab creates multiple logical PostgreSQL databases. Each database has the same `users`, `profiles`, and `posts` schemas. The lab routes a query to a shard. It also shows schema drift. Schema drift means one shard schema does not match the others. A second PostgreSQL server listens on another port. The lab migrates a shard with `pg_dump` and `pg_restore`. It compares the dump and restore with a row by row migration. The row by row migration is slower. `technical-details.md` explains the exercise.
- [MySQL primary and read replica prototype](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week1/mysql/replica/). The prototype sets up replication with global transaction identifiers. The primary takes writes. The replica serves read-only queries.
- [Neo4j ingest and pagination](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week2/neo4j/). The folder has Docker Compose and a Java driver demo. The demo loads `Person` nodes and `FOLLOWS` edges in batches. It pages one user's follow list in two ways. Offset paging uses `SKIP` and `LIMIT`. The other query uses a cursor.
- [DynamoDB on Postgres](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week2/dynamodb/). One DynamoDB table is one Postgres table. The primary key is the partition key plus the sort key. The Postgres table stores the other attributes in `jsonb`. Local secondary indexes and global secondary indexes are extra tables. The same transaction writes the base item and those index tables. Those index tables let a customer query sort by status. Those index tables let a warehouse query span customers. The item operations are put, get, delete, query, and scan.

## Counting Bloom filter

- [Counting Bloom filter](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week6/bloom/). The filter has a configurable slot count `m` and hash count `k`. The filter hashes with Rabin-Karp double hashing. Each counter is 4 bits and stores a value from 0 to 15. Deleting a key decrements counters. The delete does not add a false negative.
- Experiments write two comma-separated files. One file is the false positive rate against `m`. The other is the false positive rate against `k`. The experiment compares the measured rate with `(1 - e^(-kn/m))^k`. `technical-details.md` in `week6-bloom/` has the test command and `regenerate.sh` for the graphs.

## Google File System prototype

- [In-memory Google File System](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week6/gfs/). The master remembers ordered chunk handles and which chunkservers hold each chunk, and chunkservers store the bytes the client reads and writes.
- Reads cross a chunk boundary into one contiguous array, writes go through one primary so every replica matches, and appends pad the current chunk before starting the next one so each record stays whole.

## LSM store

- [LSM store](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week6/lsm/). This is a log structured merged tree store with integer keys and integer values. Writers share a commit log force in a short sync group. A write returns only after that force, then a background flush turns a full memtable into a sorted run. When a memtable freezes, the store seals the live WAL and later retires the sealed file after the manifest names the run. Inspired from: [Harvard CS265 System Project](http://daslab.seas.harvard.edu/classes/cs265/project.html)
- `get` and `range` read the active memtable, the frozen memtable, and the runs from newest to oldest. `delete` stores a tombstone. Crash injection covers the WAL force, flush, and compaction paths. The durability tests check that a returned write survives open without a flush. `week6-lsm/` holds the glossary, the durability ADRs, and the baseline numbers.

## Raw TCP file upload

- [Raw TCP file upload](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week6/upload/). A loopback TCP server accepts one HTTP POST and writes the body to a file in 8 kibibyte reads. `UploadClient` streams a source file in 8 kibibyte chunks, then a 1 gibibyte run compares SHA-256 hashes of the source and the stored file.

## Kafka-like broker

- [Kafka-like broker with Postgres](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week7/kafkabrokerpg/). An in-process broker stores topics, records, partitions, offsets, and consumer positions etc. in Postgres. A producer appends records by key. A consumer reads from a chosen offset and commits its next offset, so a crash before commit can cause the record to be read again.

## Two-phase commit

- [In-memory two-phase commit](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week2/twoPC/). A coordinator asks two accounts to prepare a transfer. The coordinator records COMMIT or ABORT. The coordinator then tells both accounts that decision.
- If the coordinator stops after it logs the decision, recovery reads the log. Recovery sends that same decision again.

## Snowflake IDs

- [Snowflake ID generator](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week3/snowflake/). A plain Java HTTP API builds each id on this machine. The bit fields are a timestamp, a worker id, and a sequence. The ids are unique. The ids sort by time. The API does not call a database for each id. The package handles concurrent callers, clock rollback, worker coordination, and sequence rollover.

## Message broadcast

- [Star topology with Redis publish and subscribe](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week2/broadcast/). Each `ChatServer` publishes a typed line to the `broadcast` channel. Every other running server prints that line.
- Servers connect only to Redis. Servers do not open connections to each other. `technical-details.md` in that package explains the prototype.

## HTTPS certificate lab

- [Local ACME HTTPS lab](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week3/httpslab/). The lab runs an ACME flow like Let's Encrypt on this machine. Pebble, a test certificate authority, issues certificates for `demo.local` with the ACME HTTP-01 challenge. Nginx serves HTTPS on port 443. A renewal script replaces certificates that last 1 hour. The script runs `nginx -s reload`. Nginx keeps serving during that reload.
- `HttpsServerLab.java` serves HTTPS on port 8443 with the Java development kit. It loads the certbot PEM certificate files. When those files change, it builds a new `SSLContext` and starts using that context. The process keeps running. `technical-details.md` in that folder explains the exercise.

## S3 pre-signed URL

- [S3 pre-signed URL](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week3/s3presign/). A plain Java Signature Version 4 signer puts the signature in the query string. The program prints PUT and GET URLs for a local MinIO bucket. The signer does not use the AWS SDK. It does not use an AWS account.
- `curl` uploads and downloads through those URLs. One GET URL expires after 5 seconds. `technical-details.md` in that package explains the four signing tasks and the Docker setup. The exercise name is Generate S3 pre-signed URL on the fly.

## Open-addressing hash map

- [Open-addressing hash map](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week4/OpenAddressingHashMap.java). This file is a `HashMap`. Colliding keys stay in one array. The map does not keep a list of keys in each slot. The hash selects the first slot. Linear probing checks the following slots until it finds the key or an empty slot. `put`, `get`, `containsKey`, and `remove` use that same check. Deletion writes a tombstone. A later lookup continues past a tombstone. Insert reuses the first tombstone on that path. When live keys and tombstones fill half the array, `resize` doubles the table. `resize` reinserts only the live keys.

## Toy CDN

- [Toy CDN](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week4/toycdn/). A plain Java origin listens on port 8090. An edge listens on port 8081 and stores HTTP responses in memory. Each stored response has a time to live. The edge revalidates with an ETag and can receive HTTP 304. The edge can purge a stored response.
- `curl` prints `X-Cache: HIT`, `MISS`, and `REVALIDATED`. `technical-details.md` in that package explains the design and the request checklist.

## CDN failover

- [CDN failover](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week4/cdnfailover/). Two origins serve the same site. One CDN process uses the hostnames `cdn-a.localhost` and `cdn-b.localhost`. A backend puts an 80/20 CDN URL in the response.
- Origins run in Docker on port 8091 and port 8092. The CDN listens on port 8081 and routes by the `Host` header. The 80/20 split is weighted URL selection. It is not health-check failover. `technical-details.md` in that package names the roles.

## Hashtag counter

- [Hashtag counter](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week4/hashtagcounter/). The package counts posts per hashtag in five ways. The ways are naive per-event writes, naive batching, deep-copy batching, two-map batching, and a Kafka adapter. The Kafka adapter consumes one record per post.
- Kafka runs in Docker with 10 partitions. Kafka keys each post by `hash(postId) % 10`. A run of 10,000 posts with a fake save of 10 milliseconds makes 1,000 database writes. Naive per-event counting on that same run makes 105,000 database writes. `technical-details.md` in that package explains the steps and the numbers.

## Redis cluster

- [Redis cluster](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week4/rediscluster/). Three Redis 7 masters run in Docker. The cluster splits the 16384 hash slots across those masters. `JedisCluster` puts a key and gets a key. `locate` asks `CLUSTER KEYSLOT` and `CLUSTER SHARDS` for the slot and the master that owns it.
- A hash tag such as `{user:42}` places related keys on one master. `MGET` reads those keys in one call. A command on keys in different slots returns `CROSSSLOT`. A plain client that asks the wrong master receives `MOVED`. `JedisCluster` follows that address and retries.

## Unread message indicator

- [Unread message indicator](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week4/unreadmessages/). The program counts unread messages at read time with `COUNT(*)`. The Postgres `messages` table has 1 million rows. The count filters on `recipient_id`, `conversation_id`, and `read_at IS NULL`.
- The lab runs that query with no extra index, with single-column indexes, and with composite indexes. The composite indexes use more than one column order. `findings.md` in that package records the plans and timings.

## Partial writes

- [Partial write experiment](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week5/partialwrite/). The program writes a 100 mebibyte file in blocks of 4 kibibytes. `kill -9` then stops the writer. The program inspects the file that remains.
- The runs compare plain writes, `force(true)` after every block, and synchronization every N blocks. `technical-details.md` documents the implementation and the observations.

## Sequential and random input and output

- [Sequential and random input and output benchmark](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week5/iorandom/). The benchmark writes and reads a file of 1 gibibyte in blocks of 4 kibibytes. One pass uses offsets in order. The other pass uses shuffled offsets. The benchmark reports megabytes per second and operations per second.
- `technical-details.md` in that package documents the setup and the sample numbers.

## Bitcask

- [Bitcask key-value store](projects/system-design-arpit-bh/src/main/java/com/nabajyoti/systemdesign/week5/bitcask/). This is a single-threaded append-only store. `put` writes a record to the active `data-<id>.log`. `get` follows an in-memory keydir. `delete` appends a tombstone. The store closes the active file at a size limit and opens a new file. On startup the store replays the logs. If the newest file ends in a partial record, the store truncates that end.
- `merge()` copies only live records from closed files into new files. It then deletes the old closed files. `technical-details.md` in that package explains the record format, the operations, and the test command.

## Multi-threaded TCP in Rust

- [Multi-threaded TCP servers](Rustom/system-design-arpit-bh/week5/multithreadedtcp). Three small Rust TCP servers answer `ping` with `pong`. The first server handles one connection on one thread. The second server uses one operating system thread per connection. The third server uses one thread and epoll for many connections.
- The first two servers run with `cargo test` on this Mac. The epoll server needs Linux. That server is compiled and tested in a Linux Docker container.

## C++ projects

- [Full-text search over phone contacts](Siii/projects/week7/fts/). This C++20 prototype searches contacts with exact, prefix, fuzzy, and phonetic matching, plus spell correction. Its unified ranking explains each match and the interactive CLI supports adding contacts.
- [Task scheduler](Siii/projects/task-scheduler/). This C++20 prototype keeps durable jobs in Postgres. A worker claims a due job with a lease and a claim token, runs a simulated task, then acknowledges it, retries it, or marks it dead. Another worker can reclaim the job after the lease expires.
