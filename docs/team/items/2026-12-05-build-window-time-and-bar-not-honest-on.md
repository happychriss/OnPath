# Build window: time and bar not honest on a new country

- **Build window: time and bar not honest on a new country** (donald's pre-run of the chain, Pixel 7, 2026-12-05 18:24 UTC, test server, one new area in a country without an extract): (1) the window said "about 3 minutes", the map came after 4.5–5; the doorman's `eta_s` started at 146 and stood at 126 a minute later → HP: where does the estimate lose the time (extract download of a new country? 4 vCPU numbers not learnt yet?), measure first, then a test, then the fix. (2) the bar stood at ~40 % when the window opened, nothing built yet → donald after the pre-run (suspect: the "prepared" share of the step weights); a test that shows it first. VISION: honest waiting.

- **(1) done, HP** (`fix/eta-new-country-download`, merged): a new country's extract counted as ≈ 0 – the wait now comes from the runs
  that downloaded the extract (M7: shown 173 s → 340 s, ready after 268; never short).
- **(3) the last minutes, HP** (donald's chain on 5e2561505, Žabljak 10-566-375: `eta_s` stood at about 20 s from 21:15:12 to 21:16:45,
  the window said „etwa 1 Minute“ for over two minutes). Measured again (M8, 2026-12-05 20:38, 10-573-381, status every 5 s): the
  builder said `upload 1` (published) at 203 s, the app got the map at 257 s – the doorman records a published area only in its next
  cron pump (≤ 1 min), and `eta_s` stands at its 20 s floor meanwhile (queue.js statusFor). Fix on `fix/eta-end-steps` (tools/cloud –
  main only with the captain's go): a status poll that sees a builder's „ready“ starts the pump itself; the app's next poll gets the
  map. Rest, not fixed: the bar's step weights – base-trim stood 50 s at 0.75, overlays-own 70 s at 0.515 (M7 76 s), so the estimate
  after base-trim is ≈ 30–45 s short; honest only with measured step times per machine size (the builder would record them).
