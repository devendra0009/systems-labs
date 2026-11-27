const LAB_HEADERS = { "X-Lab-Client": "browser" };

const VERSIONS = [
  { id: "v1", title: "V1 · Naive RMW", blurb: "Intentionally racy read→write" },
  { id: "v15", title: "V1.5 · JVM sync", blurb: "Same SQL + synchronized around TX" },
  { id: "v2", title: "V2 · FOR UPDATE", blurb: "Pessimistic row lock in DB" },
  { id: "v3", title: "V3 · Optimistic ver", blurb: "Version column + retry (max 12)" },
  { id: "v4", title: "V4 · Atomic UPDATE", blurb: "UPDATE … WHERE stock > 0 (one shot)" },
  { id: "v45", title: "V4.5 · Redis simple", blurb: "Plain Redis DECR (+ undo) + DB persist" },
  { id: "v5", title: "V5 · Redis Lua", blurb: "Redis Lua check+DECR + DB persist + reconcile" },
];

const board = document.getElementById("board");
const logEl = document.getElementById("log");
const logFilter = document.getElementById("logFilter");

let viewTab = "all";
let lastActivityId = 0;
const lastReservation = {
  v1: null,
  v15: null,
  v2: null,
  v3: null,
  v4: null,
  v45: null,
  v5: null,
};
const MAX_LOG_LINES = 150;

function uuid() {
  return crypto.randomUUID();
}

function prependLog(line) {
  const stamp = new Date().toLocaleTimeString();
  const next = `[${stamp}] ${line}\n` + logEl.textContent;
  const lines = next.split("\n");
  logEl.textContent = lines.slice(0, MAX_LOG_LINES).join("\n");
}

function noteInstance(res) {
  const id = res.headers.get("X-Lab-Instance");
  if (!id) return;
  const banner = document.getElementById("instanceBanner");
  const el = document.getElementById("instanceId");
  if (banner && el) {
    el.textContent = id;
    banner.hidden = false;
  }
}

function api(version, path, options = {}) {
  const headers = { ...(options.headers || {}), ...LAB_HEADERS };
  return fetch(`/api/lab/${version}${path}`, { ...options, headers }).then((res) => {
    noteInstance(res);
    return res;
  });
}

/** tip(text) → small ℹ with hover definition */
function tip(text) {
  return `<button type="button" class="info-tip" aria-label="${text.replace(/"/g, "&quot;")}" data-tip="${text.replace(/"/g, "&quot;")}">i</button>`;
}

const STAT_TIPS = {
  stock: "Postgres stock left for this lab SKU (source of truth).",
  drift:
    "Invariant check: stock + pending + orders − initial. Should be 0. ≠ 0 means oversell / lost accounting — pay attention!",
  pending: "Reservations held but not confirmed yet (still counting against stock).",
  orders: "Confirmed purchases for this SKU.",
  redis: "Redis counter: how many units Redis still allows to reserve (fast gate).",
  redisDrift:
    "Redis stock − Postgres stock. 0 = aligned. ≠ 0 means gate and DB disagree — reconcile should fix; watch this!",
};

function renderCards(mode) {
  const show = mode === "all" ? VERSIONS : VERSIONS.filter((v) => v.id === mode);
  board.className = mode === "all" ? "board board-all" : "board board-single";
  board.innerHTML = show
    .map(
      (v) => `
    <article class="card" data-version="${v.id}" id="card-${v.id}">
      <h2>${v.title}</h2>
      <p class="blurb">${v.blurb}</p>
      <div class="banner" data-banner hidden>Oversell signal: drift ≠ 0 or stock &lt; 0</div>
      <div class="stats">
        <div><span class="label">Stock ${tip(STAT_TIPS.stock)}</span><span class="num" data-k="stock">—</span></div>
        <div><span class="label">Drift ${tip(STAT_TIPS.drift)}</span><span class="num" data-k="drift">—</span></div>
        <div><span class="label">Pending ${tip(STAT_TIPS.pending)}</span><span class="num" data-k="pending">—</span></div>
        <div><span class="label">Orders ${tip(STAT_TIPS.orders)}</span><span class="num" data-k="orders">—</span></div>
        <div class="redis-only" hidden><span class="label">Redis stock ${tip(STAT_TIPS.redis)}</span><span class="num" data-k="redis">—</span></div>
        <div class="redis-only" hidden><span class="label">Redis−DB ${tip(STAT_TIPS.redisDrift)}</span><span class="num" data-k="redisDrift">—</span></div>
      </div>
      <div class="actions">
        <button type="button" class="action" data-act="reserve">Reserve 1</button>
        <button type="button" class="action" data-act="confirm" disabled>Confirm</button>
        <button type="button" class="action secondary" data-act="reset">Reset 100</button>
      </div>
    </article>`
    )
    .join("");

  board.querySelectorAll(".card").forEach((card) => {
    const version = card.dataset.version;
    card.querySelector('[data-act="reserve"]').addEventListener("click", () => reserve(version));
    card.querySelector('[data-act="confirm"]').addEventListener("click", () => confirm(version));
    card.querySelector('[data-act="reset"]').addEventListener("click", () => reset(version));
  });
}

function paintCard(version, p) {
  const card = document.getElementById(`card-${version}`);
  if (!card) return;
  card.querySelector('[data-k="stock"]').textContent = String(p.stock);
  card.querySelector('[data-k="drift"]').textContent = String(p.invariantDrift);
  card.querySelector('[data-k="pending"]').textContent = String(p.pendingReservations);
  card.querySelector('[data-k="orders"]').textContent = String(p.confirmedOrders);

  const showRedis = p.redisStock != null || version === "v45" || version === "v5";
  card.querySelectorAll(".redis-only").forEach((el) => {
    el.hidden = !showRedis;
  });
  if (showRedis) {
    card.querySelector('[data-k="redis"]').textContent =
      p.redisStock == null ? "—" : String(p.redisStock);
    card.querySelector('[data-k="redisDrift"]').textContent =
      p.redisDbDrift == null ? "—" : String(p.redisDbDrift);
    card.querySelector('[data-k="redisDrift"]').classList.toggle("bad", p.redisDbDrift != null && p.redisDbDrift !== 0);
  }

  const bad = p.stock < 0 || p.invariantDrift !== 0;
  card.querySelector('[data-k="stock"]').classList.toggle("bad", p.stock < 0);
  card.querySelector('[data-k="drift"]').classList.toggle("bad", p.invariantDrift !== 0);
  card.querySelector('[data-k="drift"]').classList.toggle("ok", p.invariantDrift === 0);
  card.querySelector("[data-banner]").hidden = !bad;

  const confirmBtn = card.querySelector('[data-act="confirm"]');
  if (confirmBtn) confirmBtn.disabled = !lastReservation[version];
}

async function refreshProducts() {
  const ids =
    viewTab === "all" ? ["v1", "v15", "v2", "v3", "v4", "v45", "v5"] : [viewTab];
  await Promise.all(
    ids.map(async (version) => {
      const res = await api(version, "/product");
      if (!res.ok) return;
      paintCard(version, await res.json());
    })
  );
}

async function refreshActivity() {
  const filter = logFilter.value;
  const q = new URLSearchParams({
    afterId: String(lastActivityId),
    limit: "100",
  });
  if (filter) q.set("version", filter);
  const res = await fetch(`/api/v1/activity?${q}`);
  noteInstance(res);
  if (!res.ok) return;
  const data = await res.json();
  const events = data.events || [];
  if (!events.length) return;

  const chronological = events.slice().reverse();
  const maxId = Math.max(...events.map((e) => e.id));

  if (chronological.length > 20) {
    const byVer = {};
    for (const e of chronological) {
      byVer[e.labVersion] = (byVer[e.labVersion] || 0) + 1;
    }
    const summary = Object.entries(byVer)
      .map(([k, n]) => `${k}:${n}`)
      .join(", ");
    prependLog(`⚡ burst +${chronological.length} (${summary})`);
    for (const e of chronological.slice(-4)) {
      prependLog(formatEvent(e));
    }
  } else {
    for (const e of chronological) {
      prependLog(formatEvent(e));
    }
  }
  lastActivityId = Math.max(lastActivityId, maxId);
}

function formatEvent(e) {
  const node = e.instanceId ? `|${e.instanceId}` : "";
  return `[${e.client}|${e.labVersion}${node}] ${e.kind}: ${e.message}`;
}

async function reserve(version) {
  const key = uuid();
  const res = await api(version, "/reservations", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": key,
    },
  });
//  console.log("app "+res);
  if (res.ok) {
    const body = await res.json();
    lastReservation[version] = body.reservationId;
  } else {
    lastReservation[version] = null;
  }
  await tick();
}

async function confirm(version) {
  const id = lastReservation[version];
  if (!id) return;
  await api(version, `/reservations/${id}/confirm`, { method: "POST" });
  lastReservation[version] = null;
  await tick();
}

async function reset(version) {
  await api(version, "/product/reset", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ stock: 100 }),
  });
  lastReservation[version] = null;
  await tick();
}

async function tick() {
  await Promise.all([refreshProducts(), refreshActivity()]);
}

document.querySelectorAll(".tab").forEach((btn) => {
  btn.addEventListener("click", () => {
    document.querySelectorAll(".tab").forEach((b) => b.classList.remove("active"));
    btn.classList.add("active");
    viewTab = btn.dataset.tab;
    renderCards(viewTab);
    refreshProducts();
  });
});

logFilter.addEventListener("change", () => {
  // keep afterId; just filter new events. Reset id to re-show recent? keep simple.
});

renderCards("all");
logEl.textContent = "Waiting for activity (all versions)…\n";
tick();
setInterval(tick, 1000);
