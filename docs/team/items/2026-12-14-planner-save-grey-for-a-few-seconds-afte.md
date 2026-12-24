# [hp] Planner: Save grey for a few seconds after a reload under load

- [ ] **[hp] Planner: Save grey for a few seconds after a reload under load** – after a reload the page knows the saved route only once `restoreDraft` gets the engine's encode (`draftsRestored`); until then Save stands „empty“ (safe, never a duplicate), on a busy machine 5–10 s (gpx smoke, train 2026-12-14 run 49273030428). Shorter: read the draft's saved state before the plan is routed, or compare without the engine (captain 2026-12-14)
