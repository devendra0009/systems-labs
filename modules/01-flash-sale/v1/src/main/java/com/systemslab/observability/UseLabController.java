package com.systemslab.observability;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Module 06 · P5 API (USE metrics). */
@RestController
@RequestMapping("/api/m06/p5")
public class UseLabController {

  private final UseLabService use;

  public UseLabController(UseLabService use) {
    this.use = use;
  }

  @GetMapping("/status")
  public Map<String, Object> status() {
    return use.status();
  }

  @PostMapping("/simulate")
  public Map<String, Object> simulate(@RequestParam(defaultValue = "normal") String scenario) {
    return use.simulate(scenario);
  }
}
