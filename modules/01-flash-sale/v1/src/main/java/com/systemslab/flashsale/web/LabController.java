package com.systemslab.flashsale.web;

import com.systemslab.flashsale.activity.ActivityLog;
import com.systemslab.flashsale.activity.ClientLabel;
import com.systemslab.flashsale.lab.LabVersion;
import com.systemslab.flashsale.service.ConfirmService;
import com.systemslab.flashsale.service.IdempotencyService;
import com.systemslab.flashsale.service.JvmSyncReservationGate;
import com.systemslab.flashsale.service.ProductService;
import com.systemslab.flashsale.service.ReservationService;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/lab")
public class LabController {

  private final ReservationService reservationService;
  private final JvmSyncReservationGate syncGate;
  private final ConfirmService confirmService;
  private final IdempotencyService idempotencyService;
  private final ProductService productService;
  private final MeterRegistry registry;
  private final ActivityLog activityLog;

  public LabController(
      ReservationService reservationService,
      JvmSyncReservationGate syncGate,
      ConfirmService confirmService,
      IdempotencyService idempotencyService,
      ProductService productService,
      MeterRegistry registry,
      ActivityLog activityLog) {
    this.reservationService = reservationService;
    this.syncGate = syncGate;
    this.confirmService = confirmService;
    this.idempotencyService = idempotencyService;
    this.productService = productService;
    this.registry = registry;
    this.activityLog = activityLog;
  }

  @GetMapping("/versions")
  public Object versions() {
    return Arrays.stream(LabVersion.values())
        .map(v -> {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("id", v.path());
          m.put("title", v.title());
          m.put("blurb", v.blurb());
          m.put("productId", v.productId());
          m.put("jvmSync", v.jvmSync());
          return m;
        })
        .collect(Collectors.toList());
  }

  @GetMapping("/compare")
  public Object compare() {
    return Map.of("labs", productService.compareAll());
  }

  @GetMapping("/{version}/product")
  public ProductResponse product(@PathVariable String version) {
    return productService.get(LabVersion.fromPath(version));
  }

  @PostMapping("/{version}/product/reset")
  public ProductResponse reset(
      @PathVariable String version,
      @RequestHeader(value = "X-Lab-Client", required = false) String labClient,
      @RequestHeader(value = "User-Agent", required = false) String userAgent,
      @RequestBody(required = false) Map<String, Integer> body) {
    LabVersion v = LabVersion.fromPath(version);
    int stock = body != null && body.get("stock") != null ? body.get("stock") : 100;
    productService.resetStock(v, stock);
    activityLog.record(
        v.path(),
        "RESET",
        "Reset stock to " + stock,
        v.productId(),
        ClientLabel.from(labClient, userAgent),
        null);
    return productService.get(v);
  }

  @PostMapping("/{version}/reservations")
  public ResponseEntity<?> reserve(
      @PathVariable String version,
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      @RequestHeader(value = "X-Lab-Client", required = false) String labClient,
      @RequestHeader(value = "User-Agent", required = false) String userAgent) {

    LabVersion v = LabVersion.fromPath(version);
    String client = ClientLabel.from(labClient, userAgent);

    if (idempotencyKey == null || idempotencyKey.isBlank()) {
      activityLog.record(v.path(), "RESERVE_BAD_REQUEST", "Missing Idempotency-Key", v.productId(), client, null);
      throw new ApiException(
          HttpStatus.BAD_REQUEST, "MISSING_IDEMPOTENCY_KEY", "Header Idempotency-Key is required");
    }

    String requestHash = "reserve:" + v.path() + ":" + v.productId();
    Optional<IdempotencyService.StoredResponse> replay =
        idempotencyService.beginOrReplay(idempotencyKey, requestHash);

    if (replay.isPresent()) {
      registry.counter("flashsale_idempotency_replay_total", "lab_version", v.path()).increment();
      activityLog.record(v.path(), "RESERVE_REPLAY", "Idempotency replay", v.productId(), client, null);
      IdempotencyService.StoredResponse stored = replay.get();
      return ResponseEntity.status(stored.httpStatus())
          .contentType(MediaType.APPLICATION_JSON)
          .body(stored.bodyJson());
    }

    try {
      ReservationResponse body =
          v.jvmSync() ? syncGate.reserve(v) : reservationService.reserve(v);
      idempotencyService.complete(idempotencyKey, HttpStatus.CREATED.value(), body);
      activityLog.record(
          v.path(),
          "RESERVE_OK",
          "Reserved → " + body.reservationId(),
          v.productId(),
          client,
          body.reservationId());
      return ResponseEntity.status(HttpStatus.CREATED).body(body);
    } catch (ApiException ex) {
      idempotencyService.complete(
          idempotencyKey, ex.getStatus().value(), new ErrorBody(ex.getCode(), ex.getMessage()));
      activityLog.record(
          v.path(), "RESERVE_" + ex.getCode(), ex.getCode() + ": " + ex.getMessage(), v.productId(), client, null);
      throw ex;
    }
  }

  @PostMapping("/{version}/reservations/{reservationId}/confirm")
  public ConfirmResponse confirm(
      @PathVariable String version,
      @PathVariable UUID reservationId,
      @RequestHeader(value = "X-Lab-Client", required = false) String labClient,
      @RequestHeader(value = "User-Agent", required = false) String userAgent) {
    LabVersion v = LabVersion.fromPath(version);
    String client = ClientLabel.from(labClient, userAgent);
    try {
      ConfirmResponse body = confirmService.confirm(reservationId);
      activityLog.record(
          v.path(), "CONFIRM_OK", "Confirmed → order " + body.orderId(), body.productId(), client, reservationId);
      return body;
    } catch (ApiException ex) {
      activityLog.record(
          v.path(), "CONFIRM_" + ex.getCode(), ex.getCode() + ": " + ex.getMessage(), null, client, reservationId);
      throw ex;
    }
  }
}
