# Flash-sale v5 — Redis Lua gatekeeper

**Need:** V2–V4 are correct but all hammer one Postgres row. Redis holds a fast counter so the hot path is in memory.

**Start here first if Lua is new:** [v4.5 plain Redis DECR](../v45/README.md) — same lab shape, no scripts.

## Flow

```text
Reserve:
  1) Redis Lua: if stock > 0 then DECR else sold out
  2) Persist products.stock -= 1 in Postgres
  3) If DB fails → Redis INCR (compensate)

Crash between 1 and 2 → Redis/DB disagree
  → ReconciliationJob every ~3s: Redis := DB stock (DB wins)
```

## Load-test

```powershell
.\dev.ps1 up   # includes Redis on :6379
.\dev.ps1 app-local

$env:VERSION = "v5"
$env:VUS = "50"
$env:STOCK = "20"
$env:DURATION = "30s"
.\dev.ps1 bench fixed
```

UI: http://localhost:8088/ → **V5** column (also shows Redis stock / redis↔DB drift in compare API).

## Watch

- `flashsale_redis_db_drift` (Grafana / Prometheus)
- `flashsale_redis_gate_total{result=...}`
- Activity: `RECONCILE` lines when Redis is repaired
