package com.systemslab.flashsale.strategy;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Strategy D / lab v4 — one atomic SQL statement is the gate.
 *
 * <pre>
 * UPDATE products
 * SET stock = stock - 1, version = version + 1, updated_at = now()
 * WHERE id = ? AND stock > 0
 * </pre>
 *
 * If 1 row updated → you got a unit.
 * If 0 rows → sold out (or row missing).
 * No Java read-then-write race; no FOR UPDATE; no retry loop.
 */
@Component
public class AtomicConditionalUpdateStrategy implements InventoryStrategy {

  private final JdbcTemplate jdbc;

  public AtomicConditionalUpdateStrategy(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public String name() {
    return "atomic_conditional_update";
  }

  @Override
  public DecrementResult tryDecrement(String productId) {
    int updated = jdbc.update(
        """
        UPDATE products
        SET stock = stock - 1,
            version = version + 1,
            updated_at = now()
        WHERE id = ? AND stock > 0
        """,
        productId);

    if (updated == 0) {
      Integer stock = jdbc.queryForObject(
          "SELECT stock FROM products WHERE id = ?",
          Integer.class,
          productId);
      return DecrementResult.soldOut(stock == null ? 0 : stock);
    }

    Integer stockAfter = jdbc.queryForObject(
        "SELECT stock FROM products WHERE id = ?",
        Integer.class,
        productId);
    return DecrementResult.ok(stockAfter == null ? 0 : stockAfter);
  }
}
