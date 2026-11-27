# Module 01 — journey & edge cases (bird’s-eye cheat sheet)

Use this when you want the whole story: what we did, what broke, how we fixed it, what’s next.

**In the UI:** http://localhost:8088/modules/01-flash-sale/journey.html  
(also linked from the Flash Sale Lab header as **Journey map**).

## The problem

Many buyers, limited stock. Must not oversell. Measure with drift / stock / k6.

## Spiral so far

| Step | Technique | Blocker / lesson | Resolution |
|------|-----------|------------------|------------|
| **v1** | Naive read→modify→write | Race → oversell / negative stock | Intentionally broken baseline |
| **v1.5** | JVM `synchronized` | Works on **one** JVM; **breaks under multi-node** (lock is per process) | Teaching step only |
| **v2** | `SELECT FOR UPDATE` | Correct; hot row + pool pressure under stampede | Shared DB lock |
| **v3** | Optimistic version + retry | Correct; retries under contention | Compare to locks |
| **v4** | Atomic `UPDATE … WHERE stock > 0` | Often enough **without** Redis | One-shot DB gate |
| **v4.5** | Redis `DECR` + undo if &lt; 0 | Fast gate; no Lua yet | Plain Redis counter + DB persist |
| **v5** | Redis Lua check+DECR | Same job as v4.5; Lua = atomic multi-step / one RTT | Optional polish |
| **HA** | 2 apps + **nginx LB** | Not a new stock version — proves v1.5 fails, v2–v5 OK | `.\dev.ps1 up-ha` |
| **Outbox→Kafka** | Poll unpublished → topic | Events leave the app without coupling callers to Kafka | Publisher + lab consumer |

## Redis / reconcile edge cases

- Redis = fast **gate**; Postgres = **source of truth**.
- Crash after Redis DECR, before DB write → Redis ahead of DB → **reconcile** sets Redis := DB.
- Reconcile off → gate can lie (oversell or undersell behavior).
- Lua not required for simple counter; shines when many ifs must be one atomic Redis step.

## Kafka / outbox edge cases (remember these)

| Edge case | What happens | How we handle / note |
|-----------|--------------|----------------------|
| Kafka down | Reserve still OK; outbox piles up (`published_at` NULL) | Poller retries when Kafka returns |
| Publish log vs consume order | Consumer thread can log before “OUTBOX_PUBLISH” activity line | Real order is send→consume; log timing race |
| **Multi-node double-publish** | Both JVMs SELECT same row → **two Kafka records**, same `outboxId` → consume **twice** | Modes: `naive` (bug), `skip-locked`, `shedlock` |
| ShedLock vs other node | Other node **skips** the tick (does **not** wait) | Job lock in `shedlock` table |
| `FOR UPDATE` (no SKIP) | Other session **waits** on the row | Different from ShedLock |
| `FOR UPDATE SKIP LOCKED` | Other session **skips** locked rows, takes free ones | Shared publish work |
| Big backlog after Kafka outage | Fear: load 10k into memory → OOM / stampede | We **batch** (`LIMIT 50` per tick) — drain gradually |
| Same Kafka consumer group | Each **record** handled once by the group | Duplicates = two records, not “both nodes got one copy” |
| Activity feed under HA | In-memory log is **per node** | Trust DB drift / docker logs / Kafka console |

## Config knobs that matter

```text
FLASHSALE_OUTBOX_PUBLISHER_MODE=naive|skip-locked|shedlock
FLASHSALE_OUTBOX_RACE_WIDEN_MS=150          # make double-publish easy to see
FLASHSALE_INSTANCE_ID=node-a|node-b
```

## Module 02 — Redis caching (catalog copies)

| Step | Technique | Blocker / lesson | Resolution |
|------|-----------|------------------|------------|
| **P1** | Cache-aside | Every hot read hits Postgres | Redis fill on miss |
| **P2** | Invalidate on write | Stale Redis after DB update | DEL key with write |
| **P3** | Singleflight | Concurrent misses → DB stampede | Coalesce one load |
| **P4** | Generation guard | Late SET after invalidate → stale cache | Skip SET if gen moved |
| **P5** | Warmup before traffic | Empty Redis after restart/deploy → miss storm | Preload hot keys at deploy |
| **P6** | Shared Redis (not per-JVM map) | Two nodes’ HashMaps diverge after write | One Redis key both nodes use; Redis gen for coordination |

**P5 edge cases**

- Flush / restart empties keys → first traffic wave = cousin of P3, caused by ops not TTL.
- Warmup still costs **1 DB hit** — pay it before unlocking the door, not during the rush.
- Singleflight helps if *some* keys stay cold; it does **not** replace warmup for a fully empty cache.

**P6 edge cases**

- Local HashMap cache = same family as Module 01 **v1.5** JVM lock: fine on one process, wrong under multi-node.
- Invalidate-on-writer-node-only leaves other nodes stale.
- P4 `cacheGeneration` in an `AtomicLong` is per-JVM; P6 adds Redis `…:gen` so guards can be shared too.
- Lab fakes Node A/B as two maps in one process — real HA is two JVMs, same lesson.

## What’s next (candidates)

1. **Module 03 Kafka pipeline** — P1–P6 listed; builds on this outbox path ([README](../03-kafka-pipeline/README.md)).
2. **Idempotent consumer** — Module 03 **P4** (dedupe by `outboxId`).
3. **Claim-then-send** — mark claimed without holding row lock during Kafka I/O.
4. **Separate consumer service** — real “other system” outside this JVM.
5. **Bird-view writeup / ADR pack** — freeze lessons in `docs/adr` + results.

**Module 03 status:** P1–P6 live (async, outbox, lag, idempotent, DLQ, multi-node publish race).

**Recommended next:** Module 04 rate limiter, or polish / ADRs.
