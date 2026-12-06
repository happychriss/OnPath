# phonelink-smoke: „Cancel in the overlay stops“ red twice on CI since noon 2026-12-06 (not reproduced locally)

Written by the laptop (HP), completed by the captain (the second red run, the history, the hold on the rollout).

- **Red, twice, the same two lines:**
  - web.yml 47645071578, job smokes (cells), merge head 64a885b98.
  - web.yml 47644955602 (push run on main 889650c56), job 146067763405: 11:46:32 the case starts, 11:46:50.7
    „FAIL wide: Cancel in the overlay stops – Route not calculated – calculation stopped.“, 11:47:20.7
    „FAIL wide: after Cancel the overlay goes“ (+30 s).
  - Green on the same planner code: 47643420969 (889650c56, pull request run) and 47646620477 (3bb0ec450).
- **History (captain):** in the 25 web.yml runs on main before, this step was never red. Since feat/first-visit-builds
  is on main it was red in 2 of 4 runs. The segments are held in this case (`slowSegments`), so the window can only
  go by the Cancel: the Cancel did not take, or the click did not land.
- The test swallows the click's error (`.catch(() => {})`); the click did not run into its 30 s limit.
- **Ruled out:** the button saying „Load in the background“ while the link's map loads. A probe clicking deliberately
  in the phase „Map for this place“ sees „Cancel“, and Cancel stops (ok/ok).
- **Code reading (laptop):** loadoverlay.ts, the engine and the link opening are the same between c0133e9bc (live) and
  main; a #p= link sets nearWanted = false (no /near, no wait, no welcome card). Changed and possibly shifting the
  timing: main.ts (remembered view on moveend), areas.ts (an earlier `rested()` with `cells.exists`).
- **Local runs, 2026-12-06:** 5/5 green under parallel load (three Chromium at once, ~10–11 min each).
- **Open:**
  - (a) The click hit a re-drawn element and threw, hidden by `.catch`: a test fault.
  - (b) Cancel at an early moment (the page hands the link's plan to the engine) does not take: a real fault in a
    core feature – then a red case first, then the fix.
- **Diagnosis:** branch diag/phonelink-cancel (66f37ac7d, not for main) prints, on a FAIL, the button text, whether it
  was hidden, the veil, window and summary text, the engine state before, right after and 10 s after the click, the
  click's own error, and a screenshot. The captain asked for case 5 alone with a throttled CPU (rate 4 and 6), the
  same on the live code 2c266470d, and a dispatch of web.yml on the diagnosis branch.
- **Rollout:** the captain holds the planner rollout of 3bb0ec450 until this is told apart (2026-12-06 12:30 UTC).

- **Finding (laptop, 2026-12-06 ~12:30–13:20 UTC): (a), a test race, not an app fault.**
  - **Correction:** the line „Ruled out: the button saying ‚Load in the background'" above is wrong. The earlier probe
    clicked only once the plan was already in the page; there the button says „Cancel".
  - **Two windows in a row when a link opens** (pictures zwei-fenster-1-de/en.png, zwei-fenster-2-de/en.png in the
    project files): first the map's own window „Map for your area" / „Karte für deine Gegend" with only „Load in the
    background" / „Im Hintergrund laden" (no rows, plan not yet in the page, 0 points); once the engine has read the
    link, the route's window „Map for this place" / „Karte für diesen Ort" with three rows and „Cancel" / „Abbrechen".
  - **What case 5 did:** waitForSelector('#waitwin .wwcancel') takes the first window's button. Its click calls
    loadoverlay cancel() with onCancelPlan still null: it only hands the maps to the background and stops no route.
    Then the plan comes in, the second window opens and stays (segments held), so „calculation stopped" never comes
    and the window does not go – exactly the two FAIL lines on CI. The click itself did not throw.
  - **Reproduced:** web/app/test/_cancel5.mjs (case 5 alone, local, not committed) with the engine file held back
    (SLOW_ENGINE=5000). Before the click: „Map for your area", „Load in the background", 0 points; right after: the
    same; +10 s: „Map for this place", „Cancel", rows prepared/loading, summary without „stopped". Live build
    c0133e9bc: 2 of 3 red; main 3bb0ec450: 1 of 3 red (the race exists on both). With a wait for „Cancel" before the
    click (as robust-smoke 7 since 92f9e33b0): 6 of 6 green.
  - Full phonelink-smoke on HP without the slow engine: 10 of 10 green. CI dispatch 47650373577 on
    diag/phonelink-cancel acf4ee721 (case 5 six times, without the fix): green – the race needs an unlucky moment.
  - **Why it became more frequent since feat/first-visit-builds is not proven.** Likely: areas.ts now runs rested() at
    once (setTimeout 0) instead of at map idle, so the map's own window can come up earlier, before the engine has
    read the link.
  - **Fix (test only):** test/phonelink-cancel-waits-for-cancel df7cdcd68 – case 5 waits for „Cancel", the click's
    error is a check of its own (click limit 10 s). No limit extended. Captain read it, go for main 2026-12-06.
  - **Rollout:** released by the captain on this finding; the planner is live from main f5a970aef since 12:44 UTC.
  - **Open, for the owner (not a fault):** a person opening a link on a slow line also sees two windows in a row and
    can press „Load in the background" in the first; the route then still loads in the second. The captain puts it
    to the owner with the pictures.
