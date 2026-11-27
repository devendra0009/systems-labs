const titleEl = document.getElementById("title");
const taglineEl = document.getElementById("tagline");
const panelP1 = document.getElementById("panelP1");
const panelP2 = document.getElementById("panelP2");
const panelP3 = document.getElementById("panelP3");
const panelP4 = document.getElementById("panelP4");
const panelP5 = document.getElementById("panelP5");
const panelP6 = document.getElementById("panelP6");
const modeButtons = document.querySelectorAll(".mode[data-problem]");

const p1 = {
  rowCount: document.getElementById("rowCount"),
  indexState: document.getElementById("indexState"),
  queryMs: document.getElementById("queryMs"),
  scanType: document.getElementById("scanType"),
  statusNote: document.getElementById("statusNote"),
  planOutput: document.getElementById("planOutput"),
  buttons: [
    document.getElementById("btnSeed"),
    document.getElementById("btnQuery"),
    document.getElementById("btnAddIndex"),
    document.getElementById("btnDropIndex"),
    document.getElementById("btnReset"),
  ],
};

const p2 = {
  items: document.getElementById("p2Items"),
  sqlCount: document.getElementById("p2SqlCount"),
  elapsedMs: document.getElementById("p2ElapsedMs"),
  mode: document.getElementById("p2Mode"),
  note: document.getElementById("p2Note"),
  fetched: document.getElementById("p2Fetched"),
  trace: document.getElementById("p2Trace"),
  buttons: [
    document.getElementById("p2Seed"),
    document.getElementById("p2RunN1"),
    document.getElementById("p2RunBatch"),
    document.getElementById("p2RunJoin"),
  ],
};

const p3 = {
  poolMax: document.getElementById("p3PoolMax"),
  succeeded: document.getElementById("p3Succeeded"),
  timedOut: document.getElementById("p3TimedOut"),
  fastMs: document.getElementById("p3FastMs"),
  note: document.getElementById("p3Note"),
  mode: document.getElementById("p3Mode"),
  log: document.getElementById("p3Log"),
  buttons: [
    document.getElementById("p3RunBad"),
    document.getElementById("p3RunGood"),
  ],
};

const p4 = {
  mode: document.getElementById("p4Mode"),
  waitMs: document.getElementById("p4WaitMs"),
  txA: document.getElementById("p4TxA"),
  txB: document.getElementById("p4TxB"),
  note: document.getElementById("p4Note"),
  log: document.getElementById("p4Log"),
  buttons: [
    document.getElementById("p4LockWait"),
    document.getElementById("p4LockTimeout"),
    document.getElementById("p4Deadlock"),
    document.getElementById("p4Ordered"),
  ],
};

const p5 = {
  rows: document.getElementById("p5Rows"),
  mode: document.getElementById("p5Mode"),
  ms: document.getElementById("p5Ms"),
  note: document.getElementById("p5Note"),
  plan: document.getElementById("p5Plan"),
  buttons: [
    document.getElementById("p5Seed"),
    document.getElementById("p5Offset"),
    document.getElementById("p5Keyset"),
  ],
};

const p6 = {
  primary: document.getElementById("p6Primary"),
  replica: document.getElementById("p6Replica"),
  source: document.getElementById("p6Source"),
  result: document.getElementById("p6Result"),
  note: document.getElementById("p6Note"),
  buttons: [
    document.getElementById("p6Write"),
    document.getElementById("p6ReadReplica"),
    document.getElementById("p6ReadRyw"),
    document.getElementById("p6ReadPrimary"),
    document.getElementById("p6Refresh"),
  ],
};

function setBusy(list, busy) {
  list.forEach((b) => {
    if (b) b.disabled = busy;
  });
}

function renderP1(data) {
  p1.rowCount.textContent = Number(data.rows || 0).toLocaleString();

  const on = Boolean(data.emailIndex);
  p1.indexState.textContent = on ? "ON" : "OFF";
  p1.indexState.className = "meter-num " + (on ? "good" : "bad");

  if (typeof data.lastQueryMs === "number" && data.lastQueryMs >= 0) {
    p1.queryMs.innerHTML = `${data.lastQueryMs.toFixed(2)}<small>ms</small>`;
  } else {
    p1.queryMs.innerHTML = `—<small>ms</small>`;
  }

  const scan = data.lastScanType || "—";
  p1.scanType.textContent = scan;
  if (scan.includes("Seq Scan")) {
    p1.scanType.className = "meter-num scan bad";
  } else if (scan.includes("Index")) {
    p1.scanType.className = "meter-num scan good";
  } else {
    p1.scanType.className = "meter-num scan";
  }

  if (data.note) p1.statusNote.textContent = data.note;

  p1.planOutput.textContent =
    data.lastPlan && data.lastPlan.length > 0
      ? data.lastPlan
      : 'Click "1) Seed 100k rows" then "2) Run query" to inspect the live query plan.';
}

function renderP2(data) {
  p2.items.textContent = Number(data.items || 0).toLocaleString();

  const count = Number(data.sqlCount || 0);
  p2.sqlCount.textContent = count;
  if (count > 5) {
    p2.sqlCount.className = "meter-num bad";
  } else if (count > 0) {
    p2.sqlCount.className = "meter-num good";
  } else {
    p2.sqlCount.className = "meter-num";
  }

  if (typeof data.elapsedMs === "number" && data.elapsedMs >= 0) {
    p2.elapsedMs.innerHTML = `${data.elapsedMs.toFixed(2)}<small>ms</small>`;
  } else {
    p2.elapsedMs.innerHTML = `—<small>ms</small>`;
  }

  const m = data.mode || "—";
  p2.mode.textContent = m;
  if (m === "N+1") {
    p2.mode.className = "meter-num scan bad";
  } else if (m === "Batch IN" || m === "JOIN") {
    p2.mode.className = "meter-num scan good";
  } else {
    p2.mode.className = "meter-num scan";
  }

  p2.fetched.textContent = `${data.ordersFetched || 0} orders · ${data.itemsFetched || 0} items`;
  if (data.note) p2.note.textContent = data.note;
  p2.trace.textContent =
    data.trace && data.trace.length > 0
      ? data.trace
      : 'Click "1) Seed 50 orders × 3 items" then run 2a, 2b, and 2c to compare.';
}

async function callP1(url, method = "POST") {
  setBusy(p1.buttons, true);
  try {
    const res = await fetch(url, { method });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP1(await res.json());
  } catch (err) {
    p1.statusNote.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(p1.buttons, false);
  }
}

async function callP2(url, method = "POST") {
  setBusy(p2.buttons, true);
  try {
    const res = await fetch(url, { method });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP2(await res.json());
  } catch (err) {
    p2.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(p2.buttons, false);
  }
}

function selectProblem(problem) {
  modeButtons.forEach((b) => b.classList.toggle("active", b.dataset.problem === problem));
  panelP1.hidden = problem !== "p1";
  panelP2.hidden = problem !== "p2";
  panelP3.hidden = problem !== "p3";
  panelP4.hidden = problem !== "p4";
  panelP5.hidden = problem !== "p5";
  panelP6.hidden = problem !== "p6";

  if (problem === "p1") {
    titleEl.innerHTML = `P1 · <span>Missing index &amp; full table scan</span>`;
    taglineEl.innerHTML =
      "Without an index on <code>customer_email</code>, Postgres reads every row in the table. Add a B-tree index and watch <code>EXPLAIN ANALYZE</code> jump straight to the matching rows.";
    callP1("/api/m04/p1/status", "GET");
  } else if (problem === "p2") {
    titleEl.innerHTML = `P2 · <span>N+1 queries vs Batch IN vs JOIN</span>`;
    taglineEl.innerHTML =
      "Fetching 50 orders and then querying each order’s items in a loop sends 51 SQL round-trips. Replace the loop with a Batch <code>IN</code> (2 queries) or a <code>JOIN</code> (1 query).";
    callP2("/api/m04/p2/status", "GET");
  } else if (problem === "p3") {
    titleEl.innerHTML = `P3 · <span>Connection pool exhaustion</span>`;
    taglineEl.innerHTML =
      "A few slow queries holding DB connections open can fill the entire HikariCP pool — causing even instant <code>SELECT 1</code> health checks to time out.";
    callP3("/api/m04/p3/status", "GET");
  } else if (problem === "p4") {
    titleEl.innerHTML = `P4 · <span>Lock waits &amp; deadlocks</span>`;
    taglineEl.innerHTML =
      "Long transactions block other writers; locking rows in opposite order causes deadlocks. Use short TXs, <code>lock_timeout</code>, and consistent lock ordering.";
    callP4("/api/m04/p4/status", "GET");
  } else if (problem === "p5") {
    titleEl.innerHTML = `P5 · <span>Deep OFFSET vs Keyset pagination</span>`;
    taglineEl.innerHTML =
      "<code>OFFSET 80000</code> forces Postgres to walk and discard 80,000 rows on every request. Keyset pagination (<code>WHERE id &gt; 80000</code>) jumps straight there in constant time.";
    callP5("/api/m04/p5/status", "GET");
  } else if (problem === "p6") {
    titleEl.innerHTML = `P6 · <span>Read/write split &amp; replica lag</span>`;
    taglineEl.innerHTML =
      "Offloading reads to a replica protects Primary, but async replication lag causes stale reads right after a write. Read-Your-Own-Writes routes fresh writes to Primary.";
    callP6("/api/m04/p6/status", "GET");
  }
}

function renderP3(data) {
  p3.poolMax.textContent = data.poolMax ?? 4;
  p3.succeeded.textContent = data.succeeded ?? 0;
  p3.succeeded.className = "meter-num " + ((data.succeeded || 0) > 0 ? "good" : "");

  const to = Number(data.timedOut || 0);
  p3.timedOut.textContent = to;
  p3.timedOut.className = "meter-num " + (to > 0 ? "bad" : "good");

  if (typeof data.fastMs === "number" && data.fastMs >= 0) {
    p3.fastMs.innerHTML = `${data.fastMs.toFixed(1)}<small>ms</small>`;
    p3.fastMs.className = "meter-num " + (data.fastMs > 200 ? "bad" : "good");
  } else {
    p3.fastMs.innerHTML = `—<small>ms</small>`;
    p3.fastMs.className = "meter-num";
  }

  p3.mode.textContent = data.mode || "—";
  if (data.note) p3.note.textContent = data.note;
  p3.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : 'Click "1) Run BAD" to see 4 slow queries starve 2 fast SELECT 1 requests, then "2) Run GOOD" to fix it.';
}

function renderP4(data) {
  p4.mode.textContent = data.mode || "—";
  if (typeof data.waitMs === "number" && data.waitMs >= 0) {
    p4.waitMs.innerHTML = `${data.waitMs}<small>ms</small>`;
  } else {
    p4.waitMs.innerHTML = `—<small>ms</small>`;
  }
  const a = data.txA || "—";
  const b = data.txB || "—";
  p4.txA.textContent = a.length > 26 ? a.slice(0, 26) + "…" : a;
  p4.txB.textContent = b.length > 26 ? b.slice(0, 26) + "…" : b;
  p4.txA.className = "meter-num scan " + (a.includes("ABORTED") || a.includes("Failed") ? "bad" : a !== "—" ? "good" : "");
  p4.txB.className = "meter-num scan " + (b.includes("ABORTED") || b.includes("Failed") ? "bad" : b !== "—" ? "good" : "");

  if (data.note) p4.note.textContent = data.note;
  p4.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : "Pick a scenario above to watch TX A and TX B compete for row locks in real Postgres.";
}

async function callP3(url, method = "POST") {
  setBusy(p3.buttons, true);
  try {
    const res = await fetch(url, { method });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP3(await res.json());
  } catch (err) {
    p3.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(p3.buttons, false);
  }
}

async function callP4(url, method = "POST") {
  setBusy(p4.buttons, true);
  try {
    const res = await fetch(url, { method });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP4(await res.json());
  } catch (err) {
    p4.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(p4.buttons, false);
  }
}

modeButtons.forEach((b) => {
  b.addEventListener("click", () => selectProblem(b.dataset.problem));
});

// P1 actions
document.getElementById("btnSeed").addEventListener("click", () => {
  p1.statusNote.textContent = "Seeding 100,000 rows into Postgres…";
  callP1("/api/m04/p1/seed?rows=100000");
});
document.getElementById("btnQuery").addEventListener("click", () => {
  callP1("/api/m04/p1/query?email=vip-buyer@lab.test");
});
document.getElementById("btnAddIndex").addEventListener("click", () => {
  p1.statusNote.textContent = "Building B-tree index on customer_email…";
  callP1("/api/m04/p1/index?enabled=true");
});
document.getElementById("btnDropIndex").addEventListener("click", () => {
  callP1("/api/m04/p1/index?enabled=false");
});
document.getElementById("btnReset").addEventListener("click", () => {
  callP1("/api/m04/p1/reset");
});

// P2 actions
document.getElementById("p2Seed").addEventListener("click", () => {
  callP2("/api/m04/p2/seed?orders=50");
});
document.getElementById("p2RunN1").addEventListener("click", () => {
  callP2("/api/m04/p2/run?mode=nplus1&limit=50");
});
document.getElementById("p2RunBatch").addEventListener("click", () => {
  callP2("/api/m04/p2/run?mode=batch&limit=50");
});
document.getElementById("p2RunJoin").addEventListener("click", () => {
  callP2("/api/m04/p2/run?mode=join&limit=50");
});

// P3 actions
document.getElementById("p3RunBad").addEventListener("click", () => {
  p3.note.textContent = "Running 4 slow queries + 2 fast SELECT 1 against the 4-connection pool (~2.2s)…";
  callP3("/api/m04/p3/run?mode=bad");
});
document.getElementById("p3RunGood").addEventListener("click", () => {
  p3.note.textContent = "Running 4 slow tasks (work outside DB TX) + 2 fast SELECT 1 (~2.2s)…";
  callP3("/api/m04/p3/run?mode=good");
});

// P4 actions
document.getElementById("p4LockWait").addEventListener("click", () => {
  p4.note.textContent = "TX A locking row #1 for 1.8s while TX B waits…";
  callP4("/api/m04/p4/run?mode=lock-wait");
});
document.getElementById("p4LockTimeout").addEventListener("click", () => {
  p4.note.textContent = "TX A locking row #1 while TX B uses lock_timeout = 400ms…";
  callP4("/api/m04/p4/run?mode=lock-timeout");
});
document.getElementById("p4Deadlock").addEventListener("click", () => {
  p4.note.textContent = "TX A (1→2) vs TX B (2→1) — waiting for Postgres deadlock detector…";
  callP4("/api/m04/p4/run?mode=deadlock");
});
document.getElementById("p4Ordered").addEventListener("click", () => {
  p4.note.textContent = "TX A (1→2) and TX B (1→2) — consistent lock order…";
  callP4("/api/m04/p4/run?mode=ordered");
});

function renderP5(data) {
  p5.rows.textContent = Number(data.rows || 0).toLocaleString();
  const m = data.mode || "—";
  p5.mode.textContent = m;
  p5.mode.className = "meter-num scan " + (m.includes("OFFSET") ? "bad" : m.includes("Keyset") ? "good" : "");

  if (typeof data.queryMs === "number" && data.queryMs >= 0) {
    p5.ms.innerHTML = `${data.queryMs.toFixed(2)}<small>ms</small>`;
    p5.ms.className = "meter-num " + (m.includes("OFFSET") ? "bad" : "good");
  } else {
    p5.ms.innerHTML = `—<small>ms</small>`;
    p5.ms.className = "meter-num";
  }

  if (data.note) p5.note.textContent = data.note;
  p5.plan.textContent =
    data.plan && data.plan.length > 0
      ? data.plan
      : "Run 2a (Deep OFFSET) then 2b (Keyset) to compare Buffers and Execution Time.";
}

function renderP6(data) {
  p6.primary.textContent = data.primaryValue ?? "—";
  p6.replica.textContent = data.replicaValue ?? "—";
  p6.replica.className = "meter-num " + (data.inSync ? "good" : "bad");

  p6.source.textContent = data.lastSource || "—";
  if (typeof data.lastValue === "number" && data.lastValue >= 0) {
    p6.result.textContent = data.stale ? `${data.lastValue} (STALE)` : `${data.lastValue} (FRESH)`;
    p6.result.className = "meter-num scan " + (data.stale ? "bad" : "good");
  } else {
    p6.result.textContent = "—";
    p6.result.className = "meter-num scan";
  }

  if (data.note) p6.note.textContent = data.note;
}

async function callP5(url, method = "POST") {
  setBusy(p5.buttons, true);
  try {
    const res = await fetch(url, { method });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP5(await res.json());
  } catch (err) {
    p5.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(p5.buttons, false);
  }
}

async function callP6(url, method = "POST") {
  setBusy(p6.buttons, true);
  try {
    const res = await fetch(url, { method });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP6(await res.json());
  } catch (err) {
    p6.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(p6.buttons, false);
  }
}

// P5 actions
document.getElementById("p5Seed").addEventListener("click", async () => {
  p5.note.textContent = "Seeding 100,000 rows into Postgres…";
  await callP5("/api/m04/p1/seed?rows=100000");
  await callP5("/api/m04/p5/status", "GET");
});
document.getElementById("p5Offset").addEventListener("click", () => {
  callP5("/api/m04/p5/run?mode=offset&offset=80000&limit=20");
});
document.getElementById("p5Keyset").addEventListener("click", () => {
  callP5("/api/m04/p5/run?mode=keyset&offset=80000&limit=20");
});

// P6 actions
document.getElementById("p6Write").addEventListener("click", () => {
  callP6("/api/m04/p6/write");
});
document.getElementById("p6ReadReplica").addEventListener("click", () => {
  callP6("/api/m04/p6/read?strategy=replica");
});
document.getElementById("p6ReadRyw").addEventListener("click", () => {
  callP6("/api/m04/p6/read?strategy=ryw");
});
document.getElementById("p6ReadPrimary").addEventListener("click", () => {
  callP6("/api/m04/p6/read?strategy=primary");
});
document.getElementById("p6Refresh").addEventListener("click", () => {
  callP6("/api/m04/p6/status", "GET");
});

selectProblem("p1");
