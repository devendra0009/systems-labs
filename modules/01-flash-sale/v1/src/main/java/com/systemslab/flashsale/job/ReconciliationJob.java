package com.systemslab.flashsale.job;

import com.systemslab.flashsale.activity.ActivityLog;
import com.systemslab.flashsale.lab.LabVersion;
import com.systemslab.flashsale.redis.RedisStockGate;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Redis labs (v4.5 / v5) — DB is source of truth. Push {@code products.stock} into Redis when they disagree.
 */
@Component
public class ReconciliationJob {

  private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

  private final JdbcTemplate jdbc;
  private final RedisStockGate redisGate;
  private final ActivityLog activityLog;
  private final Map<LabVersion, AtomicLong> driftByVersion = new EnumMap<>(LabVersion.class);

  public ReconciliationJob(
      JdbcTemplate jdbc,
      RedisStockGate redisGate,
      ActivityLog activityLog,
      MeterRegistry registry) {
    this.jdbc = jdbc;
    this.redisGate = redisGate;
    this.activityLog = activityLog;
    for (LabVersion v : LabVersion.values()) {
      if (!v.usesRedis()) {
        continue;
      }
      AtomicLong drift = new AtomicLong(0);
      driftByVersion.put(v, drift);
      Gauge.builder("flashsale_redis_db_drift", drift, AtomicLong::get)
          .description("redis_stock - db_stock (0 means aligned)")
          .tag("lab_version", v.path())
          .register(registry);
    }
  }

  @Scheduled(fixedDelayString = "${flashsale.reconcile-fixed-delay-ms:3000}")
  public void reconcileRedisLabs() {
    for (LabVersion v : LabVersion.values()) {
      if (v.usesRedis()) {
        reconcileOne(v);
      }
    }
  }

  private void reconcileOne(LabVersion version) {
    String productId = version.productId();
    AtomicLong driftGauge = driftByVersion.get(version);

    Integer dbStock = jdbc.query(
        "SELECT stock FROM products WHERE id = ?",
        rs -> rs.next() ? rs.getInt(1) : null,
        productId);
    if (dbStock == null) {
      return;
    }

    Long redisStock = redisGate.getStock(productId);
    if (redisStock == null) {
      redisGate.setStock(productId, dbStock);
      driftGauge.set(0);
      activityLog.record(
          version.path(),
          "RECONCILE",
          "Redis key missing — seeded from DB stock=" + dbStock,
          productId,
          "reconcile-job",
          null);
      return;
    }

    long drift = redisStock - dbStock;
    driftGauge.set(drift);
    if (drift == 0) {
      return;
    }

    redisGate.setStock(productId, dbStock);
    log.info("Reconciled Redis {} → DB truth {} (was redis={})", productId, dbStock, redisStock);
    activityLog.record(
        version.path(),
        "RECONCILE",
        "Aligned Redis to DB stock=" + dbStock + " (redis was " + redisStock + ")",
        productId,
        "reconcile-job",
        null);
  }
}
