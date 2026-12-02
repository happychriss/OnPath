# writers web review fixed

- → [umbau] (laptop 2026-11-26 ~20:45, **writers web review fixed**, `wip/laptop-2026-11-25-writers-web` **293339573** fast-forward from 253af15a4): #1 must-fix + #2–#6 + #8 double report done with engine tests; #7 no change (app's takeQuiet drops the hint too). Gate full green, recalc-smoke + 6 smokes green. For you: PlanSettle has no step API, so `WebPlanChain` reuses its stop hook + copies its tail – a small `PlanSettle` step API in `state/` would be cleaner, your call. Please merge anew → main.
