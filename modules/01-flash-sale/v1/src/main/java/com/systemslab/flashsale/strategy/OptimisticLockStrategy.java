package com.systemslab.flashsale.strategy;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Strategy C / lab v3 — optimistic version column with retry.
 *
 * <pre>
 * SELECT stock, version
 * UPDATE … SET stock = stock - 1, version = version + 1
 *   WHERE id = ? AND version = ? AND stock > 0
 * if 0 rows → someone else won → retry
 * </pre>
 *
 * No row lock while thinking; conflicts show up as retries (watch the counter).
 */
@Component
public class OptimisticLockStrategy implements InventoryStrategy {

  private static final int MAX_ATTEMPTS = 12;

  private final JdbcTemplate jdbc;
  private final MeterRegistry registry;

  public OptimisticLockStrategy(JdbcTemplate jdbc, MeterRegistry registry) {
    this.jdbc = jdbc;
    this.registry = registry;
  }

  @Override
  public String name() {
    return "optimistic_version";
  }

  @Override
  public DecrementResult tryDecrement(String productId) {
    for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
      Map<String, Object> row = jdbc.queryForMap(
          "SELECT stock, version FROM products WHERE id = ?",
          productId);

      int stock = ((Number) row.get("stock")).intValue();
      int version = ((Number) row.get("version")).intValue();

      if (stock <= 0) {
        return DecrementResult.soldOut(stock);
      }

      int updated = jdbc.update(
          """
          UPDATE products
          SET stock = stock - 1,
              version = version + 1,
              updated_at = now()
          WHERE id = ? AND version = ? AND stock > 0
          """,
          productId,
          version);

      if (updated == 1) {
        if (attempt > 1) {
          registry.counter("flashsale.optimistic.retry", "result", "recovered")
              .increment(attempt - 1);
        }
        return DecrementResult.ok(stock - 1);
      }

      // lost the version race — try again (same HTTP thread, not a new "thread")
      registry.counter("flashsale.optimistic.retry", "result", "conflict").increment();
    }

    registry.counter("flashsale.optimistic.retry", "result", "exhausted").increment();
    throw new IllegalStateException(
        "Optimistic lock retries exhausted for product " + productId);
  }
}
