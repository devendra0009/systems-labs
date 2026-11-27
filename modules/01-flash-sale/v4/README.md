# Flash-sale v4 — atomic conditional UPDATE

**One SQL statement is the whole gate:**

```sql
UPDATE products
SET stock = stock - 1, version = version + 1
WHERE id = ? AND stock > 0
```

- **1 row updated** → you reserved a unit  
- **0 rows** → sold out  

No Java read-then-write. No `FOR UPDATE`. No retry loop.

## vs earlier labs

| | Who “wins” a unit | Correct? |
|--|-------------------|----------|
| V1 naive | Race / oversell | No |
| V2 FOR UPDATE | Whoever gets the row lock first | Yes |
| V3 optimistic | Whoever commits matching version (others retry ≤12) | Yes |
| **V4 atomic** | Whoever’s UPDATE hits `stock > 0` first | Yes |

## Load-test

```powershell
$env:VERSION = "v4"
$env:VUS = "50"
$env:STOCK = "20"
$env:DURATION = "30s"
.\dev.ps1 bench fixed
```
