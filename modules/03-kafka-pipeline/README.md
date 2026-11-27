# Module 03 — Kafka pipeline

**One line:** Move work **off the request path** with an async pipeline — then survive **lost events**, **duplicates**, **lag/backpressure**, and **poison messages**.

## Bridge from Module 01

Flash-sale already has a **transactional outbox → Kafka → lab consumer** path (`KAFKA-OUTBOX.md`): dual-write safety, multi-node double-publish (`naive` / `skip-locked` / `shedlock`).

Module 03 **reuses that infrastructure** but teaches the *pipeline* spiral end-to-end in its own lab UI: produce → buffer → consume → side effects, with knobs for lag, idempotency, and bad messages.

## Big problem statement

> A reserve (or “notify inventory / email / analytics”) must not block the HTTP request forever, and must not silently lose work. We publish to Kafka. Now we must answer: *Did it get out? Exactly once effect? What if the consumer is slow or a message is poison?*

## Problems we will solve (spiral)

| # | Problem statement | What breaks if we ignore it | Planned technique |
|---|-------------------|----------------------------|-------------------|
| **P1** | Do downstream work **inside** the HTTP request | Latency ↑, timeouts, coupling to a slow/flaky peer | Async publish to Kafka; request returns after commit |
| **P2** | “Update DB then publish” as two steps | Crash between them → **lost event** (or publish without DB) | Transactional **outbox** (same TX as business write) |
| **P3** | Consumer slower than producer | **Consumer lag** grows; freshness dies; disk/retention pressure | Make lag visible; backpressure / pause / scale consumers |
| **P4** | At-least-once delivery | Same event processed **twice** → wrong side effects | **Idempotent consumer** (dedupe by `outboxId` / event id) |
| **P5** | One bad payload throws forever | Partition stuck; lag climbs on that key | **DLQ** / skip + alert (poison pill) |
| **P6** | Burst or multi-node publish races | Duplicate Kafka records or uneven load | Publisher claim modes (recap) + consumer safety net |

## What we will measure

- Produce vs consume rate (messages/sec)  
- Consumer lag (how far behind)  
- Duplicate side effects with/without idempotency  
- Time-to-recover after a poison message  

## Related (not the main spiral)

- Kafka-driven **cache invalidate** bus (Module 02 nice-to-have) — optional demo once P1–P2 feel solid  
- Edge **rate limiting** when producers flood → Module 04  

## Status

| Piece | Status |
|-------|--------|
| Module 01 outbox → Kafka | Already live (HA modes in `KAFKA-OUTBOX.md`) |
| **P1 async off request** | Live — sync vs Kafka publish + consumer |
| **P2 transactional outbox** | Live — dual-write crash vs `m03_outbox` relay |
| **P3 lag & backpressure** | Live — pause / burst / lag ≈ published−completed |
| **P4 idempotent consumer** | Live — naive redelivery vs `m03_processed` claim |
| **P5 poison / DLQ** | Live — stuck sequence vs DLQ (`m03.pipeline.dlq`) |
| **P6 multi-node publish** | Live — naive double-publish vs SKIP LOCKED claim + idempotent net |

```text
http://localhost:8088/modules/03-kafka-pipeline/index.html
```

**P1 try:** Run SYNC → Last HTTP ≈ 800ms. Run ASYNC → Last HTTP ≪ 800ms; Effects fill in later.

**P2 try:** Dual-write + crash → order in DB, no Effect. Save with outbox → Effect appears after publisher relay.

**P3 try:** Delay 400ms → Pause → Burst 15 → Lag sticks → Resume → lag drains.

**P4 try:** Publish once → Redeliver naive (2 Effects) → Reset → Publish → Redeliver idempotent (skip).

**P5 try:** Run STUCK (good-2 never runs) → Reset → Run with DLQ (poison parked, good-2 runs).

**P6 try:** Seed → Race NAIVE (Kafka sends≈2) → Reset → Seed → Race CLAIM (sends≈1) → Naive+idempotent (sends≈2, effects≈1).

**Module 03 spiral:** P1–P6 complete.
