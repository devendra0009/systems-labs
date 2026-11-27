package com.systemslab.flashsale.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "flashsale")
public record FlashSaleProperties(
    String productId,
    String productName,
    int initialStock,
    int reservationTtlSeconds,
    long raceWidenMs,
    long expiryFixedDelayMs,
    boolean jvmSyncEnabled,
    long reconcileFixedDelayMs,
    /** Which JVM this is (e.g. node-a / node-b) — shown in X-Lab-Instance + activity feed */
    String instanceId,
    boolean outboxPublisherEnabled,
    long outboxPublisherFixedDelayMs,
    String kafkaTopic,
    /**
     * Outbox relay under multi-node:
     * {@code naive} = bug (double-publish), {@code skip-locked} = row claim,
     * {@code shedlock} = only one node runs the job.
     */
    String outboxPublisherMode,
    /** Sleep after reading outbox rows (naive mode) so two nodes are more likely to collide */
    long outboxRaceWidenMs
) {}
