# Module 04 — DB under load

**One line:** Understand why Postgres slows down or stalls under real traffic — then fix each bottleneck one spiral at a time.

## Big problem statement

> Your app works fine with 10 rows and 1 user. In production, the table has 100k+ rows and dozens of users hit it at once. Queries crawl, requests time out waiting for DB connections, and a single slow transaction blocks everyone else.

## Problems we will solve (spiral)

| # | Problem statement | What breaks if we ignore it | Technique we will use |
|---|-------------------|-----------------------------|-----------------------|
| **P1** | Filtering/sorting on an unindexed column | Full **table scan** (Postgres reads every row) → latency spikes as table grows | Add the right **B-tree / composite index** + verify with `EXPLAIN ANALYZE` |
| **P2** | Fetching a list, then querying each item in a loop | **N+1 queries** — 1 query becomes 51 round-trips → latency & DB CPU blow up | **JOIN / batch `IN (...)`** — 1 or 2 queries total |
| **P3** | Slow queries hold DB connections too long | **Connection pool exhaustion** (HikariCP full) → even fast health/read endpoints time out | Keep transactions short, move slow work outside TX, tune pool + timeouts |
| **P4** | Long transaction holds a row lock (or locks in opposite order) | **Lock wait / deadlock** → other writers pile up behind one slow TX | Short TX, `lock_timeout`, consistent lock ordering |
| **P5** | Deep pagination (`OFFSET 50000`) on a growing table | Postgres still scans & throws away 50,000 rows every page → later pages crawl | **Keyset (cursor) pagination** (`WHERE id > last_id LIMIT N`) |
| **P6** | Heavy reporting/read queries compete with live writes | Reads slow down checkout/writes on primary; replica lag causes stale reads | **Read/write split** (simulated replica + lag knob) + read-your-writes rule |

## Status

- **P1–P6 live** — [lab UI](http://localhost:8088/modules/04-db-under-load/index.html)
- **Module 04 spiral complete.** Next up: **Module 05 — Resilience**.
