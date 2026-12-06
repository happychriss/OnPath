# Overview ranges cost Worker requests (before Play start / production)

Since e875a5204 the planner host cuts byte ranges of /overview/base.pmtiles (2.8 MB) and hillshade.pmtiles (11.5 MB) itself
(`overviewRange`, wrangler.toml `run_worker_first` gets "/overview/*"). That took a start from 14.33 MB to 0.16 MB.

- **Cost:** the account is on the Workers FREE plan (docs/design/map-hosting.md): 100,000 Worker requests per day for the
  whole account, shared with the map server, plan sync and live tracking; 10 ms CPU per request.
  - Static assets were free requests. Each overview range is now a Worker request: 13–35 per planner start (Meran z12: 13,
    Europe z5: 35, Alps z8: 15), more when panning and zooming.
- **CPU, measured in Node with the Worker code:** median 0.5–1.3 ms per range (also near the file's end), once 33 ms at the
  very first run (JIT cold start). Not measured in a real isolate.
- **On an error answer** (e.g. 1102 CPU, 5xx), overview.ts `WholeOrRange` throws, and that overview tile stays missing; the
  cells still draw.
- **Today every start fetches its ~0.16 MB again:** max-age=0, must-revalidate, If-None-Match not handled.
- **Ways out:**
  1. Load the overview only below the cells' zoom: zero requests at z12.
  2. Split the overview into smaller static files: no Worker at all.
  3. 304 on a matching etag: fewer bytes, but still a request.
- **After the deploy to test:** the owner looks at requests and CPU in the Cloudflare dashboard.

Measured and written by HP (laptop), 2026-12-06; the first-visit place (`/near`, feat/planner-start-near) adds one more
Worker request per first visit.

## Owner's decision (2026-12-06, captain thread)
Way 1 goes into the backlog: cut the overview file into slices at build time (about 200 plain files of ~64 kB),
the browser works out which slices hold the bytes it needs and fetches those as ordinary static files, which
Cloudflare serves without the Worker and without counting on the 100,000 requests a day. Expected cost: the
browser loads whole slices, so an estimated 0.3–0.5 MB per start instead of 0.16 MB (an estimate, not measured).
First a trial with a measurement (requests per start, bytes per start, start time at 8 Mbit), then the owner sees
the numbers. Not chosen: the file in R2 behind its own address (10 million reads a month free, still a limit, and
a new address in the owner's account). Due before the public start; it does not hold up today's rollout.
