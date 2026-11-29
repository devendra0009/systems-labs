const titleEl = document.getElementById("title");
const taglineEl = document.getElementById("tagline");
const panelP1 = document.getElementById("panelP1");
const panelP2 = document.getElementById("panelP2");
const panelP3 = document.getElementById("panelP3");
const panelP4 = document.getElementById("panelP4");
const panelP5 = document.getElementById("panelP5");
const panelP6 = document.getElementById("panelP6");
const panelP7 = document.getElementById("panelP7");
const panelP8 = document.getElementById("panelP8");
const modeButtons = document.querySelectorAll(".mode[data-problem]");

const p1 = {
  mode: document.getElementById("p1Mode"),
  elapsed: document.getElementById("p1Elapsed"),
  outcome: document.getElementById("p1Outcome"),
  note: document.getElementById("p1Note"),
  log: document.getElementById("p1Log"),
  buttons: [
    document.getElementById("p1NoTimeout"),
    document.getElementById("p1WithTimeout"),
    document.getElementById("p1FloodBad"),
    document.getElementById("p1FloodGood"),
  ],
};

const p2 = {
  succeeded: document.getElementById("p2Succeeded"),
  failed: document.getElementById("p2Failed"),
  attempts: document.getElementById("p2Attempts"),
  elapsed: document.getElementById("p2Elapsed"),
  mode: document.getElementById("p2Mode"),
  note: document.getElementById("p2Note"),
  log: document.getElementById("p2Log"),
  buttons: [
    document.getElementById("p2Naive"),
    document.getElementById("p2Backoff"),
  ],
};

const p3 = {
  state: document.getElementById("p3State"),
  hits: document.getElementById("p3Hits"),
  slow: document.getElementById("p3Slow"),
  fast: document.getElementById("p3Fast"),
  mode: document.getElementById("p3Mode"),
  note: document.getElementById("p3Note"),
  log: document.getElementById("p3Log"),
  buttons: [
    document.getElementById("p3NoBreaker"),
    document.getElementById("p3Breaker"),
  ],
};

const p4 = {
  payments: document.getElementById("p4Payments"),
  rejected: document.getElementById("p4Rejected"),
  catalog: document.getElementById("p4Catalog"),
  catalogMs: document.getElementById("p4CatalogMs"),
  mode: document.getElementById("p4Mode"),
  note: document.getElementById("p4Note"),
  log: document.getElementById("p4Log"),
  buttons: [
    document.getElementById("p4Shared"),
    document.getElementById("p4Bulkhead"),
  ],
};

const p5 = {
  pages: document.getElementById("p5Pages"),
  fail: document.getElementById("p5Fail"),
  checkout: document.getElementById("p5Checkout"),
  recs: document.getElementById("p5Recs"),
  mode: document.getElementById("p5Mode"),
  note: document.getElementById("p5Note"),
  log: document.getElementById("p5Log"),
  buttons: [
    document.getElementById("p5Strict"),
    document.getElementById("p5Fallback"),
  ],
};

const p6 = {
  avg: document.getElementById("p6Avg"),
  worst: document.getElementById("p6Worst"),
  over: document.getElementById("p6Over"),
  backups: document.getElementById("p6Backups"),
  mode: document.getElementById("p6Mode"),
  note: document.getElementById("p6Note"),
  log: document.getElementById("p6Log"),
  buttons: [
    document.getElementById("p6Single"),
    document.getElementById("p6Hedged"),
  ],
};

const p7 = {
  calls: document.getElementById("p7Calls"),
  perClick: document.getElementById("p7PerClick"),
  denied: document.getElementById("p7Denied"),
  mode: document.getElementById("p7Mode"),
  note: document.getElementById("p7Note"),
  log: document.getElementById("p7Log"),
  buttons: [
    document.getElementById("p7Naive"),
    document.getElementById("p7Innermost"),
    document.getElementById("p7Budget"),
  ],
};

const p8 = {
  ok: document.getElementById("p8Ok"),
  timeouts: document.getElementById("p8Timeouts"),
  avg: document.getElementById("p8Avg"),
  wasted: document.getElementById("p8Wasted"),
  mode: document.getElementById("p8Mode"),
  note: document.getElementById("p8Note"),
  log: document.getElementById("p8Log"),
  buttons: [
    document.getElementById("p8NoDeadline"),
    document.getElementById("p8Deadline"),
  ],
};

function setBusy(list, busy) {
  list.forEach((b) => {
    if (b) b.disabled = busy;
  });
}

function renderP1(data) {
  p1.mode.textContent = data.mode || "—";
  if (typeof data.elapsedMs === "number" && data.elapsedMs >= 0) {
    p1.elapsed.innerHTML = `${data.elapsedMs}<small>ms</small>`;
    p1.elapsed.className = "meter-num " + (data.elapsedMs > 1000 ? "bad" : "good");
  } else {
    p1.elapsed.innerHTML = `—<small>ms</small>`;
    p1.elapsed.className = "meter-num";
  }
  const out = data.outcome || "—";
  p1.outcome.textContent = out;
  p1.outcome.className =
    "meter-num scan " +
    (out.includes("STUCK") || out.includes("DEAD")
      ? "bad"
      : out.includes("FAIL FAST") || out.includes("ALIVE")
      ? "good"
      : "");

  if (data.note) p1.note.textContent = data.note;
  p1.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : 'Click "1) Call WITHOUT timeout" then "2) Call WITH 400ms timeout" to compare.';
}

function renderP2(data) {
  p2.succeeded.textContent = data.succeeded ?? 0;
  p2.succeeded.className =
    "meter-num " +
    ((data.succeeded || 0) >= 10 ? "good" : (data.succeeded || 0) > 0 ? "bad" : "");

  p2.failed.textContent = data.failed ?? 0;
  p2.failed.className = "meter-num " + ((data.failed || 0) > 0 ? "bad" : "good");

  p2.attempts.textContent = data.totalAttempts ?? 0;
  if (typeof data.elapsedMs === "number" && data.elapsedMs >= 0) {
    p2.elapsed.innerHTML = `${data.elapsedMs}<small>ms</small>`;
  } else {
    p2.elapsed.innerHTML = `—<small>ms</small>`;
  }

  p2.mode.textContent = data.mode || "—";
  if (data.note) p2.note.textContent = data.note;
  p2.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : "Run Naive vs Backoff + Jitter to watch retry storms vs smooth recovery.";
}

function renderP3(data) {
  const state = data.breakerState || "—";
  p3.state.textContent = state;
  p3.state.className =
    "meter-num scan " +
    (state === "OPEN" ? "bad" : state === "CLOSED" ? "good" : state === "HALF_OPEN" ? "" : "");

  p3.hits.textContent = data.partnerHits ?? 0;
  p3.hits.className = "meter-num " + ((data.partnerHits || 0) >= 10 ? "bad" : "good");

  p3.slow.textContent = data.slowFails ?? 0;
  p3.slow.className = "meter-num " + ((data.slowFails || 0) > 0 ? "bad" : "good");

  p3.fast.textContent = data.fastFails ?? 0;
  p3.fast.className = "meter-num " + ((data.fastFails || 0) > 0 ? "good" : "");

  p3.mode.textContent = data.mode || "—";
  if (data.note) p3.note.textContent = data.note;
  p3.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : 'Click "1) No breaker" then "2) Circuit breaker" to compare.';
}

function renderP4(data) {
  p4.payments.textContent = data.paymentsOk ?? 0;
  p4.rejected.textContent = data.paymentsRejected ?? 0;
  p4.rejected.className = "meter-num " + ((data.paymentsRejected || 0) > 0 ? "bad" : "good");

  const cat = data.catalogOk ?? 0;
  p4.catalog.textContent = `${cat} / 2`;
  p4.catalog.className = "meter-num scan " + (cat === 2 ? "good" : "bad");

  if (typeof data.catalogAvgMs === "number" && data.catalogAvgMs >= 0) {
    p4.catalogMs.innerHTML = `${data.catalogAvgMs}<small>ms</small>`;
    p4.catalogMs.className = "meter-num " + (data.catalogAvgMs > 200 ? "bad" : "good");
  } else {
    p4.catalogMs.innerHTML = `—<small>ms</small>`;
    p4.catalogMs.className = "meter-num";
  }

  p4.mode.textContent = data.mode || "—";
  if (data.note) p4.note.textContent = data.note;
  p4.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : 'Click "1) Shared pool" then "2) Bulkhead" to compare.';
}

function renderP5(data) {
  const ok = data.pagesOk ?? 0;
  const fail = data.pages500 ?? 0;
  p5.pages.textContent = ok;
  p5.pages.className = "meter-num " + (ok === 5 ? "good" : "bad");
  p5.fail.textContent = fail;
  p5.fail.className = "meter-num " + (fail > 0 ? "bad" : "good");
  p5.checkout.textContent = data.checkoutOk ?? 0;
  p5.checkout.className = "meter-num good";
  p5.recs.textContent = data.recsSummary || "—";
  p5.mode.textContent = data.mode || "—";
  if (data.note) p5.note.textContent = data.note;
  p5.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : 'Click "1) Strict" then "2) Fallback" to compare.';
}

function renderP6(data) {
  if (typeof data.avgMs === "number" && data.avgMs >= 0) {
    p6.avg.innerHTML = `${data.avgMs}<small>ms</small>`;
  } else {
    p6.avg.innerHTML = `—<small>ms</small>`;
  }

  if (typeof data.worstMs === "number" && data.worstMs >= 0) {
    p6.worst.innerHTML = `${data.worstMs}<small>ms</small>`;
    p6.worst.className = "meter-num " + (data.worstMs > 500 ? "bad" : "good");
  } else {
    p6.worst.innerHTML = `—<small>ms</small>`;
    p6.worst.className = "meter-num";
  }

  const over = data.over500 ?? 0;
  p6.over.textContent = data.reads ? over : "—";
  p6.over.className = "meter-num " + (over > 0 ? "bad" : "good");

  p6.backups.textContent = data.reads ? data.backupsSent ?? 0 : "—";
  p6.mode.textContent = data.mode || "—";
  if (data.note) p6.note.textContent = data.note;
  p6.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : 'Click "1) Single request" then "2) Hedged" to compare.';
}

function renderP7(data) {
  p7.calls.textContent = data.partnerCalls ?? "—";
  p7.calls.className = "meter-num " + ((data.partnerCalls || 0) > 20 ? "bad" : "good");

  const perClick = typeof data.callsPerClick === "number" && data.callsPerClick >= 0 ? data.callsPerClick : null;
  p7.perClick.textContent = perClick === null ? "—" : perClick.toFixed(1);
  p7.perClick.className = "meter-num " + (perClick === null ? "" : perClick > 2 ? "bad" : "good");

  p7.denied.textContent = data.budgetDenied ?? "—";
  p7.denied.className = "meter-num " + ((data.budgetDenied || 0) > 0 ? "good" : "");

  p7.mode.textContent = data.mode || "—";
  if (data.note) p7.note.textContent = data.note;
  p7.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : 'Click "1) Naive" then "3) Retry budget" to compare.';
}

function renderP8(data) {
  p8.ok.textContent = data.ok ?? "—";
  p8.ok.className = "meter-num " + ((data.ok || 0) >= 2 ? "good" : "bad");

  p8.timeouts.textContent = data.timeouts ?? "—";
  p8.timeouts.className = "meter-num " + ((data.timeouts || 0) > 0 ? "bad" : "good");

  if (typeof data.avgUserMs === "number" && data.avgUserMs >= 0) {
    p8.avg.innerHTML = `${data.avgUserMs}<small>ms</small>`;
  } else {
    p8.avg.innerHTML = `—<small>ms</small>`;
  }

  if (typeof data.wastedMs === "number" && data.wastedMs >= 0) {
    p8.wasted.innerHTML = `${data.wastedMs}<small>ms</small>`;
    p8.wasted.className = "meter-num " + (data.wastedMs > 50 ? "bad" : "good");
  } else {
    p8.wasted.innerHTML = `—<small>ms</small>`;
    p8.wasted.className = "meter-num";
  }

  p8.mode.textContent = data.mode || "—";
  if (data.note) p8.note.textContent = data.note;
  p8.log.textContent =
    data.log && data.log.length > 0
      ? data.log
      : 'Click "1) No deadlines" then "2) Deadline propagation" to compare.';
}

async function callApi(url, method, buttons, renderFn, noteEl) {
  setBusy(buttons, true);
  try {
    const res = await fetch(url, { method });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderFn(await res.json());
  } catch (err) {
    noteEl.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(buttons, false);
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
  panelP7.hidden = problem !== "p7";
  panelP8.hidden = problem !== "p8";

  if (problem === "p1") {
    titleEl.innerHTML = `P1 · <span>Timeouts (fail fast)</span>`;
    taglineEl.innerHTML =
      "Calling a hanging partner without a timeout freezes your server threads. Add a strict timeout so requests fail fast and free resources for other users.";
    callApi("/api/m05/p1/status", "GET", p1.buttons, renderP1, p1.note);
  } else if (problem === "p2") {
    titleEl.innerHTML = `P2 · <span>Retry storm vs Backoff + Jitter</span>`;
    taglineEl.innerHTML =
      "Immediate retries slam a recovering service in synchronized waves. Exponential backoff + random jitter spreads retries out so everyone recovers cleanly.";
    callApi("/api/m05/p2/status", "GET", p2.buttons, renderP2, p2.note);
  } else if (problem === "p3") {
    titleEl.innerHTML = `P3 · <span>Circuit breaker</span>`;
    taglineEl.innerHTML =
      "When a partner is dying, stop calling it for a while. The breaker trips open after repeated failures, fails calls instantly, then tests recovery with one trial call.";
    callApi("/api/m05/p3/status", "GET", p3.buttons, renderP3, p3.note);
  } else if (problem === "p4") {
    titleEl.innerHTML = `P4 · <span>Bulkhead isolation</span>`;
    taglineEl.innerHTML =
      "One slow dependency should not steal every slot in your app. A bulkhead gives each dependency its own lane, like watertight compartments on a ship.";
    callApi("/api/m05/p4/status", "GET", p4.buttons, renderP4, p4.note);
  } else if (problem === "p5") {
    titleEl.innerHTML = `P5 · <span>Graceful degradation (fallback)</span>`;
    taglineEl.innerHTML =
      "When a nice-to-have feature fails, serve a slightly worse answer instead of breaking the whole page. Checkout must keep working.";
    callApi("/api/m05/p5/status", "GET", p5.buttons, renderP5, p5.note);
  } else if (problem === "p6") {
    titleEl.innerHTML = `P6 · <span>Hedged requests (beat tail latency)</span>`;
    taglineEl.innerHTML =
      "Averages hide the slowest 5%. A hedged request sends a backup copy of a read when the first one is late, and takes whichever answers first.";
    callApi("/api/m05/p6/status", "GET", p6.buttons, renderP6, p6.note);
  } else if (problem === "p7") {
    titleEl.innerHTML = `P7 · <span>Retry budget (several layers retrying)</span>`;
    taglineEl.innerHTML =
      "When every layer retries, one click becomes 64 calls to a dead partner. A retry budget caps retries at a fraction of normal traffic.";
    callApi("/api/m05/p7/status", "GET", p7.buttons, renderP7, p7.note);
  } else if (problem === "p8") {
    titleEl.innerHTML = `P8 · <span>Deadline propagation</span>`;
    taglineEl.innerHTML =
      "The user stops waiting after 800 ms. Pass that deadline down the chain so downstream services stop working when the user has already left.";
    callApi("/api/m05/p8/status", "GET", p8.buttons, renderP8, p8.note);
  }
}

modeButtons.forEach((b) => {
  b.addEventListener("click", () => selectProblem(b.dataset.problem));
});

// P1 actions
document.getElementById("p1NoTimeout").addEventListener("click", () => {
  p1.note.textContent = "Calling hanging partner WITHOUT timeout (waiting 2.5s)…";
  callApi("/api/m05/p1/run?mode=no-timeout", "POST", p1.buttons, renderP1, p1.note);
});
document.getElementById("p1WithTimeout").addEventListener("click", () => {
  p1.note.textContent = "Calling hanging partner WITH 400ms timeout…";
  callApi("/api/m05/p1/run?mode=timeout", "POST", p1.buttons, renderP1, p1.note);
});
document.getElementById("p1FloodBad").addEventListener("click", () => {
  p1.note.textContent = "Flooding 4-thread server with 4 hanging /pay calls + 2 fast /health pings…";
  callApi("/api/m05/p1/flood?mode=no-timeout", "POST", p1.buttons, renderP1, p1.note);
});
document.getElementById("p1FloodGood").addEventListener("click", () => {
  p1.note.textContent = "Same flood WITH 400ms timeout — watching /health stay alive…";
  callApi("/api/m05/p1/flood?mode=timeout", "POST", p1.buttons, renderP1, p1.note);
});

// P2 actions
document.getElementById("p2Naive").addEventListener("click", () => {
  p2.note.textContent = "Firing 12 callers with naive immediate retries…";
  callApi("/api/m05/p2/run?mode=naive", "POST", p2.buttons, renderP2, p2.note);
});
document.getElementById("p2Backoff").addEventListener("click", () => {
  p2.note.textContent = "Firing 12 callers with exponential backoff + random jitter…";
  callApi("/api/m05/p2/run?mode=backoff", "POST", p2.buttons, renderP2, p2.note);
});

// P3 actions (each run takes about 3–4 seconds)
document.getElementById("p3NoBreaker").addEventListener("click", () => {
  p3.note.textContent = "Running 10 calls with NO breaker (about 3–4 s)…";
  callApi("/api/m05/p3/run?mode=no-breaker", "POST", p3.buttons, renderP3, p3.note);
});
document.getElementById("p3Breaker").addEventListener("click", () => {
  p3.note.textContent = "Running 10 calls WITH a circuit breaker (about 3–4 s)…";
  callApi("/api/m05/p3/run?mode=breaker", "POST", p3.buttons, renderP3, p3.note);
});

// P4 actions
document.getElementById("p4Shared").addEventListener("click", () => {
  p4.note.textContent = "Payments and catalog share one pool of 4 slots…";
  callApi("/api/m05/p4/run?mode=shared", "POST", p4.buttons, renderP4, p4.note);
});
document.getElementById("p4Bulkhead").addEventListener("click", () => {
  p4.note.textContent = "Payments get 2 slots, catalog gets its own 2 slots…";
  callApi("/api/m05/p4/run?mode=bulkhead", "POST", p4.buttons, renderP4, p4.note);
});

// P5 actions
document.getElementById("p5Strict").addEventListener("click", () => {
  p5.note.textContent = "Page 1 works, then the recs partner dies. Strict mode: no fallback…";
  callApi("/api/m05/p5/run?mode=strict", "POST", p5.buttons, renderP5, p5.note);
});
document.getElementById("p5Fallback").addEventListener("click", () => {
  p5.note.textContent = "Same outage, but with fallback to cache and defaults…";
  callApi("/api/m05/p5/run?mode=fallback", "POST", p5.buttons, renderP5, p5.note);
});

// P6 actions (each run takes about 1 s hedged, about 7 s single)
document.getElementById("p6Single").addEventListener("click", () => {
  p6.note.textContent = "Running 20 reads with a single request each (about 7 s)…";
  callApi("/api/m05/p6/run?mode=single", "POST", p6.buttons, renderP6, p6.note);
});
document.getElementById("p6Hedged").addEventListener("click", () => {
  p6.note.textContent = "Running 20 reads with hedging after 100 ms (about 1 s)…";
  callApi("/api/m05/p6/run?mode=hedged", "POST", p6.buttons, renderP6, p6.note);
});

// P7 actions (each run is quick)
document.getElementById("p7Naive").addEventListener("click", () => {
  p7.note.textContent = "Every layer retries 3 times: 64 calls per click…";
  callApi("/api/m05/p7/run?mode=naive", "POST", p7.buttons, renderP7, p7.note);
});
document.getElementById("p7Innermost").addEventListener("click", () => {
  p7.note.textContent = "Only service B retries: 4 calls per click…";
  callApi("/api/m05/p7/run?mode=innermost", "POST", p7.buttons, renderP7, p7.note);
});
document.getElementById("p7Budget").addEventListener("click", () => {
  p7.note.textContent = "Each layer spends retry credit from a shared budget…";
  callApi("/api/m05/p7/run?mode=budget", "POST", p7.buttons, renderP7, p7.note);
});

// P8 actions (each run takes about 1 second)
document.getElementById("p8NoDeadline").addEventListener("click", () => {
  p8.note.textContent = "No deadlines: B keeps working after the user has left…";
  callApi("/api/m05/p8/run?mode=no-deadline", "POST", p8.buttons, renderP8, p8.note);
});
document.getElementById("p8Deadline").addEventListener("click", () => {
  p8.note.textContent = "Deadline propagated: B stops when the user's 800 ms runs out…";
  callApi("/api/m05/p8/run?mode=deadline", "POST", p8.buttons, renderP8, p8.note);
});

selectProblem("p1");
