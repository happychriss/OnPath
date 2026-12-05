# Planner: raw activity keys after the engine load fails

- **Found:** donald, 2026-12-05 ~21:20, release chain on main 5e2561505, step 3c (headless Chromium against the TEST planner).
- **What happened:** the first page load aborted the WASM engine fetch with `net::ERR_QUIC_PROTOCOL_ERROR`. The page stayed half loaded, and „Meine Touren“ showed the raw keys `HIKE` and `BIKE_TOURING` instead of „Wandern“ / „Fahrrad“. After a reload everything was normal.
- **Picture:** `/mnt/project-files/kette-rel-pixel7-3c-planner-touren.png` (project library: `kette-rel-pixel7-3c-planner-touren.png`).
- **Captain (2026-12-05 21:36):** real bug, planner only, not a blocker for the 0.18.19 app release. Goes to HP after the save fix.
- **Wanted:** first a red smoke where the engine fetch is aborted. The page never shows raw keys; it either loads again by itself or says plainly that it could not load.
- **Parity:** planner only (the app has no engine download).
