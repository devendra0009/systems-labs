# Results — 01-flash-sale v1 (naive RMW)

Fill this in after the first bench run. Commit a copy as `01-flash-sale-v1-YYYYMMDD.md`.

## Hardware / environment

| Item | Value |
|------|-------|
| CPU | |
| RAM | |
| OS | |
| Docker Desktop resources (CPUs / Memory) | |
| Git commit | |
| App instances | 1 |
| Strategy | `naive_rmw` (A) |
| Virtual threads | no |
| Redis | no |
| Hikari max pool size | |
| Product initial stock | |
| Reservation TTL seconds | |

## Commands run

```text
# paste make / docker / k6 commands
```

## Numbers

| Test | VUs | Duration | RPS (ok) | p50 ms | p99 ms | Error % | Oversell / drift |
|------|-----|----------|----------|--------|--------|---------|------------------|
| Baseline | | | | | | | |
| Ramp (peak) | | | | | | | |
| Spike | | | | | | | |
| Soak | | | | | | | |

## Capacity math (fill after measure)

```text
R_laptop (reserve/s) = 
N_naive_for_1M       = 1_000_000 / R_laptop =
Why this is misleading for one hot SKU:
```

## What we learned

- 
- 

## Next version hypothesis

v2 will use strategy **B** (pessimistic lock) because:
