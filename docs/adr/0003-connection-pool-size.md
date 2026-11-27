# ADR 0003 — DB connection pool size

**Status:** Provisional for v1 (formal sweep later)  
**Module:** 01-flash-sale  
**Date:** 2026-11-20

## Context

HikariCP pool size caps concurrent in-flight SQL. Too small → wait latency; too large → Postgres overload.

## Options

- Use Spring/Hikari **defaults** and document them  
- Sweep sizes (e.g. 5, 10, 20, 40) and pick the peak of the throughput curve

## Decision

**v1:** ship with a **documented default** (record exact value in `docs/results/`). No sweep until strategy A results are saved.

## Tradeoff

Defaults are fast to start; a sweep gives a measured optimum but mixes variables if done in the same version as the first race demo.

## Settled by (metrics)

- Peak reserve RPS vs pool size  
- Connection acquire wait p99  
- Postgres CPU
