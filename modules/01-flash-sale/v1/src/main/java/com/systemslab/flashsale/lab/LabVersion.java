package com.systemslab.flashsale.lab;

import com.systemslab.flashsale.web.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Parallel labs on one server — separate product rows so they don't fight.
 */
public enum LabVersion {
  v1("v1", "sku-hot-v1", "V1 · Naive RMW", "Intentionally racy read→write", false),
  v15("v15", "sku-hot-v15", "V1.5 · JVM sync", "Same SQL + synchronized around TX", true),
  v2("v2", "sku-hot-v2", "V2 · FOR UPDATE", "Pessimistic row lock in DB", false),
  v3("v3", "sku-hot-v3", "V3 · Optimistic ver", "Version column + retry (max 12)", false),
  v4("v4", "sku-hot-v4", "V4 · Atomic UPDATE", "UPDATE … WHERE stock > 0 (one shot)", false),
  v45(
      "v45",
      "sku-hot-v45",
      "V4.5 · Redis simple",
      "Plain Redis DECR (+ INCR undo) + DB persist",
      false),
  v5("v5", "sku-hot-v5", "V5 · Redis Lua", "Redis Lua check+DECR + DB persist + reconcile", false);

  private final String path;
  private final String productId;
  private final String title;
  private final String blurb;
  private final boolean jvmSync;

  LabVersion(String path, String productId, String title, String blurb, boolean jvmSync) {
    this.path = path;
    this.productId = productId;
    this.title = title;
    this.blurb = blurb;
    this.jvmSync = jvmSync;
  }

  public String path() {
    return path;
  }

  public String productId() {
    return productId;
  }

  public String title() {
    return title;
  }

  public String blurb() {
    return blurb;
  }

  public boolean jvmSync() {
    return jvmSync;
  }

  public boolean usesRedis() {
    return this == v45 || this == v5;
  }

  public static LabVersion fromPath(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_VERSION", "Missing lab version");
    }
    String key = raw.trim().toLowerCase();
    if ("v1.5".equals(key) || "1.5".equals(key)) {
      return v15;
    }
    if ("v4.5".equals(key) || "4.5".equals(key)) {
      return v45;
    }
    for (LabVersion v : values()) {
      if (v.path.equals(key) || v.name().equals(key)) {
        return v;
      }
    }
    throw new ApiException(
        HttpStatus.BAD_REQUEST,
        "BAD_VERSION",
        "Unknown version '" + raw + "' (use v1, v15, v2, v3, v4, v45, v5)");
  }

  public static LabVersion fromProductId(String productId) {
    for (LabVersion v : values()) {
      if (v.productId.equals(productId)) {
        return v;
      }
    }
    return null;
  }
}
