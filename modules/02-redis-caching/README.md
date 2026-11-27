# Module 02 — Redis caching

**One line:** Speed up reads with a cache — then survive **staleness**, **invalidation**, and **stampedes** under load.

This is **not** Module 01’s Redis stock gate. Here Redis holds **copies of data** to avoid hitting Postgres on every read.

## Big problem statement

> A popular product/catalog API is hammered with **reads**. Postgres is correct but slow/expensive under load. We add Redis as a cache. Now we must answer: *Is the cache fresh? Who updates it? What happens when everyone misses at once?*

## Problems we solved (spiral)

| # | Problem statement | What breaks if we ignore it | Technique we used |
|---|-------------------|----------------------------|-------------------|
| **P1** | Every request hits the DB for the same hot key | Latency ↑, DB CPU/pool saturation | Cache-aside (read Redis → else DB → fill Redis) |
| **P2** | Data changes in DB but cache still shows old value | **Stale reads** / wrong UI | Invalidate (delete key) on write |
| **P3** | Many clients miss together | **Cache stampede / thundering herd** → DB spike | Singleflight (`CountDownLatch` + `ConcurrentHashMap`) |
| **P4** | Write + invalidate races with a concurrent fill | Brief stale / lost update in cache | Generation guard (in-JVM; Redis gen for multi-node) |
| **P5** | Cache empty after restart / deploy | Sudden full miss storm | Warmup before opening traffic |
| **P6** | Multi-node apps cache in JVM only | Inconsistent views across nodes | Shared Redis (+ Redis generation key) |

## Nice-to-haves (documented, not built yet)

Keep these for a later pass if you want more caching depth. **Not required** to move on — Module 02’s core spiral is complete.

| Idea | What it adds | Why we skipped for now |
|------|----------------|------------------------|
| **TTL / soft TTL** | Keys expire; soft TTL refreshes *before* hard expiry so fewer stampedes | P3 singleflight already teaches the herd; soft TTL is a refinement |
| **Write-through** | On write, update DB *and* Redis with the new value (vs delete-only invalidate) | Invalidate (P2) is simpler and enough for the lab |
| **Redis HA / replica** | Survive a Redis node death without a full cold miss storm | Ops-heavy; P5 warmup + degrade covers the learning goal |
| **k6 / metrics pass** | Record p95 latency, DB QPS, stale window under load | Teaching UI + counters already prove the ideas; numbers can come later |
| **Kafka cache-invalidate bus** | Other services learn “key X changed” via events | Belongs with Module 03 pipeline thinking |

## Out of scope (other modules)

- Rate limiting the stampede at the edge → Module 04  

## Status

| Piece | Status |
|-------|--------|
| **P1–P6** | **Live** — [lab UI](http://localhost:8088/modules/02-redis-caching/index.html) |
| Nice-to-haves above | Documented only |

```text
http://localhost:8088/modules/02-redis-caching/index.html
```

**P1 try:** Without cache → Fire 20 (DB≈20) → Reset → cache-aside → Fire 20 (~1 DB + ~19 Redis).

**P5 try:** Simulate Redis flush → Open traffic cold (DB spike) → Reset → flush → Warmup → Open traffic (mostly Redis hits).

**P6 try:** Warm A+B local → Write on A (local invalidate) → Read B (STALE) → Warm via Redis → Write + Redis invalidate → Read A+B (fresh, agree).
