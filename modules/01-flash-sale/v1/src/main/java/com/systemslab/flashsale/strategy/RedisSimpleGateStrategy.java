package com.systemslab.flashsale.strategy;

import com.systemslab.flashsale.redis.RedisStockGate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Lab v4.5 — plain Redis gate (no Lua).
 *
 * <pre>
 * 1) Redis DECR
 * 2) If result &lt; 0 → INCR undo → sold out
 * 3) Else persist products.stock -= 1 in Postgres
 * 4) If DB fails → Redis INCR (compensate)
 * </pre>
 *
 * Same shape as v5; only the Redis step is simpler to read.
 */
@Component
public class RedisSimpleGateStrategy implements InventoryStrategy {

  private final RedisStockGate redisGate;
  private final JdbcTemplate jdbc;

  public RedisSimpleGateStrategy(RedisStockGate redisGate, JdbcTemplate jdbc) {
    this.redisGate = redisGate;
    this.jdbc = jdbc;
  }

  @Override
  public String name() {
    return "redis_simple_decr";
  }

  @Override
  public DecrementResult tryDecrement(String productId) {
    long after = redisGate.tryDecrementSimple(productId);
    if (after < 0) {
      return DecrementResult.soldOut(0);
    }

    try {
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
      redisGate.increment(productId);
      throw ex;
    }
  }
}
