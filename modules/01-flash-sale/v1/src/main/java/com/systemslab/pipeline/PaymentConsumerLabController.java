package com.systemslab.pipeline;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Module 03 · P7 (crash before commit) and P8 (commit-first vs process-first) API. */
@RestController
@RequestMapping("/api/m03")
public class PaymentConsumerLabController {

  private final PaymentConsumerLabService payments;

  public PaymentConsumerLabController(PaymentConsumerLabService payments) {
    this.payments = payments;
  }

  @GetMapping("/p78/status")
  public Map<String, Object> status() {
    return payments.status();
  }

  /** mode = naive | idempotent */
  @PostMapping("/p7/run")
  public Map<String, Object> p7(@RequestParam(defaultValue = "naive") String mode) {
    return payments.runP7(mode);
  }

  /**
   * order = commit-first | process-first; crash = inject a crash between the two steps;
   * fix = use the idempotency check (only affects process-first).
   */
  @PostMapping("/p8/run")
  public Map<String, Object> p8(
      @RequestParam(defaultValue = "commit-first") String order,
      @RequestParam(defaultValue = "true") boolean crash,
      @RequestParam(defaultValue = "true") boolean fix) {
    return payments.runP8(order, crash, fix);
  }

  /** Runs all four P8 cases side by side, each on a fresh state. */
  @PostMapping("/p8/compare")
  public Map<String, Object> p8Compare() {
    return payments.compareP8();
  }

  @PostMapping("/p78/reset")
  public Map<String, Object> reset() {
    return payments.reset();
  }
}
