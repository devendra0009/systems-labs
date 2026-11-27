package com.systemslab.flashsale.activity;

import java.time.Instant;
import java.util.UUID;

public record ActivityEvent(
    long id,
    Instant at,
    String labVersion,
    String kind,
    String message,
    String productId,
    String client,
    String reservationId,
    String instanceId
) {

  public static ActivityEvent of(
      long id,
      String labVersion,
      String kind,
      String message,
      String productId,
      String client,
      UUID reservationId,
      String instanceId) {
    return new ActivityEvent(
        id,
        Instant.now(),
        labVersion == null ? "-" : labVersion,
        kind,
        message,
        productId,
        client == null || client.isBlank() ? "unknown" : client,
        reservationId == null ? null : reservationId.toString(),
        instanceId == null || instanceId.isBlank() ? "local" : instanceId);
  }
}
