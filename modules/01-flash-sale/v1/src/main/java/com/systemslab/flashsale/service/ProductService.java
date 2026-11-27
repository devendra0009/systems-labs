package com.systemslab.flashsale.service;

import com.systemslab.flashsale.lab.LabVersion;
import com.systemslab.flashsale.redis.RedisStockGate;
import com.systemslab.flashsale.web.ApiException;
import com.systemslab.flashsale.web.ProductResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ProductService {

  private final JdbcTemplate jdbc;
  private final RedisStockGate redisStockGate;

  public ProductService(JdbcTemplate jdbc, RedisStockGate redisStockGate) {
    this.jdbc = jdbc;
    this.redisStockGate = redisStockGate;
  }

  public ProductResponse get(String productId) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT id, name, stock, initial_stock FROM products WHERE id = ?",
        productId);
    if (rows.isEmpty()) {
      throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Product not found");
    }
    Map<String, Object> p = rows.getFirst();
    int stock = ((Number) p.get("stock")).intValue();
    int initial = ((Number) p.get("initial_stock")).intValue();

    long pending = jdbc.queryForObject(
        "SELECT COUNT(*) FROM reservations WHERE product_id = ? AND status = 'PENDING'",
        Long.class,
        productId);
    long orders = jdbc.queryForObject(
        "SELECT COUNT(*) FROM orders WHERE product_id = ?",
        Long.class,
        productId);

    long drift = stock + pending + orders - (long) initial;

    LabVersion lab = LabVersion.fromProductId(productId);
    Long redisStock = null;
    Long redisDbDrift = null;
    if (lab != null && lab.usesRedis()) {
      redisStock = redisStockGate.getStock(productId);
      if (redisStock != null) {
        redisDbDrift = redisStock - stock;
      }
    }

    return new ProductResponse(
        (String) p.get("id"),
        (String) p.get("name"),
        stock,
        initial,
        pending,
        orders,
        drift,
        redisStock,
        redisDbDrift);
  }

  public ProductResponse get(LabVersion version) {
    return get(version.productId());
  }

  public List<Map<String, Object>> compareAll() {
    List<Map<String, Object>> out = new ArrayList<>();
    for (LabVersion v : LabVersion.values()) {
      ProductResponse p = get(v);
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("version", v.path());
      row.put("title", v.title());
      row.put("blurb", v.blurb());
      row.put("productId", p.productId());
      row.put("stock", p.stock());
      row.put("initialStock", p.initialStock());
      row.put("pendingReservations", p.pendingReservations());
      row.put("confirmedOrders", p.confirmedOrders());
      row.put("invariantDrift", p.invariantDrift());
      if (v.usesRedis()) {
        Long redisStock = redisStockGate.getStock(v.productId());
        row.put("redisStock", redisStock);
        row.put("redisDbDrift", redisStock == null ? null : redisStock - p.stock());
      }
      out.add(row);
    }
    return out;
  }

  public void resetStock(LabVersion version, int stock) {
    String productId = version.productId();
    int updated = jdbc.update(
        """
        UPDATE products
        SET stock = ?, initial_stock = ?, updated_at = now()
        WHERE id = ?
        """,
        stock,
        stock,
        productId);
    if (updated == 0) {
      throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Product not found");
    }
    jdbc.update("DELETE FROM orders WHERE product_id = ?", productId);
    jdbc.update("DELETE FROM reservations WHERE product_id = ?", productId);
    jdbc.update(
        "DELETE FROM idempotency_keys WHERE request_hash LIKE ?",
        "reserve:" + version.path() + ":%");
    jdbc.update(
        "DELETE FROM outbox WHERE payload::text LIKE ?",
        "%\"productId\":\"" + productId + "\"%");

    if (version.usesRedis()) {
      redisStockGate.setStock(productId, stock);
    }
  }
}
