# ADR 0001 — Stock decrement strategy

**Status:** Accepted for v1 (revisit each spiral version)  
**Module:** 01-flash-sale  
**Date:** 2026-11-20

## Context

Many buyers race to decrement one product’s stock. We need a clear story: show the bug, then compare fixes.

## Options

| ID | Option | Idea in one line |
|----|--------|------------------|
| A | Naive read-modify-write | SELECT then UPDATE in Java — racy |
| B | Pessimistic row lock | `SELECT … FOR UPDATE` |
| C | Optimistic version + retry | version column; retry on conflict |
| D | Atomic conditional UPDATE | `UPDATE … WHERE stock > 0` |
| E | Redis Lua + async DB | Fast gate; reconcile to Postgres |
| F | Single writer per product | One thread/process owns the SKU |

## Decision

- **v1:** choose **A** on purpose so oversell is visible.  
- Later versions move through B → C → D before Redis (E) / single-writer (F).

## Tradeoff

A is simple and educational but **incorrect** under concurrency. Correctness strategies add complexity and different latency/contention shapes.

## Settled by (metrics)

- `flashsale_invariant_drift` / oversell count  
- Reserve throughput vs p99  
- Lock wait / retry counts (when those strategies exist)
