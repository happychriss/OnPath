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
2. **„Prepared on the laptop, out with the phone“ (a day tour):** browser 1–4 – fresh browser in an unbuilt land, maps built, a shared link, a GPX import, „Handy verbinden“ by QR (same digits); phone 5 `open-and-go-background` – at the place the tour opened from My tours, „Los geht's“, the maps load, „Im Hintergrund“, the warning, going anyway, the maps load on to the end; phone 6 `offline-end-save` – airplane mode: map, route and navigation go on, End tour + Save, My tours shows distance, time and climb; browser 7 – the tour there, the recording not, „Trennen“.
3. **„The day everything goes wrong, and the evening after“:** new map data while planning (recalculated, said) → offline, off the route („New route?“ asked), a stop added → the app killed, the phone restarted (emulator: a cold start) → GPS gone and back, battery 10 % (asked) → new map data during the tour changes nothing → saved, no rating box → the evening: My tours, share as a link, GPX out and in, delete and restore.
4. **„On foot from München to Venice“ (multi-day):** browser 1–2 – München → Venedig routed through, „Mehrtagestour“ in days, a hotel night, saved, every day with km, time, climb; phone 3 `day-one` – the trip with all its days, Tag 1, „Los geht's“, the day's maps load in the background, walked to the overnight and ended: distance, time, climb, the day ticked (✓); phone 4 `day-two-from-overnight` – Tag 2 starts at the overnight, nothing changed on the phone, the plan unchanged, no recording among the sync items; browser 4 – in the evening the plan code unchanged, no recording in the browser.

## Browser and phone together (flows 2 and 4)
- `tools/test/flow2.sh` / `flow4.sh` (shared: `tools/test/lib-browser-phone.sh`) run the browser part (`tools/test/suite/ablauf*-browser.mjs`, branch `test/full-suite-browser`) with the same folder as `--out`; the sides meet in `<out>/handoff/*.json` (`tools/test/suite/README.md`). The phone answers with log lines (tag `ONPATH_HANDOFF`): `pair` opens the browser's QR link, `day-done` / `days-done` name the recordings, `after-unpair` saves something new after „Trennen“.
- Flow 4's full run takes the browser's trip (`handoff/ablauf4-tour.json`: title, days – the phone checks the same count); its row „tour · Hinweis“ names it. The phone's own trip is the fallback only, and the same row says „Rückfall: eigene Tour“.
- Browser part missing or not runnable (no node / Playwright, `SUITE_NO_BROWSER=1`) or a single step (`--only`): a skip row with the reason, and the phone seeds its own tour – the planner's plan link opened as the camera opens it (flow 2: a fresh app at home in Innsbruck, the Meran hike saved by taps; flow 4: the towns München → Venedig with days and a hotel, which the app saves as a trip). Places in `suite-config.properties` (`flow2.*`, `flow4.*`).
- A day is ticked only when walked to its goal (MD-5), and the phone never walks for hours (captain 2026-12-11): **day 1 is short** – its overnight at most `flow4.day1_max_m` (2.5 km) after the start; the phone walks a short piece, on to that overnight, and ends the day. The seeded trip does it (Marienplatz → Deutsches Museum); the browser's trip must do it too (its first overnight set after ≤ ~2 km). `day-one` is red with that reason when day 1 is longer – by `day1M`, by the day sheet or by the routed day.
- `handoff/ablauf4-tour.json` (browser, Ablauf 4 step 2): `{ "title": "<the saved trip's name>", "days": <number of days>, "day1M": <metres of day 1, start → first overnight> }`; `day1M` ≤ 2500.
