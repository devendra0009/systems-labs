package com.systemslab.flashsale.service;

import com.systemslab.flashsale.config.FlashSaleProperties;
import com.systemslab.flashsale.domain.ReservationStatus;
import com.systemslab.flashsale.lab.LabVersion;
import com.systemslab.flashsale.strategy.DecrementResult;
import com.systemslab.flashsale.strategy.InventoryStrategy;
import com.systemslab.flashsale.strategy.StrategyRegistry;
import com.systemslab.flashsale.web.ApiException;
import com.systemslab.flashsale.web.ReservationResponse;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class ReservationService {

  private final JdbcTemplate jdbc;
  private final StrategyRegistry strategies;
  private final FlashSaleProperties props;
  private final MeterRegistry registry;

  public ReservationService(
      JdbcTemplate jdbc,
      StrategyRegistry strategies,
      FlashSaleProperties props,
      MeterRegistry registry) {
    this.jdbc = jdbc;
    this.strategies = strategies;
    this.props = props;
    this.registry = registry;
  }

  /**
   * Transactional reserve for one lab version's product.
   * Do NOT synchronize this method — v15 uses {@link JvmSyncReservationGate}.
   */
  @Transactional
  public ReservationResponse reserve(LabVersion version) {
    String productId = version.productId();
    InventoryStrategy strategy = strategies.forVersion(version);

    Timer.Sample sample = Timer.start(registry);
    String outcome = "error";
    try {
      DecrementResult decrement = strategy.tryDecrement(productId);
      if (!decrement.success()) {
        outcome = "sold_out";
        throw new ApiException(HttpStatus.CONFLICT, "SOLD_OUT", "No stock left for " + productId);
      }

      UUID reservationId = UUID.randomUUID();
      Instant expiresAt = Instant.now().plusSeconds(props.reservationTtlSeconds());

      jdbc.update(
          """
          INSERT INTO reservations (id, product_id, status, expires_at)
          VALUES (?, ?, ?, ?)
          """,
          reservationId,
          productId,
          ReservationStatus.PENDING.name(),
          java.sql.Timestamp.from(expiresAt));

      jdbc.update(
          """
          INSERT INTO outbox (id, aggregate_type, aggregate_id, event_type, payload)
          VALUES (?, 'reservation', ?, 'ReservationCreated', ?::jsonb)
          """,
          UUID.randomUUID(),
          reservationId.toString(),
          "{\"version\":\"" + version.path() + "\",\"productId\":\"" + productId
              + "\",\"reservationId\":\"" + reservationId + "\"}");

      outcome = "success";
      return new ReservationResponse(
          reservationId,
          productId,
          ReservationStatus.PENDING.name(),
          expiresAt);
    } finally {
      sample.stop(Timer.builder("flashsale.reserve.latency")
          .tag("outcome", outcome)
          .tag("lab_version", version.path())
          .register(registry));
      // Prometheus name: flashsale_reserve_total (avoid "...total_total")
      registry.counter("flashsale.reserve", "outcome", outcome, "lab_version", version.path())
          .increment();
    }
  }
}
