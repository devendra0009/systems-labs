package com.systemslab.resilience;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/m05")
public class ResilienceLabController {

  private final ResilienceLabService resilience;

  public ResilienceLabController(ResilienceLabService resilience) {
    this.resilience = resilience;
  }

  // ─── P1: Timeouts ────────────────────────────────────────────────────────

  @GetMapping("/p1/status")
  public Map<String, Object> p1Status() {
    return resilience.p1Snapshot();
  }

  @PostMapping("/p1/run")
  public Map<String, Object> p1Run(@RequestParam(defaultValue = "no-timeout") String mode) {
    return resilience.p1Run(mode);
  }

  @PostMapping("/p1/flood")
  public Map<String, Object> p1Flood(@RequestParam(defaultValue = "no-timeout") String mode) {
    return resilience.p1Flood(mode);
  }

  // ─── P2: Retry storm vs Backoff + Jitter ─────────────────────────────────

  @GetMapping("/p2/status")
  public Map<String, Object> p2Status() {
    return resilience.p2Snapshot();
  }

  @PostMapping("/p2/run")
  public Map<String, Object> p2Run(@RequestParam(defaultValue = "naive") String mode) {
    return resilience.p2Run(mode);
  }

  // ─── P3: Circuit breaker ─────────────────────────────────────────────────

  @GetMapping("/p3/status")
  public Map<String, Object> p3Status() {
    return resilience.p3Snapshot();
  }

  @PostMapping("/p3/run")
  public Map<String, Object> p3Run(@RequestParam(defaultValue = "no-breaker") String mode) {
    return resilience.p3Run(mode);
  }

  // ─── P4: Bulkhead ────────────────────────────────────────────────────────

  @GetMapping("/p4/status")
  public Map<String, Object> p4Status() {
    return resilience.p4Snapshot();
  }

  @PostMapping("/p4/run")
  public Map<String, Object> p4Run(@RequestParam(defaultValue = "shared") String mode) {
    return resilience.p4Run(mode);
  }

  // ─── P5: Graceful degradation / fallback ─────────────────────────────────

  @GetMapping("/p5/status")
  public Map<String, Object> p5Status() {
    return resilience.p5Snapshot();
  }

  @PostMapping("/p5/run")
  public Map<String, Object> p5Run(@RequestParam(defaultValue = "strict") String mode) {
    return resilience.p5Run(mode);
  }

  // ─── P6: Hedged requests ─────────────────────────────────────────────────

  @GetMapping("/p6/status")
  public Map<String, Object> p6Status() {
    return resilience.p6Snapshot();
  }

  @PostMapping("/p6/run")
  public Map<String, Object> p6Run(@RequestParam(defaultValue = "single") String mode) {
    return resilience.p6Run(mode);
  }

  // ─── P7: Retry budget ────────────────────────────────────────────────────

  @GetMapping("/p7/status")
  public Map<String, Object> p7Status() {
    return resilience.p7Snapshot();
  }

  @PostMapping("/p7/run")
  public Map<String, Object> p7Run(@RequestParam(defaultValue = "naive") String mode) {
    return resilience.p7Run(mode);
  }

  // ─── P8: Deadline propagation ────────────────────────────────────────────

  @GetMapping("/p8/status")
  public Map<String, Object> p8Status() {
    return resilience.p8Snapshot();
  }

  @PostMapping("/p8/run")
  public Map<String, Object> p8Run(@RequestParam(defaultValue = "no-deadline") String mode) {
    return resilience.p8Run(mode);
  }
}
