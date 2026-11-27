package com.systemslab.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Module 02 — P1 cache-aside, P2 invalidate, P3 stampede + singleflight.
 */
@Service
public class CatalogReadService {

  public static final String ITEM_ID = "hot-gadget";
  public static final String REDIS_KEY = "m02:catalog:" + ITEM_ID;
  /** Shared generation for multi-node guards (P6) — lives in Redis, not a JVM field. */
  public static final String GEN_KEY = REDIS_KEY + ":gen";

  private final JdbcTemplate jdbc;
  private final StringRedisTemplate redis;
  private final ObjectMapper json;
  private final MeterRegistry registry;
  private final long dbDelayMs;

  private final AtomicLong dbHits = new AtomicLong();
  private final AtomicLong redisHits = new AtomicLong();
  private final AtomicLong redisMisses = new AtomicLong();
  private final AtomicLong lastLatencyMs = new AtomicLong();

  /**
   * Bumps on every invalidate/write that changes cache generation.
   * A fill that started under generation G must not SET Redis if generation moved on (P4).
   * <p>This is <strong>per-JVM</strong> — wrong under multi-node (see P6 Redis {@link #GEN_KEY}).
   */
  private final AtomicLong cacheGeneration = new AtomicLong(0);

  /** In-flight DB loads keyed by Redis key — singleflight / request coalescing. */
  private final ConcurrentHashMap<String, CompletableFuture<CatalogItem>> inflight =
      new ConcurrentHashMap<>();

  /**
   * P6 — fake two app JVMs inside one process. Each has its own HashMap "cache".
   * Real multi-node would be two processes; the bug is the same: local maps diverge.
   */
  private final ConcurrentHashMap<String, CatalogItem> jvmNodeA = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, CatalogItem> jvmNodeB = new ConcurrentHashMap<>();

  public CatalogReadService(
      JdbcTemplate jdbc,
      StringRedisTemplate redis,
      ObjectMapper json,
      MeterRegistry registry,
      @Value("${flashsale.cache-lab-db-delay-ms:25}") long dbDelayMs) {
    this.jdbc = jdbc;
    this.redis = redis;
    this.json = json;
    this.registry = registry;
    this.dbDelayMs = Math.max(0, dbDelayMs);
  }

  public CatalogItem read(String mode) {
    long start = System.nanoTime();
    try {
      String m = mode == null ? "db" : mode.trim().toLowerCase();
      return switch (m) {
        case "cache", "cache-aside" -> readCacheAside(false);
        case "singleflight", "cache-lock", "sf" -> readCacheAside(true);
        default -> withSource(loadFromDb(true), "db");
      };
    } finally {
      lastLatencyMs.set((System.nanoTime() - start) / 1_000_000L);
    }
  }

  private CatalogItem readCacheAside(boolean singleflight) {
    CatalogItem fromRedis = readRedisHit();
    if (fromRedis != null) {
      return fromRedis;
    }

    redisMisses.incrementAndGet();
    registry.counter("flashsale.cache.lab", "result", "redis_miss").increment();

    if (!singleflight) {
      return loadDbAndFill();
    }

    CompletableFuture<CatalogItem> future =
        inflight.computeIfAbsent(REDIS_KEY, key -> CompletableFuture.supplyAsync(() -> {
          try {
            CatalogItem again = readRedisHit();
            if (again != null) {
              return again;
            }
            return loadDbAndFill();
          } finally {
            inflight.remove(key);
          }
        }));

    try {
      CatalogItem item = future.join();
      return withSource(item, "singleflight");
    } catch (Exception e) {
      return loadDbAndFill();
    }
  }

  private CatalogItem readRedisHit() {
    String cached = redis.opsForValue().get(REDIS_KEY);
    if (cached == null) {
      return null;
    }
    try {
      CatalogItem item = json.readValue(cached, CatalogItem.class);
      redisHits.incrementAndGet();
      registry.counter("flashsale.cache.lab", "result", "redis_hit").increment();
      return withSource(item, "redis");
    } catch (JsonProcessingException e) {
      redis.delete(REDIS_KEY);
      return null;
    }
  }

  private CatalogItem loadDbAndFill() {
    CatalogItem item = loadFromDb(true);
    try {
      redis.opsForValue().set(REDIS_KEY, json.writeValueAsString(withSource(item, "redis")));
    } catch (JsonProcessingException ignored) {
      // still return DB row
    }
    return withSource(item, "db-then-redis");
  }

  /**
   * P3 — empty the cache, then fire {@code n} reads at the same moment.
   * Naive cache-aside → many DB hits. Singleflight → ~1 DB hit.
   */
  public Map<String, Object> runStampede(int n, String mode) {
    return runConcurrentReads(n, mode, true, "P3");
  }

  /**
   * Concurrent reads with optional cache clear. Used by P3 (always clear) and P5 (traffic after
   * restart / after warmup).
   */
  public Map<String, Object> runConcurrentReads(
      int n, String mode, boolean clearCacheFirst, String problem) {
    int count = Math.max(1, Math.min(n, 200));
    String m = mode == null ? "cache" : mode;

    if (clearCacheFirst) {
      redis.delete(REDIS_KEY);
    }
    boolean redisPresentBefore = Boolean.TRUE.equals(redis.hasKey(REDIS_KEY));
    dbHits.set(0);
    redisHits.set(0);
    redisMisses.set(0);
    lastLatencyMs.set(0);

    ExecutorService pool = Executors.newFixedThreadPool(Math.min(count, 64));
    CountDownLatch gate = new CountDownLatch(1);
    List<Future<?>> futures = new ArrayList<>(count);
    long wallStart = System.nanoTime();

    for (int i = 0; i < count; i++) {
      futures.add(
          pool.submit(
              () -> {
                gate.await();
                read(m);
                return null;
              }));
    }
    gate.countDown();

    for (Future<?> f : futures) {
      try {
        f.get(60, TimeUnit.SECONDS);
      } catch (Exception e) {
        // count what we can; continue
      }
    }
    pool.shutdownNow();

    long wallMs = (System.nanoTime() - wallStart) / 1_000_000L;
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", problem);
    out.put("requests", count);
    out.put("mode", m);
    out.put("wallMs", wallMs);
    out.put("clearedCacheFirst", clearCacheFirst);
    out.put("redisKeyPresentBeforeTraffic", redisPresentBefore);
    out.put("stats", stats(m));
    out.put("redisKeyPresent", Boolean.TRUE.equals(redis.hasKey(REDIS_KEY)));
    if ("P5".equals(problem)) {
      out.put(
          "lesson",
          redisPresentBefore
              ? "Warm cache + traffic → mostly Redis hits (DB mostly skipped)"
              : "Cold cache + traffic → miss storm (DB paid the bill)");
    } else {
      out.put(
          "lesson",
          m.contains("single") || m.contains("sf") || m.contains("lock")
              ? "Singleflight: many misses coalesced into ~1 DB load"
              : "Stampede: many concurrent misses each hit Postgres");
    }
    return out;
  }

  /** P5 — pretend Redis restarted / flushed (cache empty, local pending state cleared). */
  public Map<String, Object> p5SimulateRestart() {
    redis.delete(REDIS_KEY);
    pendingReader = null;
    inflight.clear();
    cacheGeneration.incrementAndGet();
    dbHits.set(0);
    redisHits.set(0);
    redisMisses.set(0);
    lastLatencyMs.set(0);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P5");
    out.put("event", "simulate-restart");
    out.put("redisKeyPresent", false);
    out.put("cacheGeneration", cacheGeneration.get());
    out.put("stats", stats("cache"));
    out.put(
        "lesson",
        "Simulated Redis flush / cold start — key gone. Opening traffic now = miss storm. "
            + "Or click Warmup first, then traffic.");
    return out;
  }

  /** P5 — preload hot key from DB into Redis before users arrive. */
  public Map<String, Object> p5Warmup() {
    CatalogItem item = peekDb();
    writeRedis(item);
    dbHits.incrementAndGet(); // warmup still costs one DB read — paid at deploy time
    registry.counter("flashsale.cache.lab", "result", "warmup").increment();

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P5");
    out.put("event", "warmup");
    out.put("item", withSource(item, "redis"));
    out.put("redisKeyPresent", true);
    out.put("stats", stats("cache"));
    out.put(
        "lesson",
        "Warmup loaded hot-gadget into Redis (1 DB hit at deploy time). "
            + "Now open traffic — readers should mostly hit Redis.");
    return out;
  }

  /** P5 — open concurrent traffic without clearing cache (uses whatever is in Redis now). */
  public Map<String, Object> p5OpenTraffic(int n, String mode) {
    return runConcurrentReads(n, mode, false, "P5");
  }

  // ─── P6: local JVM maps vs shared Redis ───────────────────────────────────

  private ConcurrentHashMap<String, CatalogItem> p6NodeMap(String node) {
    return "b".equalsIgnoreCase(node) ? jvmNodeB : jvmNodeA;
  }

  private String p6NodeLabel(String node) {
    return "b".equalsIgnoreCase(node) ? "B" : "A";
  }

  private long redisGeneration() {
    String raw = redis.opsForValue().get(GEN_KEY);
    if (raw == null || raw.isBlank()) {
      return 0L;
    }
    try {
      return Long.parseLong(raw.trim());
    } catch (NumberFormatException e) {
      return 0L;
    }
  }

  private long bumpRedisGeneration() {
    Long v = redis.opsForValue().increment(GEN_KEY);
    return v == null ? 0L : v;
  }

  /** P6 — read via one fake JVM's local HashMap (not Redis). */
  public Map<String, Object> p6ReadLocal(String node) {
    String label = p6NodeLabel(node);
    ConcurrentHashMap<String, CatalogItem> map = p6NodeMap(node);
    CatalogItem cached = map.get(ITEM_ID);
    Map<String, Object> out = p6Status();
    out.put("who", "Node " + label + " LOCAL");
    if (cached != null) {
      out.put("item", withSource(cached, "jvm-" + label.toLowerCase()));
      out.put(
          "lesson",
          "Node " + label + " HashMap HIT — never asked Redis or (this time) Postgres. "
              + "Other nodes cannot see or clear this map.");
      return out;
    }
    CatalogItem fresh = withSource(loadFromDb(true), "jvm-" + label.toLowerCase());
    map.put(ITEM_ID, fresh);
    out = p6Status();
    out.put("who", "Node " + label + " LOCAL");
    out.put("item", fresh);
    out.put(
        "lesson",
        "Node " + label + " HashMap MISS → loaded Postgres into *this JVM only*. "
            + "Node " + ("A".equals(label) ? "B" : "A") + " still has its own copy (or empty).");
    return out;
  }

  /** P6 — read via shared Redis (cache-aside), tagged with which node handled it. */
  public Map<String, Object> p6ReadRedis(String node) {
    String label = p6NodeLabel(node);
    CatalogItem item = read("cache");
    Map<String, Object> out = p6Status();
    out.put("who", "Node " + label + " → Redis");
    out.put("item", item);
    out.put(
        "lesson",
        "Node " + label + " used *shared* Redis key. Both nodes see the same copy after a fill.");
    return out;
  }

  /**
   * P6 — update Postgres price.
   * {@code store=local}: clear only the writer node's HashMap (classic multi-node bug).
   * {@code store=redis}: DEL shared Redis key (+ bump Redis generation).
   */
  public Map<String, Object> p6Write(String node, String store, int priceCents) {
    String label = p6NodeLabel(node);
    String s = store == null ? "local" : store.trim().toLowerCase();
    jdbc.update(
        "UPDATE catalog_items SET price_cents = ?, updated_at = now() WHERE id = ?",
        priceCents,
        ITEM_ID);
    cacheGeneration.incrementAndGet(); // local gen still bumps (P4 world) — useless to the other "node"

    if (s.contains("redis") || s.contains("shared")) {
      redis.delete(REDIS_KEY);
      long gen = bumpRedisGeneration();
      jvmNodeA.clear();
      jvmNodeB.clear(); // demo focus is Redis; wipe locals so UI isn't confusing
      Map<String, Object> out = p6Status();
      out.put("who", "Node " + label + " WRITE + Redis invalidate");
      out.put("redisGeneration", gen);
      out.put(
          "lesson",
          "DB updated + shared Redis key deleted (gen=" + gen + "). "
              + "Next read on *any* node misses and refills the same key.");
      return out;
    }

    p6NodeMap(node).remove(ITEM_ID);
    Map<String, Object> out = p6Status();
    out.put("who", "Node " + label + " WRITE + local invalidate only");
    out.put(
        "lesson",
        "DB is $" + String.format("%.2f", priceCents / 100.0)
            + " but only Node " + label + "'s HashMap was cleared. "
            + "The other node can still serve the old price — multi-node local-cache bug.");
    return out;
  }

  public Map<String, Object> p6Status() {
    CatalogItem db = peekDb();
    CatalogItem redisItem = peekCache();
    CatalogItem a = jvmNodeA.get(ITEM_ID);
    CatalogItem b = jvmNodeB.get(ITEM_ID);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P6");
    out.put("db", db);
    out.put("redis", redisItem);
    out.put("nodeA", a);
    out.put("nodeB", b);
    out.put("localGeneration", cacheGeneration.get());
    out.put("redisGeneration", redisGeneration());
    out.put("staleA", a != null && a.priceCents() != db.priceCents());
    out.put("staleB", b != null && b.priceCents() != db.priceCents());
    out.put("staleRedis", redisItem != null && redisItem.priceCents() != db.priceCents());
    out.put("stats", stats("cache"));
    return out;
  }

  /**
   * P4 step state: a slow <em>reader</em> that already SELECTed DB but has not SET Redis yet.
   * Writer is a different API ({@link #p4WriterUpdate()}).
   */
  private volatile PendingReader pendingReader;

  private record PendingReader(CatalogItem snapshot, long genWhenMissStarted) {}

  /** P4 step 1 — READER only: miss, load DB snapshot, hold it (do not SET Redis yet). */
  public Map<String, Object> p4StartReader() {
    redis.delete(REDIS_KEY);
    jdbc.update(
        "UPDATE catalog_items SET price_cents = 4999, updated_at = now() WHERE id = ?",
        ITEM_ID);

    long gen = cacheGeneration.get();
    CatalogItem snapshot = peekDb(); // $49.99
    dbHits.incrementAndGet();
    sleepDb();
    pendingReader = new PendingReader(snapshot, gen);

    Map<String, Object> out = p4Snapshot("Th1 READER");
    out.put(
        "lesson",
        "Th1 (reader) held snapshot "
            + snapshot.priceCents()
            + "¢ at generation "
            + gen
            + " — has NOT written Redis yet. Now click Th2 writer.");
    out.put("pendingReader", true);
    out.put("heldPriceCents", snapshot.priceCents());
    out.put("heldGeneration", gen);
    return out;
  }

  /** P4 step 2 — WRITER only: update DB + invalidate + bump generation. */
  public Map<String, Object> p4WriterUpdate() {
    jdbc.update(
        "UPDATE catalog_items SET price_cents = 5999, updated_at = now() WHERE id = ?",
        ITEM_ID);
    long gen = cacheGeneration.incrementAndGet();
    redis.delete(REDIS_KEY);
    registry.counter("flashsale.cache.lab", "result", "invalidate").increment();

    Map<String, Object> out = p4Snapshot("Th2 WRITER");
    out.put(
        "lesson",
        "Th2 (writer) set DB to $59.99, bumped generation to "
            + gen
            + ", deleted Redis. Th1 still holds old $49.99 in memory — click Th1 finish next.");
    out.put("pendingReader", pendingReader != null);
    if (pendingReader != null) {
      out.put("heldPriceCents", pendingReader.snapshot().priceCents());
      out.put("heldGeneration", pendingReader.genWhenMissStarted());
    }
    return out;
  }

  /**
   * P4 step 3 — READER finishes: try to SET Redis with the held snapshot.
   * {@code protect=false} always SETs (bug). {@code protect=true} SETs only if generation unchanged.
   */
  public Map<String, Object> p4FinishReader(boolean protect) {
    PendingReader held = pendingReader;
    if (held == null) {
      Map<String, Object> out = p4Snapshot("Th1 READER");
      out.put("lesson", "No pending Th1 reader — click “Th1 start reader” first.");
      out.put("pendingReader", false);
      return out;
    }

    long genNow = cacheGeneration.get();
    boolean wroteOldToRedis = false;
    boolean skippedStaleFill = false;

    if (protect) {
      if (genNow == held.genWhenMissStarted()) {
        writeRedis(held.snapshot());
        wroteOldToRedis = true;
      } else {
        skippedStaleFill = true;
        registry.counter("flashsale.cache.lab", "result", "stale_fill_skipped").increment();
      }
    } else {
      writeRedis(held.snapshot());
      wroteOldToRedis = true;
      registry.counter("flashsale.cache.lab", "result", "stale_fill_wrote").increment();
    }

    pendingReader = null;

    Map<String, Object> out = p4Snapshot("Th1 READER finish");
    out.put("protect", protect);
    out.put("heldPriceCents", held.snapshot().priceCents());
    out.put("heldGeneration", held.genWhenMissStarted());
    out.put("genNow", genNow);
    out.put("wroteOldToRedis", wroteOldToRedis);
    out.put("skippedStaleFill", skippedStaleFill);
    out.put("pendingReader", false);
    out.put(
        "lesson",
        protect
            ? (skippedStaleFill
                ? "Th1 finish (guard): generation moved "
                    + held.genWhenMissStarted()
                    + "→"
                    + genNow
                    + " — SKIPPED SET. Redis not poisoned."
                : "Th1 finish (guard): generation unchanged — SET allowed.")
            : "Th1 finish (naive): SETted old "
                + held.snapshot().priceCents()
                + "¢ into Redis even though DB may be newer → STALE if writer already ran.");
    return out;
  }

  private Map<String, Object> p4Snapshot(String who) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P4");
    out.put("who", who);
    out.put("cacheGeneration", cacheGeneration.get());
    out.put("db", peekDb());
    out.put("cached", peekCache());
    out.put("stale", isStale());
    out.put("stats", stats("cache"));
    return out;
  }

  private void writeRedis(CatalogItem item) {
    try {
      redis.opsForValue().set(REDIS_KEY, json.writeValueAsString(withSource(item, "redis")));
    } catch (JsonProcessingException ignored) {
      // ignore for lab
    }
  }

  public Map<String, Object> updatePrice(int priceCents, boolean invalidate) {
    jdbc.update(
        """
        UPDATE catalog_items
        SET price_cents = ?, updated_at = now()
        WHERE id = ?
        """,
        priceCents,
        ITEM_ID);

    boolean deleted = false;
    if (invalidate) {
      cacheGeneration.incrementAndGet();
      deleted = Boolean.TRUE.equals(redis.delete(REDIS_KEY));
      registry.counter("flashsale.cache.lab", "result", "invalidate").increment();
    } else {
      registry.counter("flashsale.cache.lab", "result", "write_no_invalidate").increment();
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("db", peekDb());
    out.put("cached", peekCache());
    out.put("invalidated", invalidate);
    out.put("redisKeyDeleted", deleted);
    out.put("stale", isStale());
    out.put("stats", stats("cache"));
    return out;
  }

  public Map<String, Object> compare() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("db", peekDb());
    out.put("cached", peekCache());
    out.put("stale", isStale());
    out.put("stats", stats("cache"));
    return out;
  }

  private boolean isStale() {
    CatalogItem db = peekDb();
    CatalogItem cached = peekCache();
    return cached != null && db.priceCents() != cached.priceCents();
  }

  public CatalogItem peekDb() {
    return withSource(loadFromDb(false), "db");
  }

  public CatalogItem peekCache() {
    String cached = redis.opsForValue().get(REDIS_KEY);
    if (cached == null) {
      return null;
    }
    try {
      return withSource(json.readValue(cached, CatalogItem.class), "redis");
    } catch (JsonProcessingException e) {
      return null;
    }
  }

  private CatalogItem loadFromDb(boolean countAndDelay) {
    if (countAndDelay) {
      dbHits.incrementAndGet();
      registry.counter("flashsale.cache.lab", "result", "db_hit").increment();
      sleepDb();
    }
    Map<String, Object> row = jdbc.queryForMap(
        """
        SELECT id, name, description, price_cents
        FROM catalog_items
        WHERE id = ?
        """,
        ITEM_ID);
    return new CatalogItem(
        (String) row.get("id"),
        (String) row.get("name"),
        (String) row.get("description"),
        ((Number) row.get("price_cents")).intValue(),
        "db");
  }

  private static CatalogItem withSource(CatalogItem item, String source) {
    return new CatalogItem(item.id(), item.name(), item.description(), item.priceCents(), source);
  }

  private void sleepDb() {
    if (dbDelayMs <= 0) {
      return;
    }
    try {
      Thread.sleep(dbDelayMs);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  public CacheLabStats stats(String mode) {
    Boolean present = redis.hasKey(REDIS_KEY);
    return new CacheLabStats(
        dbHits.get(),
        redisHits.get(),
        redisMisses.get(),
        lastLatencyMs.get(),
        mode == null ? "-" : mode,
        REDIS_KEY,
        Boolean.TRUE.equals(present));
  }

  public void resetCountersAndCache() {
    dbHits.set(0);
    redisHits.set(0);
    redisMisses.set(0);
    lastLatencyMs.set(0);
    inflight.clear();
    pendingReader = null;
    cacheGeneration.incrementAndGet();
    jvmNodeA.clear();
    jvmNodeB.clear();
    redis.delete(REDIS_KEY);
    redis.delete(GEN_KEY);
    jdbc.update(
        "UPDATE catalog_items SET price_cents = 4999, updated_at = now() WHERE id = ?",
        ITEM_ID);
  }
}
