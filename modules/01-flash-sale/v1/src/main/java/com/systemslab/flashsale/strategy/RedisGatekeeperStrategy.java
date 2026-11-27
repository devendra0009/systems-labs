package com.systemslab.flashsale.strategy;

import com.systemslab.flashsale.redis.RedisStockGate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Strategy E / lab v5 — Redis Lua is the fast gate; Postgres is updated afterward.
 *
 * Flow:
 * 1) Redis atomic DECR if stock &gt; 0
 * 2) Persist {@code products.stock = stock - 1} in Postgres (no hot-row lock race for the gate)
 * 3) If DB write fails → compensate with Redis INCR
 *
 * Crash between (1) and (2) can drift; {@code ReconciliationJob} sets Redis from DB.
 */
@Component
public class RedisGatekeeperStrategy implements InventoryStrategy {

  private final RedisStockGate redisGate;
  private final JdbcTemplate jdbc;

  public RedisGatekeeperStrategy(RedisStockGate redisGate, JdbcTemplate jdbc) {
    this.redisGate = redisGate;
    this.jdbc = jdbc;
  }

  @Override
  public String name() {
    return "redis_lua_gate";
  }

  @Override
  public DecrementResult tryDecrement(String productId) {
    long after = redisGate.tryDecrement(productId);
    if (after == -1L) {
      return DecrementResult.soldOut(0);
    }
    if (after == -2L) {
      // key missing — treat as sold out; reconcile will reseed
      return DecrementResult.soldOut(0);
    }

    try {
      // Persist async-in-spirit: still same request for the lab, but gate was Redis.
      jdbc.update(
          """
          UPDATE products
          SET stock = stock - 1,
              version = version + 1,
              updated_at = now()
          WHERE id = ?
          """,
          productId);
      return DecrementResult.ok((int) after);
    } catch (RuntimeException ex) {
      // compensate Redis so we don't leak a sold unit
      redisGate.increment(productId);
      throw ex;
    }
  }
}
