package com.systemslab.observability;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Shared API for Module 06 P1 (RED) and P2 (percentiles). */
@RestController
@RequestMapping("/api/m06")
public class ObservabilityLabController {

  private final ObservabilityLabService observability;

  public ObservabilityLabController(ObservabilityLabService observability) {
    this.observability = observability;
  }

  @GetMapping("/status")
  public Map<String, Object> status() {
    return observability.snapshot();
  }

  @PostMapping("/traffic")
  public Map<String, Object> traffic(@RequestParam(defaultValue = "500") int count) {
    return observability.sendTraffic(count);
  }

  @PostMapping("/reset")
  public Map<String, Object> reset() {
    return observability.reset();
  }
}
