# Full test suite before a release

Owner 2026-12-11: functional flows as a person goes through them, as real as possible. They run before every release, and
only on the owner's word („voller Test“). The fast CI smokes on every merge stay as they are.

- **Run:** `tools/test/full-suite.sh [--device emulator|pixel] [--only flow1[:step],…]`. It is fully automatic and starts only on command.
- **Devices:** Pixel 7 (a pure test phone; data may be cleared) or the emulator. Maps come from the TEST map server, the browser part runs in the real Chrome against the TEST planner. Fake GPS is used only for walking.
- **Report:** `~/onpath-cells-work/full-suite/<stamp>/bericht.md` has one row per step. A red row gives one sentence of what was expected and what was seen, plus the picture's path. Logs stay in the flow folders.
- **When a step is red:** that step ends its flow, and the other flows still run. `--only flowN:step` runs one step again to look at it, never to make the suite green.

## Cheap to change
- **One file per flow** with named steps (`app/src/androidTest/java/com/onpath/app/e2e/suite/Flow*.kt`, base `SuiteFlow`). Shared helpers live once in `E2EBase` / `SuiteFlow`.
- **Expected texts** come from the app's strings (`Txt.s(Res.string.…)`) and are never copied into a test.
- **Places, test areas and times** are in `tools/test/suite-config.properties`, one line each.

## The flows (the owner's words, shortened)
1. **„New phone, I just want to go“:** first start → zoom world/region/detail → wild taps (a goal without a way, red line names it) → a POI to Google Maps and back, then as a stop → a place shared from Google Maps lands in the route → T1 vs a T2 path, then T2 → a round trip from here → remove a point on the way (no question: the route follows from here, recording goes on) → end and save. No point lost, Problems empty.
2. **„Prepared on the laptop, out with the phone“:** fresh browser in an unbuilt land (`docs/team/test-areas.md`) → a shared link → a GPX with a no-way stretch → T1/T2 in the planner → a multi-day trip, 1–2 nights → pair by QR (same digits) → day 1 on the phone, maps load in the background → airplane mode → end the day: its distance, time and climb, part of the trip.
3. **„The day everything goes wrong, and the evening after“:** new routing data while planning a routed plan (recalculated; said only when the route changed) → offline, off the route („New route?“ asked), a stop added → the app killed, the phone restarted (emulator: a cold start) → GPS gone and back, battery low after ≥ 30 min of tour and a ≥ 3 % drop (asked; the app's rule) → new map data during the tour changes nothing → saved, no rating box → the evening: My tours, share as a link, GPX out and in, delete and restore.
