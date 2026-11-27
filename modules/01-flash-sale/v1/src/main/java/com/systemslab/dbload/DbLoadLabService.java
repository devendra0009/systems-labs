package com.systemslab.dbload;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import jakarta.annotation.PreDestroy;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Module 04 — DB under load.
 * P1: Missing index (Seq Scan) vs B-tree index (Index Scan).
 * P2: N+1 queries vs Batch IN vs JOIN.
 * P3: Connection pool exhaustion (mini 4-conn HikariCP pool).
 * P4: Lock waits, lock_timeout, and deadlocks vs consistent lock ordering.
 */
@Service
public class DbLoadLabService {

  private static final String EMAIL_INDEX = "idx_m04_orders_email";
  private static final Pattern EXEC_MS = Pattern.compile("Execution Time:\\s*([0-9.]+)\\s*ms");

  private final JdbcTemplate jdbc;
  private final HikariDataSource miniPool;

  private volatile double lastQueryMs = -1;
  private volatile String lastScanType = "—";
  private volatile String lastPlan = "";
  private volatile String lastNote = "Seed 100k rows, then run the query to see a full table scan.";

  // P2 state (N+1 vs Batch IN vs JOIN)
  private volatile String p2Mode = "—";
  private volatile int p2SqlCount = 0;
  private volatile double p2ElapsedMs = -1;
  private volatile int p2OrdersFetched = 0;
  private volatile int p2ItemsFetched = 0;
  private volatile String p2Trace = "";
  private volatile String p2Note =
      "Seed 50 orders with 3 items each, then compare N+1 (51 queries) vs Batch (2) vs JOIN (1).";

  // P3 state (Connection pool exhaustion)
  private volatile String p3Mode = "—";
  private volatile int p3Succeeded = 0;
  private volatile int p3TimedOut = 0;
  private volatile double p3FastMs = -1;
  private volatile String p3Log = "";
  private volatile String p3Note =
      "Mini HikariCP pool has only 4 connections (timeout 1500ms). Run BAD vs GOOD to see fast queries starve or fly.";

  // P4 state (Lock waits & deadlocks)
  private volatile String p4Mode = "—";
  private volatile String p4TxA = "—";
  private volatile String p4TxB = "—";
  private volatile long p4WaitMs = -1;
  private volatile String p4Log = "";
  private volatile String p4Note =
      "Run Lock Wait, Lock Timeout, Deadlock, and Ordered Locks to see how Postgres handles row contention.";

  // P5 state (Deep OFFSET vs Keyset pagination)
  private volatile String p5Mode = "—";
  private volatile double p5QueryMs = -1;
  private volatile String p5Plan = "";
  private volatile String p5Note =
      "With 100k rows, compare OFFSET 80000 (walks & discards 80k rows) vs Keyset WHERE id > 80000 (jumps straight there).";

  // P6 state (Read/write split & simulated replica lag)
  private final ScheduledExecutorService replicaScheduler =
      Executors.newSingleThreadScheduledExecutor();
  private volatile int p6LagMs = 2000;
  private volatile int p6ReplicaAmount = -1;
  private volatile long p6LastWriteAtMs = 0;
  private volatile String p6LastSource = "—";
  private volatile int p6LastValue = -1;
  private volatile boolean p6LastStale = false;
  private volatile String p6Note =
      "Write to Primary, then immediately Read from Replica (stale!) vs Read-Your-Own-Writes (fresh!).";

  public DbLoadLabService(JdbcTemplate jdbc, Environment env) {
    this.jdbc = jdbc;
    HikariConfig cfg = new HikariConfig();
    cfg.setPoolName("m04-mini-pool");
    cfg.setJdbcUrl(
        env.getProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/flashsale"));
    cfg.setUsername(env.getProperty("spring.datasource.username", "flashsale"));
    cfg.setPassword(env.getProperty("spring.datasource.password", "flashsale"));
    cfg.setMaximumPoolSize(4);
    cfg.setMinimumIdle(1);
    cfg.setConnectionTimeout(1500);
    this.miniPool = new HikariDataSource(cfg);
  }

  @PreDestroy
  public void closeMiniPool() {
    replicaScheduler.shutdownNow();
    miniPool.close();
  }

  public Map<String, Object> snapshot() {
    long rows = countRows();
    boolean hasIndex = indexExists(EMAIL_INDEX);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("rows", rows);
    out.put("emailIndex", hasIndex);
    out.put("lastQueryMs", lastQueryMs);
    out.put("lastScanType", lastScanType);
    out.put("lastPlan", lastPlan);
    out.put("note", lastNote);
    return out;
  }

  public Map<String, Object> seed(int rows) {
    int safeRows = Math.max(10_000, Math.min(rows, 500_000));
    long t0 = System.nanoTime();
    jdbc.execute("TRUNCATE TABLE m04_orders RESTART IDENTITY");

    // Fast bulk insert inside Postgres; ~5 rows match 'vip-buyer@lab.test'
    jdbc.update(
        """
        INSERT INTO m04_orders (customer_email, status, amount_cents, created_at)
        SELECT
          CASE
            WHEN g % 20000 = 0 THEN 'vip-buyer@lab.test'
            ELSE 'user-' || g || '@lab.test'
          END,
          CASE (g % 4)
            WHEN 0 THEN 'PAID'
            WHEN 1 THEN 'PENDING'
            WHEN 2 THEN 'SHIPPED'
            ELSE 'CANCELLED'
          END,
          1000 + (g % 9000),
          now() - ((g % 365) || ' days')::interval
        FROM generate_series(1, ?) AS g
        """,
        safeRows);

    jdbc.execute("ANALYZE m04_orders");
    double seedMs = (System.nanoTime() - t0) / 1_000_000.0;
    lastQueryMs = -1;
    lastScanType = "—";
    lastPlan = "";
    lastNote =
        String.format(
            "Seeded %,d rows in %.0f ms. Index is %s — now run the query!",
            safeRows, seedMs, indexExists(EMAIL_INDEX) ? "ON" : "OFF");

    Map<String, Object> out = snapshot();
    out.put("seedMs", Math.round(seedMs));
    return out;
  }

  public Map<String, Object> runQuery(String email) {
    String target = (email == null || email.isBlank()) ? "vip-buyer@lab.test" : email.trim();
    long rows = countRows();
    if (rows == 0) {
      lastNote = "Table is empty — click '1) Seed 100k rows' first.";
      return snapshot();
    }

    // Run real EXPLAIN (ANALYZE, BUFFERS) on Postgres
    List<String> planLines =
        jdbc.queryForList(
            "EXPLAIN (ANALYZE, BUFFERS) SELECT id, customer_email, status, amount_cents "
                + "FROM m04_orders WHERE customer_email = ?",
            String.class,
            target);

    String planText = String.join("\n", planLines);
    double execMs = parseExecutionMs(planText);
    String scanType = detectScanType(planText);

    lastQueryMs = execMs;
    lastScanType = scanType;
    lastPlan = planText;
    lastNote =
        scanType.contains("Seq Scan")
            ? String.format(
                "Full table scan (Seq Scan) across %,d rows took %.2f ms. Add the B-tree index and run again!",
                rows, execMs)
            : String.format(
                "%s jumped straight to matching rows in %.2f ms!", scanType, execMs);

    Map<String, Object> out = snapshot();
    out.put("email", target);
    return out;
  }

  public Map<String, Object> setEmailIndex(boolean enabled) {
    long t0 = System.nanoTime();
    if (enabled) {
      jdbc.execute(
          "CREATE INDEX IF NOT EXISTS " + EMAIL_INDEX + " ON m04_orders (customer_email)");
    } else {
      jdbc.execute("DROP INDEX IF EXISTS " + EMAIL_INDEX);
    }
    jdbc.execute("ANALYZE m04_orders");
    double ms = (System.nanoTime() - t0) / 1_000_000.0;
    lastNote =
        enabled
            ? String.format(
                "Created B-tree index '%s' in %.0f ms. Run the query again to compare!",
                EMAIL_INDEX, ms)
            : String.format(
                "Dropped index '%s' in %.0f ms. Run the query again to see Seq Scan return.",
                EMAIL_INDEX, ms);
    return snapshot();
  }

  public Map<String, Object> reset() {
    jdbc.execute("DROP INDEX IF EXISTS " + EMAIL_INDEX);
    jdbc.execute("TRUNCATE TABLE m04_order_items, m04_orders RESTART IDENTITY CASCADE");
    lastQueryMs = -1;
    lastScanType = "—";
    lastPlan = "";
    lastNote = "Reset complete (table empty, index dropped).";
    return snapshot();
  }

  // ─── P2: N+1 queries vs Batch IN vs JOIN ─────────────────────────────────

  public Map<String, Object> p2Snapshot() {
    long orders = countRows();
    Long items = jdbc.queryForObject("SELECT COUNT(*) FROM m04_order_items", Long.class);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("orders", orders);
    out.put("items", items == null ? 0L : items);
    out.put("mode", p2Mode);
    out.put("sqlCount", p2SqlCount);
    out.put("elapsedMs", p2ElapsedMs);
    out.put("ordersFetched", p2OrdersFetched);
    out.put("itemsFetched", p2ItemsFetched);
    out.put("trace", p2Trace);
    out.put("note", p2Note);
    return out;
  }

  public Map<String, Object> p2Seed(int orderCount) {
    int n = Math.max(10, Math.min(orderCount, 200));
    long existingOrders = countRows();
    if (existingOrders < n) {
      jdbc.update(
          """
          INSERT INTO m04_orders (customer_email, status, amount_cents, created_at)
          SELECT
            'buyer-' || g || '@lab.test',
            'PAID',
            1500 + (g * 100),
            now()
          FROM generate_series(1, ?) AS g
          """,
          n - (int) existingOrders);
    }

    jdbc.execute("TRUNCATE TABLE m04_order_items RESTART IDENTITY");
    jdbc.update(
        """
        INSERT INTO m04_order_items (order_id, sku, qty, price_cents)
        SELECT
          o.id,
          'SKU-' || o.id || '-' || item_no,
          item_no,
          500 * item_no
        FROM (SELECT id FROM m04_orders ORDER BY id LIMIT ?) o
        CROSS JOIN generate_series(1, 3) AS item_no
        """,
        n);

    p2Mode = "—";
    p2SqlCount = 0;
    p2ElapsedMs = -1;
    p2OrdersFetched = 0;
    p2ItemsFetched = 0;
    p2Trace = "";
    p2Note =
        String.format(
            "Seeded 3 items each for the first %d orders (%d items). Now compare N+1 vs Batch vs JOIN!",
            n, n * 3);
    return p2Snapshot();
  }

  public Map<String, Object> p2Run(String mode, int limit) {
    int n = Math.max(10, Math.min(limit, 200));
    Long itemCount = jdbc.queryForObject("SELECT COUNT(*) FROM m04_order_items", Long.class);
    if (itemCount == null || itemCount == 0) {
      p2Note = "No order items yet — click '1) Seed 50 orders × 3 items' first.";
      return p2Snapshot();
    }

    String m = mode == null ? "nplus1" : mode.toLowerCase();
    long t0 = System.nanoTime();
    int sqlCount = 0;
    int ordersFetched = 0;
    int itemsFetched = 0;
    StringBuilder trace = new StringBuilder();

    if ("nplus1".equals(m)) {
      List<Map<String, Object>> orders =
          jdbc.queryForList(
              "SELECT id, customer_email, status, amount_cents FROM m04_orders ORDER BY id LIMIT ?",
              n);
      sqlCount++;
      ordersFetched = orders.size();
      trace.append("1) SELECT id, customer_email, status, amount_cents FROM m04_orders ORDER BY id LIMIT ")
          .append(n)
          .append("\n");

      for (int i = 0; i < orders.size(); i++) {
        long orderId = ((Number) orders.get(i).get("id")).longValue();
        List<Map<String, Object>> items =
            jdbc.queryForList(
                "SELECT id, sku, qty, price_cents FROM m04_order_items WHERE order_id = ?",
                orderId);
        sqlCount++;
        itemsFetched += items.size();
        if (i < 4) {
          trace.append(i + 2)
              .append(") SELECT id, sku, qty, price_cents FROM m04_order_items WHERE order_id = ")
              .append(orderId)
              .append("\n");
        } else if (i == 4) {
          trace.append("   … (repeats ")
              .append(orders.size() - 4)
              .append(" more times — 1 query per order!)\n");
        }
      }
      p2Mode = "N+1";
    } else if ("batch".equals(m)) {
      List<Map<String, Object>> orders =
          jdbc.queryForList(
              "SELECT id, customer_email, status, amount_cents FROM m04_orders ORDER BY id LIMIT ?",
              n);
      sqlCount++;
      ordersFetched = orders.size();
      Long[] ids =
          orders.stream()
              .map(r -> ((Number) r.get("id")).longValue())
              .toArray(Long[]::new);

      List<Map<String, Object>> items =
          jdbc.queryForList(
              "SELECT id, order_id, sku, qty, price_cents FROM m04_order_items WHERE order_id = ANY(?)",
              (Object) ids);
      sqlCount++;
      itemsFetched = items.size();

      trace.append("1) SELECT id, customer_email, status, amount_cents FROM m04_orders ORDER BY id LIMIT ")
          .append(n)
          .append("\n2) SELECT id, order_id, sku, qty, price_cents FROM m04_order_items WHERE order_id = ANY($1)  -- all ")
          .append(ids.length)
          .append(" ids at once\n");
      p2Mode = "Batch IN";
    } else {
      List<Map<String, Object>> rows =
          jdbc.queryForList(
              """
              SELECT o.id AS order_id, o.customer_email, o.status, o.amount_cents,
                     i.id AS item_id, i.sku, i.qty, i.price_cents
              FROM (SELECT id, customer_email, status, amount_cents FROM m04_orders ORDER BY id LIMIT ?) o
              LEFT JOIN m04_order_items i ON i.order_id = o.id
              ORDER BY o.id, i.id
              """,
              n);
      sqlCount++;
      ordersFetched =
          (int) rows.stream().map(r -> r.get("order_id")).distinct().count();
      itemsFetched =
          (int) rows.stream().filter(r -> r.get("item_id") != null).count();

      trace.append("1) SELECT o.*, i.* FROM (SELECT … FROM m04_orders ORDER BY id LIMIT ")
          .append(n)
          .append(") o LEFT JOIN m04_order_items i ON i.order_id = o.id\n");
      p2Mode = "JOIN";
    }

    double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;
    p2SqlCount = sqlCount;
    p2ElapsedMs = elapsedMs;
    p2OrdersFetched = ordersFetched;
    p2ItemsFetched = itemsFetched;
    p2Trace = trace.toString();
    p2Note =
        "N+1".equals(p2Mode)
            ? String.format(
                "N+1 ran %d SQL round-trips for %d orders (%d items) in %.2f ms. Try Batch IN (2) or JOIN (1)!",
                sqlCount, ordersFetched, itemsFetched, elapsedMs)
            : String.format(
                "%s fetched %d orders (%d items) in just %d SQL round-trip(s) (%.2f ms).",
                p2Mode, ordersFetched, itemsFetched, sqlCount, elapsedMs);
    return p2Snapshot();
  }

  private long countRows() {
    Long n = jdbc.queryForObject("SELECT COUNT(*) FROM m04_orders", Long.class);
    return n == null ? 0L : n;
  }

  private boolean indexExists(String indexName) {
    Integer n =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'm04_orders' AND indexname = ?",
            Integer.class,
            indexName);
    return n != null && n > 0;
  }

  private static double parseExecutionMs(String plan) {
    Matcher m = EXEC_MS.matcher(plan);
    if (m.find()) {
      return Double.parseDouble(m.group(1));
    }
    return 0.0;
  }

  private static String detectScanType(String plan) {
    if (plan.contains("Index Only Scan")) return "Index Only Scan";
    if (plan.contains("Index Scan")) return "Index Scan";
    if (plan.contains("Bitmap Index Scan")) return "Bitmap Index Scan";
    if (plan.contains("Parallel Seq Scan")) return "Parallel Seq Scan";
    if (plan.contains("Seq Scan")) return "Seq Scan";
    return "Other";
  }

  // ─── P3: Connection pool exhaustion ──────────────────────────────────────

  public Map<String, Object> p3Snapshot() {
    HikariPoolMXBean mx = miniPool.getHikariPoolMXBean();
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("poolMax", miniPool.getMaximumPoolSize());
    out.put("poolActive", mx != null ? mx.getActiveConnections() : 0);
    out.put("poolIdle", mx != null ? mx.getIdleConnections() : 0);
    out.put("poolWaiting", mx != null ? mx.getThreadsAwaitingConnection() : 0);
    out.put("mode", p3Mode);
    out.put("succeeded", p3Succeeded);
    out.put("timedOut", p3TimedOut);
    out.put("fastMs", p3FastMs);
    out.put("log", p3Log);
    out.put("note", p3Note);
    return out;
  }

  public Map<String, Object> p3Run(String mode) {
    boolean bad = !"good".equalsIgnoreCase(mode);
    ExecutorService exec = Executors.newFixedThreadPool(6);
    List<String> lines = new ArrayList<>();
    AtomicInteger ok = new AtomicInteger();
    AtomicInteger fail = new AtomicInteger();
    List<Double> fastTimes = new ArrayList<>();

    try {
      List<Future<String>> futures = new ArrayList<>();
      // 4 slow tasks
      for (int i = 1; i <= 4; i++) {
        final int idx = i;
        futures.add(
            exec.submit(
                () -> {
                  long t0 = System.nanoTime();
                  if (bad) {
                    // BAD: holds DB connection open during 2.2s slow work / external HTTP call
                    try (Connection c = miniPool.getConnection();
                        Statement st = c.createStatement()) {
                      st.execute("SELECT pg_sleep(2.2)");
                      ok.incrementAndGet();
                      return String.format(
                          "slow-%d (held DB conn): OK in %.0f ms",
                          idx, (System.nanoTime() - t0) / 1_000_000.0);
                    } catch (Exception e) {
                      fail.incrementAndGet();
                      return String.format("slow-%d: FAILED (%s)", idx, shortMsg(e));
                    }
                  } else {
                    // GOOD: do slow external work OUTSIDE DB connection, borrow conn only for SQL
                    try {
                      Thread.sleep(2200);
                      try (Connection c = miniPool.getConnection();
                          Statement st = c.createStatement()) {
                        st.execute("SELECT 1");
                      }
                      ok.incrementAndGet();
                      return String.format(
                          "slow-%d (work outside TX): OK in %.0f ms (DB conn held ~2 ms)",
                          idx, (System.nanoTime() - t0) / 1_000_000.0);
                    } catch (Exception e) {
                      fail.incrementAndGet();
                      return String.format("slow-%d: FAILED (%s)", idx, shortMsg(e));
                    }
                  }
                }));
      }

      // Let the 4 slow tasks grab connections first
      Thread.sleep(150);

      // 2 fast health/lookup tasks that just need SELECT 1
      for (int i = 1; i <= 2; i++) {
        final int idx = i;
        futures.add(
            exec.submit(
                () -> {
                  long t0 = System.nanoTime();
                  try (Connection c = miniPool.getConnection();
                      Statement st = c.createStatement()) {
                    st.execute("SELECT 1");
                    double ms = (System.nanoTime() - t0) / 1_000_000.0;
                    synchronized (fastTimes) {
                      fastTimes.add(ms);
                    }
                    ok.incrementAndGet();
                    return String.format("fast-%d (SELECT 1): OK in %.1f ms", idx, ms);
                  } catch (Exception e) {
                    double ms = (System.nanoTime() - t0) / 1_000_000.0;
                    synchronized (fastTimes) {
                      fastTimes.add(ms);
                    }
                    fail.incrementAndGet();
                    return String.format(
                        "fast-%d (SELECT 1): TIMED OUT after %.0f ms — %s", idx, ms, shortMsg(e));
                  }
                }));
      }

      for (Future<String> f : futures) {
        lines.add(f.get(10, TimeUnit.SECONDS));
      }
    } catch (Exception e) {
      lines.add("Error: " + shortMsg(e));
    } finally {
      exec.shutdownNow();
    }

    double avgFast =
        fastTimes.isEmpty()
            ? -1
            : fastTimes.stream().mapToDouble(Double::doubleValue).average().orElse(-1);

    p3Mode = bad ? "BAD (slow in TX)" : "GOOD (short TX)";
    p3Succeeded = ok.get();
    p3TimedOut = fail.get();
    p3FastMs = avgFast;
    p3Log = String.join("\n", lines);
    p3Note =
        bad
            ? String.format(
                "4 slow queries hogged all 4 pool connections → %d fast SELECT 1 request(s) TIMED OUT (avg %.0f ms)!",
                fail.get(), avgFast)
            : String.format(
                "Slow work stayed outside the DB connection → all %d succeeded and fast SELECT 1 finished in %.1f ms!",
                ok.get(), avgFast);
    return p3Snapshot();
  }

  // ─── P4: Lock waits, lock_timeout, deadlocks vs ordered locks ────────────

  public Map<String, Object> p4Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p4Mode);
    out.put("txA", p4TxA);
    out.put("txB", p4TxB);
    out.put("waitMs", p4WaitMs);
    out.put("log", p4Log);
    out.put("note", p4Note);
    return out;
  }

  private void ensureTwoOrders() {
    Long n = jdbc.queryForObject("SELECT COUNT(*) FROM m04_orders WHERE id IN (1, 2)", Long.class);
    if (n == null || n < 2) {
      jdbc.update(
          """
          INSERT INTO m04_orders (id, customer_email, status, amount_cents)
          VALUES (1, 'lock-a@lab.test', 'PAID', 1000),
                 (2, 'lock-b@lab.test', 'PAID', 2000)
          ON CONFLICT (id) DO NOTHING
          """);
    }
  }

  public Map<String, Object> p4Run(String mode) {
    ensureTwoOrders();
    String m = mode == null ? "lock-wait" : mode.toLowerCase();
    ExecutorService exec = Executors.newFixedThreadPool(2);
    List<String> lines = new ArrayList<>();

    try {
      if ("lock-wait".equals(m) || "lock-timeout".equals(m)) {
        boolean withTimeout = "lock-timeout".equals(m);
        CountDownLatch aLocked = new CountDownLatch(1);

        Future<String> fa =
            exec.submit(
                () -> {
                  long t0 = System.nanoTime();
                  try (Connection c = miniPool.getConnection()) {
                    c.setAutoCommit(false);
                    try (PreparedStatement ps =
                        c.prepareStatement("SELECT id FROM m04_orders WHERE id = 1 FOR UPDATE")) {
                      ps.executeQuery();
                    }
                    aLocked.countDown();
                    Thread.sleep(1800);
                    c.commit();
                    return String.format(
                        "Committed after holding row #1 lock for %.0f ms",
                        (System.nanoTime() - t0) / 1_000_000.0);
                  } catch (Exception e) {
                    return "Failed: " + shortMsg(e);
                  }
                });

        aLocked.await(3, TimeUnit.SECONDS);
        long tb0 = System.nanoTime();
        Future<String> fb =
            exec.submit(
                () -> {
                  try (Connection c = miniPool.getConnection()) {
                    c.setAutoCommit(false);
                    if (withTimeout) {
                      try (Statement st = c.createStatement()) {
                        st.execute("SET LOCAL lock_timeout = '400ms'");
                      }
                    }
                    try (PreparedStatement ps =
                        c.prepareStatement(
                            "UPDATE m04_orders SET amount_cents = amount_cents + 1 WHERE id = 1")) {
                      ps.executeUpdate();
                    }
                    c.commit();
                    return String.format(
                        "Updated row #1 after waiting %.0f ms",
                        (System.nanoTime() - tb0) / 1_000_000.0);
                  } catch (Exception e) {
                    return String.format(
                        "Failed fast in %.0f ms — %s",
                        (System.nanoTime() - tb0) / 1_000_000.0, shortMsg(e));
                  }
                });

        String resB = fb.get(10, TimeUnit.SECONDS);
        long waitMs = (System.nanoTime() - tb0) / 1_000_000;
        String resA = fa.get(10, TimeUnit.SECONDS);

        p4Mode = withTimeout ? "Lock Timeout" : "Lock Wait";
        p4TxA = resA;
        p4TxB = resB;
        p4WaitMs = waitMs;
        lines.add("TX A: SELECT … WHERE id = 1 FOR UPDATE (holds lock 1800 ms)");
        lines.add("TX B: " + (withTimeout ? "SET LOCAL lock_timeout = '400ms'; " : "") + "UPDATE … WHERE id = 1");
        lines.add("→ TX A: " + resA);
        lines.add("→ TX B: " + resB);
        p4Log = String.join("\n", lines);
        p4Note =
            withTimeout
                ? "With lock_timeout = 400ms, TX B failed fast instead of freezing a thread and hogging a pool connection."
                : "TX B froze for ~1.8s waiting on TX A’s row lock. Under load, waiting writers pile up and exhaust the pool!";
      } else {
        // deadlock (A: 1->2, B: 2->1) vs ordered (A: 1->2, B: 1->2)
        boolean ordered = "ordered".equals(m);
        CountDownLatch firstLocksHeld = new CountDownLatch(2);
        long t0 = System.nanoTime();

        Future<String> fa =
            exec.submit(
                () -> runTwoRowLock("TX A", 1, 2, ordered ? null : firstLocksHeld));
        Future<String> fb =
            exec.submit(
                () ->
                    runTwoRowLock(
                        "TX B",
                        ordered ? 1 : 2,
                        ordered ? 2 : 1,
                        ordered ? null : firstLocksHeld));

        String resA = fa.get(10, TimeUnit.SECONDS);
        String resB = fb.get(10, TimeUnit.SECONDS);
        long totalMs = (System.nanoTime() - t0) / 1_000_000;

        p4Mode = ordered ? "Ordered (1→2)" : "Deadlock (1→2 vs 2→1)";
        p4TxA = resA;
        p4TxB = resB;
        p4WaitMs = totalMs;
        lines.add("TX A locks: row 1 → row 2");
        lines.add("TX B locks: " + (ordered ? "row 1 → row 2 (same order!)" : "row 2 → row 1 (opposite order!)"));
        lines.add("→ TX A: " + resA);
        lines.add("→ TX B: " + resB);
        p4Log = String.join("\n", lines);
        p4Note =
            ordered
                ? "Both transactions locked rows in ascending ID order (1 → 2) → ZERO deadlocks!"
                : "Classic deadlock cycle! Postgres detected it and aborted one transaction (SQLState 40P01) so the other could finish.";
      }
    } catch (Exception e) {
      p4Log = "Error: " + shortMsg(e);
      p4Note = "Error running P4: " + shortMsg(e);
    } finally {
      exec.shutdownNow();
    }
    return p4Snapshot();
  }

  private String runTwoRowLock(String name, long firstId, long secondId, CountDownLatch barrier) {
    long t0 = System.nanoTime();
    try (Connection c = miniPool.getConnection()) {
      c.setAutoCommit(false);
      try (PreparedStatement ps1 =
          c.prepareStatement("SELECT id FROM m04_orders WHERE id = ? FOR UPDATE")) {
        ps1.setLong(1, firstId);
        ps1.executeQuery();
      }
      if (barrier != null) {
        barrier.countDown();
        barrier.await(3, TimeUnit.SECONDS);
      } else {
        Thread.sleep(80);
      }
      try (PreparedStatement ps2 =
          c.prepareStatement("UPDATE m04_orders SET amount_cents = amount_cents + 1 WHERE id = ?")) {
        ps2.setLong(1, secondId);
        ps2.executeUpdate();
      }
      c.commit();
      return String.format(
          "OK (%d→%d) in %.0f ms", firstId, secondId, (System.nanoTime() - t0) / 1_000_000.0);
    } catch (Exception e) {
      return String.format(
          "ABORTED in %.0f ms — %s", (System.nanoTime() - t0) / 1_000_000.0, shortMsg(e));
    }
  }

  private static String shortMsg(Throwable t) {
    Throwable cur = t;
    while (cur.getCause() != null) cur = cur.getCause();
    String msg = cur.getMessage();
    if (msg == null) return cur.getClass().getSimpleName();
    int nl = msg.indexOf('\n');
    return nl > 0 ? msg.substring(0, nl) : msg;
  }

  // ─── P5: Deep OFFSET vs Keyset (cursor) pagination ───────────────────────

  public Map<String, Object> p5Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("rows", countRows());
    out.put("mode", p5Mode);
    out.put("queryMs", p5QueryMs);
    out.put("plan", p5Plan);
    out.put("note", p5Note);
    return out;
  }

  public Map<String, Object> p5Run(String mode, int offset, int limit) {
    long rows = countRows();
    if (rows < 50_000) {
      p5Note = "Need at least 50k rows to feel deep OFFSET — click 'Seed 100k rows' first.";
      return p5Snapshot();
    }
    int safeOffset = Math.max(1000, Math.min(offset, (int) rows - 50));
    int safeLimit = Math.max(10, Math.min(limit, 100));
    boolean keyset = "keyset".equalsIgnoreCase(mode);

    List<String> planLines =
        keyset
            ? jdbc.queryForList(
                "EXPLAIN (ANALYZE, BUFFERS) SELECT id, customer_email, status, amount_cents "
                    + "FROM m04_orders WHERE id > ? ORDER BY id LIMIT ?",
                String.class,
                safeOffset,
                safeLimit)
            : jdbc.queryForList(
                "EXPLAIN (ANALYZE, BUFFERS) SELECT id, customer_email, status, amount_cents "
                    + "FROM m04_orders ORDER BY id LIMIT ? OFFSET ?",
                String.class,
                safeLimit,
                safeOffset);

    String planText = String.join("\n", planLines);
    double execMs = parseExecutionMs(planText);

    p5Mode = keyset ? "Keyset (WHERE id >)" : "Deep OFFSET";
    p5QueryMs = execMs;
    p5Plan = planText;
    p5Note =
        keyset
            ? String.format(
                "Keyset jumped straight to id > %,d via the primary key index in %.2f ms (constant speed at any depth!).",
                safeOffset, execMs)
            : String.format(
                "OFFSET %,d forced Postgres to walk and discard %,d rows just to return %d (%.2f ms).",
                safeOffset, safeOffset, safeLimit, execMs);
    return p5Snapshot();
  }

  // ─── P6: Read/write split & replica lag + read-your-own-writes ───────────

  private int readPrimaryAmount() {
    ensureTwoOrders();
    Integer amt =
        jdbc.queryForObject(
            "SELECT amount_cents FROM m04_orders WHERE id = 1", Integer.class);
    return amt == null ? 1000 : amt;
  }

  public Map<String, Object> p6Snapshot() {
    int primary = readPrimaryAmount();
    if (p6ReplicaAmount < 0) {
      p6ReplicaAmount = primary;
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("primaryValue", primary);
    out.put("replicaValue", p6ReplicaAmount);
    out.put("lagMs", p6LagMs);
    out.put("inSync", primary == p6ReplicaAmount);
    out.put("lastSource", p6LastSource);
    out.put("lastValue", p6LastValue);
    out.put("stale", p6LastStale);
    out.put("note", p6Note);
    return out;
  }

  public Map<String, Object> p6Write() {
    ensureTwoOrders();
    jdbc.update("UPDATE m04_orders SET amount_cents = amount_cents + 100 WHERE id = 1");
    int newVal = readPrimaryAmount();
    p6LastWriteAtMs = System.currentTimeMillis();

      int lag = p6LagMs;
      if (lag <= 0) {
        p6ReplicaAmount = newVal;
      } else {
        replicaScheduler.schedule(
            () -> {
              p6ReplicaAmount = newVal;
            },
            lag,
            TimeUnit.MILLISECONDS);
      }

    p6Note =
        String.format(
            "Wrote amount_cents = %d to PRIMARY. Replica will catch up in %d ms — try reading now!",
            newVal, lag);
    return p6Snapshot();
  }

  public Map<String, Object> p6Read(String strategy) {
    int primary = readPrimaryAmount();
    if (p6ReplicaAmount < 0) p6ReplicaAmount = primary;

    String s = strategy == null ? "replica" : strategy.toLowerCase();
    boolean recentlyWrote = (System.currentTimeMillis() - p6LastWriteAtMs) < (p6LagMs + 250L);

    if ("primary".equals(s)) {
      p6LastSource = "PRIMARY";
      p6LastValue = primary;
      p6LastStale = false;
      p6Note =
          String.format(
              "Read from PRIMARY → %d (always fresh, but every read hits the write database).",
              primary);
    } else if ("ryw".equals(s)) {
      if (recentlyWrote) {
        p6LastSource = "PRIMARY (RYW)";
        p6LastValue = primary;
        p6LastStale = false;
        p6Note =
            String.format(
                "Read-Your-Own-Writes saw a recent write → routed to PRIMARY (%d, fresh!). After lag window it uses Replica.",
                primary);
      } else {
        p6LastSource = "REPLICA (RYW)";
        p6LastValue = p6ReplicaAmount;
        p6LastStale = p6ReplicaAmount != primary;
        p6Note =
            String.format(
                "No recent write → routed to REPLICA (%d), keeping load off Primary!",
                p6ReplicaAmount);
      }
    } else {
      p6LastSource = "REPLICA";
      p6LastValue = p6ReplicaAmount;
      p6LastStale = p6ReplicaAmount != primary;
      p6Note =
          p6LastStale
              ? String.format(
                  "STALE READ! Replica returned %d while Primary already has %d (replica is still catching up).",
                  p6ReplicaAmount, primary)
              : String.format(
                  "Replica caught up → returned %d (matches Primary).", p6ReplicaAmount);
    }
    return p6Snapshot();
  }
}
