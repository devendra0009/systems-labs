# ADR 0005 — Redis gatekeeper (strategy E vs D)

**Status:** Deferred (not in v1)  
**Module:** 01-flash-sale  
**Date:** 2026-11-20

## Context

Under spike load, Postgres hot-row updates become the ceiling. A Redis Lua atomic decrement can gate sales; the DB catches up asynchronously and a reconciliation job repairs drift.

## Options

1. **Strategy D alone** — atomic SQL, DB is the gate  
2. **Strategy E** — Redis Lua gate + async persistence + reconciliation  

## Decision

**Skip for v1–v4 learning path until D is measured.** Do not add Redis until the DB-only failure mode is clear.

## Tradeoff

E lowers DB load and improves spike p99 but introduces **drift**, reconciliation complexity, and dual-system failures.

## Settled by (metrics)

- Database write RPS / CPU  
- `flashsale_invariant_drift` under spike  
- Reserve p99 under spike
