package com.systemslab.observability;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Module 06 — Observability.
 * P1: RED metrics per endpoint (Rate, Errors, Duration).
 * P2: Percentiles and histograms (the average hides the slow tail).
 *
 * The durations are SIMULATED numbers (no real sleeping), so thousands of requests
 * can be recorded in a blink. A real app records the same kind of numbers in a
 * servlet filter, or with Micrometer timers.
 */
@Service
public class ObservabilityLabService {

  private static final int MAX_SAMPLES = 50_000;
  private static final double[] BUCKET_EDGES = {50, 100, 250, 500, 1000};
  private static final String[] BUCKET_LABELS = {"< 50", "50–100", "100–250", "250–500", "500–1000", "≥ 1000"};

  private final Map<String, EndpointStats> stats = new ConcurrentHashMap<>();
  private final Random rnd = new Random();
  private volatile String lastNote =
      "No traffic yet. Click “Send 500 requests” to record simulated traffic.";

  /** Metrics for one endpoint. Synchronized because many request threads write at once. */
  private static final class EndpointStats {
    private long count;
    private long errors;
    private double sumMs;
    private double maxMs;
    private final List<Double> samples = new ArrayList<>();
    private final long[] buckets = new long[BUCKET_LABELS.length];

    synchronized void record(double ms, boolean error) {
      count++;
      if (error) errors++;
      sumMs += ms;
      maxMs = Math.max(maxMs, ms);
      if (samples.size() < MAX_SAMPLES) samples.add(ms);
      buckets[bucketIndex(ms)]++;
    }
  }

  /** The one-line rule a real filter would run for every request. */
  public void record(String endpoint, double ms, boolean error) {
    stats.computeIfAbsent(endpoint, k -> new EndpointStats()).record(ms, error);
  }

  /** Sends simulated traffic: 50% search, 30% orders, 20% checkout. */
  public Map<String, Object> sendTraffic(int count) {
    int n = Math.max(10, Math.min(count, 5000));
    for (int i = 0; i < n; i++) {
      double pick = rnd.nextDouble();
      if (pick < 0.5) {
        record("/search", 5 + rnd.nextDouble() * 15, false);
      } else if (pick < 0.8) {
        record("/orders/{id}", 15 + rnd.nextDouble() * 25, false);
      } else {
        // checkout: 2% very slow calls (the tail), 3% errors, the rest normal
        if (rnd.nextDouble() < 0.02) {
          record("/checkout", 1200 + rnd.nextDouble() * 600, false);
        } else {
          record("/checkout", 30 + rnd.nextDouble() * 50, rnd.nextDouble() < 0.03);
        }
      }
    }
    lastNote =
        String.format(
            "Recorded %,d simulated requests. Checkout has 3%% errors and 2%% very slow calls (1.2–1.8 s).",
            n);
    return snapshot();
  }

  public Map<String, Object> reset() {
    stats.clear();
    lastNote = "Metrics reset. Click “Send 500 requests” to record traffic again.";
    return snapshot();
  }

  public Map<String, Object> snapshot() {
    List<Map<String, Object>> rows = new ArrayList<>();
    long totalReq = 0;
    long totalErr = 0;
    for (Map.Entry<String, EndpointStats> e : new TreeMap<>(stats).entrySet()) {
      Map<String, Object> row = rowFor(e.getKey(), e.getValue());
      rows.add(row);
      totalReq += ((Long) row.get("requests")).longValue();
      totalErr += ((Long) row.get("errors")).longValue();
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("endpoints", rows);
    out.put("bucketLabels", List.of(BUCKET_LABELS));
    out.put("totalRequests", totalReq);
    out.put("totalErrors", totalErr);
    out.put("overallErrorPct", totalReq == 0 ? 0.0 : round1(totalErr * 100.0 / totalReq));
    out.put("note", lastNote);
    return out;
  }

  private static Map<String, Object> rowFor(String name, EndpointStats s) {
    long count;
    long errors;
    double sum;
    double max;
    List<Double> sorted;
    long[] buckets;
    synchronized (s) {
      count = s.count;
      errors = s.errors;
      sum = s.sumMs;
      max = s.maxMs;
      sorted = new ArrayList<>(s.samples);
      buckets = s.buckets.clone();
    }
    Collections.sort(sorted);

    Map<String, Object> r = new LinkedHashMap<>();
    r.put("endpoint", name);
    r.put("requests", count);
    r.put("errors", errors);
    r.put("errorPct", count == 0 ? 0.0 : round1(errors * 100.0 / count));
    r.put("avgMs", count == 0 ? 0.0 : round1(sum / count));
    r.put("p50Ms", percentile(sorted, 50));
    r.put("p95Ms", percentile(sorted, 95));
    r.put("p99Ms", percentile(sorted, 99));
    r.put("maxMs", round1(max));
    List<Long> b = new ArrayList<>();
    for (long v : buckets) b.add(v);
    r.put("buckets", b);
    return r;
  }

  /** Nearest-rank percentile: p95 = the value that 95% of requests were at or below. */
  static double percentile(List<Double> sorted, double p) {
    if (sorted.isEmpty()) return 0.0;
    int rank = (int) Math.ceil(p / 100.0 * sorted.size());
    int idx = Math.min(sorted.size() - 1, Math.max(0, rank - 1));
    return round1(sorted.get(idx));
  }

  private static int bucketIndex(double ms) {
    for (int i = 0; i < BUCKET_EDGES.length; i++) {
      if (ms < BUCKET_EDGES[i]) return i;
    }
    return BUCKET_EDGES.length;
  }

  private static double round1(double x) {
    return Math.round(x * 10.0) / 10.0;
  }
}
