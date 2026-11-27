package com.systemslab.flashsale.config;

import com.systemslab.flashsale.lab.LabVersion;
import com.systemslab.flashsale.redis.RedisStockGate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class SeedConfig {

  private static final Logger log = LoggerFactory.getLogger(SeedConfig.class);

  @Bean
  ApplicationRunner seedLabProducts(
      JdbcTemplate jdbc, FlashSaleProperties props, RedisStockGate redisStockGate) {
    return args -> {
      for (LabVersion v : LabVersion.values()) {
        String name = props.productName() + " (" + v.path() + ")";
        int updated = jdbc.update(
            """
            INSERT INTO products (id, name, stock, initial_stock)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (id) DO NOTHING
            """,
            v.productId(),
            name,
            props.initialStock(),
            props.initialStock());
        if (updated > 0) {
          log.info("Seeded {} stock={}", v.productId(), props.initialStock());
        }
        if (v.usesRedis()) {
          Integer dbStock = jdbc.queryForObject(
              "SELECT stock FROM products WHERE id = ?",
              Integer.class,
              v.productId());
          if (dbStock != null) {
            redisStockGate.setStock(v.productId(), dbStock);
            log.info("Seeded Redis key for {} = {}", v.productId(), dbStock);
          }
        }
      }
    };
  }
}
