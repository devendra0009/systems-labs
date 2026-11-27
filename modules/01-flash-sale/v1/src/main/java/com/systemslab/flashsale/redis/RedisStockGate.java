package com.systemslab.flashsale.redis;

import com.systemslab.flashsale.lab.LabVersion;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Redis counter for lab v5. Key holds "available to reserve" units.
 * DB remains source of truth; {@link com.systemslab.flashsale.job.ReconciliationJob} repairs drift.
 */
@Component
public class RedisStockGate {

  private static final String LUA_TRY_DECR = """
      local current = redis.call('GET', KEYS[1])
      if (not current) then
        return -2
      end
      current = tonumber(current)
      if (current <= 0) then
        return -1
      end
      return redis.call('DECR', KEYS[1])
      """;

  private final StringRedisTemplate redis;
  private final MeterRegistry registry;
  private final DefaultRedisScript<Long> tryDecrScript;

  public RedisStockGate(StringRedisTemplate redis, MeterRegistry registry) {
    this.redis = redis;
    this.registry = registry;
    this.tryDecrScript = new DefaultRedisScript<>();
    this.tryDecrScript.setScriptText(LUA_TRY_DECR);
    this.tryDecrScript.setResultType(Long.class);
  }

  public static String keyFor(LabVersion version) {
    return "flashsale:stock:" + version.productId();
  }

  public static String keyForProduct(String productId) {
    return "flashsale:stock:" + productId;
  }

  /**
   * v4.5 — plain Redis only (no Lua, no locks).
   *
   * <p>{@code DECR} itself is atomic. If stock was already 0, DECR briefly makes {@code -1};
   * we {@code INCR} back and call that sold out. Two round-trips, easy to read.
   *
   * @return stock after a successful DECR, or {@code -1} if sold out
   */
  public long tryDecrementSimple(String productId) {
    // in this we directly use
    String key = keyForProduct(productId);
    Long after = redis.opsForValue().decrement(key);
    if (after == null) {
      registry.counter("flashsale.redis.gate", "mode", "simple", "result", "error").increment();
      return -1L;
    }
    if (after < 0) {
      redis.opsForValue().increment(key); // undo the overshoot
      registry.counter("flashsale.redis.gate", "mode", "simple", "result", "sold_out").increment();
      return -1L;
    }
    registry.counter("flashsale.redis.gate", "mode", "simple", "result", "ok").increment();
    return after;
  }

  /**
   * v5 — Lua script: check stock &gt; 0 and DECR in one Redis round-trip (no negative blip).
   *
   * @return stock after decrement, {@code -1} sold out, {@code -2} key missing
   */
  public long tryDecrement(String productId) {
    Long result = redis.execute(tryDecrScript, List.of(keyForProduct(productId)));
    if (result == null || result == -2L) {
      registry.counter("flashsale.redis.gate", "mode", "lua", "result", "missing_key").increment();
      return -2L;
    }
    if (result == -1L) {
      registry.counter("flashsale.redis.gate", "mode", "lua", "result", "sold_out").increment();
      return -1L;
    }
    registry.counter("flashsale.redis.gate", "mode", "lua", "result", "ok").increment();
    return result;
  }

  public void increment(String productId) {
    redis.opsForValue().increment(keyForProduct(productId));
  }

  public void setStock(String productId, int stock) {
    redis.opsForValue().set(keyForProduct(productId), String.valueOf(stock));
  }

  public Long getStock(String productId) {
    String v = redis.opsForValue().get(keyForProduct(productId));
    if (v == null) {
      return null;
    }
    return Long.parseLong(v);
  }
}
