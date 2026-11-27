let problem = "p1";
let pollTimer = null;

const els = {
  title: document.getElementById("title"),
  tagline: document.getElementById("tagline"),
  panelP1: document.getElementById("panelP1"),
  panelP2: document.getElementById("panelP2"),
  panelP3: document.getElementById("panelP3"),
  httpMs: document.getElementById("httpMs"),
  asyncPub: document.getElementById("asyncPub"),
  asyncDone: document.getElementById("asyncDone"),
  lagApprox: document.getElementById("lagApprox"),
  pathHint: document.getElementById("pathHint"),
  jobId: document.getElementById("jobId"),
  jobMode: document.getElementById("jobMode"),
  topic: document.getElementById("topic"),
  pausedFlag: document.getElementById("pausedFlag"),
  delayMs: document.getElementById("delayMs"),
  effectList: document.getElementById("effectList"),
  orderList: document.getElementById("orderList"),
  orderCount: document.getElementById("orderCount"),
  outboxPending: document.getElementById("outboxPending"),
  dualLost: document.getElementById("dualLost"),
  outboxPub: document.getElementById("outboxPub"),
  panelP4: document.getElementById("panelP4"),
  panelP5: document.getElementById("panelP5"),
  p4JobId: document.getElementById("p4JobId"),
  p4Effects: document.getElementById("p4Effects"),
  p4Skips: document.getElementById("p4Skips"),
  p4Processed: document.getElementById("p4Processed"),
  p5Poison: document.getElementById("p5Poison"),
  p5Stuck: document.getElementById("p5Stuck"),
  p5DlqCount: document.getElementById("p5DlqCount"),
  p5DlqOn: document.getElementById("p5DlqOn"),
  dlqList: document.getElementById("dlqList"),
  panelP6: document.getElementById("panelP6"),
  p6Sends: document.getElementById("p6Sends"),
  p6Claims: document.getElementById("p6Claims"),
  p6Effects: document.getElementById("p6Effects"),
  p6Paused: document.getElementById("p6Paused"),
};

function bump(el, value) {
  if (!el) return;
  const prev = el.textContent;
  el.textContent = String(value);
  if (prev !== String(value)) {
    el.classList.remove("pulse");
    void el.offsetWidth;
    el.classList.add("pulse");
  }
}

function paintStats(stats) {
  if (!stats) return;
  els.httpMs.innerHTML = `${stats.lastHttpMs ?? "—"}<small>ms</small>`;
  bump(els.asyncPub, stats.asyncPublishes || 0);
  bump(els.asyncDone, stats.asyncCompleted || 0);
  bump(els.lagApprox, stats.lagApprox ?? stats.pendingAsync ?? 0);
  if (stats.consumerDelayMs != null) els.delayMs.textContent = String(stats.consumerDelayMs);
  if (stats.consumerPaused != null) els.pausedFlag.textContent = stats.consumerPaused ? "YES" : "no";
  if (els.orderCount && stats.orderCount != null) bump(els.orderCount, stats.orderCount);
  if (els.outboxPending && stats.unpublishedOutbox != null) {
    bump(els.outboxPending, stats.unpublishedOutbox);
  }
  if (els.dualLost && stats.dualWriteLost != null) bump(els.dualLost, stats.dualWriteLost);
  if (els.outboxPub && stats.outboxPublished != null) bump(els.outboxPub, stats.outboxPublished);
  if (els.p4Effects && stats.sideEffectsForJob != null) bump(els.p4Effects, stats.sideEffectsForJob);
  if (els.p4Skips && stats.idempotentSkipped != null) bump(els.p4Skips, stats.idempotentSkipped);
  if (els.p4Processed && stats.processedCount != null) bump(els.p4Processed, stats.processedCount);
  if (els.p5Poison && stats.poisonSeen != null) bump(els.p5Poison, stats.poisonSeen);
  if (els.p5Stuck && stats.stuckRetries != null) bump(els.p5Stuck, stats.stuckRetries);
  if (els.p5DlqCount && stats.dlqCount != null) bump(els.p5DlqCount, stats.dlqCount);
  if (els.p5DlqOn && stats.dlqEnabled != null) {
    els.p5DlqOn.textContent = stats.dlqEnabled ? "YES" : "no";
  }
  if (els.p6Sends && stats.kafkaSends != null) bump(els.p6Sends, stats.kafkaSends);
  if (els.p6Claims && stats.claimsWon != null) {
    els.p6Claims.textContent = `${stats.claimsWon || 0} / ${stats.claimsSkipped || 0}`;
  }
  if (els.p6Paused && stats.outboxRelayPaused != null) {
    els.p6Paused.textContent = stats.outboxRelayPaused ? "YES" : "no";
  }
}

function paintEffects(effects) {
  if (!effects || effects.length === 0) {
    els.effectList.innerHTML = `<li class="empty">No effects yet</li>`;
    return;
  }
  els.effectList.innerHTML = effects
    .map((e) => {
      const when = new Date(e.completedAtEpochMs).toLocaleTimeString();
      const tag = e.mode === "outbox" ? "outbox" : e.mode;
      return `<li><span class="tag ${tag}">${tag}</span>${e.jobId} · ${e.detail} · work ${e.workMs}ms · ${when}</li>`;
    })
    .join("");
}

function paintOrders(orders) {
  if (!els.orderList) return;
  if (!orders || orders.length === 0) {
    els.orderList.innerHTML = `<li class="empty">No orders yet</li>`;
    return;
  }
  els.orderList.innerHTML = orders
    .map((o) => {
      const hasOutbox = o.outbox_id != null;
      const published = o.published_at != null;
      let badge = "no-outbox";
      let label = "LOST risk";
      if (hasOutbox && published) {
        badge = "async";
        label = "published";
      } else if (hasOutbox) {
        badge = "outbox";
        label = "pending";
      }
      const id = String(o.order_id).slice(0, 8);
      return `<li><span class="tag ${badge}">${label}</span>order ${id}… · ${o.note}</li>`;
    })
    .join("");
}

function paintDlq(dlq) {
  if (!els.dlqList) return;
  if (!dlq || dlq.length === 0) {
    els.dlqList.innerHTML = `<li class="empty">DLQ empty</li>`;
    return;
  }
  els.dlqList.innerHTML = dlq
    .map((d) => {
      const when = new Date(d.atEpochMs).toLocaleTimeString();
      return `<li><span class="tag dlq">dlq</span>${d.jobId} · ${d.detail} · ${when}</li>`;
    })
    .join("");
}

function paintBody(body) {
  paintStats(body.stats || body);
  paintEffects(body.effects);
  if (body.orders) paintOrders(body.orders);
  if (body.dlq) paintDlq(body.dlq);
  if (body.poisonSeen != null) bump(els.p5Poison, body.poisonSeen);
  if (body.stuckRetries != null) bump(els.p5Stuck, body.stuckRetries);
  if (body.dlqCount != null) bump(els.p5DlqCount, body.dlqCount);
  if (body.dlqEnabled != null && els.p5DlqOn) {
    els.p5DlqOn.textContent = body.dlqEnabled ? "YES" : "no";
  }
  if (body.kafkaSends != null) bump(els.p6Sends, body.kafkaSends);
  if (body.claimsWon != null && els.p6Claims) {
    els.p6Claims.textContent = `${body.claimsWon || 0} / ${body.claimsSkipped || 0}`;
  }
  if (body.sideEffectsForJob != null && els.p6Effects) {
    bump(els.p6Effects, body.sideEffectsForJob);
  }
  if (body.outboxRelayPaused != null && els.p6Paused) {
    els.p6Paused.textContent = body.outboxRelayPaused ? "YES" : "no";
  }
  if (body.topic) els.topic.textContent = body.topic;
  if (body.consumerPaused != null) els.pausedFlag.textContent = body.consumerPaused ? "YES" : "no";
  if (body.consumerDelayMs != null) els.delayMs.textContent = String(body.consumerDelayMs);
  if (body.lagApprox != null) bump(els.lagApprox, body.lagApprox);
  if (body.unpublishedOutbox != null) bump(els.outboxPending, body.unpublishedOutbox);
  if (body.orderCount != null) bump(els.orderCount, body.orderCount);
  if (body.dualWriteLost != null) bump(els.dualLost, body.dualWriteLost);
  if (body.outboxPublished != null) bump(els.outboxPub, body.outboxPublished);
  if (body.sideEffectsForJob != null) bump(els.p4Effects, body.sideEffectsForJob);
  if (body.idempotentSkipped != null) bump(els.p4Skips, body.idempotentSkipped);
  if (body.processedCount != null) bump(els.p4Processed, body.processedCount);
  if (body.lastJobId && els.p4JobId) els.p4JobId.textContent = body.lastJobId;

  const id = body.jobId || body.lastJobId || body.orderId || body.outboxId;
  if (id) els.jobId.textContent = id;
  if (body.mode) els.jobMode.textContent = String(body.mode).toUpperCase();
  if (body.lesson) els.pathHint.textContent = body.lesson;
}

function statusPath() {
  if (problem === "p2") return "/p2/status";
  if (problem === "p3") return "/p3/status";
  if (problem === "p4") return "/p4/status";
  if (problem === "p5") return "/p5/status";
  if (problem === "p6") return "/p6/status";
  return "/p1/status";
}

async function status() {
  const res = await fetch(`/api/m03${statusPath()}`);
  paintBody(await res.json());
}

async function call(path, { poll = false } = {}) {
  els.pathHint.textContent = "Running…";
  const res = await fetch(`/api/m03${path}`, { method: "POST" });
  const body = await res.json();
  paintBody(body);
  if (poll) startPoll();
  return body;
}

function startPoll() {
  stopPoll();
  let n = 0;
  pollTimer = setInterval(async () => {
    n += 1;
    await status();
    const lag = Number(els.lagApprox.textContent) || 0;
    const pendingOutbox = Number(els.outboxPending?.textContent || 0);
    if ((lag <= 0 && pendingOutbox <= 0) || n > 40) stopPoll();
  }, 300);
}

function stopPoll() {
  if (pollTimer) {
    clearInterval(pollTimer);
    pollTimer = null;
  }
}

function showProblem(p) {
  problem = p;
  document.querySelectorAll("[data-problem]").forEach((b) => {
    if (!b.disabled) b.classList.toggle("active", b.dataset.problem === p);
  });
  els.panelP1.hidden = p !== "p1";
  els.panelP2.hidden = p !== "p2";
  els.panelP3.hidden = p !== "p3";
  els.panelP4.hidden = p !== "p4";
  els.panelP5.hidden = p !== "p5";
  els.panelP6.hidden = p !== "p6";

  if (p === "p1") {
    els.title.innerHTML = `P1 · <span>Async off the request</span>`;
    els.tagline.textContent =
      "A slow partner shouldn’t hold the HTTP request open. Sync waits; async publishes to Kafka and returns.";
  } else if (p === "p2") {
    els.title.innerHTML = `P2 · <span>Transactional outbox</span>`;
    els.tagline.textContent =
      "Update DB then publish as two steps can lose the event. Outbox = same TX holds the intent until Kafka ack.";
  } else if (p === "p3") {
    els.title.innerHTML = `P3 · <span>Lag & backpressure</span>`;
    els.tagline.textContent =
      "When the consumer is slower (or paused), lag grows. Make it visible — then resume / speed up / scale.";
  } else if (p === "p4") {
    els.title.innerHTML = `P4 · <span>Idempotent consumer</span>`;
    els.tagline.textContent =
      "At-least-once can deliver twice. Dedupe by event id so the partner side effect runs only once.";
  } else if (p === "p5") {
    els.title.innerHTML = `P5 · <span>Poison / DLQ</span>`;
    els.tagline.textContent =
      "A bad payload that throws forever sticks the partition. DLQ parks the poison so good messages keep flowing.";
  } else {
    els.title.innerHTML = `P6 · <span>Multi-node publish race</span>`;
    els.tagline.textContent =
      "Two nodes relay the same outbox row → duplicate Kafka records. Claim with SKIP LOCKED; idempotent consumer is the safety net.";
  }
  status();
}

document.querySelectorAll("[data-problem]").forEach((btn) => {
  btn.addEventListener("click", () => {
    if (!btn.disabled) showProblem(btn.dataset.problem);
  });
});

document.getElementById("runSync").addEventListener("click", () => call("/p1/sync"));
document.getElementById("runAsync").addEventListener("click", () => call("/p1/async", { poll: true }));
document.getElementById("runAsync3").addEventListener("click", async () => {
  await call("/p1/async?note=burst-1");
  await call("/p1/async?note=burst-2");
  await call("/p1/async?note=burst-3", { poll: true });
});

document.getElementById("dualCrash").addEventListener("click", () => call("/p2/dual-write-crash"));
document
  .getElementById("saveOutbox")
  .addEventListener("click", () => call("/p2/outbox", { poll: true }));

document.getElementById("p3Slow").addEventListener("click", () => call("/p3/delay?ms=400"));
document.getElementById("p3Pause").addEventListener("click", () => call("/p3/pause"));
document.getElementById("p3Burst").addEventListener("click", () => call("/p3/burst?n=15", { poll: true }));
document.getElementById("p3Resume").addEventListener("click", () => call("/p3/resume", { poll: true }));
document.getElementById("p3Fast").addEventListener("click", () => call("/p3/delay?ms=50", { poll: true }));

document.getElementById("p4Publish").addEventListener("click", () => call("/p4/publish", { poll: true }));
document
  .getElementById("p4RedeliverNaive")
  .addEventListener("click", () => call("/p4/redeliver?protect=false"));
document
  .getElementById("p4RedeliverProtect")
  .addEventListener("click", () => call("/p4/redeliver?protect=true"));
document
  .getElementById("p4IdemOn")
  .addEventListener("click", () => call("/p4/idempotent?on=true"));
document
  .getElementById("p4IdemOff")
  .addEventListener("click", () => call("/p4/idempotent?on=false"));

document.getElementById("p5RunStuck").addEventListener("click", () => call("/p5/run-stuck"));
document.getElementById("p5RunDlq").addEventListener("click", () => call("/p5/run-dlq"));
document.getElementById("p5DlqOnBtn").addEventListener("click", () => call("/p5/dlq?on=true"));
document.getElementById("p5DlqOffBtn").addEventListener("click", () => call("/p5/dlq?on=false"));
document
  .getElementById("p5PubGood")
  .addEventListener("click", () => call("/p5/publish-good", { poll: true }));
document
  .getElementById("p5PubPoison")
  .addEventListener("click", () => call("/p5/publish-poison", { poll: true }));

document.getElementById("p6Seed").addEventListener("click", () => call("/p6/seed"));
document
  .getElementById("p6RaceNaive")
  .addEventListener("click", () => call("/p6/race-naive", { poll: true }));
document
  .getElementById("p6RaceClaim")
  .addEventListener("click", () => call("/p6/race-claim", { poll: true }));
document
  .getElementById("p6RaceIdem")
  .addEventListener("click", () => call("/p6/race-naive-idempotent", { poll: true }));

document.querySelectorAll("[data-refresh]").forEach((btn) => {
  btn.addEventListener("click", () => status());
});
document.querySelectorAll("[data-reset]").forEach((btn) => {
  btn.addEventListener("click", () => call(`/${btn.dataset.reset}/reset`));
});

const NOTES = {
  p1: {
    title: "P1 notes — async off the HTTP request",
    body: `
      <h3>1) The problem</h3>
      <p>Calling a slow partner inside the HTTP handler makes the user wait. Timeouts and coupling live here.</p>
      <h3>2) Sync vs async</h3>
      <pre class="modal-code">SYNC:  HTTP thread → sleep → return (httpMs ≈ delay)
ASYNC: HTTP → Kafka ack → return; consumer → sleep → Effect</pre>
      <h3>3) Gap</h3>
      <p>Naive publish can lose the job if you crash after return → <strong>P2 outbox</strong>.</p>
    `,
  },
  p2: {
    title: "P2 notes — transactional outbox",
    body: `
      <h3>1) Dual-write problem</h3>
      <p>
        “Save order in Postgres, then publish to Kafka” is <strong>two steps</strong>.
        Crash (or Kafka blip) between them → DB has the order, partner never hears →
        <strong>lost event</strong>.
      </p>
      <p class="modal-aside">
        Analogy: write the order in the ledger, then walk to the mailroom. If you fall down
        the stairs, the ledger is right but the letter never left.
      </p>

      <h3>2) Lab buttons</h3>
      <ol>
        <li><strong>Dual-write + crash</strong> — INSERT order, skip Kafka. Order row exists; no Effect forever.</li>
        <li><strong>Save with outbox</strong> — same TX: order + <code>m03_outbox</code> row. Publisher relays to Kafka; Effect appears.</li>
      </ol>
      <pre class="modal-code">BEGIN
  INSERT m03_orders …
  INSERT m03_outbox …   -- intent to notify
COMMIT
-- later: publisher SELECT unpublished → Kafka → mark published_at</pre>

      <h3>3) Why this is the common source of truth for “will publish”</h3>
      <p>
        Postgres holds both the business fact and the outbox intent in one commit.
        Kafka is the transport. If Redis/Kafka is down, the outbox row waits and retries.
      </p>
    `,
  },
  p6: {
    title: "P6 notes — multi-node outbox publish race",
    body: `
      <h3>1) The problem</h3>
      <p>
        Two app nodes both run the outbox publisher. They both see the same unpublished row,
        both send to Kafka, both mark published → <strong>two Kafka records</strong> with the
        same <code>jobId</code> / <code>outboxId</code> → consumer runs twice (unless idempotent).
      </p>
      <p class="modal-aside">
        Same family as Module 01 HA outbox <code>naive</code> mode. Recap:
        <code>KAFKA-OUTBOX.md</code>.
      </p>

      <h3>2) Lab flow</h3>
      <ol>
        <li><strong>Seed</strong> — one outbox row; auto-relay paused so we control the race.</li>
        <li><strong>Race NAIVE</strong> — nodes A &amp; B both publish → Kafka sends≈2, Effects≈2.</li>
        <li><strong>Reset → Seed → Race CLAIM</strong> —
            <code>SELECT … FOR UPDATE SKIP LOCKED</code> → only one node sends (sends≈1).</li>
        <li><strong>Naive + idempotent net</strong> — still 2 Kafka records, but P4-style claim
            keeps side effects≈1 (safety net, not a substitute for fixing the publisher).</li>
      </ol>

      <h3>3) Strategies</h3>
      <ul>
        <li><strong>Claim / SKIP LOCKED</strong> — one publisher owns the row (this lab’s CLAIM).</li>
        <li><strong>ShedLock / single publisher</strong> — only one node runs the job.</li>
        <li><strong>Idempotent consumer</strong> — P4 safety net if duplicates still appear.</li>
      </ul>
      <p class="modal-aside">
        Lab note: Effects are applied when the fake node “publishes” (inline) so the demo is reliable;
        Kafka still gets the records (sends counter). Same lesson as real multi-node outbox race.
      </p>
    `,
  },
  p5: {
    title: "P5 notes — poison pill & DLQ",
    body: `
      <h3>1) The problem</h3>
      <p>
        One <strong>poison</strong> message (bad JSON, bug, validation fail) throws every time.
        Kafka retries that same offset → the consumer never moves on.
        Good messages <em>behind</em> it wait forever. Lag climbs; the partition looks dead.
      </p>
      <p class="modal-aside">
        Analogy: one rotten ticket at the front of the bakery spike. The kitchen keeps choking on it
        and never reaches the tickets behind.
      </p>

      <h3>2) Lab buttons</h3>
      <ol>
        <li><strong>Run STUCK</strong> — sequence good → poison → good, DLQ off.
            good-1 runs; poison retries; <em>good-2 never runs</em>.</li>
        <li><strong>Run with DLQ</strong> — same sequence, poison parked on
            <code>m03.pipeline.dlq</code>; good-2 still gets an Effect.</li>
        <li><strong>DLQ ON/OFF</strong> — for live Kafka publishes.</li>
        <li><strong>Publish poison (Kafka)</strong> — only safe with DLQ ON (otherwise broker retries stick the lab).</li>
      </ol>

      <h3>3) What a DLQ is</h3>
      <p>
        <strong>Dead Letter Queue</strong> = a side topic (or table) for “we gave up on this message.”
        You alert / inspect / replay later — but the main consumer keeps draining good work.
      </p>
      <pre class="modal-code">if (poison) {
  if (dlqEnabled) publish(DLQ) + continue;
  else throw; // Kafka retries same offset → stuck
}</pre>
    `,
  },
  p4: {
    title: "P4 notes — idempotent consumer",
    body: `
      <h3>1) The problem</h3>
      <p>
        Kafka gives <strong>at-least-once</strong> delivery: after a crash/retry, the same
        message can be processed twice. Without care you email twice, decrement stock twice, etc.
      </p>
      <p class="modal-aside">
        Analogy: the mail carrier knocks again because they weren’t sure you got the letter.
        You should not pay the bill twice — check your “already handled” stamp first.
      </p>

      <h3>2) Lab flow</h3>
      <ol>
        <li><strong>Publish once</strong> — one job via Kafka; wait for 1 Effect.</li>
        <li><strong>Redeliver — naive</strong> — same payload again → <em>2 side effects</em> for that job.</li>
        <li>Reset (or new publish), then <strong>Redeliver — idempotent</strong> → claim in
            <code>m03_processed</code> → second run <em>skipped</em> (yellow tag).</li>
      </ol>
      <pre class="modal-code">INSERT INTO m03_processed(event_id) VALUES (jobId)
  ON CONFLICT DO NOTHING
-- if insert happened → do partner work
-- if conflict → skip (already applied)</pre>

      <h3>3) Same rule on live Kafka consume</h3>
      <p>
        When the Kafka listener gets a message, it reads <code>jobId</code> from the payload.
        If <strong>Kafka idempotent ON</strong> is enabled:
      </p>
      <ol>
        <li>Look at / write <code>m03_processed</code> with that <code>jobId</code>.</li>
        <li>If this <code>jobId</code> is <strong>already stored</strong> (we processed it before) →
            <strong>skip</strong> partner work (no second Effect).</li>
        <li>If it’s new → store it and run partner work once.</li>
      </ol>
      <p class="modal-aside">
        So: same <code>jobId</code> again from Kafka + already in the table = do not process again.
        The Redeliver buttons simulate that second delivery; the ON/OFF toggle applies the same
        check to real Kafka traffic (P1 async / P2 outbox / P3 burst).
      </p>

      <h3>4) Exactly-once <em>effect</em></h3>
      <p>
        We still may <em>receive</em> twice; we make the <strong>side effect</strong> once.
        That’s the usual goal with at-least-once + idempotent handler.
      </p>
    `,
  },
  p3: {
    title: "P3 notes — lag & backpressure",
    body: `
      <h3>1) What lag is</h3>
      <p>
        <strong>Lag</strong> = how far the consumer is behind the producer
        (messages sitting in Kafka not yet fully processed).
        In this lab we approximate: <code>published − completed</code>.
      </p>
      <p class="modal-aside">
        Bakery: tickets pile up on the spike faster than the kitchen finishes cakes.
      </p>

      <h3>2) Lab flow</h3>
      <ol>
        <li>Set delay 400ms (slow kitchen).</li>
        <li>Optional: Pause consumer (kitchen closed).</li>
        <li>Burst 15 (many tickets).</li>
        <li>Watch <strong>Lag ≈</strong> climb.</li>
        <li>Resume / Fast drain — lag falls.</li>
      </ol>

      <h3>3) Strategies for burst lag / backpressure</h3>
      <p>
        <strong>Backpressure</strong> = signal “I’m behind” and react (slow producers,
        help consumers, or shed work) — don’t pretend a climbing pile is fine.
      </p>
      <ul>
        <li><strong>Make lag visible + alert</strong> — dashboards / thresholds (first step always).</li>
        <li><strong>Speed up the consumer</strong> — less work per message, batching, faster deps.</li>
        <li><strong>Scale consumers</strong> — more instances / partitions so more cooks share the spike.</li>
        <li><strong>Slow or pause producers</strong> — rate limit, block publishes when lag &gt; N (true producer backpressure).</li>
        <li><strong>Shed / drop / defer</strong> — reject low-priority work, or park it for later.</li>
        <li><strong>Buffer with a deadline</strong> — Kafka retention; still need a drain plan or you fill the disk.</li>
      </ul>

      <h3>4) What <em>this</em> P3 lab actually uses</h3>
      <p>
        We are <strong>not</strong> auto-scaling or rate-limiting producers yet.
        This lab teaches the <em>feeling</em> of lag and a few <strong>manual drains</strong>:
      </p>
      <ul>
        <li><strong>Visibility</strong> — <code>Lag ≈ published − completed</code> on the meters.</li>
        <li><strong>Pause / resume consumer</strong> — exaggerate backlog (kitchen closed → open).</li>
        <li><strong>Change consumer delay</strong> — Slow (400ms) to create lag; Fast drain (50ms) to catch up (= “speed up consumer”).</li>
        <li><strong>Burst produce</strong> — create the pile on purpose.</li>
      </ul>
      <p class="modal-aside">
        So: observe lag + manually resume / speed the consumer.
        Producer-side backpressure (rate limit when lag is high) is Module 04 territory.
      </p>
    `,
  },
};

const notesModal = document.getElementById("notesModal");
const notesTitle = document.getElementById("notesTitle");
const notesBody = document.getElementById("notesBody");

function openNotes(id) {
  const note = NOTES[id];
  if (!note) return;
  notesTitle.textContent = note.title;
  notesBody.innerHTML = note.body;
  notesModal.hidden = false;
  document.body.style.overflow = "hidden";
}

function closeNotes() {
  notesModal.hidden = true;
  document.body.style.overflow = "";
}

document.querySelectorAll("[data-notes]").forEach((btn) => {
  btn.addEventListener("click", () => openNotes(btn.dataset.notes));
});
notesModal.querySelectorAll("[data-close-modal]").forEach((el) => {
  el.addEventListener("click", closeNotes);
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && !notesModal.hidden) closeNotes();
});

showProblem("p1");
