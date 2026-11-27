package com.systemslab.cache;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/m02")
public class CacheLabController {

  private final CatalogReadService catalog;

  public CacheLabController(CatalogReadService catalog) {
    this.catalog = catalog;
  }

  /** P1 — one hot read. mode=db | cache */
  @GetMapping("/catalog")
  public Map<String, Object> read(@RequestParam(defaultValue = "db") String mode) {
    CatalogItem item = catalog.read(mode);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("item", item);
    out.put("stats", catalog.stats(mode));
    out.put("problem", "P1");
    return out;
  }

  /** P2 — DB truth vs Redis copy (detect staleness). */
  @GetMapping("/compare")
  public Map<String, Object> compare() {
    Map<String, Object> out = catalog.compare();
    out.put("problem", "P2");
    return out;
  }

  /**
   * P2 — update price in Postgres.
   * {@code invalidate=false} leaves Redis alone (stale demo).
   * {@code invalidate=true} DELs the cache key.
   */
  @PostMapping("/catalog")
  public Map<String, Object> update(@RequestBody UpdatePriceRequest body) {
    int price = body.priceCents() == null ? 5999 : body.priceCents();
    boolean invalidate = body.invalidate() == null || body.invalidate();
    Map<String, Object> out = catalog.updatePrice(price, invalidate);
    out.put("problem", "P2");
    return out;
  }

  @GetMapping("/stats")
  public CacheLabStats stats(@RequestParam(defaultValue = "db") String mode) {
    return catalog.stats(mode);
  }

  @PostMapping("/reset")
  public CacheLabStats reset() {
    catalog.resetCountersAndCache();
    return catalog.stats("db");
  }

  /**
   * P3 — clear cache, then {@code n} concurrent reads.
   * mode=cache → stampede (many DB hits). mode=singleflight → ~1 DB hit.
   */
  @PostMapping("/stampede")
  public Map<String, Object> stampede(
      @RequestParam(defaultValue = "50") int n,
      @RequestParam(defaultValue = "cache") String mode) {
    return catalog.runStampede(n, mode);
  }

  /** P4 step 1 — reader only: load DB snapshot, do not SET Redis yet. */
  @PostMapping("/p4/reader/start")
  public Map<String, Object> p4ReaderStart() {
    return catalog.p4StartReader();
  }

  /** P4 step 2 — writer only: UPDATE price + invalidate. */
  @PostMapping("/p4/writer")
  public Map<String, Object> p4Writer() {
    return catalog.p4WriterUpdate();
  }

  /** P4 step 3 — reader finishes SET (naive or generation-guard). */
  @PostMapping("/p4/reader/finish")
  public Map<String, Object> p4ReaderFinish(@RequestParam(defaultValue = "false") boolean protect) {
    return catalog.p4FinishReader(protect);
  }

  /** P5 — flush cache like Redis restart / empty after deploy. */
  @PostMapping("/p5/simulate-restart")
  public Map<String, Object> p5Restart() {
    return catalog.p5SimulateRestart();
  }

  /** P5 — preload hot key before traffic. */
  @PostMapping("/p5/warmup")
  public Map<String, Object> p5Warmup() {
    return catalog.p5Warmup();
  }

  /** P5 — concurrent traffic without wiping cache first. */
  @PostMapping("/p5/traffic")
  public Map<String, Object> p5Traffic(
      @RequestParam(defaultValue = "50") int n,
      @RequestParam(defaultValue = "cache") String mode) {
    return catalog.p5OpenTraffic(n, mode);
  }

  /** P6 — snapshot: DB + Redis + fake Node A/B local maps. */
  @GetMapping("/p6/status")
  public Map<String, Object> p6Status() {
    return catalog.p6Status();
  }

  /**
   * P6 — read as Node A or B.
   * store=local → that JVM's HashMap. store=redis → shared Redis cache-aside.
   */
  @PostMapping("/p6/read")
  public Map<String, Object> p6Read(
      @RequestParam(defaultValue = "a") String node,
      @RequestParam(defaultValue = "local") String store) {
    if (store != null && store.toLowerCase().contains("redis")) {
      return catalog.p6ReadRedis(node);
    }
    return catalog.p6ReadLocal(node);
  }

  /**
   * P6 — write price as Node A or B.
   * store=local → invalidate only that node's HashMap (bug).
   * store=redis → delete shared Redis key (fix).
   */
  @PostMapping("/p6/write")
  public Map<String, Object> p6Write(
      @RequestParam(defaultValue = "a") String node,
      @RequestParam(defaultValue = "local") String store,
      @RequestParam(defaultValue = "5999") int priceCents) {
    return catalog.p6Write(node, store, priceCents);
  }

  public record UpdatePriceRequest(Integer priceCents, Boolean invalidate) {}
}
