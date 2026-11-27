package com.systemslab.flashsale.strategy;

import com.systemslab.flashsale.config.FlashSaleProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Strategy A — intentionally racy when called without an outer JVM/DB lock.
 * Thread-1: READ stock=1
 * Thread-2: READ stock=1
 * Both WRITE stock=0 → oversell.
 *
 * v1.5 serializes callers via {@code JvmSyncReservationGate} instead of changing this SQL.
 */
@Component
public class NaiveReadModifyWriteStrategy implements InventoryStrategy {

  private final JdbcTemplate jdbc;
  private final FlashSaleProperties props;

  public NaiveReadModifyWriteStrategy(JdbcTemplate jdbc, FlashSaleProperties props) {
    this.jdbc = jdbc;
    this.props = props;
  }

  @Override
  public String name() {
    return "naive_rmw";
  }

  @Override
  public DecrementResult tryDecrement(String productId) {
    Integer stock = jdbc.queryForObject(
        "SELECT stock FROM products WHERE id = ?",
        Integer.class,
        productId);

    if (stock == null) {
      throw new IllegalArgumentException("Unknown product: " + productId);
    }
    if (stock <= 0) {
      return DecrementResult.soldOut(stock);
    }

    widenRaceWindow();

    int next = stock - 1;
    jdbc.update(
        "UPDATE products SET stock = ?, updated_at = now() WHERE id = ?",
        next,
        productId);

    return DecrementResult.ok(next);
  }

  private void widenRaceWindow() {
    long ms = props.raceWidenMs();
    if (ms <= 0) {
      return;
    }
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
