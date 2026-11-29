package com.systemslab.observability;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Module 06 · P4 API (distributed tracing). */
@RestController
@RequestMapping("/api/m06/p4")
public class TracingLabController {

  private final TracingLabService tracing;

  public TracingLabController(TracingLabService tracing) {
    this.tracing = tracing;
  }

  @GetMapping("/status")
  public Map<String, Object> status() {
    return tracing.status();
  }

  @PostMapping("/checkout")
  public Map<String, Object> checkout(@RequestParam(defaultValue = "normal") String scenario) {
    return tracing.checkout(scenario);
  }
}
