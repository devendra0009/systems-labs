package com.systemslab.flashsale.strategy;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Strategy B / lab v2 — lock the product row for the rest of the transaction.
 * Must run inside {@code @Transactional} (ReservationService).
 */
@Component
public class PessimisticLockStrategy implements InventoryStrategy {

  private final JdbcTemplate jdbc;

  public PessimisticLockStrategy(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public String name() {
    return "pessimistic_for_update";
  }

  @Override
  public DecrementResult tryDecrement(String productId) {
    Integer stock = jdbc.queryForObject(
        "SELECT stock FROM products WHERE id = ? FOR UPDATE",
        Integer.class,
        productId);

    if (stock == null) {
      throw new IllegalArgumentException("Unknown product: " + productId);
    }
    if (stock <= 0) {
      return DecrementResult.soldOut(stock);
    }

    int next = stock - 1;
    jdbc.update(
        "UPDATE products SET stock = ?, updated_at = now() WHERE id = ?",
        next,
        productId);
    return DecrementResult.ok(next);
  }
}
