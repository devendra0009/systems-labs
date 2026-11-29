package com.systemslab.observability;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Module 06 · P6 API (SLOs & burn-rate alerts). */
@RestController
@RequestMapping("/api/m06/p6")
public class SloLabController {

  private final SloLabService slo;

  public SloLabController(SloLabService slo) {
    this.slo = slo;
  }

  @GetMapping("/status")
  public Map<String, Object> status() {
    return slo.status();
  }

  @PostMapping("/simulate")
  public Map<String, Object> simulate(@RequestParam(defaultValue = "healthy") String scenario) {
    return slo.simulate(scenario);
  }
}
