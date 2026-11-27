package com.systemslab.pipeline;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Module 03 lab consumer — partner work, optional idempotency (P4), poison/DLQ (P5).
 */
@Component
public class PipelineLabConsumer {

  private static final Logger log = LoggerFactory.getLogger(PipelineLabConsumer.class);

  private final PipelineLabService pipeline;

  public PipelineLabConsumer(PipelineLabService pipeline) {
    this.pipeline = pipeline;
    log.info("M03 pipeline consumer ready — topic={}", PipelineLabService.TOPIC);
  }

  @KafkaListener(
      topics = PipelineLabService.TOPIC,
      // v2: fresh offsets if an older poison (DLQ off) froze the previous group
      groupId = "m03-pipeline-lab-v2")
  public void onJob(String message) {
    boolean protect = pipeline.isIdempotentConsumer();
    try {
      pipeline.handleConsume(message, protect);
    } catch (PoisonPillException e) {
      // Without DLQ: rethrow so Kafka retries the same record (partition looks "stuck").
      // Prefer P5 "Run STUCK" scenario for a safe demo; live poison+DLQ OFF can freeze this group.
      log.error(
          "M03 POISON stuck jobId={} dlqEnabled={} — broker will retry this offset",
          e.getJobId(),
          pipeline.isDlqEnabled());
      throw e;
    }
  }
}
