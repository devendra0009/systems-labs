package com.systemslab.pipeline;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Module 03 · P7 + P8 — crash timing and offset commits.
 *
 * One simulated consumer reads a payment message, charges an external provider, and
 * commits its Kafka offset (the bookmark that says "I'm done up to here").
 * A crash is injected between the two steps, then the consumer restarts and asks
 * Kafka where it stopped.
 *
 * The provider and the "processed" table are real Postgres tables, so the outcome is
 * counted from the database, not guessed. The topic is simulated (no real broker timing).
 */
@Service
public class PaymentConsumerLabService {

  private static final int AMOUNT_PENCE = 50_000; // £500

  private final JdbcTemplate jdbc;

  /** Offset of the next message Kafka will deliver. */
  private long nextOffset = 0;
  /** Kafka's bookmark = the next offset we will read after a restart. */
  private long committedOffset = 0;
  private volatile Map<String, Object> last = null;

  /** Thrown to simulate the process dying at a chosen point. */
  private static class SimulatedCrash extends RuntimeException {
    SimulatedCrash() {
      super("simulated crash");
    }
  }

  public PaymentConsumerLabService(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // ─── P7: crash after the charge, before the commit ─────────────────────────

  /** mode = naive (no idempotency) | idempotent (idempotency key + processed table). */
  public synchronized Map<String, Object> runP7(String mode) {
    boolean idempotent = "idempotent".equalsIgnoreCase(mode);
    return run("P7", false, idempotent, true);
  }

  // ─── P8: which step goes first decides what a crash costs ──────────────────

  /**
   * order = commit-first (at-most-once style) | process-first (at-least-once style).
   * process-first runs with the idempotency fix so the lab shows the safe version.
   */
  public synchronized Map<String, Object> runP8(String order, boolean crash) {
    return runP8(order, crash, true);
  }

  /** fix = false runs "charge first" without the idempotency check (same as P7 naive). */
  public synchronized Map<String, Object> runP8(String order, boolean crash, boolean fix) {
    boolean commitFirst = !"process-first".equalsIgnoreCase(order);
    boolean idempotent = !commitFirst && fix;
    return run("P8", commitFirst, idempotent, crash);
  }

  /**
   * Runs the four P8 cases, each on a fresh state, and returns one row per case.
   * This is the view that shows P8 is about the ORDER, not about the duplicate fix.
   */
  public synchronized Map<String, Object> compareP8() {
    List<Map<String, Object>> rows = new ArrayList<>();
    rows.add(compareRow("Commit first, crash", true, false, true, "at-most-once → payment LOST"));
    rows.add(
        compareRow("Charge first, crash, NO fix", false, false, true, "at-least-once → DUPLICATE charge"));
    rows.add(
        compareRow("Charge first, crash, WITH fix", false, true, true, "exactly-once effect → charged once"));
    rows.add(compareRow("Commit first, NO crash", true, false, false, "looks fine → bug hidden until a crash"));

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P8");
    out.put("rows", rows);
    out.put(
        "lesson",
        "Same two steps, different order. The order decides whether a crash loses the payment "
            + "or repeats it. The fix only matters when the order is charge-first.");
    return out;
  }

  private Map<String, Object> compareRow(
      String label, boolean commitFirst, boolean idempotent, boolean crash, String guarantee) {
    reset();
    Map<String, Object> r = run("P8", commitFirst, idempotent, crash);
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("label", label);
    row.put("providerCharges", r.get("providerCharges"));
    row.put("outcome", r.get("outcome"));
    row.put("guarantee", guarantee);
    return row;
  }

  private Map<String, Object> run(String problem, boolean commitFirst, boolean idempotent, boolean crash) {
    long offset = nextOffset++;
    String paymentId = String.format("PAY-%04d", offset + 1);
    List<String> trace = new ArrayList<>();
    boolean crashed = false;

    trace.add(String.format("Kafka delivers offset %d: \"charge £500 for %s\"", offset, paymentId));
    trace.add(
        "Step order here: "
            + (commitFirst ? "COMMIT the offset, then CHARGE" : "CHARGE, then COMMIT the offset"));

    try {
      attempt(offset, paymentId, commitFirst, idempotent, crash, trace);
    } catch (SimulatedCrash e) {
      crashed = true;
      trace.add("CRASH! The process dies right here. Nothing after this line runs.");
      trace.add("Restart → ask Kafka \"where did I stop?\" → bookmark = " + committedOffset);
      if (committedOffset > offset) {
        trace.add("Bookmark is already past offset " + offset + " → Kafka will NOT resend this message.");
      } else {
        trace.add("Bookmark still at " + offset + " → Kafka resends the same message.");
        trace.add("Process the same message again:");
        attempt(offset, paymentId, commitFirst, idempotent, false, trace);
      }
    }

    long providerCharges = providerChargeCount(paymentId);
    String outcome;
    if (providerCharges == 0) {
      outcome = "LOST — the customer was never charged, and Kafka will never resend this message.";
    } else if (providerCharges == 1) {
      outcome = "OK — exactly one charge for this payment.";
    } else {
      outcome = "DOUBLE CHARGE — " + providerCharges + " charges for one payment.";
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", problem);
    out.put("paymentId", paymentId);
    out.put("messageOffset", offset);
    out.put("committedOffset", committedOffset);
    out.put("providerCharges", providerCharges);
    out.put("crashed", crashed);
    out.put("commitFirst", commitFirst);
    out.put("idempotent", idempotent);
    out.put("crashEnabled", crash);
    out.put("outcome", outcome);
    out.put("lesson", lesson(commitFirst, idempotent, crash));
    out.put("trace", trace);
    last = out;
    return out;
  }

  /** Runs the two steps in the chosen order; crashes between them if asked. */
  private void attempt(
      long offset,
      String paymentId,
      boolean commitFirst,
      boolean idempotent,
      boolean crashNow,
      List<String> trace) {
    if (commitFirst) {
      commit(offset, trace);
      if (crashNow) {
        throw new SimulatedCrash();
      }
      charge(paymentId, idempotent, trace);
    } else {
      charge(paymentId, idempotent, trace);
      if (crashNow) {
        throw new SimulatedCrash();
      }
      commit(offset, trace);
    }
  }

  private void commit(long offset, List<String> trace) {
    committedOffset = offset + 1;
    trace.add("Commit offset " + offset + " → bookmark moves to " + committedOffset);
  }

  private void charge(String paymentId, boolean idempotent, List<String> trace) {
    if (idempotent) {
      // Layer 1 (ours): did we already record this payment?
      Long claimed =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM m03_processed_payments WHERE payment_id = ?",
              Long.class,
              paymentId);
      if (claimed != null && claimed > 0) {
        trace.add("Check m03_processed_payments: " + paymentId + " already there → SKIP the charge");
        return;
      }
      // Layer 2 (provider): the same idempotency key can only create one charge.
      int rows =
          jdbc.update(
              """
              INSERT INTO m03_provider_charges (idem_key, payment_id, amount_pence)
              VALUES (?, ?, ?)
              ON CONFLICT (idem_key) DO NOTHING
              """,
              paymentId,
              paymentId,
              AMOUNT_PENCE);
      jdbc.update(
          "INSERT INTO m03_processed_payments (payment_id) VALUES (?) ON CONFLICT (payment_id) DO NOTHING",
          paymentId);
      trace.add(
          rows == 1
              ? "Provider charges £500 with idempotency key " + paymentId + " → recorded in processed_payments"
              : "Provider says key " + paymentId + " was already used → no second charge");
    } else {
      // No key: the provider has no way to know this is a repeat, so every call is a new charge.
      jdbc.update(
          "INSERT INTO m03_provider_charges (idem_key, payment_id, amount_pence) VALUES (?, ?, ?)",
          UUID.randomUUID().toString(),
          paymentId,
          AMOUNT_PENCE);
      trace.add("Provider charges £500 (no idempotency key → every call is a brand-new charge)");
    }
  }

  private long providerChargeCount(String paymentId) {
    Long n =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM m03_provider_charges WHERE payment_id = ?", Long.class, paymentId);
    return n == null ? 0 : n;
  }

  private static String lesson(boolean commitFirst, boolean idempotent, boolean crash) {
    if (commitFirst && crash) {
      return "Bookmark moved before the charge, then we crashed. Kafka thinks the message is done, "
          + "so it is never retried. Never repeated, but lost: at-most-once.";
    }
    if (commitFirst) {
      return "No crash, so everything worked. Bugs like this stay hidden until a crash happens.";
    }
    if (crash && idempotent) {
      return "Charged, then crashed before the bookmark moved. Kafka resent the message, but the "
          + "idempotency check skipped the second charge. At-least-once delivery + idempotency = "
          + "exactly-once effect.";
    }
    if (crash) {
      return "Charged, then crashed before the bookmark moved. Kafka resent the message and we charged "
          + "again. At-least-once with no idempotency = duplicate effect.";
    }
    return "No crash: charge, then commit, once each. This is the normal path.";
  }

  public Map<String, Object> status() {
    if (last != null) {
      return last;
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P7");
    out.put("providerCharges", 0);
    out.put("messageOffset", null);
    out.put("committedOffset", committedOffset);
    out.put("outcome", "Run a scenario to see what happens.");
    out.put("lesson", "Pick a scenario. The steps appear below, and the charge count comes from Postgres.");
    out.put("trace", List.of());
    return out;
  }

  public synchronized Map<String, Object> reset() {
    jdbc.update("DELETE FROM m03_provider_charges");
    jdbc.update("DELETE FROM m03_processed_payments");
    nextOffset = 0;
    committedOffset = 0;
    last = null;
    return status();
  }
}
