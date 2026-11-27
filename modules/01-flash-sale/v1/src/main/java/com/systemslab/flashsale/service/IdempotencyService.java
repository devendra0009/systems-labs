package com.systemslab.flashsale.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.systemslab.flashsale.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;

/**
 * Insert-first claim of an Idempotency-Key. Relies on PRIMARY KEY, not read-then-write.
 */
@Service
public class IdempotencyService {

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  public IdempotencyService(JdbcTemplate jdbc, ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
  }

  public Optional<StoredResponse> beginOrReplay(String key, String requestHash) {
    try {
      jdbc.update(
          """
          INSERT INTO idempotency_keys (key, request_hash, status)
          VALUES (?, ?, 'STARTED')
          """,
          key,
          requestHash);
      return Optional.empty();
    } catch (DuplicateKeyException ex) {
      return Optional.of(loadRequired(key));
    }
  }

  public void complete(String key, int httpStatus, Object body) {
    try {
      String json = objectMapper.writeValueAsString(body);
      jdbc.update(
          """
          UPDATE idempotency_keys
          SET status = 'DONE', response_status = ?, response_body = ?::jsonb
          WHERE key = ?
          """,
          httpStatus,
          json,
          key);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize idempotency response", e);
    }
  }

  private StoredResponse loadRequired(String key) {
    Map<String, Object> row = jdbc.queryForMap(
        """
        SELECT status, response_status, response_body::text AS response_body
        FROM idempotency_keys WHERE key = ?
        """,
        key);

    String status = (String) row.get("status");
    if ("STARTED".equals(status)) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "IDEMPOTENCY_IN_PROGRESS",
          "Idempotency-Key is already being processed");
    }

    int responseStatus = ((Number) row.get("response_status")).intValue();
    String body = (String) row.get("response_body");
    return new StoredResponse(responseStatus, body);
  }

  public record StoredResponse(int httpStatus, String bodyJson) {}
}
