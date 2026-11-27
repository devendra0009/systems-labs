package com.systemslab.flashsale.job;

import com.systemslab.flashsale.activity.ActivityLog;
import com.systemslab.flashsale.lab.LabVersion;
import com.systemslab.flashsale.redis.RedisStockGate;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class ExpiryWorker {

  private static final Logger log = LoggerFactory.getLogger(ExpiryWorker.class);

  private final JdbcTemplate jdbc;
  private final MeterRegistry registry;
  private final ActivityLog activityLog;
  private final RedisStockGate redisStockGate;

  public ExpiryWorker(
      JdbcTemplate jdbc,
      MeterRegistry registry,
      ActivityLog activityLog,
      RedisStockGate redisStockGate) {
    this.jdbc = jdbc;
    this.registry = registry;
    this.activityLog = activityLog;
    this.redisStockGate = redisStockGate;
  }

  @Scheduled(fixedDelayString = "${flashsale.expiry-fixed-delay-ms:2000}")
  @Transactional
  public void expireDueReservations() {
    String outcome = "success";
    int expired = 0;
    try {
      List<Map<String, Object>> rows = jdbc.queryForList(
          """
          SELECT id, product_id
          FROM reservations
          WHERE status = 'PENDING' AND expires_at <= now()
          ORDER BY expires_at
          FOR UPDATE SKIP LOCKED
          LIMIT 100
          """);

      for (Map<String, Object> row : rows) {
        UUID id = (UUID) row.get("id");
        String productId = (String) row.get("product_id");
        jdbc.update("UPDATE reservations SET status = 'EXPIRED' WHERE id = ?", id);
        jdbc.update(
            "UPDATE products SET stock = stock + 1, updated_at = now() WHERE id = ?",
            productId);
        LabVersion lab = LabVersion.fromProductId(productId);
        if (lab != null && lab.usesRedis()) {
          redisStockGate.increment(productId);
        }
        expired++;
      }
      if (expired > 0) {
        log.info("Expired {} reservations", expired);
        activityLog.record(
            "-",
            "EXPIRE_BATCH",
            "Expired " + expired + " reservation(s) and returned stock",
            null,
            "expiry-worker",
            null);
      }
    } catch (Exception e) {
      outcome = "error";
      log.warn("Expiry worker failed: {}", e.getMessage());
      throw e;
    } finally {
      registry.counter("flashsale_expiry_total", "outcome", outcome).increment();
      if (expired > 0) {
        registry.counter("flashsale_expiry_rows_total").increment(expired);
      }
    }
  }
}
