package com.systemslab.observability;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Module 06 · P4 — Distributed tracing.
 *
 * One checkout touches gateway → orders → inventory / payment / orders-db, and
 * notifications. Each step is a "span" with a start time and a duration. All spans
 * share one traceId, and each call passes a traceparent header so the next service
 * knows which span it belongs to.
 *
 * Durations are simulated (no real sleeping) so the trace is instant to produce.
 */
@Service
public class TracingLabService {

  private final Random rnd = new Random();
  private volatile Map<String, Object> last = null;

  public Map<String, Object> checkout(String scenario) {
    String s = scenario == null ? "normal" : scenario;
    String traceId = String.format("%016x%016x", rnd.nextLong(), rnd.nextLong());
    String root = spanId();
    String create = spanId();
    String inv = spanId();
    String pay = spanId();
    String db = spanId();
    String email = spanId();

    long invMs = 12 + rnd.nextInt(10);
    long payMs = "slowPayment".equals(s) ? 900 + rnd.nextInt(200) : 80 + rnd.nextInt(40);
    long dbMs = "slowDb".equals(s) ? 700 + rnd.nextInt(200) : 10 + rnd.nextInt(10);
    long emailMs = 8 + rnd.nextInt(8);

    long invStart = 6;
    long payStart = invStart + invMs + 2;
    long dbStart = payStart + payMs + 2;
    long createEnd = dbStart + dbMs + 3;
    long emailStart = createEnd + 2;
    long rootEnd = emailStart + emailMs + 2;

    List<Map<String, Object>> spans = new ArrayList<>();
    spans.add(span(root, null, "gateway", "POST /checkout", 0, rootEnd, 0, null));
    spans.add(span(create, root, "orders", "createOrder", 4, createEnd - 4, 1, header(traceId, root)));
    spans.add(span(inv, create, "inventory", "reserveStock", invStart, invMs, 2, header(traceId, create)));
    spans.add(span(pay, create, "payment", "charge (partner API)", payStart, payMs, 2, header(traceId, create)));
    spans.add(span(db, create, "orders-db", "INSERT order", dbStart, dbMs, 2, null));
    spans.add(span(email, root, "notifications", "queue email", emailStart, emailMs, 1, header(traceId, root)));

    // The slowest leaf span is the one to investigate
    String[] names = {
      "inventory · reserveStock",
      "payment · charge (partner API)",
      "orders-db · INSERT order",
      "notifications · queue email"
    };
    long[] durs = {invMs, payMs, dbMs, emailMs};
    int worst = 0;
    for (int i = 1; i < durs.length; i++) {
      if (durs[i] > durs[worst]) worst = i;
    }

    String note =
        switch (s) {
          case "slowPayment" -> String.format(
              "The payment bar is %d ms and it is the bottleneck. Without tracing you would only see “checkout is slow” and start guessing.",
              payMs);
          case "slowDb" -> String.format(
              "The database INSERT is %d ms and dominates the trace. The other services look healthy.",
              dbMs);
          default -> String.format(
              "Nothing dominates. Total %d ms, spread across 6 spans.", rootEnd);
        };

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("scenario", s);
    out.put("traceId", traceId);
    out.put("totalMs", rootEnd);
    out.put("bottleneck", names[worst]);
    out.put("spans", spans);
    out.put("note", note);
    last = out;
    return out;
  }

  public Map<String, Object> status() {
    if (last != null) return last;
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("note", "Click a checkout scenario to produce a trace.");
    out.put("spans", List.of());
    return out;
  }

  private String spanId() {
    return String.format("%016x", rnd.nextLong());
  }

  /** The traceparent header a caller sends: version-traceId-parentSpanId-flags (W3C Trace Context). */
  private static String header(String traceId, String parentSpanId) {
    return "00-" + traceId + "-" + parentSpanId + "-01";
  }

  private static Map<String, Object> span(
      String id, String parent, String service, String name, long start, long dur, int depth, String header) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("spanId", id);
    m.put("parentId", parent);
    m.put("service", service);
    m.put("name", name);
    m.put("startMs", start);
    m.put("durMs", dur);
    m.put("depth", depth);
    m.put("header", header == null ? "—" : header);
    return m;
  }
}
