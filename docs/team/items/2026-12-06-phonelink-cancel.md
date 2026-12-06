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
