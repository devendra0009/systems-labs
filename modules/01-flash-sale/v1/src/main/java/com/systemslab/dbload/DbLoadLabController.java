package com.systemslab.dbload;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/m04")
public class DbLoadLabController {

  private final DbLoadLabService dbLoad;

  public DbLoadLabController(DbLoadLabService dbLoad) {
    this.dbLoad = dbLoad;
  }

  @GetMapping("/p1/status")
  public Map<String, Object> p1Status() {
    return dbLoad.snapshot();
  }

  @PostMapping("/p1/seed")
  public Map<String, Object> p1Seed(@RequestParam(defaultValue = "100000") int rows) {
    return dbLoad.seed(rows);
  }

  @PostMapping("/p1/query")
  public Map<String, Object> p1Query(
      @RequestParam(defaultValue = "vip-buyer@lab.test") String email) {
    return dbLoad.runQuery(email);
  }

  @PostMapping("/p1/index")
  public Map<String, Object> p1Index(@RequestParam boolean enabled) {
    return dbLoad.setEmailIndex(enabled);
  }

  @PostMapping("/p1/reset")
  public Map<String, Object> p1Reset() {
    return dbLoad.reset();
  }

  // ─── P2: N+1 queries vs Batch IN vs JOIN ─────────────────────────────────

  @GetMapping("/p2/status")
  public Map<String, Object> p2Status() {
    return dbLoad.p2Snapshot();
  }

  @PostMapping("/p2/seed")
  public Map<String, Object> p2Seed(@RequestParam(defaultValue = "50") int orders) {
    return dbLoad.p2Seed(orders);
  }

  @PostMapping("/p2/run")
  public Map<String, Object> p2Run(
      @RequestParam(defaultValue = "nplus1") String mode,
      @RequestParam(defaultValue = "50") int limit) {
    return dbLoad.p2Run(mode, limit);
  }

  // ─── P3: Connection pool exhaustion ──────────────────────────────────────

  @GetMapping("/p3/status")
  public Map<String, Object> p3Status() {
    return dbLoad.p3Snapshot();
  }

  @PostMapping("/p3/run")
  public Map<String, Object> p3Run(@RequestParam(defaultValue = "bad") String mode) {
    return dbLoad.p3Run(mode);
  }

  // ─── P4: Lock waits & deadlocks ──────────────────────────────────────────

  @GetMapping("/p4/status")
  public Map<String, Object> p4Status() {
    return dbLoad.p4Snapshot();
  }

  @PostMapping("/p4/run")
  public Map<String, Object> p4Run(@RequestParam(defaultValue = "lock-wait") String mode) {
    return dbLoad.p4Run(mode);
  }

  // ─── P5: Deep OFFSET vs Keyset pagination ────────────────────────────────

  @GetMapping("/p5/status")
  public Map<String, Object> p5Status() {
    return dbLoad.p5Snapshot();
  }

  @PostMapping("/p5/run")
  public Map<String, Object> p5Run(
      @RequestParam(defaultValue = "offset") String mode,
      @RequestParam(defaultValue = "80000") int offset,
      @RequestParam(defaultValue = "20") int limit) {
    return dbLoad.p5Run(mode, offset, limit);
  }

  // ─── P6: Read/write split & replica lag ──────────────────────────────────

  @GetMapping("/p6/status")
  public Map<String, Object> p6Status() {
    return dbLoad.p6Snapshot();
  }

  @PostMapping("/p6/write")
  public Map<String, Object> p6Write() {
    return dbLoad.p6Write();
  }

  @PostMapping("/p6/read")
  public Map<String, Object> p6Read(@RequestParam(defaultValue = "replica") String strategy) {
    return dbLoad.p6Read(strategy);
  }
}
