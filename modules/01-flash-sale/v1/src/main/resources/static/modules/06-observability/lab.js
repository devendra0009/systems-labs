const titleEl = document.getElementById("title");
const taglineEl = document.getElementById("tagline");
const panelP1 = document.getElementById("panelP1");
const panelP2 = document.getElementById("panelP2");
const panelP3 = document.getElementById("panelP3");
const panelP4 = document.getElementById("panelP4");
const panelP5 = document.getElementById("panelP5");
const panelP6 = document.getElementById("panelP6");
const modeButtons = document.querySelectorAll(".mode[data-problem]");
const actionButtons = document.querySelectorAll("[data-action]");

const el = (id) => document.getElementById(id);

const p1 = {
  requests: el("p1Requests"),
  errors: el("p1Errors"),
  errorPct: el("p1ErrorPct"),
  endpoints: el("p1Endpoints"),
  rows: el("p1Rows"),
  note: el("p1Note"),
};

const p2 = {
  avg: el("p2Avg"),
  p95: el("p2P95"),
  p99: el("p2P99"),
  max: el("p2Max"),
  rows: el("p2Rows"),
  hist: el("p2Hist"),
  note: el("p2Note"),
};

const p3 = {
  orders: el("p3Orders"),
  failed: el("p3Failed"),
  failedPct: el("p3FailedPct"),
  lines: el("p3Lines"),
  note: el("p3Note"),
  plain: el("p3Plain"),
  json: el("p3Json"),
  ids: el("p3Ids"),
  detail: el("p3Detail"),
};

const p4 = {
  total: el("p4Total"),
  bottleneck: el("p4Bottleneck"),
  spans: el("p4Spans"),
  trace: el("p4Trace"),
  note: el("p4Note"),
  waterfall: el("p4Waterfall"),
  headers: el("p4Headers"),
};

const p5 = {
  status: el("p5Status"),
  util: el("p5Util"),
  sat: el("p5Sat"),
  err: el("p5Err"),
  note: el("p5Note"),
  rows: el("p5Rows"),
};

const p6 = {
  err: el("p6Err"),
  burn: el("p6Burn"),
  days: el("p6Days"),
  action: el("p6Action"),
  note: el("p6Note"),
};

let lastData = null;

function fmt(n) {
  return Number(n || 0).toLocaleString();
}

function renderP1(data) {
  const rows = data.endpoints || [];
  p1.requests.textContent = fmt(data.totalRequests);
  p1.errors.textContent = fmt(data.totalErrors);
  p1.errorPct.textContent = `${data.overallErrorPct ?? 0}%`;
  p1.errorPct.className = "meter-num " + ((data.overallErrorPct || 0) > 1 ? "bad" : "good");
  p1.endpoints.textContent = rows.length;
  p1.note.textContent = data.note || "";

  if (rows.length === 0) {
    p1.rows.innerHTML = `<tr><td colspan="5" class="empty">No traffic yet.</td></tr>`;
    return;
  }
  p1.rows.innerHTML = rows
    .map(
      (r) => `
    <tr>
      <td><code>${r.endpoint}</code></td>
      <td>${fmt(r.requests)}</td>
      <td>${fmt(r.errors)}</td>
      <td class="${r.errorPct > 1 ? "bad" : "good"}">${r.errorPct}%</td>
      <td>${r.avgMs} ms</td>
    </tr>`
    )
    .join("");
}

function renderP2(data) {
  const rows = data.endpoints || [];
  const checkout = rows.find((r) => r.endpoint === "/checkout");

  if (checkout) {
    p2.avg.innerHTML = `${checkout.avgMs}<small>ms</small>`;
    p2.p95.innerHTML = `${checkout.p95Ms}<small>ms</small>`;
    p2.p99.innerHTML = `${checkout.p99Ms}<small>ms</small>`;
    p2.p99.className = "meter-num " + (checkout.p99Ms > 500 ? "bad" : "good");
    p2.max.innerHTML = `${checkout.maxMs}<small>ms</small>`;

    if (checkout.avgMs > 0) {
      const ratio = (checkout.p99Ms / checkout.avgMs).toFixed(0);
      p2.note.textContent =
        `Checkout average is ${checkout.avgMs} ms, but the p99 is ${checkout.p99Ms} ms — ` +
        `the slowest 1% wait about ${ratio}× longer than the average. The average hides them.`;
    } else {
      p2.note.textContent = data.note || "";
    }
  } else {
    p2.avg.innerHTML = `—<small>ms</small>`;
    p2.p95.innerHTML = `—<small>ms</small>`;
    p2.p99.innerHTML = `—<small>ms</small>`;
    p2.max.innerHTML = `—<small>ms</small>`;
    p2.note.textContent = data.note || "";
  }

  if (rows.length === 0) {
    p2.rows.innerHTML = `<tr><td colspan="6" class="empty">No traffic yet.</td></tr>`;
    p2.hist.innerHTML = "";
    return;
  }

  p2.rows.innerHTML = rows
    .map(
      (r) => `
    <tr>
      <td><code>${r.endpoint}</code></td>
      <td>${r.avgMs} ms</td>
      <td>${r.p50Ms} ms</td>
      <td>${r.p95Ms} ms</td>
      <td class="${r.p99Ms > 500 ? "bad" : "good"}">${r.p99Ms} ms</td>
      <td>${r.maxMs} ms</td>
    </tr>`
    )
    .join("");

  const labels = data.bucketLabels || [];
  p2.hist.innerHTML = rows
    .map((r) => {
      const total = r.requests || 1;
      const lines = labels
        .map((label, i) => {
          const count = (r.buckets && r.buckets[i]) || 0;
          const pct = ((count * 100) / total).toFixed(1);
          return `
          <div class="hist-line">
            <span>${label} ms</span>
            <div class="hist-bar"><i style="width:${pct}%"></i></div>
            <span>${fmt(count)} (${pct}%)</span>
          </div>`;
        })
        .join("");
      return `<div><p class="hist-name"><code>${r.endpoint}</code></p>${lines}</div>`;
    })
    .join("");
}

function render(data) {
  lastData = data;
  renderP1(data);
  renderP2(data);
}

// ---------- P3: structured logs ----------

function renderP3(d) {
  const orders = d.orders || 0;
  const failed = d.failedCount || 0;
  p3.orders.textContent = fmt(orders);
  p3.failed.textContent = fmt(failed);
  p3.failed.className = "meter-num " + (failed > 0 ? "bad" : "good");
  p3.failedPct.textContent = orders ? `${((failed * 100) / orders).toFixed(0)}%` : "—";
  p3.lines.textContent = fmt((d.json || []).length);
  p3.note.textContent = d.note || "";

  const plain = d.plain || [];
  const json = d.json || [];
  p3.plain.textContent = plain.length ? plain.join("\n") : "No logs yet. Click “1) Send 20 orders in parallel”.";
  p3.json.textContent = json.length ? json.join("\n") : "No logs yet.";

  const ids = d.failedIds || [];
  p3.ids.innerHTML = ids.length
    ? ids.map((id) => `<button type="button" class="chip" data-req="${id}">${id}</button>`).join("")
    : `<span class="muted">No failed orders in the last run. Run again, the failure rate is about 15%.</span>`;
  p3.ids.querySelectorAll("[data-req]").forEach((b) =>
    b.addEventListener("click", () => showRequest(b.dataset.req))
  );
}

async function showRequest(requestId) {
  try {
    const res = await fetch(`/api/m06/p3/request?requestId=${encodeURIComponent(requestId)}`);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const d = await res.json();
    p3.detail.textContent =
      `Only the lines with requestId "${requestId}" (${d.lines.length} lines):\n` + d.lines.join("\n");
  } catch (err) {
    p3.detail.textContent = `Error: ${err.message}`;
  }
}

// ---------- P4: tracing ----------

function renderP4(t) {
  const spans = t.spans || [];
  if (spans.length === 0) {
    p4.total.innerHTML = `—<small>ms</small>`;
    p4.bottleneck.textContent = "—";
    p4.spans.textContent = "0";
    p4.trace.textContent = "—";
    p4.note.textContent = t.note || "";
    p4.waterfall.innerHTML = `<p class="muted">Click a scenario to create a trace.</p>`;
    p4.headers.innerHTML = "";
    return;
  }

  const total = t.totalMs || 1;
  p4.total.innerHTML = `${t.totalMs}<small>ms</small>`;
  p4.total.className = "meter-num " + (t.totalMs > 500 ? "bad" : "good");
  p4.bottleneck.textContent = t.bottleneck || "—";
  p4.spans.textContent = spans.length;
  p4.trace.textContent = `${(t.traceId || "").slice(0, 12)}…`;
  p4.note.textContent = t.note || "";

  p4.waterfall.innerHTML = spans
    .map((s) => {
      const isHot = `${s.service} · ${s.name}` === t.bottleneck;
      const left = ((s.startMs * 100) / total).toFixed(2);
      const width = Math.max((s.durMs * 100) / total, 0.6).toFixed(2);
      return `
      <div class="wf-row">
        <div class="wf-name" style="padding-left:${s.depth * 18}px">
          <span class="svc">${s.service}</span> ${s.name}
        </div>
        <div class="wf-track">
          <div class="wf-bar ${isHot ? "hot" : ""}" style="left:${left}%;width:${width}%"></div>
        </div>
        <div class="wf-dur ${isHot ? "bad" : ""}">${s.durMs} ms</div>
      </div>`;
    })
    .join("");

  const hops = spans.filter((s) => s.header && s.header !== "—");
  p4.headers.innerHTML = hops.length
    ? hops
        .map(
          (s) =>
            `<li><code>${s.service}</code> receives <code>traceparent: ${s.header}</code> → creates a child span under <code>${s.parentId.slice(0, 8)}…</code></li>`
        )
        .join("")
    : `<li class="muted">No headers in this trace.</li>`;
}

// ---------- P5: USE metrics ----------

function renderP5(d) {
  p5.status.textContent = d.status || "—";
  p5.status.className = "meter-num " + (d.totalErrors > 0 ? "bad" : d.totalSaturation > 0 ? "bad" : "good");
  p5.util.innerHTML = `${d.maxUtilPct ?? 0}<small>%</small>`;
  p5.util.className = "meter-num " + ((d.maxUtilPct || 0) >= 85 ? "bad" : "good");
  p5.sat.textContent = fmt(d.totalSaturation);
  p5.sat.className = "meter-num " + ((d.totalSaturation || 0) > 0 ? "bad" : "good");
  p5.err.textContent = fmt(d.totalErrors);
  p5.err.className = "meter-num " + ((d.totalErrors || 0) > 0 ? "bad" : "good");
  p5.note.textContent = d.note || "";

  const rows = d.resources || [];
  p5.rows.innerHTML = rows
    .map(
      (r) => `
    <tr>
      <td><code>${r.name}</code></td>
      <td class="${r.utilizationPct >= 85 ? "bad" : "good"}">${r.active} / ${r.capacity} (${r.utilizationPct}%)</td>
      <td class="${r.saturation > 0 ? "bad" : "good"}">${fmt(r.saturation)}</td>
      <td class="${r.errors > 0 ? "bad" : "good"}">${fmt(r.errors)}</td>
      <td>${r.detail}</td>
    </tr>`
    )
    .join("");
}

// ---------- P6: SLO burn rate ----------

function renderP6(d) {
  p6.err.innerHTML = `${d.currentErrorPct ?? 0}<small>%</small>`;
  p6.err.className = "meter-num " + ((d.currentErrorPct || 0) > 0.1 ? "bad" : "good");
  p6.burn.innerHTML = `${d.burnRate ?? 0}<small>×</small>`;
  p6.burn.className = "meter-num " + ((d.burnRate || 0) >= 3 ? "bad" : "good");
  p6.days.innerHTML = `${d.daysToExhaust ?? "—"}<small>days</small>`;
  p6.days.className = "meter-num " + ((d.daysToExhaust || 99) < 15 ? "bad" : "good");
  p6.action.textContent = d.alertAction || "—";
  p6.action.className = "meter-num " + (d.alertLevel === "page" || d.alertLevel === "warn" ? "bad" : "good");
  p6.note.textContent = d.note || "";
}

// ---------- shared plumbing ----------

function setBusy(busy) {
  actionButtons.forEach((b) => {
    b.disabled = busy;
  });
}

async function call(url, method = "POST") {
  setBusy(true);
  try {
    const res = await fetch(url, { method });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    render(await res.json());
  } catch (err) {
    p1.note.textContent = `Error: ${err.message}`;
    p2.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(false);
  }
}

async function callP3(url) {
  setBusy(true);
  try {
    const res = await fetch(url, { method: url.includes("burst") ? "POST" : "GET" });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP3(await res.json());
  } catch (err) {
    p3.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(false);
  }
}

async function callP4(url) {
  setBusy(true);
  try {
    const res = await fetch(url, { method: url.includes("checkout") ? "POST" : "GET" });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP4(await res.json());
  } catch (err) {
    p4.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(false);
  }
}

async function callP5(url) {
  setBusy(true);
  try {
    const res = await fetch(url, { method: url.includes("simulate") ? "POST" : "GET" });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP5(await res.json());
  } catch (err) {
    p5.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(false);
  }
}

async function callP6(url) {
  setBusy(true);
  try {
    const res = await fetch(url, { method: url.includes("simulate") ? "POST" : "GET" });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    renderP6(await res.json());
  } catch (err) {
    p6.note.textContent = `Error: ${err.message}`;
  } finally {
    setBusy(false);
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
    titleEl.innerHTML = `P1 · <span>RED metrics per endpoint</span>`;
    taglineEl.innerHTML =
      "You cannot fix what you cannot see. For every endpoint, count the requests (Rate), count the failures (Errors), and time each one (Duration).";
  } else if (problem === "p2") {
    titleEl.innerHTML = `P2 · <span>Percentiles &amp; histograms</span>`;
    taglineEl.innerHTML =
      "Averages hide the slow tail. Percentiles (p95, p99) and histograms show the unlucky users that the average hides.";
  } else if (problem === "p3") {
    titleEl.innerHTML = `P3 · <span>Structured logs with a request ID</span>`;
    taglineEl.innerHTML =
      "Many orders run at once and their log lines get mixed up. A request ID on every line lets you pull out exactly one order's story.";
  } else if (problem === "p4") {
    titleEl.innerHTML = `P4 · <span>Distributed tracing</span>`;
    taglineEl.innerHTML =
      "One checkout passes through several services. A trace shows every step as a bar on a timeline, so the slow step stands out.";
  } else if (problem === "p5") {
    titleEl.innerHTML = `P5 · <span>USE metrics for resources</span>`;
    taglineEl.innerHTML =
      "Watch Utilization, Saturation (waiting line), and Errors on pools and queues — saturation warns you BEFORE errors start.";
  } else if (problem === "p6") {
    titleEl.innerHTML = `P6 · <span>SLOs, error budget &amp; burn-rate alerts</span>`;
    taglineEl.innerHTML =
      "Stop waking up on-call for tiny blips. Alert when you are burning through your monthly error budget too fast.";
  }

  if (problem === "p1" || problem === "p2") {
    if (lastData) render(lastData);
  }
}

modeButtons.forEach((b) => {
  b.addEventListener("click", () => selectProblem(b.dataset.problem));
});

actionButtons.forEach((b) => {
  b.addEventListener("click", () => {
    const action = b.dataset.action;
    if (action === "traffic") {
      call(`/api/m06/traffic?count=${b.dataset.count}`);
    } else if (action === "reset") {
      call("/api/m06/reset");
    } else if (action === "p3burst") {
      callP3(`/api/m06/p3/burst?count=${b.dataset.count}`);
    } else if (action === "p4checkout") {
      callP4(`/api/m06/p4/checkout?scenario=${b.dataset.scenario}`);
    } else if (action === "p5sim") {
      callP5(`/api/m06/p5/simulate?scenario=${b.dataset.scenario}`);
    } else if (action === "p6sim") {
      callP6(`/api/m06/p6/simulate?scenario=${b.dataset.scenario}`);
    }
  });
});

// Load the current state of the labs first, then open P1.
call("/api/m06/status", "GET").then(() => selectProblem("p1"));
callP3("/api/m06/p3/status");
callP4("/api/m06/p4/status");
callP5("/api/m06/p5/status");
callP6("/api/m06/p6/status");
