// Live ETA (docs/design/map-hosting.md §7f): when will each queued / building cell be ready?
// A small simulation of the pump: the running executions' remaining work, then the queue in pump order on the free
// build slots. Times come from measured builds (table builds, rolling average) instead of fixed guesses.
import { parseCellId } from "./cells.js";
import { shortName } from "./gcp.js";

/** Priorities 0..WAITING_MAX = someone is waiting for the map (point, near); higher = background. */
export const WAITING_MAX = 1;
export const isWaiting = (priority) => priority <= WAITING_MAX;

/** Builder steps before the build itself: the extract may still have to come. */
const BEFORE_BUILD = new Set(["starting", "source", "download"]);

const avg = (a) => (a.length ? a.reduce((s, x) => s + x, 0) / a.length : null);

/**
 * The build time of the k-th of n areas built together, in the order they finish: the k/(n+1) quantile of the samples –
 * the first ones short, the last one long (M3 2026-12-05: 13 areas at once, average build 8.2 min, the last 11.0; the
 * window shows the last one, and an area waiting for a slot gets the FIRST one to free – M1: shown 18, needed 13).
 * One area (or one sample): the average. Null without samples.
 */
export function kthOf(samples, k, n) {
  if (!samples.length) return null;
  if (n <= 1 || samples.length === 1) return avg(samples);
  const v = [...samples].sort((a, b) => a - b);
  const q = (Math.min(Math.max(k, 1), n) / (n + 1)) * (v.length - 1);
  const i = Math.floor(q);
  return i + 1 < v.length ? v[i] + (q - i) * (v[i + 1] - v[i]) : v[i];
}

/**
 * Rolling samples of the last cfg.etaSamples measured builds of the machine size now: build time per cache state, the
 * wait for a new extract, download rate. The size now ([cpuNow]: a running build's status says it, JOB_CPU) or else the
 * newest build's (builds.cpu); a build on another size is no measure (M2 on 8 vCPU made M3's estimate on 2 vCPU too
 * short). The other sizes only while there is no build of this one.
 */
export async function buildStats(db, cfg, cpuNow = null) {
  const { results: rows } = await db.prepare(`SELECT build_s, new_source, download_s, download_mb, cpu, source_s FROM builds
      WHERE build_s IS NOT NULL ORDER BY finished_at DESC LIMIT ?`).bind(cfg.etaSamples * 8).all();
  const cpu = cpuNow ?? rows.find((r) => r.cpu != null)?.cpu ?? null;
  const same = cpu == null ? [] : rows.filter((r) => r.cpu === cpu);
  // no build of this size yet: the others are the best there is (the first build of the new size replaces them)
  const results = same.length ? same : rows;
  const last = (f) => results.filter(f).slice(0, cfg.etaSamples);
  const all = last(() => true).map((r) => r.build_s);
  const cached = last((r) => !r.new_source).map((r) => r.build_s);
  const fresh = last((r) => r.new_source).map((r) => r.build_s);
  // the downloads: only the runs that fetched the extract themselves; of this machine size, or of any while it has none
  // yet (after a switch of JOB_CPU the new size has built only areas with the extract in stock)
  const fetched = (r) => r.download_s > 0 && r.download_mb > 0;
  const dlOwn = results.filter(fetched);
  const dl = (dlOwn.length ? dlOwn : rows.filter(fetched)).slice(0, cfg.etaSamples);
  const mb = dl.reduce((s, r) => s + r.download_mb, 0);
  const secs = dl.reduce((s, r) => s + r.download_s, 0);
  const rate = secs > 0 ? mb / secs : null; // MB/s
  const typicalMb = dl.length ? mb / dl.length : null;
  // what the first area of a new region waits before its build: the downloader's index + download. Not the areas that
  // waited on its lock – one that found the download nearly done waited 8 s and made a new country's extract ≈ 0 (M7
  // 2026-12-05: shown 173 s, ready after 268; Kuusamo 146 vs 4.5–5 min)
  const waited = avg(dl.filter((r) => r.source_s > 0).map((r) => r.source_s));
  const pick = (a, k, n) => kthOf(a, k, n) ?? kthOf(all, k, n) ?? cfg.avgCellS;
  return {
    buildCached: pick(cached, 1, 1),
    buildNew: pick(fresh, 1, 1),
    /** seconds of the k-th build to finish of n built together ([kthOf]); k = n = 1: the average */
    build: (newSource, k = 1, n = 1) => pick(newSource ? fresh : cached, k, n),
    // an extract we have not got: the measured wait of such areas; else its typical size ÷ measured rate (+ index/lock
    // overhead); else the configured guess
    download: waited ?? (rate && typicalMb ? typicalMb / rate + 15 : cfg.newAreaS),
    rate,
    typicalMb,
    cpu,
  };
}

/** The region of a cell's extract, roughly a country: its z6 tile (the doorman does not know the builder's extract). */
export function regionOf(id) {
  const c = parseCellId(id);
  if (!c) return id;
  const k = Math.max(0, c.z - 6);
  return `${c.x >> k}-${c.y >> k}`;
}

function neighbours(id) {
  const c = parseCellId(id);
  if (!c) return [id];
  const out = [];
  for (let dx = -1; dx <= 1; dx++) for (let dy = -1; dy <= 1; dy++) out.push(`${c.z}-${c.x + dx}-${c.y + dy}`);
  return out;
}

/** Effective number of build slots: cfg.parallelBuilds, or 1 while Google refused a parallel start (meta row). */
export async function slotCount(db, cfg, now) {
  // a refused start no longer falls back to one builder (queue.js pump, 'start-refused'); the slots stay
  return cfg.parallelBuilds <= 1 ? 1 : cfg.parallelBuilds;
}

/** Cells per execution for waiting cells: spread over the free slots (faster), at most cellsPerExecution. */
export function batchSize(cfg, waiting, freeSlots) {
  return Math.max(1, Math.min(cfg.cellsPerExecution, Math.ceil(waiting / Math.max(1, freeSlots))));
}

/**
 * Finish time (ms) of every queued / building cell, keyed "<format>:<id>", plus the builder's step/progress for
 * building ones. readStatus(env, format, id) → the builder's status file or null.
 */
export async function plan(env, cfg, now, readStatus) {
  const db = env.DB;
  const slotsN = await slotCount(db, cfg, now);
  const { results: active } = await db.prepare(`SELECT id, format, job, priority, execution FROM cells
      WHERE job IN ('queued', 'building') ORDER BY priority, requested_at`).all();
  const { results: built } = await db.prepare("SELECT id FROM cells WHERE version IS NOT NULL").all();
  const { results: running } = await db.prepare(
    "SELECT name, format, cells, started_at FROM executions WHERE state = 'running' ORDER BY started_at").all();
  const { results: recent } = await db.prepare("SELECT started_at FROM executions WHERE started_at > ?")
    .bind(now - 3_600_000).all();
  // the running builds' statuses first: their machine size is the size now (JOB_CPU, job_build.py status)
  const statuses = new Map();
  for (const ex of running) {
    const short = shortName(ex.name);
    const ids = JSON.parse(ex.cells || "[]");
    statuses.set(ex.name, await Promise.all(ids.map(async (id) => {
      const s = await readStatus(env, ex.format, id);
      return s && s.execution === short ? s : null;
    })));
  }
  const cpuNow = [...statuses.values()].flat().find((s) => typeof s?.cpu === "number")?.cpu ?? cfg.jobCpu ?? null;
  const stats = await buildStats(db, cfg, cpuNow);
  const builtSet = new Set(built.map((r) => r.id));
  const row = new Map(active.map((r) => [`${r.format}:${r.id}`, r]));
  const dlDone = new Map(); // region → when its extract is (expected to be) in the bucket
  const out = new Map();
  // the areas in the order they will finish get their place among the samples: the k-th of n the k/(n+1) quantile ([kthOf])
  const n = active.length;
  let k = 0;

  // extract cached? Built cells around it (or itself) → yes. Areas of a new region all wait for the ONE download of its
  // extract (job_build.py: one downloader, the others wait on its lock – M3 2026-12-05: 13 areas, each 140 s) – never 0
  // because a neighbour is building (that one fetches it, they wait for it)
  const cachedNear = (id) => neighbours(id).some((n) => builtSet.has(n));
  /** seconds a cell waits for its extract when its build starts at t (ms) */
  const downloadWait = (id, t) => {
    if (cachedNear(id)) return 0;
    const reg = regionOf(id);
    if (!dlDone.has(reg)) dlDone.set(reg, t + stats.download * 1000);
    return Math.max(0, (dlDone.get(reg) - t) / 1000);
  };
  const buildS = (newSource) => stats.build(newSource, ++k, n);

  // 1. running executions: their cells one after the other
  const slots = [];
  for (const ex of running) {
    const ids = JSON.parse(ex.cells || "[]");
    const st = statuses.get(ex.name);
    const elapsed = (now - ex.started_at) / 1000;
    let t = now + (st.some(Boolean) ? 0 : Math.max(10, cfg.startupS - elapsed) * 1000);
    ids.forEach((id, i) => {
      const r = row.get(`${ex.format}:${id}`);
      const s = st[i];
      if (!r || r.job !== "building" || s?.state === "failed") return;
      if (s?.state === "ready") { // published; the next pump (cron, ≤ 1 min) records it
        out.set(`${ex.format}:${id}`, { finishAt: now + cfg.pumpLagS * 1000, step: "upload", progress: 1 });
        return;
      }
      let step = "starting";
      let progress = 0;
      if (s?.state === "building" && s.step === "download" && typeof s.source_eta_s === "number") {
        // the builder's own download estimate (or the downloader's, read from the lock): the region's extract then
        step = "download";
        const reg = regionOf(id);
        dlDone.set(reg, Math.max(dlDone.get(reg) ?? 0, now + s.source_eta_s * 1000));
        t += (s.source_eta_s + buildS(true)) * 1000;
      } else if (s?.state === "building" && !BEFORE_BUILD.has(s.step || "starting")) {
        step = s.step;
        progress = typeof s.progress === "number" ? s.progress : 0;
        t += (1 - progress) * buildS(!cachedNear(id) || s.new_source === true) * 1000;
      } else {
        if (s?.state === "building") step = s.step || "starting";
        const w = downloadWait(id, t);
        t += (w + buildS(w > 0)) * 1000;
      }
      out.set(`${ex.format}:${id}`, { finishAt: t, step, progress });
    });
    slots.push(t);
  }
  while (slots.length < slotsN) slots.push(now);

  // 2. the queue, as the pump will start it: waiting cells spread over the slots, background batched
  const starts = recent.map((r) => r.started_at);
  const queued = active.filter((r) => r.job === "queued");
  let waitingLeft = queued.filter((r) => isWaiting(r.priority)).length;
  const position = new Map();
  for (let i = 0; i < queued.length;) {
    slots.sort((a, b) => a - b);
    let start = slots.shift();
    start = start > now ? start + cfg.pumpLagS * 1000 : now;
    // cost guard: no more than maxExecPerHour starts within any hour
    const inHour = starts.filter((s) => s > start - 3_600_000).sort((a, b) => a - b);
    if (inHour.length >= cfg.maxExecPerHour) start = inHour[inHour.length - cfg.maxExecPerHour] + 3_600_000;
    starts.push(start);
    const head = queued[i];
    const waiting = isWaiting(head.priority);
    const n = waiting ? batchSize(cfg, waitingLeft, slotsN) : cfg.cellsPerExecution;
    let t = start + cfg.startupS * 1000;
    let k = 0;
    while (k < n && i < queued.length && queued[i].format === head.format && isWaiting(queued[i].priority) === waiting) {
      const c = queued[i++];
      const w = downloadWait(c.id, t);
      t += (w + buildS(w > 0)) * 1000;
      position.set(c.format, (position.get(c.format) || 0) + 1);
      out.set(`${c.format}:${c.id}`, { finishAt: t, position: position.get(c.format) });
      if (waiting) waitingLeft--;
      k++;
    }
    slots.push(t);
  }
  return { cells: out, stats, slots: slotsN };
}

/** Move the last reported finish time towards the new estimate (no jumps): fully after cfg.etaSmoothS seconds,
 *  at least a quarter of the way per answer. A finish time already passed is replaced at once. */
export function smooth(cfg, prevAt, seenAt, rawAt, now) {
  if (!cfg.etaSmoothS || !prevAt || !seenAt || prevAt <= now) return rawAt;
  const a = Math.min(1, Math.max(0.25, (now - seenAt) / 1000 / cfg.etaSmoothS));
  return prevAt + a * (rawAt - prevAt);
}
