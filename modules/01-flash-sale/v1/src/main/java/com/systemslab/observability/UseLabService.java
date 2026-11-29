package com.systemslab.observability;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Module 06 · P5 — USE metrics (Utilization, Saturation, Errors).
 *
 * RED metrics watch requests; USE metrics watch the resources underneath
 * (DB connection pool, worker threads, queues). Saturation climbs BEFORE
 * errors appear — giving you an early warning before an outage.
 */
@Service
public class UseLabService {

  private volatile Map<String, Object> last = null;

  public Map<String, Object> simulate(String scenario) {
    String s = scenario == null ? "normal" : scenario;

    List<Map<String, Object>> resources = new ArrayList<>();
    String status;
    String note;
    int totalSaturation;
    int totalErrors;

    switch (s) {
      case "building" -> {
        resources.add(res("DB Pool (HikariCP)", 10, 10, 14, 0, "waiting for a DB connection"));
        resources.add(res("Worker Threads", 20, 18, 6, 0, "queued HTTP requests"));
        resources.add(res("Async Job Queue", 100, 72, 0, 0, "pending background jobs"));
        status = "WARNING (silent saturation)";
        totalSaturation = 20;
        totalErrors = 0;
        note =
            "Errors are STILL 0! A dashboard that only watches error rate looks green — "
                + "but the DB pool is 100% full and 14 requests are waiting in line. "
                + "USE saturation warns you minutes before timeouts start.";
      }
      case "saturated" -> {
        resources.add(res("DB Pool (HikariCP)", 10, 10, 45, 18, "connection timeouts (1.5s)"));
        resources.add(res("Worker Threads", 20, 20, 38, 12, "HTTP 503 rejected"));
        resources.add(res("Async Job Queue", 100, 100, 25, 9, "queue full / dropped"));
        status = "CRITICAL (cliff hit)";
        totalSaturation = 108;
        totalErrors = 39;
        note =
            "Too late — every pool is 100% full, queues are overflowing, and timeouts/503 errors are firing. "
                + "Catching the 'building' phase with USE metrics prevents reaching this cliff.";
      }
      default -> {
        resources.add(res("DB Pool (HikariCP)", 10, 4, 0, 0, "waiting for a DB connection"));
        resources.add(res("Worker Threads", 20, 7, 0, 0, "queued HTTP requests"));
        resources.add(res("Async Job Queue", 100, 18, 0, 0, "pending background jobs"));
        status = "HEALTHY";
        totalSaturation = 0;
        totalErrors = 0;
        note =
            "Utilization is comfortable (under 50%), saturation (waiting line) is 0, and errors are 0. "
                + "Plenty of headroom for a traffic spike.";
      }
    }

    int maxUtil =
        resources.stream().mapToInt(r -> (int) r.get("utilizationPct")).max().orElse(0);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("scenario", s);
    out.put("status", status);
    out.put("maxUtilPct", maxUtil);
    out.put("totalSaturation", totalSaturation);
    out.put("totalErrors", totalErrors);
    out.put("resources", resources);
    out.put("note", note);
    last = out;
    return out;
  }

  public Map<String, Object> status() {
    if (last != null) return last;
    return simulate("normal");
  }

  private static Map<String, Object> res(
      String name, int capacity, int active, int waiting, int errors, String detail) {
    int utilPct = (int) Math.round((active * 100.0) / capacity);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("name", name);
    m.put("capacity", capacity);
    m.put("active", active);
    m.put("utilizationPct", utilPct);
    m.put("saturation", waiting);
    m.put("errors", errors);
    m.put("detail", detail);
    return m;
  }
}
