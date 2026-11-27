let mode = "db";
let problem = "p1";
let priceBump = 0;

const els = {
  title: document.getElementById("title"),
  tagline: document.getElementById("tagline"),
  panelP1: document.getElementById("panelP1"),
  panelP2: document.getElementById("panelP2"),
  panelP3: document.getElementById("panelP3"),
  panelP4: document.getElementById("panelP4"),
  panelP5: document.getElementById("panelP5"),
  panelP6: document.getElementById("panelP6"),
  dbHits: document.getElementById("dbHits"),
  dbPriceP6: document.getElementById("dbPriceP6"),
  nodeAPriceP6: document.getElementById("nodeAPriceP6"),
  nodeBPriceP6: document.getElementById("nodeBPriceP6"),
  redisPriceP6: document.getElementById("redisPriceP6"),
  staleAP6: document.getElementById("staleAP6"),
  staleBP6: document.getElementById("staleBP6"),
  staleRedisP6: document.getElementById("staleRedisP6"),
  redisGenP6: document.getElementById("redisGenP6"),
  localGenP6: document.getElementById("localGenP6"),
  redisHits: document.getElementById("redisHits"),
  redisMisses: document.getElementById("redisMisses"),
  latency: document.getElementById("latency"),
  barDb: document.getElementById("barDb"),
  barRedis: document.getElementById("barRedis"),
  barMiss: document.getElementById("barMiss"),
  pathHint: document.getElementById("pathHint"),
  pName: document.getElementById("pName"),
  pDesc: document.getElementById("pDesc"),
  pPrice: document.getElementById("pPrice"),
  pSource: document.getElementById("pSource"),
  redisKey: document.getElementById("redisKey"),
  keyPresent: document.getElementById("keyPresent"),
  dbPrice: document.getElementById("dbPrice"),
  cachePrice: document.getElementById("cachePrice"),
  staleFlag: document.getElementById("staleFlag"),
  dbPriceP4: document.getElementById("dbPriceP4"),
  cachePriceP4: document.getElementById("cachePriceP4"),
  staleFlagP4: document.getElementById("staleFlagP4"),
  heldPriceP4: document.getElementById("heldPriceP4"),
  heldGenP4: document.getElementById("heldGenP4"),
  genNowP4: document.getElementById("genNowP4"),
};

function money(cents) {
  if (cents == null) return "—";
  return `$${(cents / 100).toFixed(2)}`;
}

function paintStats(stats) {
  if (!stats) return;
  const db = stats.dbHits || 0;
  const rh = stats.redisHits || 0;
  const rm = stats.redisMisses || 0;
  const max = Math.max(db, rh, rm, 1);
  bump(els.dbHits, db);
  bump(els.redisHits, rh);
  bump(els.redisMisses, rm);
  els.latency.innerHTML = `${stats.lastLatencyMs ?? "—"}<small>ms</small>`;
  els.barDb.style.width = `${(db / max) * 100}%`;
  els.barRedis.style.width = `${(rh / max) * 100}%`;
  els.barMiss.style.width = `${(rm / max) * 100}%`;
  els.redisKey.textContent = stats.redisKey || "—";
  els.keyPresent.textContent = stats.redisKeyPresent ? "yes" : "no";
}

function paintItem(item) {
  if (!item) return;
  els.pName.textContent = item.name;
  els.pDesc.textContent = item.description;
  els.pPrice.textContent = money(item.priceCents);
  els.pSource.textContent = item.source;
  const path =
    item.source === "redis"
      ? "client → app → Redis ✓ (DB skipped)"
      : item.source === "singleflight"
        ? "client → app → joined singleflight load"
        : item.source === "db-then-redis"
          ? "client → app → Redis miss → Postgres → fill Redis"
          : "client → app → Postgres";
  els.pathHint.textContent = `Path: ${path}`;
}

function paintCompare(body, which) {
  paintStats(body.stats);
  const db = body.db;
  const cached = body.cached;
  const dbEl = which === "p4" ? els.dbPriceP4 : els.dbPrice;
  const cacheEl = which === "p4" ? els.cachePriceP4 : els.cachePrice;
  const staleEl = which === "p4" ? els.staleFlagP4 : els.staleFlag;
  dbEl.textContent = db ? money(db.priceCents) : "—";
  cacheEl.textContent = cached ? money(cached.priceCents) : "(empty)";
  staleEl.hidden = !body.stale;
  if (body.lesson) {
    els.pathHint.textContent = body.lesson;
  } else if (body.stale) {
    els.pathHint.textContent = "STALE: Postgres ≠ Redis — cache lied to the reader";
  } else if (!cached) {
    els.pathHint.textContent = "Redis empty — next cache read will miss and refill from DB";
  } else {
    els.pathHint.textContent = "In sync: DB price == Redis price";
  }
}

function bump(el, value) {
  const prev = el.textContent;
  el.textContent = String(value);
  if (prev !== String(value)) {
    el.classList.remove("pulse");
    void el.offsetWidth;
    el.classList.add("pulse");
  }
}

async function readOnce() {
  const res = await fetch(`/api/m02/catalog?mode=${encodeURIComponent(mode)}`);
  const body = await res.json();
  paintStats(body.stats);
  paintItem(body.item);
  return body;
}

async function fireMany(n) {
  for (let i = 0; i < n; i++) await readOnce();
}

async function resetAll() {
  const res = await fetch("/api/m02/reset", { method: "POST" });
  const stats = await res.json();
  paintStats(stats);
  priceBump = 0;
  els.pathHint.textContent = "Reset: counters cleared, Redis key deleted, price back to $49.99";
  els.pSource.textContent = "—";
  els.staleFlag.hidden = true;
  els.dbPrice.textContent = "$49.99";
  els.cachePrice.textContent = "(empty)";
  if (els.staleFlagP4) els.staleFlagP4.hidden = true;
  if (els.dbPriceP4) els.dbPriceP4.textContent = "DB $49.99";
  if (els.cachePriceP4) els.cachePriceP4.textContent = "Redis (empty)";
  if (els.heldPriceP4) els.heldPriceP4.textContent = "(no pending reader)";
  if (els.heldGenP4) els.heldGenP4.textContent = "—";
  if (els.genNowP4) els.genNowP4.textContent = "—";
}

async function compare() {
  const res = await fetch("/api/m02/compare");
  paintCompare(await res.json(), "p2");
}

function paintP4(body) {
  paintStats(body.stats);
  const db = body.db;
  const cached = body.cached;
  els.dbPriceP4.textContent = db ? `DB ${money(db.priceCents)}` : "DB —";
  els.cachePriceP4.textContent = cached ? `Redis ${money(cached.priceCents)}` : "Redis (empty)";
  els.staleFlagP4.hidden = !body.stale;
  els.genNowP4.textContent =
    body.cacheGeneration != null ? String(body.cacheGeneration) : body.genNow != null ? String(body.genNow) : "—";
  if (body.heldPriceCents != null) {
    els.heldPriceP4.textContent = money(body.heldPriceCents);
    els.heldGenP4.textContent = String(body.heldGeneration ?? "—");
  } else if (body.pendingReader === false) {
    els.heldPriceP4.textContent = "(no pending reader)";
    els.heldGenP4.textContent = "—";
  }
  els.pathHint.textContent = body.lesson || `${body.who || "P4"}`;
  els.pSource.textContent = body.who || "—";
}

async function p4Call(path) {
  const res = await fetch(`/api/m02${path}`, { method: "POST" });
  const body = await res.json();
  paintP4(body);
  return body;
}

async function writePrice(invalidate) {
  priceBump += 1;
  const priceCents = 4999 + priceBump * 1000;
  const res = await fetch("/api/m02/catalog", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ priceCents, invalidate }),
  });
  const body = await res.json();
  paintCompare(body);
  els.pathHint.textContent = invalidate
    ? `Wrote ${money(priceCents)} + invalidated Redis`
    : `Wrote ${money(priceCents)} but left Redis alone (stale trap)`;
}

async function stampede(modeName) {
  els.pathHint.textContent = "Running concurrent stampede…";
  const res = await fetch(
    `/api/m02/stampede?n=50&mode=${encodeURIComponent(modeName)}`,
    { method: "POST" }
  );
  const body = await res.json();
  paintStats(body.stats);
  els.pathHint.textContent = `${body.lesson} · wall ${body.wallMs}ms · DB hits=${body.stats.dbHits}`;
}

async function p5Call(path) {
  els.pathHint.textContent = "Running P5…";
  const res = await fetch(`/api/m02${path}`, { method: "POST" });
  const body = await res.json();
  paintStats(body.stats);
  if (body.item) paintItem(body.item);
  const bits = [body.lesson || "P5"];
  if (body.wallMs != null) bits.push(`wall ${body.wallMs}ms`);
  if (body.stats) bits.push(`DB=${body.stats.dbHits} Redis hits=${body.stats.redisHits}`);
  if (body.redisKeyPresentBeforeTraffic != null) {
    bits.push(`warm before traffic=${body.redisKeyPresentBeforeTraffic}`);
  }
  els.pathHint.textContent = bits.join(" · ");
  els.keyPresent.textContent = body.redisKeyPresent || body.stats?.redisKeyPresent ? "yes" : "no";
  return body;
}

function paintP6(body) {
  paintStats(body.stats);
  const priceOf = (item) => (item ? money(item.priceCents) : "(empty)");
  els.dbPriceP6.textContent = body.db ? `DB ${money(body.db.priceCents)}` : "DB —";
  els.nodeAPriceP6.textContent = priceOf(body.nodeA);
  els.nodeBPriceP6.textContent = priceOf(body.nodeB);
  els.redisPriceP6.textContent = priceOf(body.redis);
  els.staleAP6.hidden = !body.staleA;
  els.staleBP6.hidden = !body.staleB;
  els.staleRedisP6.hidden = !body.staleRedis;
  els.localGenP6.textContent =
    body.localGeneration != null ? String(body.localGeneration) : "—";
  els.redisGenP6.textContent =
    body.redisGeneration != null ? String(body.redisGeneration) : "—";
  if (body.item) paintItem(body.item);
  els.pathHint.textContent = body.lesson || body.who || "P6";
  els.pSource.textContent = body.who || "—";
}

async function p6Call(path) {
  const res = await fetch(`/api/m02${path}`, { method: path.startsWith("/p6/status") ? "GET" : "POST" });
  const body = await res.json();
  paintP6(body);
  return body;
}

function showProblem(p) {
  problem = p;
  document.querySelectorAll("[data-problem]").forEach((b) => {
    b.classList.toggle("active", b.dataset.problem === p);
  });
  els.panelP1.hidden = p !== "p1";
  els.panelP2.hidden = p !== "p2";
  els.panelP3.hidden = p !== "p3";
  els.panelP4.hidden = p !== "p4";
  els.panelP5.hidden = p !== "p5";
  els.panelP6.hidden = p !== "p6";
  if (p === "p1") {
    els.title.innerHTML = `P1 · <span>Hot read</span>`;
    els.tagline.textContent =
      "Same popular product, many readers. Without a cache every request walks to Postgres. With cache-aside, the first miss fills Redis.";
  } else if (p === "p2") {
    els.title.innerHTML = `P2 · <span>Stale after write</span>`;
    els.tagline.textContent =
      "Cache invalidation: when you write, also drop (or update) the Redis key so reads see the latest value.";
    mode = "cache";
    compare();
  } else if (p === "p3") {
    els.title.innerHTML = `P3 · <span>Cache stampede</span>`;
    els.tagline.textContent =
      "Empty cache + many concurrent readers = thundering herd on Postgres. Singleflight coalesces them into one DB load.";
  } else if (p === "p4") {
    els.title.innerHTML = `P4 · <span>Stale fill race</span>`;
    els.tagline.textContent =
      "A slow miss can SET an old DB snapshot into Redis after a newer write+invalidate — same idea as a lost update, but the bad write hits the cache.";
  } else if (p === "p5") {
    els.title.innerHTML = `P5 · <span>Cold after restart</span>`;
    els.tagline.textContent =
      "Redis flush or empty cache after deploy → first traffic wave is a miss storm. Warmup pays 1 DB hit at deploy time so users mostly hit Redis.";
  } else {
    els.title.innerHTML = `P6 · <span>Multi-node local cache</span>`;
    els.tagline.textContent =
      "Two app JVMs with their own HashMaps disagree after a write. Shared Redis is one copy both nodes trust.";
    p6Call("/p6/status");
  }
}

document.querySelectorAll("[data-problem]").forEach((btn) => {
  btn.addEventListener("click", () => showProblem(btn.dataset.problem));
});

document.querySelectorAll("[data-mode]").forEach((btn) => {
  btn.addEventListener("click", () => {
    document.querySelectorAll("[data-mode]").forEach((b) => b.classList.remove("active"));
    btn.classList.add("active");
    mode = btn.dataset.mode;
  });
});

document.getElementById("fire1").addEventListener("click", () => readOnce());
document.getElementById("fire20").addEventListener("click", () => fireMany(20));
document.getElementById("reset").addEventListener("click", () => resetAll());
document.getElementById("reset2").addEventListener("click", () => resetAll());
document.getElementById("reset3").addEventListener("click", () => resetAll());
document.getElementById("reset4").addEventListener("click", () => resetAll());
document.getElementById("reset5").addEventListener("click", () => resetAll());
document.getElementById("reset6").addEventListener("click", async () => {
  await resetAll();
  await p6Call("/p6/status");
});
document.getElementById("p6WarmLocal").addEventListener("click", async () => {
  await p6Call("/p6/read?node=a&store=local");
  await p6Call("/p6/read?node=b&store=local");
});
document
  .getElementById("p6WriteLocal")
  .addEventListener("click", () => p6Call("/p6/write?node=a&store=local&priceCents=5999"));
document
  .getElementById("p6ReadBLocal")
  .addEventListener("click", () => p6Call("/p6/read?node=b&store=local"));
document.getElementById("p6WarmRedis").addEventListener("click", async () => {
  await resetAll();
  await p6Call("/p6/read?node=a&store=redis");
  await p6Call("/p6/read?node=b&store=redis");
});
document
  .getElementById("p6WriteRedis")
  .addEventListener("click", () => p6Call("/p6/write?node=a&store=redis&priceCents=6999"));
document.getElementById("p6ReadBothRedis").addEventListener("click", async () => {
  await p6Call("/p6/read?node=a&store=redis");
  await p6Call("/p6/read?node=b&store=redis");
});
document.getElementById("p4ReaderStart").addEventListener("click", () => p4Call("/p4/reader/start"));
document.getElementById("p4Writer").addEventListener("click", () => p4Call("/p4/writer"));
document
  .getElementById("p4FinishNaive")
  .addEventListener("click", () => p4Call("/p4/reader/finish?protect=false"));
document
  .getElementById("p4FinishGuard")
  .addEventListener("click", () => p4Call("/p4/reader/finish?protect=true"));
document
  .getElementById("p5Restart")
  .addEventListener("click", () => p5Call("/p5/simulate-restart"));
document
  .getElementById("p5Warmup")
  .addEventListener("click", () => p5Call("/p5/warmup"));
document
  .getElementById("p5TrafficCold")
  .addEventListener("click", () => p5Call("/p5/traffic?n=50&mode=cache"));
document
  .getElementById("p5TrafficWarm")
  .addEventListener("click", () => p5Call("/p5/traffic?n=50&mode=cache"));
document.getElementById("warm").addEventListener("click", async () => {
  mode = "cache";
  await readOnce();
  await compare();
});
document.getElementById("writeStale").addEventListener("click", () => writePrice(false));
document.getElementById("writeFix").addEventListener("click", () => writePrice(true));
document.getElementById("readStale").addEventListener("click", async () => {
  mode = "cache";
  await readOnce();
  await compare();
});
document.getElementById("compare").addEventListener("click", () => compare());
document.getElementById("stampedeNaive").addEventListener("click", () => stampede("cache"));
document.getElementById("stampedeSf").addEventListener("click", () => stampede("singleflight"));

const NOTES = {
  p1: {
    title: "P1 notes — hot read & cache-aside",
    body: `
      <h3>1) The problem</h3>
      <p>
        One popular product is read over and over. If every request goes to Postgres,
        latency and DB load climb even though the data barely changes.
      </p>
      <p class="modal-aside">
        Analogy: asking the warehouse for the same price tag on every customer visit,
        instead of keeping a copy at the front desk.
      </p>

      <h3>2) Without cache (mode=db)</h3>
      <pre class="modal-code">every read → SELECT from catalog_items (+ fake ~25ms delay)</pre>
      <p>Fire 20 → expect <strong>DB hits ≈ 20</strong>, Redis hits = 0.</p>

      <h3>3) Cache-aside (mode=cache)</h3>
      <ol>
        <li><code>GET</code> Redis key <code>m02:catalog:hot-gadget</code>.</li>
        <li>If present → return it (<strong>Redis hit</strong>), skip DB.</li>
        <li>If missing → <strong>Redis miss</strong> → load Postgres → <code>SET</code> Redis → return.</li>
      </ol>
      <p>
        After Reset: Fire 20 with cache-aside → typically
        <strong>~1 DB hit + ~1 miss + ~19 Redis hits</strong>.
      </p>

      <h3>4) What this lab is / isn’t</h3>
      <ul>
        <li><strong>Is:</strong> prove a warm cache makes hot reads cheap.</li>
        <li><strong>Isn’t:</strong> fixing concurrent miss storms (that’s P3) or stale writes (P2).</li>
      </ul>
    `,
  },
  p2: {
    title: "P2 notes — stale after write & invalidation",
    body: `
      <h3>1) The problem</h3>
      <p>
        Admin updates the price in Postgres. Redis still holds the old JSON.
        Cache-aside readers keep getting the <em>old</em> price until the key dies.
        That’s <strong>stale cache</strong>.
      </p>

      <h3>2) What “invalidate” means</h3>
      <p>
        On write: update DB <em>and</em> delete (or overwrite) the Redis key so the next read
        cannot serve yesterday’s copy.
      </p>
      <pre class="modal-code">UPDATE catalog_items SET price_cents = …
DELETE m02:catalog:hot-gadget     ← invalidate
next read → miss → load fresh DB → SET Redis</pre>

      <h3>3) Lab flow</h3>
      <ol>
        <li><strong>Warm cache</strong> — cache-aside read fills Redis.</li>
        <li><strong>Write — NO invalidate</strong> — DB price changes; Redis untouched → <em>STALE</em> flag.</li>
        <li><strong>Read via cache</strong> — still shows old Redis price.</li>
        <li><strong>Write + invalidate</strong> — DB update + <code>DEL</code> key; next read misses and refills.</li>
      </ol>
      <p class="modal-aside">
        Compare panel: left = Postgres truth, right = Redis copy. Red STALE when prices differ.
      </p>

      <h3>4) Other write strategies (for later)</h3>
      <ul>
        <li><strong>Invalidate (this lab)</strong> — delete key; simple; next reader pays one miss.</li>
        <li><strong>Write-through</strong> — update DB and Redis together with the new value.</li>
        <li><strong>TTL only</strong> — eventually consistent; can stay wrong until expiry (risky for prices).</li>
      </ul>
    `,
  },
  p4: {
    title: "P4 notes — you click reader and writer separately",
    body: `
      <h3>Two different APIs (not one magic endpoint)</h3>
      <ul>
        <li><code>POST /api/m02/p4/reader/start</code> — <strong>Th1 reader only</strong>: SELECT $49.99, hold in memory, do <em>not</em> SET Redis.</li>
        <li><code>POST /api/m02/p4/writer</code> — <strong>Th2 writer only</strong>: UPDATE $59.99, increment generation, invalidate the Redis(like we learnt in p2 to avoid stale after write).</li>
        <li><code>POST /api/m02/p4/reader/finish?protect=…</code> — <strong>Th1 invoked again</strong>: try SET the old stale $49.99.</li>
      </ul>
      <p class="modal-aside">
        You are the scheduler: click 1 → 2 → 3a (bug) or 3b (fix). Same overlap as two real threads, but visible.
      </p>

      <h3>Click order</h3>
      <ol>
        <li>Th1 start reader → left panel shows held $49.99 + generation G.</li>
        <li>Th2 writer → DB becomes $59.99, generation G+1, cache invalidated after write.</li>
        <li>Th1 finish naive → SETs old $49.99 → <strong>STALE</strong>.</li>
        <li>Reset, repeat 1–2, then Th1 finish guard → generation moved → <strong>skip SET</strong>.</li>
      </ol>

      <h3>Same family as DB lost-update</h3>
      <p>
        DB lost-update: late write based on old read hits the <strong>row</strong>.
        P4: late write based on old read hits <strong>Redis</strong>.
        Same idea: <em>don’t let an old snapshot win later</em>.
      </p>

      <h3>Multi-node problem</h3>
      <p>
        This lab’s guard uses an in-JVM <code>AtomicLong cacheGeneration</code>.
        That works when reader and writer share <em>one</em> process.
        With two app nodes: Node A bumps its local counter; Node B never sees it →
        B’s guard can still SET a stale snapshot into Redis. Same family as Module 01 v1.5
        (JVM lock) and P6 (per-JVM HashMap).
      </p>

      <h3>Redis solution (common source of truth for the counter)</h3>
      <p>
        Put the generation in a shared Redis key (e.g. <code>m02:catalog:hot-gadget:gen</code>)
        so every node reads/writes the <strong>same</strong> number. Rough flow:
      </p>
      <pre class="modal-code">1) Miss starts  → GET gen → remember G (with DB snapshot)
2) Writer       → UPDATE DB + INCR gen + DEL cache key
3) Late SET     → GET gen again; if ≠ G → skip SET</pre>
      <p>
        <code>INCR</code> is atomic in Redis, so two nodes don’t invent conflicting generations.
        (P6 already bumps this Redis gen on shared-Redis writes.)
      </p>

      <h3>What if Redis is down?</h3>
      <p>
        Two different “sources of truth” — don’t mix them up:
      </p>
      <ul>
        <li><strong>Postgres</strong> = source of truth for <em>business data</em> (the real price).</li>
        <li><strong>Redis</strong> = source of truth for <em>cache copies + coordination</em> (hot key, generation).</li>
      </ul>
      <p>
        If Redis is down you usually <strong>degrade</strong>: skip the cache and read Postgres
        (slower/heavier, but still correct). You do <em>not</em> invent a second local HashMap
        “truth” on each node — that recreates P6. Other options: Redis replica/HA so one node
        failure isn’t total outage; short circuit-break / shed load if DB can’t take full traffic;
        fail the request if your SLAs say “no cache = don’t guess.”
      </p>
    `,
  },
  p6: {
    title: "P6 notes — multi-node local cache vs shared Redis",
    body: `
      <h3>1) The problem</h3>
      <p>
        Two app servers (Node A and Node B) each keep a <strong>JVM HashMap</strong> of hot products.
        A write hits Node A and clears <em>only A’s</em> map. Node B still has yesterday’s price.
        That’s an <strong>inconsistent multi-node view</strong>.
      </p>
      <p class="modal-aside">
        Analogy: two front desks, each with their own sticky note. Updating one desk’s note
        doesn’t update the other — customers get different answers depending on which desk they ask.
      </p>

      <h3>2) This lab fakes two JVMs in one process</h3>
      <p>
        Real HA would be two processes. Here <code>jvmNodeA</code> and <code>jvmNodeB</code>
        are two HashMaps — same bug, easier to click through.
      </p>
      <ol>
        <li><strong>Warm A + B local</strong> — both maps hold $49.99.</li>
        <li><strong>Write on A (local invalidate)</strong> — DB → $59.99; only A’s map cleared.</li>
        <li><strong>Read B local</strong> — still $49.99 → <em>STALE</em>.</li>
        <li><strong>Warm via Redis</strong> — both nodes use one shared key.</li>
        <li><strong>Write + Redis invalidate</strong> — one <code>DEL</code>; both miss next.</li>
        <li><strong>Read A + B via Redis</strong> — both see the new price.</li>
      </ol>

      <h3>3) Link to P4 generation</h3>
      <p>
        P4’s <code>cacheGeneration</code> is an <code>AtomicLong</code> <em>inside one JVM</em>.
        Node B never sees Node A’s bump → generation guard can fail across nodes.
        P6 also keeps a <strong>Redis generation</strong> key (<code>m02:catalog:hot-gadget:gen</code>)
        so coordination can be shared the same way the data is.
      </p>

      <h3>4) Rule of thumb</h3>
      <ul>
        <li><strong>Cache data</strong> in Redis (or another shared store), not a process-local map — if more than one app instance serves traffic.</li>
        <li><strong>Coordination</strong> (generation, locks, singleflight) that must work across nodes also belongs in Redis (or DB), not JVM fields.</li>
      </ul>
    `,
  },
  p5: {
    title: "P5 notes — cold cache after restart & warmup",
    body: `
      <h3>1) The problem</h3>
      <p>
        Redis restarts, you flush keys, or you deploy a brand-new empty cache.
        The <em>first</em> wave of users all miss → Postgres pays for every hot key at once.
        That’s a <strong>cold-cache miss storm</strong> (cousin of P3, but caused by ops/restart, not TTL expiry).
      </p>
      <p class="modal-aside">
        Analogy: bakery display wiped overnight. Morning rush all yell at the kitchen unless you
        bake the bestsellers <em>before</em> unlocking the door.
      </p>

      <h3>2) Lab APIs (you click them)</h3>
      <ul>
        <li><code>POST /api/m02/p5/simulate-restart</code> — delete the hot key (pretend Redis flush).</li>
        <li><code>POST /api/m02/p5/traffic?n=50</code> — open 50 concurrent readers <em>without</em> clearing first.</li>
        <li><code>POST /api/m02/p5/warmup</code> — load hot-gadget from DB into Redis once (deploy-time cost).</li>
      </ul>

      <h3>3) Two experiments</h3>
      <ol>
        <li><strong>Cold:</strong> Simulate restart → Open traffic cold → expect many DB hits / misses.</li>
        <li><strong>Warm:</strong> Simulate restart → Warmup → Open traffic after warmup → mostly Redis hits, DB ≈ 0 for that wave.</li>
      </ol>
      <p>
        Warmup still costs <strong>1 DB hit</strong> — you just pay it at deploy time, not during the user storm.
      </p>

      <h3>4) Production cousins</h3>
      <ul>
        <li><strong>Warmup script / job</strong> — preload top-N keys after deploy.</li>
        <li><strong>Replica / HA Redis</strong> — restart one node; others still serve.</li>
        <li><strong>Graceful degrade</strong> — shed load / serve stale / queue when DB is drowning.</li>
        <li><strong>Singleflight (P3)</strong> — still helps if a few keys stay cold; doesn’t replace warmup for a full empty cache.</li>
      </ul>
    `,
  },
  p3: {
    title: "P3 notes — stampede & singleflight",
    body: `
      <h3>1) CountDownLatch = the starting gate</h3>
      <p>
        We want ~50 threads to miss Redis <em>at the same moment</em>.
        If they start one-by-one, the first might fill Redis before the others look — no herd.
      </p>
      <ol>
        <li>Latch count = 1 (gate closed).</li>
        <li>Start 50 threads; each <code>gate.await()</code> and blocks.</li>
        <li><code>gate.countDown()</code> → all run <code>read()</code> together.</li>
      </ol>
      <p class="modal-aside">Hold everyone behind a rope, then drop it.</p>

      <h3>2) ConcurrentHashMap = only one kitchen order</h3>
      <pre class="modal-code">inflight.computeIfAbsent(REDIS_KEY, key -&gt; startDbLoadFuture())</pre>
      <ul>
        <li><strong>First</strong> thread installs a Future and loads DB + fills Redis.</li>
        <li><strong>Others</strong> reuse that Future → <code>join()</code> → share the cake.</li>
      </ul>
      <p>
        <code>computeIfAbsent</code> is atomic <strong>for that key</strong>, so two threads can’t both
        start two DB loads. Misses can still be 50; DB hits ≈ 1.
      </p>
      <p class="modal-aside">
        Bakery: one order; 49 wait in that line. This crowd gets the cake from the Future
        (Redis hits often stay 0 in the burst).
      </p>

      <h3>3) How to read the meters</h3>
      <ul>
        <li><strong>Redis misses</strong> — saw empty cache (can be 50 either way).</li>
        <li><strong>DB hits</strong> — stampede ≫ 1; singleflight ≈ 1.</li>
        <li><strong>Redis hits</strong> — successful GET of a filled key (often 0 in this burst).</li>
      </ul>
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

fetch("/api/m02/stats?mode=db")
  .then((r) => r.json())
  .then((s) => paintStats(s))
  .catch(() => {});
