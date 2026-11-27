package com.systemslab.flashsale.service;

import com.systemslab.flashsale.domain.ReservationStatus;
import com.systemslab.flashsale.web.ApiException;
import com.systemslab.flashsale.web.ConfirmResponse;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ConfirmService {

  private final JdbcTemplate jdbc;
  private final MeterRegistry registry;

  public ConfirmService(JdbcTemplate jdbc, MeterRegistry registry) {
    this.jdbc = jdbc;
    this.registry = registry;
  }

  @Transactional
  public ConfirmResponse confirm(UUID reservationId) {
    String outcome = "error";
    try {
      List<Map<String, Object>> rows = jdbc.queryForList(
          """
          SELECT id, product_id, status, expires_at
          FROM reservations
          WHERE id = ?
          FOR UPDATE
          """,
          reservationId);

      if (rows.isEmpty()) {
        outcome = "not_found";
        throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Reservation not found");
      }

      Map<String, Object> row = rows.getFirst();
      String status = (String) row.get("status");
      String productId = (String) row.get("product_id");
      Instant expiresAt = ((Timestamp) row.get("expires_at")).toInstant();

      if (ReservationStatus.CONFIRMED.name().equals(status)) {
        outcome = "already_confirmed";
        throw new ApiException(HttpStatus.CONFLICT, "ALREADY_CONFIRMED", "Already confirmed");
      }
      if (ReservationStatus.EXPIRED.name().equals(status) || Instant.now().isAfter(expiresAt)) {
        if (ReservationStatus.PENDING.name().equals(status)) {
          jdbc.update(
              "UPDATE reservations SET status = ? WHERE id = ?",
              ReservationStatus.EXPIRED.name(),
              reservationId);
          jdbc.update(
              "UPDATE products SET stock = stock + 1, updated_at = now() WHERE id = ?",
              productId);
        }
        outcome = "expired";
        throw new ApiException(HttpStatus.GONE, "RESERVATION_EXPIRED", "Reservation expired");
      }

      jdbc.update(
          "UPDATE reservations SET status = ? WHERE id = ?",
          ReservationStatus.CONFIRMED.name(),
          reservationId);

      UUID orderId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO orders (id, reservation_id, product_id)
          VALUES (?, ?, ?)
          """,
          orderId,
          reservationId,
          productId);

      jdbc.update(
          """
          INSERT INTO outbox (id, aggregate_type, aggregate_id, event_type, payload)
          VALUES (?, 'order', ?, 'OrderConfirmed', ?::jsonb)
          """,
          UUID.randomUUID(),
          orderId.toString(),
          "{\"orderId\":\"" + orderId + "\",\"reservationId\":\"" + reservationId + "\"}");

      outcome = "success";
      return new ConfirmResponse(orderId, reservationId, productId, ReservationStatus.CONFIRMED.name());
    } finally {
      registry.counter("flashsale_confirm_total", "outcome", outcome).increment();
    }
  }
}
