package com.systemslab.pipeline;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Module 03 lab: P1 sync vs async, P2 dual-write vs outbox, P3 lag / pause.
 */
@Service
public class PipelineLabService {

  private static final Logger log = LoggerFactory.getLogger(PipelineLabService.class);

  public static final String TOPIC = "m03.pipeline";
  public static final String DLQ_TOPIC = "m03.pipeline.dlq";

  private final KafkaTemplate<String, String> kafka;
  private final ObjectMapper json;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final long defaultDownstreamDelayMs;

  private final ConcurrentLinkedDeque<PipelineEffect> effects = new ConcurrentLinkedDeque<>();
  private final ConcurrentLinkedDeque<Map<String, Object>> dlqEntries = new ConcurrentLinkedDeque<>();
  private final AtomicLong syncRuns = new AtomicLong();
  private final AtomicLong asyncPublishes = new AtomicLong();
  private final AtomicLong asyncCompleted = new AtomicLong();
  private final AtomicLong lastHttpMs = new AtomicLong();
  private final AtomicLong outboxPublished = new AtomicLong();
  private final AtomicLong dualWriteLost = new AtomicLong();
  private final AtomicLong outboxSaved = new AtomicLong();
  private final AtomicLong consumerDelayMs;
  private final AtomicBoolean consumerPaused = new AtomicBoolean(false);
  /** When true, Kafka listener claims event_id in m03_processed before side effects (P4). */
  private final AtomicBoolean idempotentConsumer = new AtomicBoolean(false);
  private final AtomicLong idempotentSkipped = new AtomicLong();
  /** P5: poison → DLQ instead of throw / stick. */
  private final AtomicBoolean dlqEnabled = new AtomicBoolean(false);
  private final AtomicLong poisonSeen = new AtomicLong();
  private final AtomicLong stuckRetries = new AtomicLong();
  private final AtomicLong dlqCount = new AtomicLong();
  /** P6: pause scheduled outbox relay while we demo multi-node publish races. */
  private final AtomicBoolean outboxRelayPaused = new AtomicBoolean(false);
  private final AtomicLong raceKafkaSends = new AtomicLong();
  private final AtomicLong raceClaimsWon = new AtomicLong();
  private final AtomicLong raceClaimsSkipped = new AtomicLong();
  private volatile String lastMessage;
  private volatile String lastJobId;
  private volatile UUID p6OutboxId;
  private volatile String p6JobId;

  public PipelineLabService(
      KafkaTemplate<String, String> kafka,
      ObjectMapper json,
      JdbcTemplate jdbc,
      TransactionTemplate tx,
      @Value("${flashsale.pipeline-lab-downstream-delay-ms:800}") long downstreamDelayMs) {
    this.kafka = kafka;
    this.json = json;
    this.jdbc = jdbc;
    this.tx = tx;
    this.defaultDownstreamDelayMs = Math.max(0, downstreamDelayMs);
    this.consumerDelayMs = new AtomicLong(this.defaultDownstreamDelayMs);
  }

  public boolean isOutboxRelayPaused() {
    return outboxRelayPaused.get();
  }

  public long downstreamDelayMs() {
    return consumerDelayMs.get();
  }

  public boolean isConsumerPaused() {
    return consumerPaused.get();
  }

  /** Block while P3 pause is on (called from consumer). */
  public void awaitIfPaused() {
    while (consumerPaused.get()) {
      try {
        Thread.sleep(100);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }

  public boolean isIdempotentConsumer() {
    return idempotentConsumer.get();
  }

  /**
   * Apply one Kafka (or simulated redelivery) message.
   * {@code protect=true} → insert event id first; duplicate → skip side effect.
   */
  public Map<String, Object> handleConsume(String message, boolean protect) {
    awaitIfPaused();
    // P6 races apply Effects inline; Kafka delivery is ack-only to avoid double work / timing flakiness
    if ("true".equalsIgnoreCase(parseJobField(message, "p6Inline"))) {
      Map<String, Object> skip = new LinkedHashMap<>();
      skip.put("applied", false);
      skip.put("p6InlineSkip", true);
      skip.put("jobId", parseJobField(message, "jobId"));
      return skip;
    }
    String jobId = parseJobField(message, "jobId");
    String detail = parseJobField(message, "detail");
    String source = parseJobField(message, "source");
    if (jobId == null || jobId.isBlank()) {
      jobId = "unknown";
    }
    if (detail == null) {
      detail = message;
    }
    String mode = "outbox".equals(source) ? "outbox" : "async";

    if (isPoison(message, detail)) {
      return handlePoison(jobId, detail, message);
    }

    if (protect) {
      boolean claimed = tryClaimEvent(jobId);
      if (!claimed) {
        idempotentSkipped.incrementAndGet();
        recordEffect(jobId, "skipped", "idempotent skip — already processed", 0);
        Map<String, Object> skip = p4Status();
        skip.put("applied", false);
        skip.put("skipped", true);
        skip.put("jobId", jobId);
        skip.put("protect", true);
        skip.put(
            "lesson",
            "Same event id " + jobId + " already in m03_processed → skipped side effect. "
                + "At-least-once delivery, exactly-once *effect*.");
        return skip;
      }
    }

    log.info("M03 consume apply jobId={} protect={}", jobId, protect);
    long workMs = doPartnerWork(jobId, mode, detail);
    markAsyncCompleted(jobId, workMs);

    Map<String, Object> out = p4Status();
    out.put("applied", true);
    out.put("skipped", false);
    out.put("jobId", jobId);
    out.put("protect", protect);
    out.put("workMs", workMs);
    out.put(
        "lesson",
        protect
            ? "Applied and claimed " + jobId + " in m03_processed. A redelivery with protect will skip."
            : "Applied NAIVE (no claim). A redelivery of the same id will run the partner again → duplicate Effect.");
    return out;
  }

  private boolean isPoison(String message, String detail) {
    if (detail != null && detail.toUpperCase().contains("POISON")) {
      return true;
    }
    String flag = parseJobField(message, "poison");
    return "true".equalsIgnoreCase(flag);
  }

  private Map<String, Object> handlePoison(String jobId, String detail, String message) {
    poisonSeen.incrementAndGet();
    if (dlqEnabled.get()) {
      sendToDlq(jobId, detail, message);
      recordEffect(jobId, "dlq", "poison → DLQ (pipeline continues)", 0);
      markAsyncCompleted(jobId, 0);
      Map<String, Object> out = p5Status();
      out.put("applied", false);
      out.put("poison", true);
      out.put("sentToDlq", true);
      out.put("jobId", jobId);
      out.put(
          "lesson",
          "Poison "
              + jobId
              + " moved to DLQ. Consumer continues — later good messages can still run.");
      return out;
    }
    stuckRetries.incrementAndGet();
    throw new PoisonPillException(
        jobId,
        "Poison payload " + jobId + " — without DLQ the consumer retries forever and blocks the partition");
  }

  private void sendToDlq(String jobId, String detail, String message) {
    Map<String, Object> entry = new LinkedHashMap<>();
    entry.put("jobId", jobId);
    entry.put("detail", detail);
    entry.put("payload", message);
    entry.put("atEpochMs", System.currentTimeMillis());
    entry.put("topic", DLQ_TOPIC);
    dlqEntries.addFirst(entry);
    while (dlqEntries.size() > 30) {
      dlqEntries.removeLast();
    }
    dlqCount.incrementAndGet();
    try {
      kafka.send(DLQ_TOPIC, jobId, message);
    } catch (Exception e) {
      log.warn("DLQ kafka send failed (in-memory DLQ still kept): {}", e.getMessage());
    }
    log.info("M03 poison → DLQ jobId={}", jobId);
  }

  /** INSERT event id; returns false if already present. */
  public boolean tryClaimEvent(String eventId) {
    int rows =
        jdbc.update(
            """
            INSERT INTO m03_processed (event_id)
            VALUES (?)
            ON CONFLICT (event_id) DO NOTHING
            """,
            eventId);
    return rows == 1;
  }

  public int effectCountFor(String jobId) {
    if (jobId == null) {
      return 0;
    }
    int n = 0;
    for (PipelineEffect e : effects) {
      if (jobId.equals(e.jobId()) && !"skipped".equals(e.mode())) {
        n++;
      }
    }
    return n;
  }

  // ─── P1 ───────────────────────────────────────────────────────────────────

  public Map<String, Object> runSync(String note) {
    long start = System.nanoTime();
    String jobId = "sync-" + shortId();
    doPartnerWork(jobId, "sync", noteOrDefault(note));
    syncRuns.incrementAndGet();
    long httpMs = elapsedMs(start);
    lastHttpMs.set(httpMs);

    Map<String, Object> out = base("P1", "sync", jobId, httpMs);
    out.put("downstreamMs", consumerDelayMs.get());
    out.put(
        "lesson",
        "HTTP waited ~" + httpMs + "ms for the slow partner on the same thread. "
            + "Timeouts and coupling live here.");
    return out;
  }

  public Map<String, Object> runAsync(String note) {
    return publishDirect(noteOrDefault(note), "P1");
  }

  /** Direct Kafka publish (P1 async / P3 burst). Not crash-safe — see P2. */
  public Map<String, Object> publishDirect(String detail, String problem) {
    long start = System.nanoTime();
    String jobId = "async-" + shortId();

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("jobId", jobId);
    payload.put("detail", detail);
    payload.put("enqueuedAtEpochMs", System.currentTimeMillis());

    try {
      String body = json.writeValueAsString(payload);
      lastMessage = body;
      lastJobId = jobId;
      kafka.send(TOPIC, jobId, body).get(5, TimeUnit.SECONDS);
      asyncPublishes.incrementAndGet();
    } catch (Exception e) {
      long httpMs = elapsedMs(start);
      lastHttpMs.set(httpMs);
      Map<String, Object> err = base(problem, "async", jobId, httpMs);
      err.put("published", false);
      err.put("error", e.getMessage());
      err.put(
          "lesson",
          "Publish failed (is Kafka up?). P2 outbox keeps the intent in Postgres until Kafka works.");
      return err;
    }

    long httpMs = elapsedMs(start);
    lastHttpMs.set(httpMs);
    Map<String, Object> out = base(problem, "async", jobId, httpMs);
    out.put("published", true);
    out.put("topic", TOPIC);
    out.put("downstreamMsExpected", consumerDelayMs.get());
    out.put("lagApprox", approxLag());
    out.put(
        "lesson",
        "HTTP ~" + httpMs + "ms after Kafka ack. Partner work runs in the consumer. "
            + "Approx lag (published−completed)=" + approxLag() + ".");
    return out;
  }

  public Map<String, Object> burst(int n) {
    int count = Math.max(1, Math.min(n, 100));
    List<String> ids = new ArrayList<>(count);
    long start = System.nanoTime();
    for (int i = 0; i < count; i++) {
      Map<String, Object> one = publishDirect("burst-" + (i + 1), "P3");
      ids.add(String.valueOf(one.get("jobId")));
    }
    long wallMs = elapsedMs(start);
    Map<String, Object> out = p3Status();
    out.put("bursted", count);
    out.put("wallMs", wallMs);
    out.put("jobIds", ids);
    out.put(
        "lesson",
        "Burst " + count + " in ~" + wallMs + "ms. Consumer delay="
            + consumerDelayMs.get()
            + "ms, paused="
            + consumerPaused.get()
            + ". Watch lagApprox climb then drain (or stick if paused).");
    return out;
  }

  // ─── P2 ───────────────────────────────────────────────────────────────────

  /**
   * Dual-write bug: commit the order, then “crash” before Kafka publish.
   * Order exists; partner never notified → lost event.
   */
  @Transactional
  public Map<String, Object> dualWriteCrash(String note) {
    long start = System.nanoTime();
    UUID orderId = UUID.randomUUID();
    String detail = noteOrDefault(note);
    jdbc.update(
        "INSERT INTO m03_orders (id, note) VALUES (?, ?)", orderId, detail);
    // TX commits when method returns — then we intentionally skip Kafka.
    dualWriteLost.incrementAndGet();
    long httpMs = elapsedMs(start);
    lastHttpMs.set(httpMs);

    Map<String, Object> out = p2Status();
    out.put("problem", "P2");
    out.put("mode", "dual-write-crash");
    out.put("orderId", orderId.toString());
    out.put("orderSaved", true);
    out.put("kafkaPublished", false);
    out.put("lostEvent", true);
    out.put("httpMs", httpMs);
    out.put(
        "lesson",
        "Order saved in Postgres, but we simulated a crash before Kafka publish. "
            + "No outbox row → nothing to retry → partner never notified (lost event).");
    return out;
  }

  /**
   * Outbox fix: same TX writes order + outbox row. Publisher relays later.
   * Crash after commit is OK — unpublished outbox rows are retried.
   */
  @Transactional
  public Map<String, Object> saveWithOutbox(String note) {
    long start = System.nanoTime();
    UUID orderId = UUID.randomUUID();
    UUID outboxId = UUID.randomUUID();
    String detail = noteOrDefault(note);
    String jobId = "outbox-" + shortId();

    jdbc.update("INSERT INTO m03_orders (id, note) VALUES (?, ?)", orderId, detail);

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("jobId", jobId);
    payload.put("detail", detail);
    payload.put("orderId", orderId.toString());
    payload.put("outboxId", outboxId.toString());
    payload.put("source", "outbox");
    payload.put("enqueuedAtEpochMs", System.currentTimeMillis());

    try {
      jdbc.update(
          "INSERT INTO m03_outbox (id, order_id, payload) VALUES (?, ?, ?)",
          outboxId,
          orderId,
          json.writeValueAsString(payload));
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }

    outboxSaved.incrementAndGet();
    // Count toward “will be published” — asyncPublishes bumps when relay succeeds
    long httpMs = elapsedMs(start);
    lastHttpMs.set(httpMs);

    Map<String, Object> out = p2Status();
    out.put("problem", "P2");
    out.put("mode", "outbox");
    out.put("orderId", orderId.toString());
    out.put("outboxId", outboxId.toString());
    out.put("jobId", jobId);
    out.put("orderSaved", true);
    out.put("outboxPending", true);
    out.put("httpMs", httpMs);
    out.put(
        "lesson",
        "Order + outbox row committed together. Publisher will push to Kafka; "
            + "consumer creates the Effect. Crash after this return is safe — outbox still holds the intent.");
    return out;
  }

  public void markOutboxPublished() {
    outboxPublished.incrementAndGet();
    asyncPublishes.incrementAndGet();
  }

  // ─── P3 controls ──────────────────────────────────────────────────────────

  public Map<String, Object> setPaused(boolean paused) {
    consumerPaused.set(paused);
    Map<String, Object> out = p3Status();
    out.put(
        "lesson",
        paused
            ? "Consumer PAUSED — it holds before partner work. Burst now; lag sticks until Resume."
            : "Consumer RESUMED — backlog will drain at ~1 job per " + consumerDelayMs.get() + "ms.");
    return out;
  }

  public Map<String, Object> setConsumerDelay(long ms) {
    consumerDelayMs.set(Math.max(0, Math.min(ms, 5000)));
    Map<String, Object> out = p3Status();
    out.put(
        "lesson",
        "Consumer work delay set to " + consumerDelayMs.get() + "ms. "
            + "Slower consumer + fast burst = visible lag.");
    return out;
  }

  // ─── P4 idempotent consumer ───────────────────────────────────────────────

  public Map<String, Object> setIdempotentConsumer(boolean on) {
    idempotentConsumer.set(on);
    Map<String, Object> out = p4Status();
    out.put(
        "lesson",
        on
            ? "Idempotent consumer ON — Kafka deliveries claim event id in m03_processed."
            : "Idempotent consumer OFF — every delivery runs partner work (naive).");
    return out;
  }

  /**
   * First delivery for P4 (inline — no race with Kafka timing). Payload is kept so
   * {@link #p4Redeliver(boolean)} can simulate at-least-once again.
   */
  public Map<String, Object> p4Publish(String note) {
    long prevDelay = consumerDelayMs.get();
    consumerDelayMs.set(Math.min(prevDelay, 80));

    String jobId = "async-" + shortId();
    String detail = noteOrDefault(note);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("jobId", jobId);
    payload.put("detail", detail);
    payload.put("enqueuedAtEpochMs", System.currentTimeMillis());
    payload.put("source", "p4");

    try {
      lastMessage = json.writeValueAsString(payload);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
    lastJobId = jobId;
    asyncPublishes.incrementAndGet();

    // First successful consume (as if Kafka delivered once)
    Map<String, Object> first = handleConsume(lastMessage, idempotentConsumer.get());
    consumerDelayMs.set(prevDelay);

    Map<String, Object> out = p4Status();
    out.put("mode", "publish-first-delivery");
    out.put("jobId", jobId);
    out.put("applied", first.get("applied"));
    out.put("httpMs", 0);
    out.put(
        "lesson",
        "First delivery of "
            + jobId
            + " applied (side effects="
            + effectCountFor(jobId)
            + "). Now Redeliver naive → duplicate, or Redeliver idempotent → skip.");
    return out;
  }

  /**
   * Simulate at-least-once redelivery of the last message (no second Kafka produce).
   * {@code protect=true} uses m03_processed claim.
   * <p>If the first delivery was naive (no claim) but already applied a side effect, we
   * record the id now so protect skips instead of applying a duplicate.
   */
  public Map<String, Object> p4Redeliver(boolean protect) {
    if (lastMessage == null) {
      Map<String, Object> out = p4Status();
      out.put("lesson", "No last message — click Publish once first.");
      return out;
    }
    if (protect && lastJobId != null && effectCountFor(lastJobId) > 0) {
      tryClaimEvent(lastJobId);
    }
    Map<String, Object> out = handleConsume(lastMessage, protect);
    out.put("problem", "P4");
    out.put("mode", protect ? "redeliver-idempotent" : "redeliver-naive");
    out.put("sideEffectsForJob", effectCountFor(lastJobId));
    if (!protect) {
      out.put(
          "lesson",
          "NAIVE redelivery of "
              + lastJobId
              + " → partner ran again. Side effects for this job="
              + effectCountFor(lastJobId)
              + " (duplicate).");
    }
    return out;
  }

  public Map<String, Object> p4Status() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P4");
    out.put("topic", TOPIC);
    out.put("stats", stats());
    out.put("effects", recentEffects());
    out.put("lastJobId", lastJobId);
    out.put("idempotentConsumer", idempotentConsumer.get());
    out.put("idempotentSkipped", idempotentSkipped.get());
    out.put("sideEffectsForJob", effectCountFor(lastJobId));
    out.put("processedCount", processedCount());
    out.put("lagApprox", approxLag());
    return out;
  }

  // ─── P5 poison / DLQ ──────────────────────────────────────────────────────

  public Map<String, Object> setDlqEnabled(boolean on) {
    dlqEnabled.set(on);
    Map<String, Object> out = p5Status();
    out.put(
        "lesson",
        on
            ? "DLQ ON — poison payloads are parked on m03.pipeline.dlq; consumer keeps going."
            : "DLQ OFF — poison throws; retries stick this partition (good messages wait).");
    return out;
  }

  public boolean isDlqEnabled() {
    return dlqEnabled.get();
  }

  /**
   * Demo without Kafka timing: good → poison → good, DLQ off.
   * Poison “retries” a few times; good-2 never runs.
   */
  public Map<String, Object> p5RunStuck() {
    dlqEnabled.set(false);
    long prev = consumerDelayMs.get();
    consumerDelayMs.set(Math.min(prev, 50));

    String good1 = buildJobJson("good-1", "notify partner", false);
    handleConsume(good1, false);

    String poison = buildJobJson("poison-1", "POISON bad json", true);
    int simulatedRetries = 3;
    for (int i = 0; i < simulatedRetries; i++) {
      try {
        handleConsume(poison, false);
      } catch (PoisonPillException e) {
        // expected — count already bumped inside handlePoison
      }
    }
    recordEffect(
        "poison-1",
        "stuck",
        "still failing after " + simulatedRetries + " retries — good-2 never reached",
        0);

    consumerDelayMs.set(prev);
    Map<String, Object> out = p5Status();
    out.put("mode", "stuck");
    out.put("good1Processed", true);
    out.put("good2Processed", false);
    out.put("simulatedRetries", simulatedRetries);
    out.put(
        "lesson",
        "Sequence good → poison → good. Without DLQ we stick on poison (retries="
            + stuckRetries.get()
            + "). good-2 never processed — lag/ freshness dies behind the poison pill.");
    return out;
  }

  /** Same sequence with DLQ on: poison parked, good-2 runs. */
  public Map<String, Object> p5RunDlq() {
    dlqEnabled.set(true);
    long prev = consumerDelayMs.get();
    consumerDelayMs.set(Math.min(prev, 50));

    handleConsume(buildJobJson("good-a", "notify partner", false), false);
    handleConsume(buildJobJson("poison-2", "POISON bad json", true), false);
    handleConsume(buildJobJson("good-b", "notify partner", false), false);

    consumerDelayMs.set(prev);
    Map<String, Object> out = p5Status();
    out.put("mode", "dlq");
    out.put("good1Processed", true);
    out.put("good2Processed", true);
    out.put(
        "lesson",
        "Same sequence with DLQ: poison parked (dlqCount="
            + dlqCount.get()
            + "), good-b still got an Effect. Pipeline not stuck.");
    return out;
  }

  public Map<String, Object> p5PublishPoison() {
    return publishJob("POISON bad payload", true, "P5");
  }

  public Map<String, Object> p5PublishGood() {
    return publishJob("notify partner", false, "P5");
  }

  private Map<String, Object> publishJob(String detail, boolean poison, String problem) {
    long start = System.nanoTime();
    String jobId = (poison ? "poison-" : "async-") + shortId();
    String body = buildJobJson(jobId, detail, poison);
    lastMessage = body;
    lastJobId = jobId;
    try {
      kafka.send(TOPIC, jobId, body).get(5, TimeUnit.SECONDS);
      asyncPublishes.incrementAndGet();
    } catch (Exception e) {
      long httpMs = elapsedMs(start);
      lastHttpMs.set(httpMs);
      Map<String, Object> err = p5Status();
      err.put("published", false);
      err.put("error", e.getMessage());
      err.put("lesson", "Kafka publish failed: " + e.getMessage());
      return err;
    }
    long httpMs = elapsedMs(start);
    lastHttpMs.set(httpMs);
    Map<String, Object> out = p5Status();
    out.put("problem", problem);
    out.put("mode", poison ? "publish-poison" : "publish-good");
    out.put("jobId", jobId);
    out.put("published", true);
    out.put("httpMs", httpMs);
    out.put("dlqEnabled", dlqEnabled.get());
    out.put(
        "lesson",
        poison
            ? (dlqEnabled.get()
                ? "Poison published — with DLQ ON the consumer should park it and continue."
                : "Poison published — DLQ OFF: Kafka will retry this record and block the partition. Prefer the Stuck scenario for a safe demo.")
            : "Good job published to Kafka.");
    return out;
  }

  private String buildJobJson(String jobId, String detail, boolean poison) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("jobId", jobId);
    payload.put("detail", detail);
    payload.put("poison", poison);
    payload.put("enqueuedAtEpochMs", System.currentTimeMillis());
    try {
      return json.writeValueAsString(payload);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  public Map<String, Object> p5Status() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P5");
    out.put("topic", TOPIC);
    out.put("dlqTopic", DLQ_TOPIC);
    out.put("stats", stats());
    out.put("effects", recentEffects());
    out.put("dlq", new ArrayList<>(dlqEntries));
    out.put("dlqEnabled", dlqEnabled.get());
    out.put("poisonSeen", poisonSeen.get());
    out.put("stuckRetries", stuckRetries.get());
    out.put("dlqCount", dlqCount.get());
    out.put("lagApprox", approxLag());
    return out;
  }

  // ─── P6 multi-node outbox publish race ────────────────────────────────────

  /**
   * Seed one unpublished outbox row and pause the scheduled relay so we can race two publishers.
   */
  public Map<String, Object> p6Seed(String note) {
    outboxRelayPaused.set(true);
    raceKafkaSends.set(0);
    raceClaimsWon.set(0);
    raceClaimsSkipped.set(0);

    UUID orderId = UUID.randomUUID();
    UUID outboxId = UUID.randomUUID();
    String jobId = "race-" + shortId();
    String detail = noteOrDefault(note);

    jdbc.update("INSERT INTO m03_orders (id, note) VALUES (?, ?)", orderId, detail);
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("jobId", jobId);
    payload.put("detail", detail);
    payload.put("orderId", orderId.toString());
    payload.put("outboxId", outboxId.toString());
    payload.put("source", "outbox");
    payload.put("p6Inline", true);
    payload.put("enqueuedAtEpochMs", System.currentTimeMillis());
    String payloadJson;
    try {
      payloadJson = json.writeValueAsString(payload);
      jdbc.update(
          "INSERT INTO m03_outbox (id, order_id, payload) VALUES (?, ?, ?)",
          outboxId,
          orderId,
          payloadJson);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }

    outboxSaved.incrementAndGet();
    p6OutboxId = outboxId;
    p6JobId = jobId;
    lastJobId = jobId;
    lastMessage = payloadJson;

    Map<String, Object> out = p6Status();
    out.put("mode", "seed");
    out.put("outboxId", outboxId.toString());
    out.put("jobId", jobId);
    out.put("orderId", orderId.toString());
    out.put(
        "lesson",
        "Seeded unpublished outbox row jobId="
            + jobId
            + ". Auto-relay paused. Now Race NAIVE (2 Kafka sends) or Race CLAIM (1 send).");
    return out;
  }

  /**
   * Two fake nodes both read the same unpublished row and both publish to Kafka (Module 01 naive).
   */
  public Map<String, Object> p6RaceNaive() {
    return p6Race(false, false);
  }

  /**
   * Two fake nodes; only the one that claims with {@code FOR UPDATE SKIP LOCKED} publishes.
   */
  public Map<String, Object> p6RaceClaim() {
    return p6Race(true, false);
  }

  private Map<String, Object> p6Race(boolean claim, boolean keepIdempotentOn) {
    if (p6OutboxId == null) {
      Map<String, Object> out = p6Status();
      out.put("lesson", "No seeded outbox — click Seed first.");
      return out;
    }

    // Fresh race counters for this click
    raceKafkaSends.set(0);
    raceClaimsWon.set(0);
    raceClaimsSkipped.set(0);

    // Ensure consumer is not paused; short delay so effects show up soon
    consumerPaused.set(false);
    long prevDelay = consumerDelayMs.get();
    consumerDelayMs.set(Math.min(prevDelay, 80));
    // Naive demo: show duplicate Effects unless caller wants the idempotent safety net
    if (!claim && !keepIdempotentOn) {
      idempotentConsumer.set(false);
    }

    UUID outboxId = p6OutboxId;
    CountDownLatch gate = new CountDownLatch(1);
    AtomicInteger errors = new AtomicInteger();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    List<Future<?>> futures = new ArrayList<>();

    for (String node : List.of("A", "B")) {
      futures.add(
          pool.submit(
              () -> {
                try {
                  gate.await();
                  if (claim) {
                    publishClaimed(node, outboxId);
                  } else {
                    publishNaive(node, outboxId);
                  }
                } catch (Exception e) {
                  errors.incrementAndGet();
                  log.warn("P6 race node {} failed: {}", node, e.getMessage());
                }
                return null;
              }));
    }
    gate.countDown();
    for (Future<?> f : futures) {
      try {
        f.get(30, TimeUnit.SECONDS);
      } catch (Exception e) {
        errors.incrementAndGet();
      }
    }
    pool.shutdownNow();
    consumerDelayMs.set(prevDelay);

    Map<String, Object> out = p6Status();
    out.put("mode", claim ? "race-claim" : "race-naive");
    out.put("jobId", p6JobId);
    out.put("kafkaSends", raceKafkaSends.get());
    out.put("claimsWon", raceClaimsWon.get());
    out.put("claimsSkipped", raceClaimsSkipped.get());
    out.put("sideEffectsForJob", effectCountFor(p6JobId));
    out.put("errors", errors.get());
    if (claim) {
      out.put(
          "lesson",
          "CLAIM race: only one node locked the row (won="
              + raceClaimsWon.get()
              + ", skipped="
              + raceClaimsSkipped.get()
              + "). Kafka sends="
              + raceKafkaSends.get()
              + " (want 1). Side effects≈"
              + effectCountFor(p6JobId)
              + ".");
    } else {
      out.put(
          "lesson",
          "NAIVE race: both nodes published. Kafka sends="
              + raceKafkaSends.get()
              + " (want 2). Side effects for job="
              + effectCountFor(p6JobId)
              + ". Fix: claim (SKIP LOCKED) and/or P4 idempotent consumer safety net.");
    }
    return out;
  }

  private void publishNaive(String node, UUID outboxId) throws Exception {
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            """
            SELECT id, order_id, payload
            FROM m03_outbox
            WHERE id = ? AND published_at IS NULL
            """,
            outboxId);
    if (rows.isEmpty()) {
      raceClaimsSkipped.incrementAndGet();
      return;
    }
    // Widen race so both nodes typically still see unpublished
    Thread.sleep(80);
    Map<String, Object> row = rows.get(0);
    String payload = String.valueOf(row.get("payload"));
    UUID orderId = (UUID) row.get("order_id");
    kafka.send(TOPIC, orderId.toString(), payload).get(5, TimeUnit.SECONDS);
    raceKafkaSends.incrementAndGet();
    markOutboxPublished();
    jdbc.update(
        "UPDATE m03_outbox SET published_at = now() WHERE id = ? AND published_at IS NULL",
        outboxId);
    // Apply Effect inline (payload has p6Inline so Kafka listener won't double-apply)
    applyP6Inline(payload);
    log.info("P6 NAIVE publish node={} outboxId={}", node, outboxId);
  }

  private void publishClaimed(String node, UUID outboxId) {
    tx.executeWithoutResult(
        status -> {
          List<Map<String, Object>> rows =
              jdbc.queryForList(
                  """
                  SELECT id, order_id, payload
                  FROM m03_outbox
                  WHERE id = ? AND published_at IS NULL
                  FOR UPDATE SKIP LOCKED
                  """,
                  outboxId);
          if (rows.isEmpty()) {
            raceClaimsSkipped.incrementAndGet();
            log.info("P6 CLAIM skip node={} (row locked or already published)", node);
            return;
          }
          raceClaimsWon.incrementAndGet();
          Map<String, Object> row = rows.get(0);
          String payload = String.valueOf(row.get("payload"));
          UUID orderId = (UUID) row.get("order_id");
          try {
            Thread.sleep(80); // hold lock while “sending” — other node skips
            kafka.send(TOPIC, orderId.toString(), payload).get(5, TimeUnit.SECONDS);
            raceKafkaSends.incrementAndGet();
            markOutboxPublished();
            jdbc.update(
                "UPDATE m03_outbox SET published_at = now() WHERE id = ?", outboxId);
            applyP6Inline(payload);
            log.info("P6 CLAIM publish node={} outboxId={}", node, outboxId);
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  /** Partner work for a P6 publish (idempotent claim optional). Kafka listener skips via p6Inline. */
  private void applyP6Inline(String payload) {
    String jobId = parseJobField(payload, "jobId");
    String detail = parseJobField(payload, "detail");
    if (jobId == null) {
      jobId = "unknown";
    }
    if (detail == null) {
      detail = "race";
    }
    if (idempotentConsumer.get()) {
      if (!tryClaimEvent(jobId)) {
        idempotentSkipped.incrementAndGet();
        recordEffect(jobId, "skipped", "idempotent skip — already processed", 0);
        return;
      }
    }
    long workMs = doPartnerWork(jobId, "outbox", detail);
    markAsyncCompleted(jobId, workMs);
  }

  /** Seed + naive race with idempotent consumer ON — duplicates arrive, one effect. */
  public Map<String, Object> p6RaceNaiveWithIdempotent() {
    p6Seed("race order + idempotent net");
    idempotentConsumer.set(true);
    Map<String, Object> out = p6Race(false, true);
    out.put("mode", "race-naive-idempotent");
    out.put(
        "lesson",
        "NAIVE double-publish still sent "
            + raceKafkaSends.get()
            + " Kafka records, but idempotent consumer kept side effects≈"
            + effectCountFor(p6JobId)
            + " (safety net). Prefer fixing the publisher with CLAIM too.");
    return out;
  }

  public Map<String, Object> p6Status() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P6");
    out.put("topic", TOPIC);
    out.put("stats", stats());
    out.put("effects", recentEffects());
    out.put("outboxRelayPaused", outboxRelayPaused.get());
    out.put("p6OutboxId", p6OutboxId == null ? null : p6OutboxId.toString());
    out.put("p6JobId", p6JobId);
    out.put("lastJobId", p6JobId != null ? p6JobId : lastJobId);
    out.put("kafkaSends", raceKafkaSends.get());
    out.put("claimsWon", raceClaimsWon.get());
    out.put("claimsSkipped", raceClaimsSkipped.get());
    out.put("sideEffectsForJob", effectCountFor(p6JobId != null ? p6JobId : lastJobId));
    out.put("idempotentConsumer", idempotentConsumer.get());
    out.put("unpublishedOutbox", unpublishedOutboxCount());
    out.put("lagApprox", approxLag());
    return out;
  }

  public int processedCount() {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM m03_processed", Integer.class);
    return n == null ? 0 : n;
  }

  // ─── shared consumer helpers ──────────────────────────────────────────────

  public void markAsyncCompleted(String jobId, long workMs) {
    asyncCompleted.incrementAndGet();
    log.info("M03 async job done jobId={} workMs={}", jobId, workMs);
  }

  public long doPartnerWork(String jobId, String mode, String detail) {
    long workStart = System.nanoTime();
    sleepPartner();
    long workMs = elapsedMs(workStart);
    recordEffect(jobId, mode, detail, workMs);
    return workMs;
  }

  private void recordEffect(String jobId, String mode, String detail, long workMs) {
    effects.addFirst(
        new PipelineEffect(jobId, mode, detail, System.currentTimeMillis(), workMs));
    while (effects.size() > 50) {
      effects.removeLast();
    }
  }

  private void sleepPartner() {
    long delay = consumerDelayMs.get();
    if (delay <= 0) {
      return;
    }
    try {
      Thread.sleep(delay);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  public long approxLag() {
    return Math.max(0, asyncPublishes.get() - asyncCompleted.get());
  }

  public int unpublishedOutboxCount() {
    Integer n =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM m03_outbox WHERE published_at IS NULL", Integer.class);
    return n == null ? 0 : n;
  }

  public int orderCount() {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM m03_orders", Integer.class);
    return n == null ? 0 : n;
  }

  public List<Map<String, Object>> recentOrders(int limit) {
    int lim = Math.max(1, Math.min(limit, 30));
    return jdbc.queryForList(
        """
        SELECT o.id::text AS order_id, o.note, o.created_at,
               x.id::text AS outbox_id, x.published_at
        FROM m03_orders o
        LEFT JOIN m03_outbox x ON x.order_id = o.id
        ORDER BY o.created_at DESC
        LIMIT ?
        """,
        lim);
  }

  public Map<String, Object> snapshot() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P1");
    out.put("topic", TOPIC);
    out.put("downstreamDelayMs", consumerDelayMs.get());
    out.put("stats", stats());
    out.put("effects", recentEffects());
    out.put("consumerPaused", consumerPaused.get());
    out.put("lagApprox", approxLag());
    return out;
  }

  public Map<String, Object> p2Status() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P2");
    out.put("topic", TOPIC);
    out.put("stats", stats());
    out.put("effects", recentEffects());
    out.put("orderCount", orderCount());
    out.put("unpublishedOutbox", unpublishedOutboxCount());
    out.put("dualWriteLost", dualWriteLost.get());
    out.put("outboxSaved", outboxSaved.get());
    out.put("outboxPublished", outboxPublished.get());
    out.put("orders", recentOrders(15));
    out.put("lagApprox", approxLag());
    return out;
  }

  public Map<String, Object> p3Status() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", "P3");
    out.put("topic", TOPIC);
    out.put("stats", stats());
    out.put("effects", recentEffects());
    out.put("consumerPaused", consumerPaused.get());
    out.put("consumerDelayMs", consumerDelayMs.get());
    out.put("lagApprox", approxLag());
    out.put(
        "lesson",
        "Lag ≈ published − completed = "
            + approxLag()
            + ". Paused="
            + consumerPaused.get()
            + ", delay="
            + consumerDelayMs.get()
            + "ms.");
    return out;
  }

  public List<PipelineEffect> recentEffects() {
    return new ArrayList<>(effects);
  }

  public Map<String, Object> stats() {
    Map<String, Object> s = new LinkedHashMap<>();
    s.put("syncRuns", syncRuns.get());
    s.put("asyncPublishes", asyncPublishes.get());
    s.put("asyncCompleted", asyncCompleted.get());
    s.put("lastHttpMs", lastHttpMs.get());
    s.put("pendingAsync", approxLag());
    s.put("lagApprox", approxLag());
    s.put("consumerPaused", consumerPaused.get());
    s.put("consumerDelayMs", consumerDelayMs.get());
    s.put("dualWriteLost", dualWriteLost.get());
    s.put("outboxSaved", outboxSaved.get());
    s.put("outboxPublished", outboxPublished.get());
    s.put("unpublishedOutbox", unpublishedOutboxCount());
    s.put("orderCount", orderCount());
    s.put("idempotentConsumer", idempotentConsumer.get());
    s.put("idempotentSkipped", idempotentSkipped.get());
    s.put("sideEffectsForJob", effectCountFor(lastJobId));
    s.put("processedCount", processedCount());
    s.put("dlqEnabled", dlqEnabled.get());
    s.put("poisonSeen", poisonSeen.get());
    s.put("stuckRetries", stuckRetries.get());
    s.put("dlqCount", dlqCount.get());
    s.put("outboxRelayPaused", outboxRelayPaused.get());
    s.put("kafkaSends", raceKafkaSends.get());
    s.put("claimsWon", raceClaimsWon.get());
    s.put("claimsSkipped", raceClaimsSkipped.get());
    return s;
  }

  public Map<String, Object> reset() {
    effects.clear();
    dlqEntries.clear();
    syncRuns.set(0);
    asyncPublishes.set(0);
    asyncCompleted.set(0);
    lastHttpMs.set(0);
    outboxPublished.set(0);
    dualWriteLost.set(0);
    outboxSaved.set(0);
    idempotentSkipped.set(0);
    poisonSeen.set(0);
    stuckRetries.set(0);
    dlqCount.set(0);
    raceKafkaSends.set(0);
    raceClaimsWon.set(0);
    raceClaimsSkipped.set(0);
    consumerPaused.set(false);
    idempotentConsumer.set(false);
    dlqEnabled.set(false);
    outboxRelayPaused.set(false);
    consumerDelayMs.set(defaultDownstreamDelayMs);
    lastMessage = null;
    lastJobId = null;
    p6OutboxId = null;
    p6JobId = null;
    jdbc.update("DELETE FROM m03_outbox");
    jdbc.update("DELETE FROM m03_orders");
    jdbc.update("DELETE FROM m03_processed");
    return snapshot();
  }

  public String parseJobField(String message, String field) {
    try {
      @SuppressWarnings("unchecked")
      Map<String, Object> map = json.readValue(message, Map.class);
      Object v = map.get(field);
      return v == null ? null : String.valueOf(v);
    } catch (JsonProcessingException e) {
      return null;
    }
  }

  private Map<String, Object> base(String problem, String mode, String jobId, long httpMs) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("problem", problem);
    out.put("mode", mode);
    out.put("jobId", jobId);
    out.put("httpMs", httpMs);
    out.put("stats", stats());
    out.put("effects", recentEffects());
    out.put("lagApprox", approxLag());
    out.put("consumerPaused", consumerPaused.get());
    return out;
  }

  private static String noteOrDefault(String note) {
    return note == null || note.isBlank() ? "notify partner" : note;
  }

  private static String shortId() {
    return UUID.randomUUID().toString().substring(0, 8);
  }

  private static long elapsedMs(long startNanos) {
    return (System.nanoTime() - startNanos) / 1_000_000L;
  }
}
