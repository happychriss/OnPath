# App: log the doorman status per poll (step, progress, eta_s)

- **Asked:** HP via captain, 2026-12-05 ~21:40, after the Žabljak build (10-566-375: first estimate 215 s, took 279 s).
- **Now:** `CellApi.parseStatus` reads step / progress / eta_s / position, but nothing writes them to events.log or logcat. A wrong or stuck estimate can only be judged from the server's traces.
- **Wanted (after 0.18.19, captain):** one compact trace line per poll and cell in events.log (cell id, state, step, progress, eta_s, position), throttled so a long wait does not flood the log. No coordinates.
- **Parity:** app only (the planner has its own wait trace in the worker).
