# Module 01 — Flash-Sale — **v1.5 Design** (tiny)

**Status:** Teaching bridge between v1 (race) and v2 (DB row lock).  
**Goal:** Show that JVM `synchronized` *can* stop oversell on **one app process**, but **only if the lock wraps the whole DB transaction** (including commit).

---

## 0. What v1.5 is

| In v1.5 | Not in v1.5 |
|---------|-------------|
| Same APIs / UI / k6 / Postgres as v1 | Redis, virtual threads |
| Strategy A SQL (read-modify-write) still used | Strategy B `FOR UPDATE` (that's v2) |
| **JVM lock** around `reserve()` call | Multi-node safety |
| Config flag / profile to turn sync on | New product features |

**Run mode:** same codebase as v1, Spring profile **`v15`**:

```text
$env:SPRING_PROFILES_ACTIVE = "v15"
.\dev.ps1 app-local
```

---

## 1. The lesson (why this version exists)

You saw:

- `synchronized` on **controller** → often fixes drift  
- `synchronized` on **`@Transactional` service method** → breaks / still races under load  

### Wrong order (broken)

```text
START TX (take DB connection)
  → synchronized { work }
← unlock
COMMIT          ← other threads can read old stock here
```

High load: many threads take connections, then wait on the lock → **pool starvation**.

### Right order (v1.5)

```text
synchronized {
  START TX → work → COMMIT
}               ← unlock only after commit
```

Threads wait **before** taking a connection → pool stays healthy; next reader sees committed stock.

---

## 2. Design

```text
ReservationController
  → JvmSyncReservationGate.reserve(productId)
       synchronized (gate) {
         return ReservationService.reserve(productId);  // @Transactional inside
       }
```

- `ReservationService.reserve` stays `@Transactional` but **not** `synchronized`.  
- Gate is the only place that locks.  
- Confirm / expiry unchanged (still can race on stock return — OK for this tiny lesson; focus is reserve path).

---

## 3. Limits (honest)

| Limit | Meaning |
|-------|---------|
| One JVM only | Two app instances = two locks = oversell again |
| One global lock | All products serialize (fine for one SKU lab) |
| Not portfolio “prod” answer | v2 DB lock is the real distributed fix |

---

## 4. How to measure

Same k6 as v1:

```powershell
$env:VUS="50"; $env:STOCK="20"; $env:DURATION="30s"; .\dev.ps1 bench fixed
```

| Mode | Expect |
|------|--------|
| v1 (no sync) | `invariantDrift` >> 0 |
| v1.5 (profile `v15`) | `invariantDrift` ≈ 0 |
| Latency | May be higher (single-file queue) but fewer pool errors than bad sync |

Record in `docs/results/01-flash-sale-v1.5-TEMPLATE.md`.

---

## 5. Next

**v2** = `SELECT … FOR UPDATE` inside the transaction (DB is the lock). Same correctness goal, works across app nodes.
