# Systems Lab

A spiral systems-design lab: build a tiny version, load-test it until it breaks, learn why, then ship the next version with one new technique. Repeat.

**What “spiral” means here:** each loop is *design → build → measure → break → decide*. Not feature-complete Agile sprints — intentional learning loops (closest idea: spiral / iterative incremental development).

## Layout

```
systems-lab/
├── README.md                 # this index
├── Makefile                  # (later) make up / bench / down
├── infra/                    # Docker Compose, Prometheus, Grafana
├── common/                   # shared metrics, tracing, bench-utils
├── loadtests/                # k6 scripts per module
├── docs/
│   ├── adr/                  # decision records (options → tradeoff → metric)
│   └── results/              # committed benchmark outputs + hardware
└── modules/
    ├── 01-flash-sale/
    ├── 02-redis-caching/
    ├── 03-kafka-pipeline/
    ├── 04-db-under-load/
    ├── 05-resilience/
    ├── 06-observability/
    ├── 07-rate-limiter/
    ├── 08-cell-router/
    ├── 09-realtime-board/
    └── 10-consensus-lite/
```

## Modules

| Module | One line | Status |
|--------|----------|--------|
| `01-flash-sale` | Limited stock vs many buyers — reserve / confirm / expire without overselling | **Lab ready** — portal → Module 01 · [journey](modules/01-flash-sale/JOURNEY.md) |
| `02-redis-caching` | Cache layers and invalidation under load | **P1–P6 live** — [README](modules/02-redis-caching/README.md) · portal → Module 02 |
| `03-kafka-pipeline` | Async pipeline and backpressure | **P1–P6 live** — [README](modules/03-kafka-pipeline/README.md) · portal → Module 03 |
| `04-db-under-load` | Indexes, connection pool exhaustion, N+1, lock waits, replica lag | **P1–P6 live** — [README](modules/04-db-under-load/README.md) · portal → Module 04 |
| `05-resilience` | Timeouts, retries + jitter, circuit breaker, bulkhead | Planned |
| `06-observability` | RED/USE metrics, structured logs, traces, SLOs | Planned |
| `07-rate-limiter` | Protect the system when traffic spikes | Planned |
| `08-cell-router` | Isolate blast radius with cells | Planned |
| `09-realtime-board` | Live updates at scale | Planned |
| `10-consensus-lite` | Agreement with a small consensus toy | Planned |

## Module 01 — flash-sale (planned spiral)

Skip Redis and virtual threads until the pain shows up. Plain HTML/CSS/JS frontend + Spring Boot backend later.

| Version | Technique | Goal |
|---------|-----------|------|
| **v1** | Naive read-modify-write (strategy A) | See oversell / races under concurrency |
| **v2** | Pessimistic row lock (strategy B) | Fix correctness; watch lock contention |
| **v3** | Optimistic version + retry (strategy C) | Compare retries vs locks |
| **v4** | Atomic conditional `UPDATE` (strategy D) | Often the sweet spot without Redis |
| **v5+** | Redis Lua gatekeeper, etc. (E/F) | Only after DB-only limits are clear |

**HLD (target):**  
`client (k6 / browser) → nginx (lb) → app nodes → Postgres (+ Redis later) → Prometheus / Grafana / cAdvisor`

## How we will work

1. Empty tree (this commit of structure) — **done**
2. Design docs for the next version (no code until you approve)
3. Implement that version only
4. Run tests, record results under `docs/results/`
5. Write ADRs under `docs/adr/` for settled tradeoffs
6. Start the next version so older ones stay runnable for comparison

### Module 01 v1 — run it

```text
.\dev.ps1 up
.\dev.ps1 app-local
# Portal  http://localhost:8088/
# Module1 http://localhost:8088/modules/01-flash-sale/index.html
# Module2 http://localhost:8088/modules/02-redis-caching/index.html
# Module3 http://localhost:8088/modules/03-kafka-pipeline/index.html
# Grafana http://localhost:3000 (admin/admin)
$env:VERSION="v1";  .\dev.ps1 bench fixed   # or v15 / v2 / v45 / v5
```


- Runbook: [modules/01-flash-sale/v1/README.md](modules/01-flash-sale/v1/README.md)
- Design: [modules/01-flash-sale/v1/DESIGN.md](modules/01-flash-sale/v1/DESIGN.md)
- ADRs: [docs/adr/](docs/adr/)

### Module 01 v1 — approve checklist

- [x] Requirements & assumptions look right
- [x] Allow negative stock for the demo
- [x] TTL = 30s and qty = 1 per reserve
- [x] Implementation started after “let start”
