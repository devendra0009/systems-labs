package com.systemslab.flashsale.web;

import jakarta.validation.constraints.NotBlank;

public record ReserveRequest(@NotBlank String productId) {}
