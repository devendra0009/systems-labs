# Flash-sale v4.5 — plain Redis gate (no Lua)

**Need:** Same idea as v5 (fast counter in Redis, Postgres still stores the truth), but with **normal Redis commands** only.

You do **not** need Lua for this lab. Lua is optional sugar for v5.

## What is Lua? (one sentence)

Lua is a tiny programming language Redis can run **inside** Redis, so several steps become one atomic script. Skip it until you want fewer round-trips / no brief negative counter.

## Flow (v4.5)

```text
Reserve:
  1) Redis DECR          ← one atomic command
  2) If result < 0:
       Redis INCR        ← undo the overshoot
       → sold out
  3) Else persist products.stock -= 1 in Postgres
  4) If DB fails → Redis INCR (compensate)

Crash between 1 and 3 → Redis/DB may disagree
  → ReconciliationJob ~3s: Redis := DB stock (DB wins)
```

### Tiny analogy

`DECR` is like tearing one ticket off a roll (atomic).  
If the roll was already empty, you tore “−1” — so you **tape that ticket back** (`INCR`) and say “sold out.”

## Locks?

A Redis lock (`SET key NX PX …`) is another valid style: lock → read → write → unlock.  
We skipped locks here on purpose: **DECR + undo** is shorter and shows that a single Redis command is already atomic.

## Load-test

```powershell
.\dev.ps1 up
.\dev.ps1 app-local

$env:VERSION = "v45"   # or "v4.5"
$env:VUS = "50"
$env:STOCK = "20"
$env:DURATION = "30s"
.\dev.ps1 bench fixed
```

UI: **V4.5** tab — shows Redis stock / Redis−DB drift.

## Then read v5

v5 does the same job with a Lua script so “if stock &gt; 0 then DECR” never briefly goes negative and uses one Redis round-trip.
