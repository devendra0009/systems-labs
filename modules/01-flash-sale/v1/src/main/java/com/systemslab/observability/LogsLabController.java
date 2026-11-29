package com.systemslab.observability;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Module 06 · P3 API (structured logs). */
@RestController
@RequestMapping("/api/m06/p3")
public class LogsLabController {

  private final LogsLabService logs;

  public LogsLabController(LogsLabService logs) {
    this.logs = logs;
  }

  @GetMapping("/status")
  public Map<String, Object> status() {
    return logs.snapshot();
  }

  @PostMapping("/burst")
  public Map<String, Object> burst(@RequestParam(defaultValue = "20") int count) {
    return logs.burst(count);
  }

  @GetMapping("/request")
  public Map<String, Object> request(@RequestParam String requestId) {
    return logs.requestDetail(requestId);
  }
}
