package com.systemslab.pipeline;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Module 03 P2 — relays unpublished {@code m03_outbox} rows to Kafka.
 * Always on (unlike Module 01’s optional flash-sale outbox publisher).
 */
@Component
public class PipelineOutboxPublisher {

  private static final Logger log = LoggerFactory.getLogger(PipelineOutboxPublisher.class);

  private final JdbcTemplate jdbc;
  private final KafkaTemplate<String, String> kafka;
  private final PipelineLabService pipeline;

  public PipelineOutboxPublisher(
      JdbcTemplate jdbc, KafkaTemplate<String, String> kafka, PipelineLabService pipeline) {
    this.jdbc = jdbc;
    this.kafka = kafka;
    this.pipeline = pipeline;
  }

  @Scheduled(fixedDelayString = "${flashsale.pipeline-outbox-fixed-delay-ms:500}")
  public void publishBatch() {
    if (pipeline.isOutboxRelayPaused()) {
      return;
    }
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            """
            SELECT id, order_id, payload
            FROM m03_outbox
            WHERE published_at IS NULL
            ORDER BY created_at
            LIMIT 50
            """);
    for (Map<String, Object> row : rows) {
      UUID id = (UUID) row.get("id");
      UUID orderId = (UUID) row.get("order_id");
      String payload = String.valueOf(row.get("payload"));
      try {
        kafka.send(PipelineLabService.TOPIC, orderId.toString(), payload).get();
        jdbc.update(
            "UPDATE m03_outbox SET published_at = now() WHERE id = ? AND published_at IS NULL",
            id);
        pipeline.markOutboxPublished();
        log.info("M03_OUTBOX_PUBLISH outboxId={} orderId={}", id, orderId);
      } catch (Exception e) {
        log.warn("M03 outbox publish failed id={}: {}", id, e.getMessage());
        return;
      }
    }
  }
}
