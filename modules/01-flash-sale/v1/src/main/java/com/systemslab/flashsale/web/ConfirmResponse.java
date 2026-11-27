package com.systemslab.flashsale.web;

import java.util.UUID;

public record ConfirmResponse(
    UUID orderId,
    UUID reservationId,
    String productId,
    String status
) {}
