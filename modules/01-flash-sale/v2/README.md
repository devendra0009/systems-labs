# Flash-sale v2 — pessimistic `FOR UPDATE`

Yes — vs naive read/write, the important SQL difference is:

```sql
SELECT stock FROM products WHERE id = ? FOR UPDATE
```

inside the **same transaction** as the `UPDATE` + reservation insert.

That holds the row so another transaction cannot read/write it until commit.

## Compare

| | V1 naive | V2 pessimistic |
|--|----------|----------------|
| Read | `SELECT stock` | `SELECT stock … FOR UPDATE` |
| Then | `UPDATE stock = ?` | same idea |
| Concurrent writers | race / oversell | wait in line (correct) |

## Load-test

```powershell
$env:VERSION = "v2"
$env:VUS = "50"
$env:STOCK = "20"
$env:DURATION = "30s"
.\dev.ps1 bench fixed
```
