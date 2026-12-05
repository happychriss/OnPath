# Map server limits in the window

- [ ] **Map server limits in the window** (donald 05.12., `fix/doorman-says-why-it-waits`): the status now carries `wait` hour/day/off + retry_at, nothing shown yet → owner's wording, asked one by one (hour first). Also: the 429 `rate` text „in 1 Minute geht es weiter“ is true only for the first 429 (app waits 2/5/10 min after, planner 120/300 s; api.js:167).
