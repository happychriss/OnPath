// Settings from wrangler.toml [vars] (per environment) with safe defaults. All limits are cost guards
// (docs/design/map-hosting.md): the Worker never starts more builds than these allow, whatever the app asks.

const num = (v, d) => {
  const n = Number(v);
  return v === undefined || v === null || v === "" || !Number.isFinite(n) ? d : n;
};

function rebuildOnce(v) {
  const [time, ids] = String(v ?? "").split("|");
  const before = Date.parse(time) || 0;
  return { before, ids: new Set(before && ids ? ids.split(",").map((s) => s.trim()).filter(Boolean) : []) };
}

export function config(env) {
  return {
    environment: env.ENVIRONMENT || "dev",
    formats: String(env.FORMATS || "2").split(",").map((s) => Number(s.trim())).filter((n) => n > 0),
    buildsEnabled: String(env.BUILDS_ENABLED ?? "true") === "true",
    gcpProject: env.GCP_PROJECT || "",
    gcpRegion: env.GCP_REGION || "",
    gcpJob: env.GCP_JOB || "",
    maxCellsPerRequest: num(env.MAX_CELLS_PER_REQUEST, 40),
    cellsPerExecution: num(env.CELLS_PER_EXECUTION, 4),
    // builds running at the same time (Cloud Run executions); one slot is always kept free for cells someone waits
    // for (map-hosting.md). 1 = the old one-builder behaviour.
    parallelBuilds: Math.max(1, num(env.PARALLEL_BUILDS, 4)),
    maxExecPerHour: num(env.MAX_EXEC_PER_HOUR, 16),
    maxExecPerDay: num(env.MAX_EXEC_PER_DAY, 80),
    maxQueue: num(env.MAX_QUEUE, 300),
    maxAttempts: num(env.MAX_ATTEMPTS, 3),
    rateLimitPerMin: num(env.RATE_LIMIT_PER_MIN, 30),
    // status + manifests per IP and minute when the READ_RATE binding is missing (local dev; api.js readLimited)
    readRateLimitPerMin: num(env.READ_RATE_LIMIT_PER_MIN, 120),
    // new map areas (first builds) per IP and UTC day – the cost guard per household (queue.js requestCells); 0 = off
    newCellsPerIpDay: num(env.NEW_CELLS_PER_IP_DAY, 150),
    refreshDays: num(env.REFRESH_DAYS, 35),
    // "<ISO time>|<cell id>,<cell id>": these cells, when built before that moment, are built anew once when asked, whatever
    // their OSM date (a new builder without a new CELL_SCHEMA). Empty or unreadable = off. Set it after that builder is out.
    rebuildOnce: rebuildOnce(env.REBUILD_ONCE),
    jobTimeoutS: num(env.JOB_TIMEOUT_S, 3600),
    avgCellS: num(env.AVG_CELL_S, 330), // raw cuts: 300–370 s per cell (map-hosting.md)
    startupS: num(env.STARTUP_S, 90),
    // first cell in an area without a cached source extract: download (+ lock wait) – measured, map-hosting.md
    newAreaS: num(env.NEW_AREA_S, 90), // measured: slovenia 20 s, nord-est + austria ~80 s
    etaSamples: num(env.ETA_SAMPLES, 10), // rolling average over the last N measured builds
    // vCPUs of the build job (= the GitHub environment's JOB_CPU): the ETA averages builds of this size before a running
    // build says its own (eta.js buildStats); null = the newest build's size
    jobCpu: num(env.JOB_CPU, null),
    // extracts in stock (captain 2026-12-05, Chriss „Europa und Nordamerika“): a night run of the builder refreshes
    // stockPerRun extracts one after the other – only between stockFromHour and stockToHour UTC (never in Geofabrik's
    // update around 21:00 CET), only while nobody waits for a map, at most stockRunsPerDay runs; off unless switched on
    stockEnabled: String(env.STOCK_ENABLED ?? "false") === "true",
    stockPerRun: num(env.STOCK_PER_RUN, 12),
    stockRunsPerDay: num(env.STOCK_RUNS_PER_DAY, 1),
    stockFromHour: num(env.STOCK_FROM_HOUR, 1),
    stockToHour: num(env.STOCK_TO_HOUR, 5),
    etaSmoothS: num(env.ETA_SMOOTH_S, 60), // an ETA moves fully to a new estimate only after this many seconds
    pumpLagS: num(env.PUMP_LAG_S, 30), // cron every minute: a freed slot is noticed after ~30 s on average
    buildRev: env.BUILD_REV || "",
    // content schema the current pipeline builds (tools/cells/cells.py CELL_SCHEMA); older published cells are
    // rebuilt when someone asks for them
    cellSchema: num(env.CELL_SCHEMA, 10),
    // older published cells of at least this schema are still served ("ready" + updating) while their rebuild runs:
    // the style works with them, they only look less good (4 = POI priority "pr"); below it the map lacks data
    cellSchemaServe: num(env.CELL_SCHEMA_SERVE, 3),
    // content schema of region packages (z7 ids, tools/cells/build_package.sh PACKAGE_SCHEMA): separate from the
    // cells'; older published packages are rebuilt when asked and served meanwhile (map-hosting.md)
    packageSchema: num(env.PACKAGE_SCHEMA, 1),
    // after a CELL_SCHEMA bump: cells asked for in the last N days are rebuilt in the background (queue.js prewarm);
    // 0 = off
    prewarmDays: num(env.PREWARM_DAYS, 30),
  };
}
