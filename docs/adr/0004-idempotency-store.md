# ADR 0004 — Idempotency store

**Status:** Accepted for v1  
**Module:** 01-flash-sale  
**Date:** 2026-11-20

## Context

Clients retry. Without idempotency, one logical buy becomes many reservations.

## Options

1. **Postgres table** with `PRIMARY KEY (key)` and insert-first claim  
2. **Redis** key with TTL + stored response

## Decision

**v1: Postgres table.** One database to run and reason about; Redis comes when we study strategy E.

## Tradeoff

Postgres adds write latency per request but matches our source of truth and unique constraints. Redis is faster for key lookup but adds a second system and failure mode.

## Settled by (metrics)

- Duplicate reservation rate for repeated keys (must be ~0)  
- Extra latency per reserve vs a no-idempotency control (optional micro-bench)
