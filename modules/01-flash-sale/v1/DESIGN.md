# Module 01 — Flash-Sale Inventory — **v1 Design**

**Status:** Implemented (v1 code under this folder). Design kept as the source of truth.  
**Version goal:** Ship the *simplest* broken-on-purpose path (strategy **A**: naive read-modify-write) so we can *see* overselling under load, measure it, and learn why.

**Technique name:** This build style is **spiral / iterative incremental** learning: each version adds one idea after the previous one fails in a measured way. (Agile is a broader team process; here we mean short learning loops.)

---

## 0. What is in v1 vs deferred

| In v1 | Deferred (later versions) |
|-------|---------------------------|
| Java 21 + Spring Boot | Virtual threads |
| PostgreSQL 16 | Redis (strategy E) |
| Strategy **A** only (naive RMW) | Strategies B–F |
| Platform thread pool (Tomcat default) | Connection-pool size sweep as a formal experiment |
| Idempotency via Postgres unique key | Redis idempotency store |
| Outbox **table** (empty seam, no Kafka consumer) | Kafka publish |
| 1 app node first (then optional 2–4) | nginx LB + multi-node chaos as primary path |
| Plain HTML/CSS/JS “Buy” page | Fancy UI |
| Prometheus + Grafana + cAdvisor | Full shared `common/` library polish |
| k6: baseline, ramp, spike (short soak) | Long soak + full chaos suite |

**Why skip Redis and virtual threads now?**  
If we add them first, every failure has three possible causes. v1 has one job: prove the **race** on stock decrement with a plain database and plain threads.

---

## 1. Requirements, assumptions, capacity estimate

### 1.1 Domain (plain words)

A **flash sale** = few items, many buyers at once.

Flow we care about:

1. **Reserve** — “hold one unit for me for a short time.”
2. **Confirm** — “I paid / I finish the order; turn the hold into a real order.”
3. **Expire** — “I never confirmed; put the unit back.”
4. **Sold out** — no units left to reserve.

**New words:**

- **Oversell** = we promised more units than we actually have (bug we want to *catch* in v1).
- **Idempotency** = same request sent twice (network retry) must not create two reservations. Like pressing “Buy” twice by accident.
- **Idempotency-Key** = a unique string the client sends in a header so the server can say “I already did this.”

### 1.2 Functional requirements (v1)

| ID | Requirement |
|----|-------------|
| F1 | `POST /api/v1/reservations` reserves 1 unit for a `productId` if stock allows |
| F2 | Client **must** send header `Idempotency-Key` |
| F3 | `POST /api/v1/reservations/{id}/confirm` turns a live reservation into an order |
| F4 | Background job expires reservations past `expires_at` and returns stock |
| F5 | `GET /api/v1/products/{id}` returns current stock (for UI / debugging) |
| F6 | Seed at least one hot product with small stock (e.g. **100** units) for demos; load tests may use **10** or **100** |

### 1.3 Non-functional targets (portfolio targets — v1 will **miss** some on purpose)

| Target | Portfolio goal | v1 expectation |
|--------|----------------|----------------|
| Oversells | **0** | **> 0 under concurrency** (success criteria for “bug demo”) |
| Duplicate orders / duplicate reservations for same key | **0** | **0** (idempotency still required) |
| p99 latency | < 200 ms at rated load | Measure; no hard gate yet |
| Errors when one app node dies | < 1% | Deferred (multi-node later) |
| Scaling 1→4 nodes | ≥ 80% efficiency | Deferred |

**v1 “pass” criteria (learning):**

1. Under concurrent reserve load, **oversell_count > 0** OR final `stock + active_reservations + confirmed > initial_stock` invariant breaks.
2. Same `Idempotency-Key` replay returns the **same** reservation response (no duplicate rows).
3. We can read metrics on Grafana and export a short results note under `docs/results/`.

### 1.4 Assumptions (every one stated)

| # | Assumption |
|---|------------|
| A1 | Runs on **one laptop** (Docker Desktop); numbers are for learning, not production SLAs |
| A2 | One region, one Postgres primary; no replicas |
| A3 | Clock skew between containers is small enough for expiry demos (seconds, not ms) |
| A4 | Clients are trusted for demos (no auth in v1) |
| A5 | Reserve quantity is always **1** per request in v1 |
| A6 | Reservation TTL default = **30 seconds** (short so expiry is easy to see) |
| A7 | “Confirm” does not call a real payment provider — confirm = API call |
| A8 | Outbox rows are written but **not** published anywhere in v1 |
| A9 | Strategy is fixed to **A** in config; no runtime switch yet |
| A10 | Frontend is a teaching UI; **k6** is the real load generator |
| A11 | Rated laptop load for capacity math = **~500–2000 reserve RPS** depending on machine (we will measure; math below uses placeholders you replace with your bench) |

### 1.5 Capacity estimate (with arithmetic)

We will **measure** `R_laptop` (successful reserve requests per second on your machine at the highest concurrency before error rate explodes). Then extrapolate.

**Symbols:**

- `R_laptop` = measured reserve throughput (req/s) on 1 app + 1 Postgres  
- `U` = CPU cores used by the bottleneck (often Postgres or app)  
- Target = **1,000,000 req/s** (thought experiment)

**Horizontal scaling (rough, ignores coordination cost):**

\[
N_{nodes} \approx \frac{1\,000\,000}{R_{laptop}}
\]

Example if `R_laptop = 2_000`:

\[
N_{nodes} \approx \frac{1\,000\,000}{2\,000} = 500 \text{ identical app+db “units”}
\]

That is **wrong in a good way**: it ignores that **one product row** in Postgres becomes a single hotspot. Flash-sale stock for *one* SKU does **not** scale linearly with app nodes — all nodes fight over the same row/counter.

**Hot-row bound (more honest):**

If each reserve needs ~1 round-trip to update one row, and Postgres can do about `T_row` contested updates/sec on that row (often hundreds to low thousands, machine-dependent):

\[
R_{one\_sku} \lesssim T_{row}
\]

To approach 1M RPS for **one** hot SKU you need a different design (sharding by product, in-memory / Redis gatekeeper, single-writer, etc.) — which is exactly why strategies E/F exist later.

**What you will fill in after v1 bench:**

```
R_laptop (reserve/s)     = ______
p99_ms                   = ______
oversell_count           = ______
T_row estimate           = ______
N_naive_for_1M           = 1e6 / R_laptop = ______
```

---

## 2. High-level design

### 2.1 Components (v1)

```text
[Browser HTML UI] ----\
                       +--> [Spring Boot App x1]
[k6 load scripts] ----/          |
                                 | JDBC
                                 v
                           [PostgreSQL 16]
                                 ^
[Prometheus] --scrape--> [App /actuator/prometheus]
[Grafana] ---reads-----> [Prometheus]
[cAdvisor] --container metrics--> [Prometheus]
```

**Later (not v1 primary):** nginx LB in front of App 1..n.

### 2.2 Request flows

#### Reserve (happy path — still racy inside)

```mermaid
sequenceDiagram
  participant C as Client
  participant API as ReservationController
  participant Idem as IdempotencyService
  participant RS as ReservationService
  participant Strat as NaiveStrategy_A
  participant DB as Postgres

  C->>API: POST /reservations + Idempotency-Key
  API->>Idem: claim key
  alt key already seen
    Idem-->>API: stored response
    API-->>C: replay HTTP response
  else new key
    Idem->>DB: INSERT idempotency row
    API->>RS: reserve(productId, key)
    RS->>Strat: tryDecrement(productId)
    Strat->>DB: SELECT stock
    Note over Strat,DB: GAP - other threads interleave here
    Strat->>DB: UPDATE stock = stock - 1
    RS->>DB: INSERT reservation + outbox
    RS->>Idem: store response body
    API-->>C: 201 Created
  end
```

#### Confirm

```mermaid
sequenceDiagram
  participant C as Client
  participant API as ReservationController
  participant CS as ConfirmService
  participant DB as Postgres

  C->>API: POST /reservations/{id}/confirm
  API->>CS: confirm(id)
  CS->>DB: load reservation
  alt missing or already confirmed
    API-->>C: 404 or 409
  else expired
    API-->>C: 410 Gone
  else live
    CS->>DB: mark CONFIRMED + insert order
    API-->>C: 200 OK
  end
```

#### Expire (background)

```mermaid
sequenceDiagram
  participant W as ExpiryWorker
  participant DB as Postgres

  loop every few seconds
    W->>DB: SELECT expired reservations FOR UPDATE SKIP LOCKED
    W->>DB: set status EXPIRED
    W->>DB: stock = stock + 1  (naive add - also racy in v1)
  end
```

#### Sold out

- Strategy reads stock ≤ 0 (or UPDATE affects 0 rows in later strategies) → API returns **409 Conflict** with body `SOLD_OUT`.

### 2.3 HLD diagram (target shape; Redis dashed = later)

```mermaid
flowchart LR
  clients[k6_and_Browser]
  nginx[nginx_LB_later]
  app[App_nodes_ReservationController]
  svc[InventoryService_and_Strategy]
  jobs[ExpiryWorker]
  pg[(Postgres)]
  redis[(Redis_later)]
  obs[Prometheus_Grafana_cAdvisor]

  clients --> nginx
  nginx --> app
  app --> svc
  svc --> pg
  jobs --> pg
  svc -.-> redis
  app --> obs
  pg --> obs
```

---

## 3. Low-level design

### 3.1 Modules / classes (responsibilities)

| Component | Responsibility | Notes |
|-----------|----------------|-------|
| `ReservationController` | Validate input, require `Idempotency-Key`, map results to HTTP | **No** business logic |
| `IdempotencyService` | Insert-first claim of key; replay stored response | Relies on **UNIQUE** constraint, not read-then-write |
| `InventoryStrategy` | Interface: `DecrementResult tryDecrement(productId)` | v1: only `NaiveReadModifyWriteStrategy` |
| `NaiveReadModifyWriteStrategy` | `SELECT stock` → if > 0 → `UPDATE stock = stock - 1` | **Intentionally racy** |
| `MeteredStrategy` | Decorator: timers/counters around strategy | Emits latency, outcomes |
| `ReservationService` | Orchestrates key + strategy + reservation row + outbox | Owns `@Transactional` boundary |
| `ConfirmService` | Live reservation → order; reject expired | |
| `ExpiryWorker` | Expire overdue holds; return stock | `FOR UPDATE SKIP LOCKED` for multi-node later |
| `ProductController` / static UI | Serve HTML and product stock | Teaching UI |

### 3.2 Threading model (v1)

- **Platform threads** only (Tomcat worker pool).
- No virtual threads.
- Expiry on Spring `@Scheduled` (one scheduler thread + DB work on that schedule).
- HikariCP default-ish pool size (document actual value in results); no formal sweep yet.

**Why this matters:** many HTTP threads will interleave on the same product row → lost updates.

### 3.3 Strategy A — locking / atomicity mechanism

**None.** Classic lost update:

```text
Thread-1: READ stock=1
Thread-2: READ stock=1
Thread-1: WRITE stock=0
Thread-2: WRITE stock=0   ← both “succeeded”; only 1 unit existed
```

Optional **teaching knob:** `flashsale.v1.raceWidenMs` sleep between read and write (default 0; set > 0 to make oversell easier to see on slow machines).

### 3.4 Idempotency design

1. Client sends `Idempotency-Key: <uuid>`.
2. `INSERT INTO idempotency_keys(key, ...)`; if unique violation → load stored status/body and replay.
3. After successful reserve, update the row with response JSON + HTTP status.
4. In-flight: second request with same key waits or gets `409`/`425` — **decision:** return **409** with `Idempotency-Key in progress` if row exists with `status=STARTED` and no body yet (simple v1).

### 3.5 Reservation expiry

- On reserve: `expires_at = now() + ttl`.
- Worker every **2s**: claim expired `PENDING` rows with `FOR UPDATE SKIP LOCKED`, set `EXPIRED`, increment stock by 1 (naive increment in v1 — can also race; acceptable for learning).

### 3.6 Error handling (API mapping)

| Situation | HTTP | Body code |
|-----------|------|-----------|
| Missing Idempotency-Key | 400 | `MISSING_IDEMPOTENCY_KEY` |
| Validation error | 400 | `BAD_REQUEST` |
| Sold out | 409 | `SOLD_OUT` |
| Idempotency in progress | 409 | `IDEMPOTENCY_IN_PROGRESS` |
| Confirm expired | 410 | `RESERVATION_EXPIRED` |
| Confirm not found | 404 | `NOT_FOUND` |
| Confirm already done | 409 | `ALREADY_CONFIRMED` |
| Unhandled | 500 | `INTERNAL` |

### 3.7 API contracts (v1)

**Reserve**

```http
POST /api/v1/reservations
Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000
Content-Type: application/json

{"productId":"sku-hot-1"}
```

```json
201
{
  "reservationId": "…",
  "productId": "sku-hot-1",
  "status": "PENDING",
  "expiresAt": "2026-11-20T11:00:30Z"
}
```

**Confirm**

```http
POST /api/v1/reservations/{reservationId}/confirm
```

```json
200
{
  "orderId": "…",
  "reservationId": "…",
  "productId": "sku-hot-1",
  "status": "CONFIRMED"
}
```

**Product**

```http
GET /api/v1/products/sku-hot-1
```

```json
200
{"productId":"sku-hot-1","name":"Hot Gadget","stock":42}
```

### 3.8 Frontend (v1)

Single page `index.html` + `app.js` + `styles.css`:

- Show product name + stock (poll every 1s).
- Button **Reserve** → generate UUID key → POST reserve → show reservation id + expiry.
- Button **Confirm** for last reservation.
- Big red banner when metrics/debug endpoint or stock goes negative (if we expose debug stock).

No framework — plain HTML/CSS/JS as requested.

---

## 4. ER diagram and DDL

### 4.1 ER (logical)

```mermaid
erDiagram
  products ||--o{ reservations : has
  reservations ||--o| orders : becomes
  products ||--o{ outbox : "stock_events seam"
  idempotency_keys ||--o| reservations : "may reference"

  products {
    text id PK
    text name
    int stock
    timestamptz updated_at
  }

  reservations {
    uuid id PK
    text product_id FK
    text status
    timestamptz expires_at
    timestamptz created_at
  }

  orders {
    uuid id PK
    uuid reservation_id FK
    text product_id FK
    timestamptz created_at
  }

  idempotency_keys {
    text key PK
    text request_hash
    int response_status
    jsonb response_body
    text status
    timestamptz created_at
  }

  outbox {
    uuid id PK
    text aggregate_type
    text aggregate_id
    text event_type
    jsonb payload
    timestamptz created_at
    timestamptz published_at
  }
```

### 4.2 DDL (with why)

```sql
-- Products: one row per SKU. stock is the contested counter.
CREATE TABLE products (
  id          TEXT PRIMARY KEY,
  name        TEXT NOT NULL,
  stock       INT  NOT NULL CHECK (stock >= 0),  -- v1 may VIOLATE under race if we relax this; see note
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- NOTE for v1 learning:
-- Option 1 (stricter): keep CHECK (stock >= 0) → some threads get DB errors instead of silent oversell.
-- Option 2 (clearer demo): allow stock to go negative by omitting CHECK, so oversell is visible as stock < 0.
-- Design choice for v1: OMIT check on stock sign so Grafana can show negative stock; document in ADR.
-- Still reject reserve when SELECT sees stock <= 0 (app-level), which is not safe under concurrency.

CREATE TABLE reservations (
  id           UUID PRIMARY KEY,
  product_id   TEXT NOT NULL REFERENCES products(id),
  status       TEXT NOT NULL CHECK (status IN ('PENDING','CONFIRMED','EXPIRED')),
  expires_at   TIMESTAMPTZ NOT NULL,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_reservations_expiry
  ON reservations (status, expires_at)
  WHERE status = 'PENDING';  -- why: expiry worker only scans live holds

CREATE TABLE orders (
  id              UUID PRIMARY KEY,
  reservation_id  UUID NOT NULL UNIQUE REFERENCES reservations(id), -- why: one order per reservation
  product_id      TEXT NOT NULL REFERENCES products(id),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE idempotency_keys (
  key              TEXT PRIMARY KEY,              -- why: insert-first claim
  request_hash     TEXT NOT NULL,
  status           TEXT NOT NULL CHECK (status IN ('STARTED','DONE')),
  response_status  INT,
  response_body    JSONB,
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Kafka seam: write events here; no publisher in v1
CREATE TABLE outbox (
  id              UUID PRIMARY KEY,
  aggregate_type  TEXT NOT NULL,
  aggregate_id    TEXT NOT NULL,
  event_type      TEXT NOT NULL,
  payload         JSONB NOT NULL,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  published_at    TIMESTAMPTZ
);
CREATE INDEX idx_outbox_unpublished
  ON outbox (created_at)
  WHERE published_at IS NULL;  -- why: future publisher poll
```

**Invariant we will measure (should hold if correct; v1 will break it):**

```text
products.stock
  + count(reservations PENDING)
  + count(orders)
  == initial_stock
  (for a single-product test with no other writes)
```

---

## 5. Metrics (names, types, labels, panels)

### 5.1 Metric catalog (v1)

| Name | Type | Labels | Meaning |
|------|------|--------|---------|
| `flashsale_reserve_total` | counter | `outcome=success\|sold_out\|error` | Reserve attempts |
| `flashsale_reserve_latency_seconds` | timer/summary | `outcome` | End-to-end reserve in app |
| `flashsale_strategy_latency_seconds` | timer | `strategy=naive_rmw` | Time inside strategy |
| `flashsale_confirm_total` | counter | `outcome=success\|expired\|error` | Confirms |
| `flashsale_expiry_total` | counter | `outcome=success\|error` | Expiry runs |
| `flashsale_idempotency_replay_total` | counter | — | Replayed keys |
| `flashsale_oversell_gauge` | gauge | `product_id` | `max(0, -(stock))` or computed drift |
| `flashsale_stock_gauge` | gauge | `product_id` | Current stock |
| `flashsale_invariant_drift` | gauge | `product_id` | `stock+pending+orders - initial` |

Use Micrometer → Prometheus. JVM + Hikari + HTTP metrics come free via Actuator.

### 5.2 Dashboard panels (one Grafana JSON later; same layout every module)

1. Reserve RPS (success vs sold_out vs error)  
2. Reserve p50 / p99 latency  
3. Stock gauge + invariant drift (big number — **the v1 money shot**)  
4. Idempotency replays  
5. JVM threads / Hikari active connections  
6. cAdvisor: CPU / memory for app + Postgres containers  

---

## 6. Load-test plan (v1)

**Tool:** k6 under `loadtests/01-flash-sale/` (scripts added at implement time).

| Test | Shape | What we record |
|------|-------|----------------|
| **Baseline** | 1–5 VUs, 1–2 min, single product | Latency, zero/near-zero oversell expected at tiny load |
| **Ramp** | 0 → N VUs over 5 min | When drift appears; RPS vs p99 curve |
| **Spike** | Sudden jump to high VUs for 30–60s | Oversell size; error rate |
| **Soak** | Medium load 15–30 min (short in v1) | Memory leaks; drift growth |
| **Chaos** | Kill app container mid-spike (optional v1) | Duplicate keys behavior; data after restart |

**Always record:** hardware (CPU model, RAM), Docker resources, `R_laptop`, p99, oversell/drift, git commit, strategy=`naive_rmw`, pool size, VU count.

**How to run (planned Make targets):**

```text
make up MODULE=01          # postgres + obs (+ app when built)
make bench MODULE=01 TEST=ramp
make down
```

---

## 7. Decision records (v1 scope)

Full ADRs live under `docs/adr/`. Summary:

| Decision | Options | v1 choice | Settled by (metric) |
|----------|---------|-----------|---------------------|
| Stock decrement | A–F | **A** (naive) | Oversell count — we **want** > 0 to prove the bug |
| Thread model | Platform vs virtual | **Platform** | Throughput / p99 (compare later) |
| Connection pool size | Sweep | **Default documented** | Peak of throughput curve (later) |
| Idempotency store | Postgres vs Redis | **Postgres** | Duplicate rate; latency added |
| Redis gatekeeper | D alone vs E | **N/A in v1** | DB load, drift, p99 under spike (later) |
| Negative stock visibility | CHECK ≥ 0 vs allow negative | **Allow negative** | Clarity of oversell demo |

---

## 8. What breaks first at 10x and 100x

Assume baseline measured `R` and pool size `P`.

### ~10× load

| What breaks first | Why | What we'd change next |
|-------------------|-----|------------------------|
| **Correctness (oversell)** already broken | Lost updates amplify | Strategy B/C/D |
| Hikari pool wait / 500s | Threads blocked on connections | Raise pool carefully or reduce workers |
| p99 latency | Lock/row contention + queueing | Faster path (D) or cache gate (E) |
| Expiry lag | Worker can't keep up | Batch size; more workers; SKIP LOCKED |

### ~100× load

| What breaks first | Why | What we'd change |
|-------------------|-----|------------------|
| **Single hot row** in Postgres | All traffic on one SKU | Shard / Redis counter / single-writer (E/F) |
| Postgres CPU / WAL | Every reserve = writes | Batching, async persist (E), read replicas won't fix writes |
| App GC / thread exhaustion | Platform threads × blocking JDBC | Virtual threads **or** reactive **after** correctness |
| Idempotency table churn | One write per request | TTL/cleanup job; Redis store experiment |

**Extrapolating to 1M RPS:** not “500 more laptops with strategy A.” Strategy A gets **more wrong** as concurrency rises. Capacity math must switch from “app RPS” to “contended updates per SKU” and then to partitioned designs.

---

## 9. Failure modes (v1 handling)

| Failure | Handling in v1 |
|---------|----------------|
| Double submit same key | Idempotency unique constraint + replay |
| Client crashes after reserve | TTL expiry returns stock |
| Confirm after expiry | 410 |
| App crash mid-transaction | DB transaction rolls back; key may stay STARTED → client retries with new key or we add cleanup later |
| Oversell | **Not prevented** — measured |
| Outbox never published | Expected in v1 |

---

## 10. Implementation order (after you approve)

1. `infra/` Docker Compose: Postgres, Prometheus, Grafana, cAdvisor (no Redis).  
2. Spring Boot app skeleton + Flyway DDL + seed product.  
3. Idempotency + Strategy A + Reserve/Confirm + ExpiryWorker.  
4. Actuator metrics + Grafana dashboard JSON.  
5. Static HTML UI.  
6. k6 scripts + `docs/results/01-flash-sale-v1-TEMPLATE.md`.  

**Still no code until you say this design is approved** (and note any changes you want).
