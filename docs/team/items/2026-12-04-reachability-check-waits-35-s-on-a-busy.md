# [donald, high] Reachability check waits 35 s on a busy router

- **[donald, high] Reachability check waits 35 s on a busy router** (S10 2026-12-04 23:22 MEZ, 0.18.19): for an unreachable point the app tries 7 profiles, each waits 5 s and ends BUSY without computing → ~35 s per run, three runs in a row. Where: 7 profiles `PlanReach.kt:68–75`, 5 s wait `PlanReach.kt:30`; one lock for planning + navigation (`BRouterEngine.kt:504`), BUSY after 5 s (`:120`). Holder proven by donald (S10 log): the background re-routing of the whole synced trip after a browser change (`SyncedRoutingSlice.kt:97–113`; 23:08 it started together with the day-1 route, `AppViewModel.kt:480`, ~23 s wait). "nicht erreichbar" must never come from BUSY. Rule to build: what the user asks for now goes before background routing; the check does not wait profile by profile on a busy router.

**Done.** The busy router: 026052e22 (2026-12-05, `RouterGate`) – the user goes first, the check never waits, BUSY ends it
at the first try and it is asked again when the router is free. The rest, 2026-12-14 (`fix/reach-only-when-answered`): a try
that ran into its time limit, had no data or failed still counted as "no way" and could end in „② nicht erreichbar“, and
each of the 7 tries had its own 5 s. Now only a real "no way" counts, all tries together have 5 s. Real router (JVM, 101 unreached
points around Meran, Innsbruck, Allgäu): the check takes 15 ms in the middle, 164 ms at most; no try ended without an answer.
