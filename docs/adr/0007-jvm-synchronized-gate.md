# ADR 0007 — JVM synchronized gate (v1.5)

**Status:** Accepted for v1.5 lab only  
**Module:** 01-flash-sale  
**Date:** 2026-11-21

## Context

v1 oversells under concurrency. Before DB locks (v2), we tried `synchronized`. Placement matters with Spring `@Transactional`.

## Options

1. No JVM lock (v1) — show the race  
2. `synchronized` on `@Transactional` service method — **wrong order**; pool starvation + commit race  
3. `synchronized` **around** the transactional call (gate/controller) — correct on one JVM  
4. DB `SELECT FOR UPDATE` (v2) — correct across nodes  

## Decision

Ship **option 3** as v1.5 via `JvmSyncReservationGate` + profile `v15`.  
Do not use option 2. Treat option 4 as the next spiral step.

## Tradeoff

| Pros | Cons |
|------|------|
| Stops drift on one process | Useless with 2+ app instances |
| Teaches TX vs lock ordering | Global lock serializes all reserves |
| No schema change | Not the production answer |

## Settled by (metrics)

- `flashsale_invariant_drift` ≈ 0 under the same k6 load that broke v1  
- Fewer Hikari timeouts vs bad service-level sync  
- Reserve p99 may rise (queueing) — acceptable for the lesson  
