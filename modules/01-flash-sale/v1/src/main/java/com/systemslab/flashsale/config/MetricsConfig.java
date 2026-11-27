package com.systemslab.flashsale.config;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Force p50/p90/p95/p99 (+ histogram) on our latency timers so Prometheus
 * exposes {@code flashsale_reserve_latency_seconds{quantile="0.95"}} etc.
 */
@Configuration
public class MetricsConfig {

  @Bean
  MeterFilter flashsaleLatencyPercentiles() {
    return new MeterFilter() {
      @Override
      public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
        String name = id.getName();
        if (name.startsWith("flashsale.reserve.latency")
            || name.startsWith("flashsale.strategy.latency")) {
          return DistributionStatisticConfig.builder()
              .percentiles(0.5, 0.9, 0.95, 0.99)
              .percentilesHistogram(true)
              .serviceLevelObjectives(
                  Duration.ofMillis(50).toNanos(),
                  Duration.ofMillis(100).toNanos(),
                  Duration.ofMillis(200).toNanos(),
                  Duration.ofMillis(500).toNanos(),
                  Duration.ofSeconds(1).toNanos())
              .expiry(Duration.ofMinutes(2))
              .bufferLength(3)
              .build()
              .merge(config);
        }
        return config;
      }
    };
  }
}
