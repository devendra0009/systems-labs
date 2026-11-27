# Flash-sale v1.5 — JVM synchronized (correct order)

Now served **side by side** with v1 and v2 on one server (middle column in the UI).

## Run

```powershell
cd D:\project\systemLabProj
.\dev.ps1 up
.\dev.ps1 app-local
```

Open http://localhost:8088/ → **Compare all** or the **V1.5** tab.

## Load-test only this lane

```powershell
$env:VERSION = "v15"
$env:VUS = "50"
$env:STOCK = "20"
$env:DURATION = "30s"
.\dev.ps1 bench fixed
```

Expect `invariantDrift ≈ 0` (unlike `VERSION=v1`).

## Docs

- [DESIGN.md](DESIGN.md)
- [WHAT-IS-IN-THIS-VERSION.md](WHAT-IS-IN-THIS-VERSION.md)
- ADR: [docs/adr/0007-jvm-synchronized-gate.md](../../../docs/adr/0007-jvm-synchronized-gate.md)
