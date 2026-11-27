package com.systemslab.flashsale.job;

import com.systemslab.flashsale.activity.ActivityLog;
import com.systemslab.flashsale.config.FlashSaleProperties;
import io.micrometer.core.instrument.MeterRegistry;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Outbox → Kafka relay.
 *
 * <p>Modes ({@code flashsale.outbox-publisher-mode}):
 * <ul>
 *   <li>{@code naive} — both HA nodes can publish the same row (lab bug)</li>
 *   <li>{@code skip-locked} — {@code FOR UPDATE SKIP LOCKED} claims rows (shared work)</li>
 *   <li>{@code shedlock} — only one node runs this job at a time</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(prefix = "flashsale", name = "outbox-publisher-enabled", havingValue = "true")
public class OutboxPublisherJob {

  private static final Logger log = LoggerFactory.getLogger(OutboxPublisherJob.class);

  private final JdbcTemplate jdbc;
  private final KafkaTemplate<String, String> kafka;
  private final ActivityLog activityLog;
  private final MeterRegistry registry;
  private final TransactionTemplate tx;
  private final LockingTaskExecutor lockingTaskExecutor;
  private final String topic;
  private final String mode;
  private final String instanceId;
  private final long raceWidenMs;

  public OutboxPublisherJob(
      JdbcTemplate jdbc,
      KafkaTemplate<String, String> kafka,
      ActivityLog activityLog,
      MeterRegistry registry,
      TransactionTemplate tx,
      LockingTaskExecutor lockingTaskExecutor,
      FlashSaleProperties props) {
    this.jdbc = jdbc;
    this.kafka = kafka;
    this.activityLog = activityLog;
    this.registry = registry;
    this.tx = tx;
    this.lockingTaskExecutor = lockingTaskExecutor;
    this.topic = props.kafkaTopic();
    this.mode = normalizeMode(props.outboxPublisherMode());
    this.instanceId = props.instanceId() == null || props.instanceId().isBlank()
        ? "local"
        : props.instanceId();
    this.raceWidenMs = Math.max(0, props.outboxRaceWidenMs());
    log.info("Outbox publisher mode={} instance={}", this.mode, this.instanceId);
  }

  @Scheduled(fixedDelayString = "${flashsale.outbox-publisher-fixed-delay-ms:1000}")
  public void publishBatch() {
    switch (mode) {
      case "shedlock" -> runWithShedLock();
      case "skip-locked" ->
          // Hold row locks during send — fine for lab; prod often "claim then send".
          tx.executeWithoutResult(status -> publishAll(loadSkipLocked()));
      default -> {
        List<Map<String, Object>> rows = loadNaive();
        widenRaceWindow(rows.size());
        publishAll(rows);
      }
    }
  }

  private void runWithShedLock() {
    try {
      lockingTaskExecutor.executeWithLock(
          (LockingTaskExecutor.Task) () -> publishAll(loadNaive()),
          new LockConfiguration(
              Instant.now(),
              "outboxPublisher",
              Duration.ofSeconds(30),
              Duration.ofMillis(200)));
    } catch (Throwable t) {
      log.warn("ShedLock outbox run failed: {}", t.getMessage());
    }
  }

  private List<Map<String, Object>> loadNaive() {
    return jdbc.queryForList(
        """
        SELECT id, aggregate_id, event_type, payload::text AS payload
        FROM outbox
        WHERE published_at IS NULL
        ORDER BY created_at
        LIMIT 50
        """);
  }

  private List<Map<String, Object>> loadSkipLocked() {
    return jdbc.queryForList(
        """
        SELECT id, aggregate_id, event_type, payload::text AS payload
        FROM outbox
        WHERE published_at IS NULL
        ORDER BY created_at
        LIMIT 50
        FOR UPDATE SKIP LOCKED
        """);
  }

  private void publishAll(List<Map<String, Object>> rows) {
    for (Map<String, Object> row : rows) {
      UUID id = (UUID) row.get("id");
      String key = String.valueOf(row.get("aggregate_id"));
      String eventType = String.valueOf(row.get("event_type"));
      String payload = String.valueOf(row.get("payload"));

      String message =
          "{\"eventType\":\""
              + eventType
              + "\",\"outboxId\":\""
              + id
              + "\",\"payload\":"
              + payload
              + "}";

      try {
        kafka.send(topic, key, message).get();

        log.info(
            "OUTBOX_PUBLISH instance={} mode={} outboxId={} eventType={}",
            instanceId,
            mode,
            id,
            eventType);
        activityLog.record(
            "-",
            "OUTBOX_PUBLISH",
            eventType + " outboxId=" + id + " → " + topic,
            null,
            "outbox-publisher",
            null);
        registry.counter("flashsale.outbox.publish", "outcome", "success", "event_type", eventType)
            .increment();

        jdbc.update(
            "UPDATE outbox SET published_at = now() WHERE id = ? AND published_at IS NULL",
            id);
      } catch (Exception e) {
        registry.counter("flashsale.outbox.publish", "outcome", "error", "event_type", eventType)
            .increment();
        log.warn("Outbox publish failed id={}: {}", id, e.getMessage());
        return;
      }
    }
  }

  private void widenRaceWindow(int rowCount) {
    if (raceWidenMs <= 0 || rowCount == 0) {
      return;
    }
    try {
      Thread.sleep(raceWidenMs);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static String normalizeMode(String raw) {
    if (raw == null || raw.isBlank()) {
      return "naive";
    }
    String m = raw.trim().toLowerCase(Locale.ROOT);
    return switch (m) {
      case "skip-locked", "skiplocked", "skip_locked", "for-update", "for_update" -> "skip-locked";
      case "shedlock", "shed-lock", "lock" -> "shedlock";
      default -> "naive";
    };
  }
}
