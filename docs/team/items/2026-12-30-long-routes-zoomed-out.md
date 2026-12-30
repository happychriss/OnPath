# Long routes stay visible when zoomed out – concept (nothing built)

Chriss 2026-12-28 / 2026-12-30. Benchmark: Komoot bike, Velbert–Wuppertal–Solingen at z10.3. Pictures (today / proposal)
and the scripts that made them: `/mnt/project-files/routen-herauszoomen/` (1–6, `skripte/`). They show the real style and
the real cells of the TEST planner in a browser; the app itself was not run.

## What is there today
- At z10.3 our lines are the same routes as Komoot's (Eu, DFR, BerPan). Missing: the shields.
- Below z10 regional routes (net 2) are gone: the region packages carry only net ≥ 3. The Ruhrtalradweg, the Bergischer
  Panoramaradweg, the neanderland STEIG and most of the Meraner Höhenweg vanish at that step.
- Around Düsseldorf z10–12 is a net without names: links between numbered junctions („7-26“). OSM tags them `rcn` like a real
  regional route. In the 20 cells around it (x 530–533, y 339–343) 2182 of 2488 net-2 bike relations are such links.

## Proposal, app and planner alike
1. **Ref shields** from z8 to z12 (from z12 the full names, as today): net ≥ 2, the line's colour (pink / blue-green), white
   text, behind place names, peaks and signs. Only refs of letters and digits, at most 7 characters: no „<>4“, „◊2“, „=“.
   Source: layer `routelines` (schema 8, already on the phones). Needs one stretchable sprite image. Checked in MapLibre
   Native (npm 6.4.1, not the Android build): stretch, `slice`, `index-of` and `to-number` draw correctly.
2. **Junction links and whole networks only from the local tier on** (app z12, planner z11.5): left out of the regional
   tier when the ref is number-number, the ref is „NRW“, the name holds „verkehrsnetz“ / „restnetz“, or there is neither
   ref nor name. Draw the regional tier from `routelines`: `routes` keeps one route per way and kind, so a link of the same
   rank can hide the named route there.
3. **Regional routes from z8 / z9 by length and room** (map build, region packages): per kind, longest first; z8 from
   80 km, z9 from 35 km; a route comes in whole or not at all, only when 60 % of its new line lies where less than about
   1.8 lines cross a 128 px square. What an outer zoom shows stays when zooming in. The build writes `minz`, `km`, `ref`
   into the package; the style only compares `minz` with the zoom. Line 1.5 px at z8 to 2.2 px at z10. About 50–80 KB
   more per z7 package (rough estimate from the prototype; a package is ~3 MB). z7 stays long-distance only.

Order (captain 2026-12-30): after 0.18.26 and the captain's go. First step: the shields in the Android build of MapLibre,
with a picture from the emulator. Chriss decides 1 and 2 together; 3 follows from his wish of 2026-12-28.

1 and 2 are style only (no map build). 3 needs the packages rebuilt → [next map build](2026-12-29-next-map-build.md), point 6.

## Where we do not follow Komoot
- Komoot straightens the lines far out until they cut across valleys. Ours stay on the way („Texts state facts“ holds for lines too).
- Komoot paints its highlights over this view. OnPath keeps signposted routes only (vision: no catalogue).
- Full names instead of shields were tried at z10.3: not one fits, the lines bend too much.

## Against the vision
„Komoot is the bar for ease of use and the map“; „For browsing, OnPath shows only signposted trails“; „the screen stays calm“
→ point 2 and the room rule. Works offline: all from files on the phone. No new control, no setting.

## Open
- A shield such as „Eu“ says little by itself; the full name comes at z12.
- Hiking around Langenberg is dense at z10 today and stays so; the room rule could thin it there too (not proposed: Chriss asked for more regional routes on 2026-12-28).
- Lengths in the prototype are cut at the edge of the loaded cells; the map build knows the whole route.
- Tests when built: steps in `StyleFormatTest.routeTiersByZoom`, `map-style.md` rules 54 and 57, `routezooms.ts`, parity reason (4).
