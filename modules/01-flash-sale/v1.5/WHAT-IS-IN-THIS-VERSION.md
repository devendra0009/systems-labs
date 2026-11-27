# What is in flash-sale **v1.5**

## Goal

Prove: **JVM `synchronized` only works if it wraps commit**, not if it sits under `@Transactional`.

## Included

- Same app as v1  
- `JvmSyncReservationGate` — correct lock order  
- Profile `v15` → `flashsale.jvm-sync-enabled=true`  
- Docs + ADR + results template  

## Not included

- `SELECT FOR UPDATE` (v2)  
- Redis / virtual threads  
- Per-product lock striping  

## How to run

```powershell
cd D:\project\systemLabProj
$env:SPRING_PROFILES_ACTIVE = "v15"
.\dev.ps1 app-local
```

UI still http://localhost:8088/ — watch drift under the same k6 recipe that broke v1.

## Pass criteria

1. Same load that produced drift in v1 → drift ≈ 0 in v1.5  
2. You can explain why service-level `@Transactional synchronized` was wrong  
