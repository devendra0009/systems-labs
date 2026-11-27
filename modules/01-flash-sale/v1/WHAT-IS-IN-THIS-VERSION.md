# What is in flash-sale **v1**

Read this if you only want the short list.

## Goal

Show the **oversell bug** when many threads do: read stock → decide → write stock, without locking or atomic SQL.

## Included

- Reserve / confirm / expire APIs (design)
- Idempotency-Key via **Postgres** unique row
- Strategy **A** only
- Platform threads
- Outbox **table** (no Kafka)
- Metrics + Grafana panel plan
- k6 test plan (baseline, ramp, spike, short soak)
- Tiny HTML UI plan

## Not included

- Redis
- Virtual threads
- Strategies B–F
- Real payments
- Auth
- nginx load balancer as required path

## How we will know v1 “worked”

1. Under load, stock/invariant **drifts** (oversell visible).  
2. Replayed Idempotency-Key does **not** create a second reservation.  
3. Results file filled under `docs/results/`.

## Approve checklist (you)

- [x] Requirements & assumptions look right  
- [x] Happy with “allow negative stock” for the demo  
- [x] Happy with TTL = 30s and qty = 1 per reserve  
- [x] Implementation shipped — see [README.md](README.md)
