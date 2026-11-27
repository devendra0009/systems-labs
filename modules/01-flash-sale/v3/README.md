# Flash-sale v3 — optimistic version + retry

**Idea:** don’t lock the row while you work. Read `stock` + `version`, then:

```sql
UPDATE products
SET stock = stock - 1, version = version + 1
WHERE id = ? AND version = ? AND stock > 0
```

If **0 rows** updated, someone else changed the row first → **retry**.

## vs V2

| | V2 `FOR UPDATE` | V3 optimistic |
|--|-----------------|---------------|
| While busy | Others **wait** on the row | Others can try; losers **retry** |
| Drift | ≈ 0 | ≈ 0 (if retries succeed) |
| Metric to watch | lock wait / latency | `flashsale_optimistic_retries_total` |

## Load-test

```powershell
$env:VERSION = "v3"
$env:VUS = "50"
$env:STOCK = "20"
$env:DURATION = "30s"
.\dev.ps1 bench fixed
```
