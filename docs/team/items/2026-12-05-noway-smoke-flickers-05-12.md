# noway-smoke flickers (05.12.)

- **noway-smoke flickers (05.12.)** – the check "the chosen day is marked on the map (0 points)" failed once and passed on the rerun (seen on `fix/points-straight-km`). Guess, not proven: `openDayAt` runs before `window.__days.view` is set. Find the cause, do not add a retry. Open, nobody.
