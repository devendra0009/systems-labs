package com.systemslab.flashsale.web;

public record ProductResponse(
    String productId,
    String name,
    int stock,
    int initialStock,
    long pendingReservations,
    long confirmedOrders,
    long invariantDrift,
    Long redisStock,
    Long redisDbDrift
) {
  public ProductResponse(
      String productId,
      String name,
      int stock,
      int initialStock,
      long pendingReservations,
      long confirmedOrders,
      long invariantDrift) {
    this(
        productId,
        name,
        stock,
        initialStock,
        pendingReservations,
        confirmedOrders,
        invariantDrift,
        null,
        null);
  }
}
