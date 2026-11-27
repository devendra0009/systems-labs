package com.systemslab.flashsale.web;

import java.time.Instant;
import java.util.UUID;

public record ReservationResponse(
    UUID reservationId,
    String productId,
    String status,
    Instant expiresAt
) {}
