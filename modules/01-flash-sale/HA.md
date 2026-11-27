# HA run mode — 2 nodes + nginx (not a new lab version)

**What this is:** same code (v1…v5), two JVMs, one front door.

## What is nginx doing?

**Yes — here nginx is a load balancer** (reverse proxy):

```text
browser / k6  →  nginx :8088  →  node-a  or  node-b  (round-robin)
                      ↓
              shared Postgres + Redis
```

It does **not** fix stock logic. It only **spreads requests** across two app processes.

### Other options (same job)

| Tool | Role |
|------|------|
| **nginx** | Common reverse proxy / LB (what we use) |
| HAProxy | Classic TCP/HTTP load balancer |
| Traefik / Caddy | Auto-config friendly proxies |
| Cloud LB | AWS ALB, GCP LB, etc. |
| No LB | Point k6 at both URLs yourself |

## Run

```powershell
# stop .\dev.ps1 app-local if it owns :8088
.\dev.ps1 up-ha
# UI still http://localhost:8088/ — watch "Last response from JVM: node-a|node-b"

$env:VERSION = "v15"
$env:VUS = "40"
$env:STOCK = "20"
.\dev.ps1 bench fixed
# → v15 often drifts (synchronized is per JVM)

$env:VERSION = "v4"   # or v45 / v5
.\dev.ps1 reset-stock
.\dev.ps1 bench fixed
# → should stay consistent (shared DB / Redis)

.\dev.ps1 down-ha   # or .\dev.ps1 down
```

## What you should learn

| Version | Under 2 nodes |
|---------|----------------|
| **v1.5** | Breaks / can oversell — lock lives inside one process |
| **v2–v4** | OK — Postgres is the shared lock |
| **v4.5 / v5** | OK — Redis is shared |

**Note:** the in-memory activity feed is **per node**, so the UI log can look incomplete under HA. Trust **stock / drift** (Postgres) for the verdict.
