package com.systemslab.flashsale.strategy;

import com.systemslab.flashsale.lab.LabVersion;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Picks the stock strategy for each lab tab.
 */
@Component
public class StrategyRegistry {

  private final Map<LabVersion, InventoryStrategy> byVersion = new EnumMap<>(LabVersion.class);

  public StrategyRegistry(
      NaiveReadModifyWriteStrategy naive,
      PessimisticLockStrategy pessimistic,
      OptimisticLockStrategy optimistic,
      AtomicConditionalUpdateStrategy atomic,
      RedisSimpleGateStrategy redisSimple,
      RedisGatekeeperStrategy redisGate,
      MeterRegistry registry) {
    InventoryStrategy meteredNaive = meter(naive, registry);
    byVersion.put(LabVersion.v1, meteredNaive);
    byVersion.put(LabVersion.v15, meteredNaive);
    byVersion.put(LabVersion.v2, meter(pessimistic, registry));
    byVersion.put(LabVersion.v3, meter(optimistic, registry));
    byVersion.put(LabVersion.v4, meter(atomic, registry));
    byVersion.put(LabVersion.v45, meter(redisSimple, registry));
    byVersion.put(LabVersion.v5, meter(redisGate, registry));
  }

  public InventoryStrategy forVersion(LabVersion version) {
    return byVersion.get(version);
  }

  private static InventoryStrategy meter(InventoryStrategy delegate, MeterRegistry registry) {
    return new InventoryStrategy() {
      @Override
      public String name() {
        return delegate.name();
      }

      @Override
      public DecrementResult tryDecrement(String productId) {
        Timer.Sample sample = Timer.start(registry);
        String outcome = "error";
        try {
          DecrementResult result = delegate.tryDecrement(productId);
          outcome = result.success() ? "success" : "sold_out";
          return result;
        } finally {
          sample.stop(Timer.builder("flashsale.strategy.latency")
              .tag("strategy", delegate.name())
              .tag("outcome", outcome)
              .register(registry));
          registry.counter(
                  "flashsale.strategy",
                  "strategy", delegate.name(),
                  "outcome", outcome)
              .increment();
        }
      }
    };
  }
}
