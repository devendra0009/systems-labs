# Outbox → Kafka (basic + multi-node)

## Flow

```text
Reserve/Confirm TX → INSERT outbox (published_at NULL)
OutboxPublisherJob  → Kafka topic flashsale.events → published_at = now()
LabEventConsumer    → activity KAFKA_CONSUME (teaching listener)
```

## Reproduce double-publish (HA)

Same consumer **group** on both nodes: each Kafka **record** is consumed once.  
If both nodes **publish** the same outbox row → **two records** (same `outboxId`) → consume runs **twice**.

```powershell
# stop app-local if it owns :8088
$env:FLASHSALE_OUTBOX_PUBLISHER_MODE = "naive"
$env:FLASHSALE_OUTBOX_RACE_WIDEN_MS = "150"   # makes the race easy to hit
.\dev.ps1 up-ha

# Reserve once (UI or curl). Then:
docker logs systems-lab-flashsale-a 2>&1 | Select-String "OUTBOX_PUBLISH"
docker logs systems-lab-flashsale-b 2>&1 | Select-String "OUTBOX_PUBLISH"
# Same outboxId on node-a AND node-b = bug

docker exec -it systems-lab-kafka /opt/kafka/bin/kafka-console-consumer.sh `
  --bootstrap-server localhost:9092 --topic flashsale.events --from-beginning
# Two JSON lines with the same outboxId
```

## Strategies (pick one — or combine)

| Mode / idea | What it does | Pros | Cons |
|-------------|--------------|------|------|
| **`naive`** (default) | Both nodes SELECT then publish | Shows the bug | Duplicates |
| **`skip-locked`** | `SELECT … FOR UPDATE SKIP LOCKED` then publish | Both nodes share work; no duplicate rows | Holds row lock during Kafka send (lab OK; prod often “claim then send”) |
| **`shedlock`** | DB lock so **only one** node runs the job | Simple; one publisher | No parallel publish throughput |
| **Single publisher** | Only node-a enables the job | Simplest ops | Failover = manual/config |
| **Idempotent consumer** | Dedupe by `outboxId` when handling | Safety net if duplicates slip through | Doesn’t stop double publish |
| **CDC (Debezium)** | Stream DB changes → Kafka | No poller race | More infra |

**Lab default path:** see bug with `naive` → fix with `skip-locked` or `shedlock`.

```powershell
# Fix A — row claim (like v2, but SKIP LOCKED so nodes don't wait on each other)
$env:FLASHSALE_OUTBOX_PUBLISHER_MODE = "skip-locked"
.\dev.ps1 up-ha

# Fix B — only one scheduler wins each tick
$env:FLASHSALE_OUTBOX_PUBLISHER_MODE = "shedlock"
.\dev.ps1 up-ha
```

## Ports

| Who | Bootstrap |
|-----|-----------|
| App on your PC | `localhost:9092` |
| App in Docker | `kafka:9093` |
