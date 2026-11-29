package com.systemslab.observability;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Module 06 · P3 — Structured logs with a request ID.
 *
 * Runs many orders in parallel. Their log lines interleave. Plain text lines
 * lose context ("payment declined" — but for which order?). Structured JSON lines
 * carry requestId and orderId, so one failed order can be followed end to end.
 */
@Service
public class LogsLabService {

  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

  private record Line(
      long seq,
      long tsMs,
      String requestId,
      String orderId,
      String level,
      String service,
      String msg,
      long durMs) {}

  private final List<Line> lines = Collections.synchronizedList(new ArrayList<>());
  private final AtomicLong seq = new AtomicLong();
  private final Random rnd = new Random();
  private volatile List<String> lastFailedIds = new ArrayList<>();
  private volatile int lastOrders = 0;
  private volatile String lastNote =
      "Click “1) Send 20 orders” to run orders in parallel, then look at the logs.";

  /** Runs {@code count} orders in parallel (10 worker threads), each with its own request ID. */
  public Map<String, Object> burst(int count) {
    int n = Math.max(5, Math.min(count, 100));
    lines.clear();
    seq.set(0);

    ExecutorService exec = Executors.newFixedThreadPool(10);
    List<String> ids = new ArrayList<>();
    List<Future<Boolean>> futures = new ArrayList<>();
    try {
      for (int i = 1; i <= n; i++) {
        String reqId = String.format("req-%03d", i);
        String orderId = String.format("ORD-%04d", 1000 + i);
        ids.add(reqId);
        futures.add(exec.submit(() -> runOrder(reqId, orderId)));
      }

      List<String> failed = new ArrayList<>();
      for (int i = 0; i < n; i++) {
        if (!futures.get(i).get(15, TimeUnit.SECONDS)) {
          failed.add(ids.get(i));
        }
      }
      lastFailedIds = failed;
      lastOrders = n;
      lastNote =
          String.format(
              "Ran %d orders in parallel. %d failed. The plain log says “payment declined” but not WHICH order. "
                  + "The JSON log has a requestId, so you can follow one failure from start to finish.",
              n, failed.size());
    } catch (Exception e) {
      lastNote = "Error: " + e.getMessage();
    } finally {
      exec.shutdownNow();
    }
    return snapshot();
  }

  /** One order's journey. Returns true if it completed. */
  private boolean runOrder(String reqId, String orderId) {
    log(reqId, orderId, "INFO", "api", "request received", 3);
    log(reqId, orderId, "INFO", "inventory", "stock reserved", 10 + rnd.nextInt(10));
    if (rnd.nextDouble() < 0.15) {
      log(reqId, orderId, "ERROR", "payment", "payment declined", 40 + rnd.nextInt(40));
      log(reqId, orderId, "ERROR", "api", "order failed", 2);
      return false;
    }
    log(reqId, orderId, "INFO", "payment", "payment charged", 60 + rnd.nextInt(40));
    log(reqId, orderId, "INFO", "notifications", "email queued", 5);
    log(reqId, orderId, "INFO", "api", "order completed", 2);
    return true;
  }

  /** Waits for the step's work time, then records one log line. */
  private void log(String reqId, String orderId, String level, String service, String msg, long workMs) {
    pause(workMs);
    lines.add(
        new Line(
            seq.incrementAndGet(),
            System.currentTimeMillis(),
            reqId,
            orderId,
            level,
            service,
            msg,
            workMs));
  }

  public Map<String, Object> snapshot() {
    List<Line> copy;
    synchronized (lines) {
      copy = new ArrayList<>(lines);
    }
    List<String> plain = new ArrayList<>();
    List<String> json = new ArrayList<>();
    for (Line l : copy) {
      String time = timeOf(l);
      plain.add(String.format("%s  %-5s  %s", time, l.level(), l.msg()));
      json.add(toJson(l, time));
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("orders", lastOrders);
    out.put("failedCount", lastFailedIds.size());
    out.put("failedIds", lastFailedIds);
    out.put("plain", plain);
    out.put("json", json);
    out.put("note", lastNote);
    return out;
  }

  /** Every JSON line that belongs to one request ID (the "follow this order" view). */
  public Map<String, Object> requestDetail(String requestId) {
    List<Line> copy;
    synchronized (lines) {
      copy = new ArrayList<>(lines);
    }
    List<String> json = new ArrayList<>();
    for (Line l : copy) {
      if (l.requestId().equals(requestId)) {
        json.add(toJson(l, timeOf(l)));
      }
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("requestId", requestId);
    out.put("lines", json);
    return out;
  }

  private static String timeOf(Line l) {
    return TIME.format(Instant.ofEpochMilli(l.tsMs()).atZone(ZoneId.systemDefault()));
  }

  private static String toJson(Line l, String time) {
    return String.format(
        "{\"seq\":%d,\"ts\":\"%s\",\"level\":\"%s\",\"service\":\"%s\",\"requestId\":\"%s\",\"orderId\":\"%s\",\"msg\":\"%s\",\"durMs\":%d}",
        l.seq(), time, l.level(), l.service(), l.requestId(), l.orderId(), l.msg(), l.durMs());
  }

  private static void pause(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
