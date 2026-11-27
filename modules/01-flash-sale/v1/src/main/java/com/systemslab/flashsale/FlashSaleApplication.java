package com.systemslab.flashsale;

import com.systemslab.flashsale.config.FlashSaleProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.scheduling.annotation.EnableScheduling;

// scan com.systemslab so Module 02 (com.systemslab.cache) is picked up too
@SpringBootApplication(scanBasePackages = "com.systemslab")
@EnableScheduling
@EnableKafka
@EnableConfigurationProperties(FlashSaleProperties.class)
public class FlashSaleApplication {

  public static void main(String[] args) {
    SpringApplication.run(FlashSaleApplication.class, args);
  }
}
