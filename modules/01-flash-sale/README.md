# Module 01 — Flash-sale inventory

**One line:** Limited stock vs many concurrent buyers — reserve, confirm, expire — without overselling (eventually).

**Spiral:** each version is a runnable lesson. Start broken, measure, then add one technique.

| Version | Technique | Design | Code |
|---------|-----------|--------|------|
| **v1** | A — naive read-modify-write | [v1/DESIGN.md](v1/DESIGN.md) | Live tab on one server |
| **v1.5** | JVM `synchronized` gate | [v1.5/DESIGN.md](v1.5/DESIGN.md) | Live tab |
| **v2** | B — `SELECT FOR UPDATE` | [v2/README.md](v2/README.md) | Live tab |
| **v3** | C — optimistic version + retry | [v3/README.md](v3/README.md) | Live tab |
| **v4** | D — atomic `UPDATE … WHERE stock > 0` | [v4/README.md](v4/README.md) | Live tab |
| **v5** | E — Redis Lua gate + reconcile | [v5/README.md](v5/README.md) | Live tab (needs Redis) |

**UI:** http://localhost:8088/ — Compare all. APIs: `/api/lab/v1|…|v5/...`

**Also:** [v4.5 plain Redis](v45/README.md) · [HA 2-node + nginx](HA.md) · [Outbox → Kafka](KAFKA-OUTBOX.md)

## Docs for humans

- Full v1 design (requirements → 10x/100x): [v1/DESIGN.md](v1/DESIGN.md)
- Decision records: [docs/adr/](../../docs/adr/)
- Bench results template: [docs/results/01-flash-sale-v1-TEMPLATE.md](../../docs/results/01-flash-sale-v1-TEMPLATE.md)

## Planned run (after implement)

```text
make up MODULE=01
make bench MODULE=01 TEST=ramp
make down
```

## Stack (v1)

Java 21, Spring Boot, PostgreSQL 16, plain HTML/CSS/JS, Prometheus, Grafana, cAdvisor, k6.  
**Not in v1:** Redis, Kafka (outbox table only), virtual threads, nginx multi-node as the default path.
