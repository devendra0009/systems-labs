package com.systemslab.pipeline;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/m03")
public class PipelineLabController {

  private final PipelineLabService pipeline;

  public PipelineLabController(PipelineLabService pipeline) {
    this.pipeline = pipeline;
  }

  // ─── P1 ─────────────────────────────────────────────────────────────────

  @GetMapping("/p1/status")
  public Map<String, Object> p1Status() {
    return pipeline.snapshot();
  }

  @PostMapping("/p1/sync")
  public Map<String, Object> sync(@RequestParam(defaultValue = "notify partner") String note) {
    return pipeline.runSync(note);
  }

  @PostMapping("/p1/async")
  public Map<String, Object> async(@RequestParam(defaultValue = "notify partner") String note) {
    return pipeline.runAsync(note);
  }

  @PostMapping("/p1/reset")
  public Map<String, Object> p1Reset() {
    return pipeline.reset();
  }

  // ─── P2 ─────────────────────────────────────────────────────────────────

  @GetMapping("/p2/status")
  public Map<String, Object> p2Status() {
    return pipeline.p2Status();
  }

  /** Commit order, skip Kafka (simulated crash) → lost event. */
  @PostMapping("/p2/dual-write-crash")
  public Map<String, Object> dualWriteCrash(
      @RequestParam(defaultValue = "order placed") String note) {
    return pipeline.dualWriteCrash(note);
  }

  /** Same TX: order + outbox; publisher relays to Kafka. */
  @PostMapping("/p2/outbox")
  public Map<String, Object> outbox(@RequestParam(defaultValue = "order placed") String note) {
    return pipeline.saveWithOutbox(note);
  }

  @PostMapping("/p2/reset")
  public Map<String, Object> p2Reset() {
    pipeline.reset();
    return pipeline.p2Status();
  }

  // ─── P3 ─────────────────────────────────────────────────────────────────

  @GetMapping("/p3/status")
  public Map<String, Object> p3Status() {
    return pipeline.p3Status();
  }

  @PostMapping("/p3/burst")
  public Map<String, Object> burst(@RequestParam(defaultValue = "15") int n) {
    return pipeline.burst(n);
  }

  @PostMapping("/p3/pause")
  public Map<String, Object> pause() {
    return pipeline.setPaused(true);
  }

  @PostMapping("/p3/resume")
  public Map<String, Object> resume() {
    return pipeline.setPaused(false);
  }

  @PostMapping("/p3/delay")
  public Map<String, Object> delay(@RequestParam(defaultValue = "400") long ms) {
    return pipeline.setConsumerDelay(ms);
  }

  @PostMapping("/p3/reset")
  public Map<String, Object> p3Reset() {
    pipeline.reset();
    return pipeline.p3Status();
  }

  // ─── P4 ─────────────────────────────────────────────────────────────────

  @GetMapping("/p4/status")
  public Map<String, Object> p4Status() {
    return pipeline.p4Status();
  }

  /** Publish one job (Kafka); remember payload for redelivery demo. */
  @PostMapping("/p4/publish")
  public Map<String, Object> p4Publish(
      @RequestParam(defaultValue = "notify partner") String note) {
    return pipeline.p4Publish(note);
  }

  /** Simulate at-least-once redelivery of the last job. */
  @PostMapping("/p4/redeliver")
  public Map<String, Object> p4Redeliver(
      @RequestParam(defaultValue = "false") boolean protect) {
    return pipeline.p4Redeliver(protect);
  }

  /** When true, Kafka listener claims event ids (m03_processed). */
  @PostMapping("/p4/idempotent")
  public Map<String, Object> p4Idempotent(@RequestParam(defaultValue = "true") boolean on) {
    return pipeline.setIdempotentConsumer(on);
  }

  @PostMapping("/p4/reset")
  public Map<String, Object> p4Reset() {
    pipeline.reset();
    return pipeline.p4Status();
  }

  // ─── P5 ─────────────────────────────────────────────────────────────────

  @GetMapping("/p5/status")
  public Map<String, Object> p5Status() {
    return pipeline.p5Status();
  }

  /** Toggle DLQ for live Kafka poison handling. */
  @PostMapping("/p5/dlq")
  public Map<String, Object> p5Dlq(@RequestParam(defaultValue = "true") boolean on) {
    return pipeline.setDlqEnabled(on);
  }

  /** Safe demo: good → poison → good without DLQ (good-2 never runs). */
  @PostMapping("/p5/run-stuck")
  public Map<String, Object> p5RunStuck() {
    return pipeline.p5RunStuck();
  }

  /** Same sequence with DLQ — poison parked, good-2 runs. */
  @PostMapping("/p5/run-dlq")
  public Map<String, Object> p5RunDlq() {
    return pipeline.p5RunDlq();
  }

  @PostMapping("/p5/publish-poison")
  public Map<String, Object> p5PublishPoison() {
    return pipeline.p5PublishPoison();
  }

  @PostMapping("/p5/publish-good")
  public Map<String, Object> p5PublishGood() {
    return pipeline.p5PublishGood();
  }

  @PostMapping("/p5/reset")
  public Map<String, Object> p5Reset() {
    pipeline.reset();
    return pipeline.p5Status();
  }

  // ─── P6 ─────────────────────────────────────────────────────────────────

  @GetMapping("/p6/status")
  public Map<String, Object> p6Status() {
    return pipeline.p6Status();
  }

  /** Seed one outbox row; pause auto-relay. */
  @PostMapping("/p6/seed")
  public Map<String, Object> p6Seed(@RequestParam(defaultValue = "race order") String note) {
    return pipeline.p6Seed(note);
  }

  /** Two nodes both publish the same row (duplicate Kafka records). */
  @PostMapping("/p6/race-naive")
  public Map<String, Object> p6RaceNaive() {
    return pipeline.p6RaceNaive();
  }

  /** Two nodes; FOR UPDATE SKIP LOCKED — only one publishes. */
  @PostMapping("/p6/race-claim")
  public Map<String, Object> p6RaceClaim() {
    return pipeline.p6RaceClaim();
  }

  /** Naive double-publish + idempotent consumer safety net. */
  @PostMapping("/p6/race-naive-idempotent")
  public Map<String, Object> p6RaceNaiveIdempotent() {
    return pipeline.p6RaceNaiveWithIdempotent();
  }

  @PostMapping("/p6/reset")
  public Map<String, Object> p6Reset() {
    pipeline.reset();
    return pipeline.p6Status();
  }

  @PostMapping("/reset")
  public Map<String, Object> resetAll() {
    return pipeline.reset();
  }
}
