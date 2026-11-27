# Flash-sale v1 — naive read-modify-write

Intentionally racy stock decrement so you can **see oversell** under load.

## Prerequisites

- Docker Desktop running (Postgres, Prometheus, Grafana, cAdvisor)
- JDK **21+** (JDK 22 works) for local `mvn` runs
- [k6](https://k6.io/docs/get-started/installation/) for load tests

## Quick start

```text
# from repo root
make up                 # start infra
make app-local          # OR: cd modules/01-flash-sale/v1 && mvn spring-boot:run
```

Open:

- UI: http://localhost:8088/  *(8080 is Jenkins on this machine)*
- Product API: http://localhost:8088/api/v1/products/sku-hot-1
- Prometheus metrics: http://localhost:8088/actuator/prometheus
- Grafana: http://localhost:3000 (admin / admin) → dashboard **01 Flash Sale v1**

## Make it break (load test)

```text
make bench TEST=ramp
# or: k6 run loadtests/01-flash-sale/spike.js
```

After the run, check `invariantDrift` in the teardown log or UI. **Non-zero drift = oversell / lost updates.**

To make the race easier on a fast machine:

```text
set FLASHSALE_RACE_WIDEN_MS=5
mvn spring-boot:run
```

## Reset between runs

```text
make reset-stock
# or click "Reset stock to 100" in the UI
```

## Teaching knobs (`application.yml` / env)

| Knob | Env | Default | Meaning |
|------|-----|---------|---------|
| Initial stock | `FLASHSALE_INITIAL_STOCK` | 100 | Seed stock |
| Reservation TTL | `FLASHSALE_RESERVATION_TTL_SECONDS` | 30 | Hold lifetime |
| Race widen | `FLASHSALE_RACE_WIDEN_MS` | 0 | Sleep between SELECT and UPDATE |

## Docs

- [DESIGN.md](DESIGN.md)
- [WHAT-IS-IN-THIS-VERSION.md](WHAT-IS-IN-THIS-VERSION.md)
