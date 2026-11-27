package com.systemslab.flashsale.kafka;

import com.systemslab.flashsale.activity.ActivityLog;
import com.systemslab.flashsale.config.FlashSaleProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Tiny lab consumer — proves something can listen without touching our DB.
 * In real life this would be another service (email, analytics, …).
 */
@Component
@ConditionalOnProperty(prefix = "flashsale", name = "outbox-publisher-enabled", havingValue = "true")
public class LabEventConsumer {

  private static final Logger log = LoggerFactory.getLogger(LabEventConsumer.class);

  private final ActivityLog activityLog;

  public LabEventConsumer(ActivityLog activityLog, FlashSaleProperties props) {
    this.activityLog = activityLog;
    log.info("Lab Kafka consumer ready — topic={}", props.kafkaTopic());
  }

  @KafkaListener(topics = "${flashsale.kafka-topic:flashsale.events}")
  public void onEvent(String message) {
    // Same consumer group across HA nodes → each Kafka *record* is handled once.
    // Double-publish creates two records with the same outboxId → you see consume twice.
    log.info("KAFKA_CONSUME {}", message);
    String shortMsg = message.length() > 180 ? message.substring(0, 180) + "…" : message;
    activityLog.record("-", "KAFKA_CONSUME", shortMsg, null, "kafka-consumer", null);
  }
}
