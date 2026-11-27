package com.systemslab.flashsale.metrics;

import com.systemslab.flashsale.lab.LabVersion;
import com.systemslab.flashsale.service.ProductService;
import com.systemslab.flashsale.web.ProductResponse;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class InvariantMetricsUpdater {

  private final ProductService productService;
  private final Map<LabVersion, AtomicLong> stock = new EnumMap<>(LabVersion.class);
  private final Map<LabVersion, AtomicLong> drift = new EnumMap<>(LabVersion.class);

  public InvariantMetricsUpdater(ProductService productService, MeterRegistry registry) {
    this.productService = productService;
    for (LabVersion v : LabVersion.values()) {
      AtomicLong s = new AtomicLong();
      AtomicLong d = new AtomicLong();
      stock.put(v, s);
      drift.put(v, d);
      Gauge.builder("flashsale_stock_gauge", s, AtomicLong::get)
          .tag("product_id", v.productId())
          .tag("lab_version", v.path())
          .register(registry);
      Gauge.builder("flashsale_invariant_drift", d, AtomicLong::get)
          .tag("product_id", v.productId())
          .tag("lab_version", v.path())
          .register(registry);
    }
  }

  @PostConstruct
  void init() {
    refresh();
  }

  @Scheduled(fixedDelay = 1000)
  public void refresh() {
    for (LabVersion v : LabVersion.values()) {
      try {
        ProductResponse p = productService.get(v);
        stock.get(v).set(p.stock());
        drift.get(v).set(p.invariantDrift());
      } catch (Exception ignored) {
        // product may not exist yet during startup
      }
    }
  }
}
