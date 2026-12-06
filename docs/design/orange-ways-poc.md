# Orange ways – proof of concept (branch `poc/orange-ways`, 2026-12-06)

Owner idea 2026-12-05: in an area with a thin OSM path network, collect published GPX tracks, see them as an orange
layer in the planner, and let the router use them mixed with the OSM ways. This branch is a rough proof of concept
(owner: "not styled, just try the principle"). **Branch only – never merge as it is** (new BRouter jars `onpath2`,
German texts inline, no parity, no app side).

## What was built

1. **BRouter hook** (`tools/routing/brouter-patch/`, applied by `build_brouter_jars.sh`, jars `1.7.11-beta-onpath2`):
   `btools.mapaccess.OnPathExtraWays` + four small edits in `NodesCache`. Nothing is written into the rd5; nodes are
   completed the moment BRouter asks for them, with the rd5's own two-sided link protocol:
   - own nodes = track points (densified to ≤ 10 m), linked to their neighbours, tagged `highway=path
     route_hiking_lwn=yes` (the unchanged profiles rate them like a marked path);
   - **node join**: a track point within the join radius (default 15 m, track ends 60 m) of an rd5 node is linked to it;
   - **way join** (`joinAcross`): where a track crosses or touches a way BETWEEN two rd5 nodes, two links with the way's
     own description and shape (X → foot point → track point, Y → foot point → track point). The way is not cut; the
     links are kept for later searches (BRouter's second pass re-tracks the route in another order);
   - **track join**: points of different tracks within the radius are linked;
   - **snapping**: planning points may snap onto a track (its pieces go through BRouter's waypoint matcher);
   - direct weaving is off while tracks are loaded (one hook place); with no tracks every hook returns at once.
2. **Engine** (`web/engine/.../WebOrange.kt`, `orangeSet`): the page's tracks → the table; the routing fingerprint
   gets `-o<hash>`, legs over orange are never stored in the browser's leg store (else a later plan without orange
   would get them); the client re-sends the tracks to a fresh worker.
3. **Planner** (`web/app/src/orange.ts`, only with `?orange=1`): drop several GPX files on the map (or "GPX
   hinzufügen") → orange layer (kept in localStorage), panel: Über Orange routen on/off, join radius, per-track on/off,
   the route's part on orange drawn dark orange with its length.

## Results (Dreieich test extract from the BRouter repo; brouter.de and our hosts are blocked from the cloud)

| Case | without | with orange | on orange |
| --- | --- | --- | --- |
| Short track between two dead ends (`tools/routing/orange-poc`, JVM) | 1851 m | 674 m | 202 m |
| Diagonal field track crossing 4 tracks mid-way + a second track (JVM) | 1571 m | 1251 m | 1118 m |
| Same two cases in the browser (`web/app/test/orange-poc.mjs`, Wasm) | 1.9 km / 1.6 km | 643 m / 1.3 km | 0.20 / 0.80 km |

- No tracks loaded: 60 random routes on `onpath1` vs `onpath2` identical (length, cost, node sequence).
- Orange off again in the browser → the old route (1.9 km / 1.6 km).

## Known limits (what the real build has to solve)

- Only tested on a small extract; no long route, no memory check with BRouter's garbage collection on a 5° file.
- Elevation: track points take the GPX elevation (none in the test files); way-join shapes keep the start node's.
- The tags are fixed (hiking path): bikes may rate orange badly; per-activity tags or a profile flag needed.
- Width of the join radius is a guess: 15 m inner / 60 m ends. GPS drift along a road makes many small joins.
- The way breakdown says "Unbekannt" for orange stretches (no surface tags).
- App: nothing. The phone needs the same table (tracks travel with the area, sync) – the jar change is shared, the
  rest (storage, UI, re-routing while navigating) is new work.
- Not checked: TeaVM performance with many tracks, a track crossing a 1° tile border.

## Try it

- JVM: `tools/routing/orange-poc/OrangeProof.java` (header).
- Browser on a computer with this branch: `cd web/app && npm run build && node scripts/orange-preview.mjs` →
  http://localhost:5199/?orange=1 (map and rd5 passed through from plan.onpath.earth).
