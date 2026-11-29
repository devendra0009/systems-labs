package com.systemslab.observability;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Module 06 · P6 — SLOs, Error Budget, and Burn-Rate Alerts.
 *
 * SLO target = 99.9% over 30 days → Error budget = 0.1% (43.2 minutes of downtime).
 * Burn rate = currentErrorRate / allowedErrorRate.
 * Alert when burning budget fast (e.g. > 14.4x), not on every tiny blip.
 */
@Service
public class SloLabService {

  private static final double SLO_TARGET_PCT = 99.9;
  private static final double ALLOWED_ERROR_PCT = 0.1; // 100 - 99.9
  private static final double WINDOW_DAYS = 30.0;

  private volatile Map<String, Object> last = null;

  public Map<String, Object> simulate(String scenario) {
    String s = scenario == null ? "healthy" : scenario;

    double currentErrorPct;
    String alertAction;
    String alertLevel; // ok | info | warn | page
    String note;

    switch (s) {
      case "blip" -> {
        currentErrorPct = 0.2;
        alertAction = "NO PAGE (ignore blip)";
        alertLevel = "info";
        note =
            "A short spike of 0.2% errors (2× burn rate) that clears up by itself. A naive 'alert if errors > 0' "
                + "would wake someone up at 3 AM for nothing. Burn-rate alerting stays quiet.";
      }
      case "slowBurn" -> {
        currentErrorPct = 0.3;
        alertAction = "TICKET (fix in work hours)";
        alertLevel = "warn";
        note =
            "Error rate is 0.3% (3× burn rate). At this pace, your entire 30-day error budget "
                + "will run out in 10 days. Not an emergency at 3 AM, so file a ticket for the morning.";
      }
      case "fastBurn" -> {
        currentErrorPct = 1.5;
        alertAction = "PAGE ON-CALL NOW!";
        alertLevel = "page";
        note =
            "Error rate is 1.5% (15× burn rate!). At this speed, your entire 30-day budget "
                + "will be gone in just 2 days. Wake up the on-call engineer immediately.";
      }
      default -> {
        currentErrorPct = 0.05;
        alertAction = "OK (no alert)";
        alertLevel = "ok";
        note =
            "Error rate is 0.05% — half of your 0.1% budget (0.5× burn rate). "
                + "You are safely within your 99.9% SLO.";
      }
    }

    double burnRate = round1(currentErrorPct / ALLOWED_ERROR_PCT);
    double daysToExhaust = burnRate > 0 ? round1(WINDOW_DAYS / burnRate) : 999.0;
    double budgetUsedIn1HrPct = round2((burnRate / (WINDOW_DAYS * 24.0)) * 100.0);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("scenario", s);
    out.put("sloTargetPct", SLO_TARGET_PCT);
    out.put("allowedErrorPct", ALLOWED_ERROR_PCT);
    out.put("currentErrorPct", currentErrorPct);
    out.put("burnRate", burnRate);
    out.put("daysToExhaust", daysToExhaust);
    out.put("budgetUsedIn1HrPct", budgetUsedIn1HrPct);
    out.put("alertAction", alertAction);
    out.put("alertLevel", alertLevel);
    out.put("note", note);
    last = out;
    return out;
  }

  public Map<String, Object> status() {
    if (last != null) return last;
    return simulate("healthy");
  }

  private static double round1(double v) {
    return Math.round(v * 10.0) / 10.0;
  }

  private static double round2(double v) {
    return Math.round(v * 100.0) / 100.0;
  }
}
