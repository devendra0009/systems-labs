package com.systemslab.resilience;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Module 05 — Resilience.
 * P1: Missing timeouts (hanging dependency) vs fail-fast timeouts.
 * P2: Retry storm (immediate retries) vs exponential backoff + jitter.
 */
@Service
public class ResilienceLabService {

  // P1 state
  private volatile String p1Mode = "—";
  private volatile long p1ElapsedMs = -1;
  private volatile String p1Outcome = "—";
  private volatile String p1Log = "";
  private volatile String p1Note =
      "Partner is hanging for 2,500 ms. Compare No Timeout (blocks thread 2.5s) vs 400 ms Timeout (fails fast).";

  // P2 state
  private volatile String p2Mode = "—";
  private volatile int p2Succeeded = 0;
  private volatile int p2Failed = 0;
  private volatile int p2TotalAttempts = 0;
  private volatile long p2ElapsedMs = -1;
  private volatile String p2Log = "";
  private volatile String p2Note =
      "12 callers hit a partner during a 180 ms blip (max 4 concurrent). Compare Naive Retry vs Backoff + Jitter.";

  // ─── P1: Timeouts ────────────────────────────────────────────────────────

  public Map<String, Object> p1Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p1Mode);
    out.put("elapsedMs", p1ElapsedMs);
    out.put("outcome", p1Outcome);
    out.put("log", p1Log);
    out.put("note", p1Note);
    return out;
  }

  public Map<String, Object> p1Run(String mode) {
    boolean withTimeout = "timeout".equalsIgnoreCase(mode);
    long t0 = System.nanoTime();
    List<String> lines = new ArrayList<>();
    lines.add("→ Calling downstream payment partner (currently hanging for 2,500 ms)…");

    if (!withTimeout) {
      try {
        Thread.sleep(2500);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        p1Mode = "No Timeout";
        p1ElapsedMs = ms;
        p1Outcome = "STUCK " + ms + " ms";
        lines.add("✗ Thread sat blocked for " + ms + " ms waiting on a hanging partner!");
        lines.add("  Under 50 concurrent users, all Tomcat threads freeze → whole app goes down.");
        p1Log = String.join("\n", lines);
        p1Note =
            "No timeout: your thread sat frozen for "
                + ms
                + " ms. Under real traffic, hanging calls exhaust all server threads!";
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    } else {
      ExecutorService exec = Executors.newSingleThreadExecutor();
      try {
        CompletableFuture<String> call =
            CompletableFuture.supplyAsync(
                () -> {
                  try {
                    Thread.sleep(2500);
                    return "200 OK";
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return "cancelled";
                  }
                },
                exec);

        call.get(400, TimeUnit.MILLISECONDS);
      } catch (TimeoutException te) {
        long ms = (System.nanoTime() - t0) / 1_000_000;
        p1Mode = "400ms Timeout";
        p1ElapsedMs = ms;
        p1Outcome = "FAIL FAST (" + ms + " ms)";
        lines.add("✓ Timed out after " + ms + " ms (TimeoutException) — thread freed immediately!");
        lines.add("  App returns a clean 504 Gateway Timeout instead of hanging forever.");
        p1Log = String.join("\n", lines);
        p1Note =
            "With a 400 ms timeout, the call failed fast in "
                + ms
                + " ms and freed the thread for other users!";
      } catch (Exception e) {
        p1Outcome = "Error: " + e.getMessage();
      } finally {
        exec.shutdownNow();
      }
    }
    return p1Snapshot();
  }

  /**
   * Simulates a 4-thread app server (like Tomcat maxThreads=4, acceptCount=0).
   * Fires 4 hanging partner calls, then immediately fires 2 fast /health pings.
   */
  public Map<String, Object> p1Flood(String mode) {
    boolean withTimeout = "timeout".equalsIgnoreCase(mode);
    // 4-thread "server" with NO queue — if all 4 threads are busy, new requests get rejected (503)
    ThreadPoolExecutor serverPool =
        new ThreadPoolExecutor(
            4, 4, 0L, TimeUnit.MILLISECONDS, new SynchronousQueue<>());

    long t0 = System.nanoTime();
    List<String> lines = new ArrayList<>();
    lines.add("Mini Tomcat server: maxThreads = 4, queue = 0");
    lines.add(
        withTimeout
            ? "Mode: 400ms timeout ON → threads free up fast!"
            : "Mode: NO timeout → 4 hanging calls (2.5s each) occupy ALL 4 threads!");

    int rejected = 0;
    int healthOk = 0;
    List<Future<String>> futures = new ArrayList<>();

    try {
      // 4 hanging requests hit /pay
      for (int i = 1; i <= 4; i++) {
        final int idx = i;
        futures.add(
            serverPool.submit(
                () -> {
                  long s0 = System.nanoTime();
                  if (!withTimeout) {
                    Thread.sleep(2500);
                    return String.format(
                        "POST /pay #%d → hung for %d ms (hogged worker thread)",
                        idx, (System.nanoTime() - s0) / 1_000_000);
                  } else {
                    Thread.sleep(400); // fails fast at 400ms timeout
                    return String.format(
                        "POST /pay #%d → 504 Timeout in %d ms (thread freed!)",
                        idx, (System.nanoTime() - s0) / 1_000_000);
                  }
                }));
      }

      // Wait briefly (500ms if timeout mode so threads already freed, 100ms if no-timeout)
      Thread.sleep(withTimeout ? 450 : 100);

      // Now 2 fast /health pings arrive!
      for (int i = 1; i <= 2; i++) {
        final int idx = i;
        try {
          Future<String> f =
              serverPool.submit(
                  () -> String.format("GET /health #%d → 200 OK in 1 ms!", idx));
          futures.add(f);
          healthOk++;
        } catch (RejectedExecutionException rex) {
          rejected++;
          lines.add(
              String.format(
                  "✗ GET /health #%d → 503 SERVER DEAD (0/4 threads free — all stuck on /pay!)",
                  idx));
        }
      }

      for (Future<String> f : futures) {
        lines.add("  " + f.get(5, TimeUnit.SECONDS));
      }
    } catch (Exception e) {
      lines.add("Error: " + e.getMessage());
    } finally {
      serverPool.shutdownNow();
    }

    long totalMs = (System.nanoTime() - t0) / 1_000_000;
    p1Mode = withTimeout ? "Flood (400ms timeout)" : "Flood (NO timeout)";
    p1ElapsedMs = totalMs;
    p1Outcome =
        rejected > 0 ? "SERVER DEAD (" + rejected + " /health rejected)" : "ALIVE (" + healthOk + "/2 /health OK)";
    p1Log = String.join("\n", lines);
    p1Note =
        rejected > 0
            ? "All 4 server threads were stuck waiting on /pay → even fast GET /health failed with 503!"
            : "400 ms timeout freed the 4 worker threads quickly → GET /health stayed 200 OK!";
    return p1Snapshot();
  }

  // ─── P2: Retry Storm vs Exponential Backoff + Jitter ─────────────────────

  public Map<String, Object> p2Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p2Mode);
    out.put("succeeded", p2Succeeded);
    out.put("failed", p2Failed);
    out.put("totalAttempts", p2TotalAttempts);
    out.put("elapsedMs", p2ElapsedMs);
    out.put("log", p2Log);
    out.put("note", p2Note);
    return out;
  }

  public Map<String, Object> p2Run(String mode) {
    boolean backoff = "backoff".equalsIgnoreCase(mode);
    final int callers = 12;
    final int maxRetries = 3; // up to 4 total attempts
    final long blipMs = 180;  // partner is down for the first 180ms
    final int capacity = 4;   // max 4 concurrent calls once recovered

    ExecutorService exec = Executors.newFixedThreadPool(callers);
    AtomicInteger inFlight = new AtomicInteger(0);
    AtomicInteger ok = new AtomicInteger(0);
    AtomicInteger fail = new AtomicInteger(0);
    AtomicInteger attempts = new AtomicInteger(0);
    List<String> lines = new ArrayList<>();

    long startMs = System.currentTimeMillis();
    try {
      List<Future<String>> futures = new ArrayList<>();
      for (int i = 1; i <= callers; i++) {
        final int id = i;
        futures.add(
            exec.submit(
                () -> {
                  for (int attempt = 1; attempt <= maxRetries + 1; attempt++) {
                    attempts.incrementAndGet();
                    long elapsed = System.currentTimeMillis() - startMs;
                    int active = inFlight.incrementAndGet();
                    boolean success = false;
                    String reason = "";
                    try {
                      if (elapsed < blipMs) {
                        Thread.sleep(15);
                        reason = "503 Blip";
                      } else if (active > capacity) {
                        Thread.sleep(20);
                        reason = "503 Overloaded (" + active + " concurrent > " + capacity + ")";
                      } else {
                        Thread.sleep(35);
                        success = true;
                      }
                    } finally {
                      inFlight.decrementAndGet();
                    }

                    if (success) {
                      ok.incrementAndGet();
                      return String.format(
                          "caller-%02d: OK on attempt %d (t=%d ms)",
                          id, attempt, System.currentTimeMillis() - startMs);
                    }

                    if (attempt <= maxRetries) {
                      long sleepMs =
                          backoff
                              ? (long) (80 * Math.pow(2, attempt - 1))
                                  + ThreadLocalRandom.current().nextLong(20, 140)
                              : 10; // naive: retry almost immediately!
                      Thread.sleep(sleepMs);
                    } else {
                      fail.incrementAndGet();
                      return String.format(
                          "caller-%02d: FAILED after %d attempts (%s, t=%d ms)",
                          id, attempt, reason, System.currentTimeMillis() - startMs);
                    }
                  }
                  return "";
                }));
      }

      for (Future<String> f : futures) {
        lines.add(f.get(10, TimeUnit.SECONDS));
      }
    } catch (Exception e) {
      lines.add("Error: " + e.getMessage());
    } finally {
      exec.shutdownNow();
    }

    long totalMs = System.currentTimeMillis() - startMs;
    p2Mode = backoff ? "Backoff + Jitter" : "Naive Retry Storm";
    p2Succeeded = ok.get();
    p2Failed = fail.get();
    p2TotalAttempts = attempts.get();
    p2ElapsedMs = totalMs;
    p2Log = String.join("\n", lines);
    p2Note =
        backoff
            ? String.format(
                "Backoff + jitter spread retries out → %d/%d callers succeeded in %d ms (%d total attempts).",
                ok.get(), callers, totalMs, attempts.get())
            : String.format(
                "Naive immediate retries slammed the partner all at once → %d/%d FAILED (%d total attempts)!",
                fail.get(), callers, attempts.get());
    return p2Snapshot();
  }

  // ─── P3 + P4 state ───────────────────────────────────────────────────────

  private static final long PARTNER_DOWN_UNTIL_MS = 1800;

  private volatile String p3Mode = "—";
  private volatile String p3State = "—";
  private volatile int p3PartnerHits = 0;
  private volatile int p3SlowFails = 0;
  private volatile int p3FastFails = 0;
  private volatile int p3Ok = 0;
  private volatile String p3Log = "";
  private volatile String p3Note =
      "Partner is down for the first 1.8 s. Compare No breaker (every call waits) vs Circuit breaker (stops calling after 3 failures).";

  private volatile String p4Mode = "—";
  private volatile int p4PaymentsOk = 0;
  private volatile int p4PaymentsRejected = 0;
  private volatile int p4CatalogOk = 0;
  private volatile long p4CatalogAvgMs = -1;
  private volatile String p4Log = "";
  private volatile String p4Note =
      "Payments are slow and eat the shared pool. Compare Shared pool (catalog starves) vs Bulkhead (catalog keeps its own slots).";

  private static void pause(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /**
   * Tiny circuit breaker (like a house fuse).
   * CLOSED = normal. OPEN = tripped, calls blocked instantly.
   * HALF_OPEN = after cool-down, let ONE trial call through to test the partner.
   */
  static final class CircuitBreaker {
    enum State { CLOSED, OPEN, HALF_OPEN }

    private final int failureThreshold;
    private final long cooldownMs;
    private State state = State.CLOSED;
    private int consecutiveFailures = 0;
    private long openUntilMs = 0;
    private boolean trialInFlight = false;

    CircuitBreaker(int failureThreshold, long cooldownMs) {
      this.failureThreshold = failureThreshold;
      this.cooldownMs = cooldownMs;
    }

    synchronized boolean allowRequest() {
      if (state == State.OPEN) {
        if (System.currentTimeMillis() < openUntilMs) return false;
        state = State.HALF_OPEN;
        trialInFlight = false;
      }
      if (state == State.HALF_OPEN) {
        if (trialInFlight) return false;
        trialInFlight = true;
      }
      return true;
    }

    synchronized void onSuccess() {
      state = State.CLOSED;
      consecutiveFailures = 0;
      trialInFlight = false;
    }

    synchronized void onFailure() {
      trialInFlight = false;
      consecutiveFailures++;
      if (state == State.HALF_OPEN || consecutiveFailures >= failureThreshold) {
        state = State.OPEN;
        openUntilMs = System.currentTimeMillis() + cooldownMs;
        consecutiveFailures = 0;
      }
    }

    synchronized State state() {
      return state;
    }
  }

  // ─── P3: Circuit breaker ─────────────────────────────────────────────────

  public Map<String, Object> p3Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p3Mode);
    out.put("breakerState", p3State);
    out.put("partnerHits", p3PartnerHits);
    out.put("slowFails", p3SlowFails);
    out.put("fastFails", p3FastFails);
    out.put("ok", p3Ok);
    out.put("log", p3Log);
    out.put("note", p3Note);
    return out;
  }

  public Map<String, Object> p3Run(String mode) {
    boolean withBreaker = "breaker".equalsIgnoreCase(mode);
    CircuitBreaker cb = new CircuitBreaker(3, 900);
    int hits = 0;
    int slow = 0;
    int fast = 0;
    int ok = 0;

    List<String> lines = new ArrayList<>();
    lines.add(
        withBreaker
            ? "Circuit breaker ON: open after 3 failures, cool down 900 ms"
            : "No circuit breaker: every request calls the partner");
    lines.add("Partner is DOWN for the first 1,800 ms (a failed call waits 300 ms first)");
    lines.add("");

    long start = System.nanoTime();
    for (int i = 1; i <= 10; i++) {
      long t = (System.nanoTime() - start) / 1_000_000;
      String line;
      if (withBreaker && !cb.allowRequest()) {
        fast++;
        line = String.format("call %2d @ %4d ms → SKIPPED (circuit %s) — 1 ms", i, t, cb.state());
      } else {
        hits++;
        String suffix = withBreaker ? " → circuit " : "";
        if (t < PARTNER_DOWN_UNTIL_MS) {
          pause(300);
          if (withBreaker) cb.onFailure();
          slow++;
          line =
              String.format("call %2d @ %4d ms → FAILED after 300 ms (partner down)", i, t)
                  + (withBreaker ? suffix + cb.state() : "");
        } else {
          pause(20);
          if (withBreaker) cb.onSuccess();
          ok++;
          line =
              String.format("call %2d @ %4d ms → OK in 20 ms", i, t)
                  + (withBreaker ? suffix + cb.state() : "");
        }
      }
      lines.add(line);
      pause(200);
    }

    p3Mode = withBreaker ? "Circuit breaker" : "No breaker";
    p3State = withBreaker ? cb.state().name() : "n/a";
    p3PartnerHits = hits;
    p3SlowFails = slow;
    p3FastFails = fast;
    p3Ok = ok;
    p3Log = String.join("\n", lines);
    p3Note =
        withBreaker
            ? String.format(
                "Breaker opened after 3 failures → partner was called %d times instead of 10, and %d calls failed in 1 ms instead of waiting 300 ms. It recovered to CLOSED once the trial call succeeded.",
                hits, fast)
            : String.format(
                "No breaker: all 10 calls hit the dying partner, and %d of them each waited 300 ms before failing.",
                slow);
    return p3Snapshot();
  }

  // ─── P4: Bulkhead (separate lanes per dependency) ────────────────────────

  public Map<String, Object> p4Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p4Mode);
    out.put("paymentsOk", p4PaymentsOk);
    out.put("paymentsRejected", p4PaymentsRejected);
    out.put("catalogOk", p4CatalogOk);
    out.put("catalogAvgMs", p4CatalogAvgMs);
    out.put("log", p4Log);
    out.put("note", p4Note);
    return out;
  }

  public Map<String, Object> p4Run(String mode) {
    boolean bulkhead = "bulkhead".equalsIgnoreCase(mode);
    Semaphore shared = new Semaphore(4);
    Semaphore paymentsLane = new Semaphore(2);
    Semaphore catalogLane = new Semaphore(2);

    AtomicInteger payOk = new AtomicInteger();
    AtomicInteger payRejected = new AtomicInteger();
    AtomicInteger catOk = new AtomicInteger();
    AtomicLong catMsTotal = new AtomicLong();

    List<String> lines = new ArrayList<>();
    lines.add(
        bulkhead
            ? "Bulkhead ON: payments get 2 slots, catalog gets its own 2 slots"
            : "Shared pool: payments AND catalog fight over the same 4 slots");
    lines.add("6 slow payment calls (2 s each) start at once; 2 catalog calls start 100 ms later");
    lines.add("");

    ExecutorService exec = Executors.newCachedThreadPool();
    List<Future<String>> futures = new ArrayList<>();
    try {
      for (int i = 1; i <= 6; i++) {
        final int id = i;
        Semaphore lane = bulkhead ? paymentsLane : shared;
        futures.add(
            exec.submit(
                () -> {
                  if (lane.tryAcquire(500, TimeUnit.MILLISECONDS)) {
                    try {
                      Thread.sleep(2000);
                    } finally {
                      lane.release();
                    }
                    payOk.incrementAndGet();
                    return String.format("payment #%d → OK (held a slot for 2000 ms)", id);
                  }
                  payRejected.incrementAndGet();
                  return String.format("payment #%d → REJECTED after waiting 500 ms (no free slot)", id);
                }));
      }

      Thread.sleep(100);

      for (int i = 1; i <= 2; i++) {
        final int id = i;
        Semaphore lane = bulkhead ? catalogLane : shared;
        futures.add(
            exec.submit(
                () -> {
                  long s0 = System.nanoTime();
                  if (lane.tryAcquire(500, TimeUnit.MILLISECONDS)) {
                    try {
                      Thread.sleep(20);
                    } finally {
                      lane.release();
                    }
                    long ms = (System.nanoTime() - s0) / 1_000_000;
                    catOk.incrementAndGet();
                    catMsTotal.addAndGet(ms);
                    return String.format("catalog #%d → OK in %d ms", id, ms);
                  }
                  return String.format("catalog #%d → TIMED OUT after 500 ms (no free slot)", id);
                }));
      }

      for (Future<String> f : futures) {
        lines.add(f.get(10, TimeUnit.SECONDS));
      }
    } catch (Exception e) {
      lines.add("Error: " + e.getMessage());
    } finally {
      exec.shutdownNow();
    }

    p4Mode = bulkhead ? "Bulkhead (separate lanes)" : "Shared pool";
    p4PaymentsOk = payOk.get();
    p4PaymentsRejected = payRejected.get();
    p4CatalogOk = catOk.get();
    p4CatalogAvgMs = catOk.get() == 0 ? -1 : catMsTotal.get() / catOk.get();
    p4Log = String.join("\n", lines);
    p4Note =
        bulkhead
            ? String.format(
                "Bulkhead: payments were limited to 2 slots (%d rejected), so catalog still returned %d/2 OK in ~%d ms while payments were overloaded.",
                payRejected.get(), catOk.get(), p4CatalogAvgMs)
            : String.format(
                "Shared pool: payments filled all 4 slots for 2 seconds, so catalog got %d/2 OK. An unrelated feature died because of someone else’s slow calls!",
                catOk.get());
    return p4Snapshot();
  }

  // ─── P5 + P6 state ───────────────────────────────────────────────────────

  private static final List<String> P5_LIVE_RECS =
      List.of("Recommended: Wireless headphones", "Recommended: Smart watch", "Recommended: USB-C hub");
  private static final List<String> P5_DEFAULT_RECS =
      List.of("Popular: Bestseller A", "Popular: Bestseller B", "Popular: Bestseller C");

  private volatile String p5Mode = "—";
  private volatile int p5PagesOk = 0;
  private volatile int p5Pages500 = 0;
  private volatile int p5CheckoutOk = 0;
  private volatile String p5RecsSummary = "—";
  private volatile String p5Log = "";
  private volatile String p5Note =
      "The recommendations partner works for page 1, then goes down. Compare Strict (page fails) vs Fallback (page still loads).";
  private volatile List<String> p5LastGoodRecs = null;

  private volatile String p6Mode = "—";
  private volatile int p6Reads = 0;
  private volatile long p6AvgMs = -1;
  private volatile long p6WorstMs = -1;
  private volatile int p6Over500 = 0;
  private volatile int p6BackupsSent = 0;
  private volatile String p6Log = "";
  private volatile String p6Note =
      "Most reads take 30 ms, but some stall for 1.5 s. Compare Single (wait for the slow one) vs Hedged (send a backup after 100 ms).";

  // ─── P5: Graceful degradation / fallback ─────────────────────────────────

  public Map<String, Object> p5Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p5Mode);
    out.put("pagesOk", p5PagesOk);
    out.put("pages500", p5Pages500);
    out.put("checkoutOk", p5CheckoutOk);
    out.put("recsSummary", p5RecsSummary);
    out.put("log", p5Log);
    out.put("note", p5Note);
    return out;
  }

  public Map<String, Object> p5Run(String mode) {
    boolean fallback = "fallback".equalsIgnoreCase(mode);
    p5LastGoodRecs = null; // fresh cache for every run
    int pagesOk = 0;
    int pages500 = 0;
    int checkoutOk = 0;
    int live = 0;
    int cached = 0;
    int defaults = 0;

    List<String> lines = new ArrayList<>();
    lines.add(
        fallback
            ? "Fallback ON: if recommendations fail → last-known-good (cache) → static defaults"
            : "Strict: if recommendations fail, the whole page fails");
    lines.add("Core checkout always works. Recommendations partner is UP for page 1, then DOWN.");
    lines.add("");

    for (int page = 1; page <= 5; page++) {
      pause(20); // core checkout: always fine
      checkoutOk++;

      String source;
      if (page == 1) {
        pause(40);
        p5LastGoodRecs = P5_LIVE_RECS;
        source = "LIVE";
        live++;
      } else {
        pause(300); // recs call hangs, then fails (timeout)
        if (!fallback) {
          source = "FAILED";
        } else if (p5LastGoodRecs != null) {
          source = "CACHED (stale)";
          cached++;
        } else {
          p5LastGoodRecs = P5_DEFAULT_RECS;
          source = "DEFAULT";
          defaults++;
        }
      }

      if (!"FAILED".equals(source)) {
        pagesOk++;
        lines.add(String.format("page %d → 200 OK · checkout OK · recs %s", page, source));
      } else {
        pages500++;
        lines.add(
            String.format(
                "page %d → 500 ERROR · checkout was OK, but recs failed → whole page lost", page));
      }
    }

    p5Mode = fallback ? "Fallback" : "Strict";
    p5PagesOk = pagesOk;
    p5Pages500 = pages500;
    p5CheckoutOk = checkoutOk;
    p5RecsSummary = String.format("LIVE %d · CACHED %d · DEFAULT %d · FAILED %d", live, cached, defaults, pages500);
    p5Log = String.join("\n", lines);
    p5Note =
        fallback
            ? String.format(
                "Fallback: %d/5 pages returned 200. Recommendations came from the cache after the partner died, so the page and checkout both survived.",
                pagesOk)
            : String.format(
                "Strict: only %d/5 pages loaded. Checkout worked every time, but one non-critical feature failed the whole page.",
                pagesOk);
    return p5Snapshot();
  }

  // ─── P6: Hedged requests (fight tail latency) ────────────────────────────

  public Map<String, Object> p6Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p6Mode);
    out.put("reads", p6Reads);
    out.put("avgMs", p6AvgMs);
    out.put("worstMs", p6WorstMs);
    out.put("over500", p6Over500);
    out.put("backupsSent", p6BackupsSent);
    out.put("log", p6Log);
    out.put("note", p6Note);
    return out;
  }

  /** Lab rig: every 5th PRIMARY read stalls 1.5 s (tail latency). The backup replica is fast. */
  private static long p6Latency(int readIdx, boolean backup) {
    return (!backup && readIdx % 5 == 4) ? 1500 : 30;
  }

  public Map<String, Object> p6Run(String mode) {
    boolean hedged = "hedged".equalsIgnoreCase(mode);
    ExecutorService exec = Executors.newCachedThreadPool();
    List<Long> times = new ArrayList<>();
    List<String> lines = new ArrayList<>();
    int backups = 0;

    lines.add(
        hedged
            ? "Hedged ON: if the primary has not replied in 100 ms, send a backup to another replica. Take whichever finishes first."
            : "Single request: wait for the one primary replica, no matter how slow.");
    lines.add("20 reads. Every 5th primary read stalls for 1,500 ms (tail latency).");
    lines.add("");

    try {
      for (int i = 0; i < 20; i++) {
        final int idx = i;
        long t0 = System.nanoTime();
        CompletableFuture<String> primary =
            CompletableFuture.supplyAsync(
                () -> {
                  pause(p6Latency(idx, false));
                  return "primary";
                },
                exec);

        String winner;
        boolean hedgeSent = false;
        if (!hedged) {
          winner = primary.get();
        } else {
          try {
            winner = primary.get(100, TimeUnit.MILLISECONDS);
          } catch (TimeoutException slowPrimary) {
            hedgeSent = true;
            CompletableFuture<String> backup =
                CompletableFuture.supplyAsync(
                    () -> {
                      pause(p6Latency(idx, true));
                      return "backup";
                    },
                    exec);
            winner = (String) CompletableFuture.anyOf(primary, backup).get();
          }
        }

        long ms = (System.nanoTime() - t0) / 1_000_000;
        times.add(ms);
        if (hedgeSent) backups++;
        String tag =
            !hedgeSent
                ? ""
                : winner.equals("backup")
                    ? "  ← backup replica won (primary still stalled)"
                    : "  ← primary finished first (backup was wasted)";
        lines.add(String.format("read %2d → %4d ms via %-7s%s", i + 1, ms, winner, tag));
      }
    } catch (Exception e) {
      lines.add("Error: " + e.getMessage());
    } finally {
      exec.shutdownNow();
    }

    long avg = times.isEmpty() ? -1 : Math.round(times.stream().mapToLong(Long::longValue).average().orElse(-1));
    long worst = times.stream().mapToLong(Long::longValue).max().orElse(-1);
    long over = times.stream().filter(t -> t > 500).count();

    p6Mode = hedged ? "Hedged" : "Single";
    p6Reads = times.size();
    p6AvgMs = avg;
    p6WorstMs = worst;
    p6Over500 = (int) over;
    p6BackupsSent = backups;
    p6Log = String.join("\n", lines);
    p6Note =
        hedged
            ? String.format(
                "Hedged: the worst read was %d ms (a single request would have waited ~1,500 ms). Cost: %d extra backup request(s), about %d%% more load.",
                worst, backups, backups * 100 / 20)
            : String.format(
                "Single: the worst read took %d ms. One stalled replica made that user wait for the slowest request.",
                worst);
    return p6Snapshot();
  }

  // ─── P7 + P8 state ───────────────────────────────────────────────────────

  private static final int P7_USER_CLICKS = 20;
  private static final long P8_USER_BUDGET_MS = 800;
  private static final long P8_SERVICE_A_WORK_MS = 100;

  private volatile String p7Mode = "—";
  private volatile int p7PartnerCalls = 0;
  private volatile double p7CallsPerClick = -1;
  private volatile int p7Denied = 0;
  private volatile String p7Log = "";
  private volatile String p7Note =
      "Chain: gateway → service A → service B → partner (dead). Compare Naive (every layer retries) vs Innermost only vs Retry budget.";

  private volatile String p8Mode = "—";
  private volatile int p8Ok = 0;
  private volatile int p8Timeouts = 0;
  private volatile long p8AvgUserMs = -1;
  private volatile long p8WastedMs = -1;
  private volatile String p8Log = "";
  private volatile String p8Note =
      "The user gives up after 800 ms. Compare No deadlines (servers keep working after the user left) vs Deadline propagation (work stops with the user).";

  // ─── P7: Retry budget (stop retry multiplication across layers) ──────────

  /** Retry budget (Google SRE style): each normal call deposits a little credit; each retry spends 1 credit. */
  static final class RetryBudget {
    private final double depositPerCall;
    private double tokens = 0;
    private int denied = 0;

    RetryBudget(double depositPerCall) {
      this.depositPerCall = depositPerCall;
    }

    synchronized void deposit() {
      tokens = Math.min(tokens + depositPerCall, 10);
    }

    synchronized boolean tryWithdraw() {
      if (tokens >= 1) {
        tokens -= 1;
        return true;
      }
      denied++;
      return false;
    }

    synchronized int denied() {
      return denied;
    }
  }

  private static final class P7Ctx {
    final String mode;
    final RetryBudget[] budgets; // null unless budget mode
    final AtomicInteger partnerCalls;

    P7Ctx(String mode, RetryBudget[] budgets, AtomicInteger partnerCalls) {
      this.mode = mode;
      this.budgets = budgets;
      this.partnerCalls = partnerCalls;
    }
  }

  /** Layers: 0 = gateway, 1 = service A, 2 = service B, 3 = partner (always down). */
  private static boolean p7CallLayer(int layer, P7Ctx ctx) {
    if (layer == 3) {
      ctx.partnerCalls.incrementAndGet();
      return false;
    }
    boolean canRetry = !"innermost".equals(ctx.mode) || layer == 2;
    int maxAttempts = canRetry ? 4 : 1; // 1 try + 3 retries
    if (ctx.budgets != null) ctx.budgets[layer].deposit();
    for (int attempt = 1; attempt <= maxAttempts; attempt++) {
      if (attempt > 1 && ctx.budgets != null && !ctx.budgets[layer].tryWithdraw()) break;
      if (p7CallLayer(layer + 1, ctx)) return true;
    }
    return false;
  }

  public Map<String, Object> p7Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p7Mode);
    out.put("userClicks", P7_USER_CLICKS);
    out.put("partnerCalls", p7PartnerCalls);
    out.put("callsPerClick", p7CallsPerClick);
    out.put("budgetDenied", p7Denied);
    out.put("log", p7Log);
    out.put("note", p7Note);
    return out;
  }

  public Map<String, Object> p7Run(String mode) {
    String m = mode == null ? "naive" : mode.toLowerCase();
    RetryBudget[] budgets =
        "budget".equals(m)
            ? new RetryBudget[] {new RetryBudget(0.1), new RetryBudget(0.1), new RetryBudget(0.1)}
            : null;
    AtomicInteger partnerCalls = new AtomicInteger();

    List<String> lines = new ArrayList<>();
    lines.add(
        switch (m) {
          case "innermost" -> "Innermost only: service B retries, everyone above it tries once.";
          case "budget" -> "Retry budget: each layer may retry only as much as recent normal traffic allows (about 10%).";
          default -> "Naive: EVERY layer retries 3 times (4 tries each).";
        });
    lines.add("Chain: gateway → service A → service B → partner (DOWN). " + P7_USER_CLICKS + " user clicks.");
    lines.add("");

    int prevCalls = 0;
    for (int r = 1; r <= P7_USER_CLICKS; r++) {
      p7CallLayer(0, new P7Ctx(m, budgets, partnerCalls));
      int calls = partnerCalls.get();
      if (r <= 3 || r == P7_USER_CLICKS) {
        lines.add(
            String.format(
                "user click %2d → FAILED · partner was called %d time(s) for this click",
                r, calls - prevCalls));
      } else if (r == 4) {
        lines.add("   … same pattern for clicks 4–19 …");
      }
      prevCalls = calls;
    }

    int calls = partnerCalls.get();
    int denied = 0;
    if (budgets != null) {
      for (RetryBudget b : budgets) denied += b.denied();
    }

    p7Mode =
        "naive".equals(m)
            ? "Naive (all layers retry)"
            : "innermost".equals(m) ? "Innermost only" : "Retry budget";
    p7PartnerCalls = calls;
    p7CallsPerClick = calls / (double) P7_USER_CLICKS;
    p7Denied = denied;
    p7Log = String.join("\n", lines);
    p7Note =
        switch (m) {
          case "innermost" -> String.format(
              "Innermost only: %d partner calls (about %.0f per click). Better, but the retry policy still hammers the dead partner on every click.",
              calls, p7CallsPerClick);
          case "budget" -> String.format(
              "Retry budget: %d partner calls for %d clicks (about %.1f per click). The budget refused %d retries, so the dead partner got about %.1f calls per click instead of 64.",
              calls, P7_USER_CLICKS, p7CallsPerClick, denied, p7CallsPerClick);
          default -> String.format(
              "Naive: %d partner calls for %d clicks (about %.0f per click). Each layer multiplied the retries: 4 × 4 × 4 = 64.",
              calls, P7_USER_CLICKS, p7CallsPerClick);
        };
    return p7Snapshot();
  }

  // ─── P8: Deadline propagation (pass the time limit down the chain) ───────

  public Map<String, Object> p8Snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mode", p8Mode);
    out.put("ok", p8Ok);
    out.put("timeouts", p8Timeouts);
    out.put("avgUserMs", p8AvgUserMs);
    out.put("wastedMs", p8WastedMs);
    out.put("log", p8Log);
    out.put("note", p8Note);
    return out;
  }

  public Map<String, Object> p8Run(String mode) {
    boolean propagate = "deadline".equalsIgnoreCase(mode);
    ExecutorService exec = Executors.newFixedThreadPool(6);
    AtomicInteger ok = new AtomicInteger();
    AtomicInteger timeouts = new AtomicInteger();
    AtomicLong userMsTotal = new AtomicLong();
    AtomicLong wastedTotal = new AtomicLong();
    List<Future<String>> futures = new ArrayList<>();
    List<String> lines = new ArrayList<>();

    lines.add(
        propagate
            ? "Deadline propagation ON: the user's 800 ms budget travels down the chain. Each hop only uses what is left."
            : "No deadlines: service B does not know the user's 800 ms budget, so it keeps working until its own job is done.");
    lines.add("Requests 1 and 4 are fast in B (200 ms). The other 4 are slow in B (900 ms). A does 100 ms first.");
    lines.add("");

    try {
      for (int i = 0; i < 6; i++) {
        final int idx = i;
        futures.add(
            exec.submit(
                () -> {
                  long start = System.currentTimeMillis();
                  long userDeadline = start + P8_USER_BUDGET_MS;
                  long bWork = (idx % 3 == 0) ? 200 : 900;

                  pause(P8_SERVICE_A_WORK_MS); // service A does its own work first
                  long now = System.currentTimeMillis();

                  // With propagation, B gets the user's deadline. Without it, B has no limit.
                  boolean skipped = propagate && now >= userDeadline;
                  long stopAt = propagate ? userDeadline : Long.MAX_VALUE;
                  long planEnd = now + bWork;
                  long finish = now;
                  boolean bDone = false;
                  if (!skipped) {
                    long limit = Math.min(planEnd, stopAt);
                    long t = System.currentTimeMillis();
                    while (t < limit) {
                      pause(Math.min(20, limit - t));
                      t = System.currentTimeMillis();
                    }
                    finish = t;
                    bDone = t >= planEnd;
                  }

                  boolean userOk = !skipped && bDone && finish <= userDeadline;
                  long userMs = userOk ? finish - start : P8_USER_BUDGET_MS;
                  long wasted = skipped ? 0 : Math.max(0, finish - userDeadline);

                  if (userOk) ok.incrementAndGet();
                  else timeouts.incrementAndGet();
                  userMsTotal.addAndGet(userMs);
                  wastedTotal.addAndGet(wasted);

                  String bLabel = bWork == 200 ? "fast" : "slow";
                  String outcome =
                      skipped ? "504 (B skipped, no time left)" : userOk ? "200 OK" : "504 timeout";
                  return String.format(
                      "request %d (B %s) → user waited %3d ms → %s · B kept working after user left: %3d ms",
                      idx + 1, bLabel, userMs, outcome, wasted);
                }));
      }

      for (Future<String> f : futures) {
        lines.add(f.get(10, TimeUnit.SECONDS));
      }
    } catch (Exception e) {
      lines.add("Error: " + e.getMessage());
    } finally {
      exec.shutdownNow();
    }

    p8Mode = propagate ? "Deadline propagation" : "No deadlines";
    p8Ok = ok.get();
    p8Timeouts = timeouts.get();
    p8AvgUserMs = Math.round(userMsTotal.get() / 6.0);
    p8WastedMs = wastedTotal.get();
    p8Log = String.join("\n", lines);
    p8Note =
        propagate
            ? String.format(
                "Deadline propagation: B stopped the moment the user left, so wasted work is %d ms. Users still got a clean answer at or before 800 ms (%d OK, %d timeouts).",
                wastedTotal.get(), ok.get(), timeouts.get())
            : String.format(
                "No deadlines: B kept working after the user had already left, for %d ms of wasted work. Those requests were already dead, but the servers still did the job.",
                wastedTotal.get());
    return p8Snapshot();
  }
}
