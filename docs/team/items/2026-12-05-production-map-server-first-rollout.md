# Production map server: what a first rollout needs (HP + captain, 05.12.2026)

State, proven 05.12.: production was never deployed (`docs/design/map-hosting.md` line 4, no production deployment in
GitHub). Everything real users touch today runs on the **test** server: the released APKs (debug variant,
`app/build.gradle.kts:93/113`), and the planner (`web/host/wrangler.toml:19`, `:27`, `:58–60` – only `[env.test]`).
So a change on the test server reaches the testers. Germany (708 cells + 17 packages) is complete and current in the
test bucket (OSM 26.11.); the production bucket is empty.

Not for the next release (owner's plan 05.12. 13:32: one collected release, his own end-to-end test). Needed for the
public Play start. Nothing here is ordered; every step needs the owner's word.

1. Worker `[env.production.vars]` (`tools/cloud/worker/wrangler.toml`): today's test values – `CELLS_PER_EXECUTION` 1,
   `PARALLEL_BUILDS` 30, hourly / daily limits by the owner's cost limit, `JOB_CPU` 2, `STARTUP_S` 50.
2. GitHub environment `production`: `JOB_CPU` / `JOB_MEMORY` and the secrets `maps-deploy` checks. Not looked at –
   only the owner can see them (the cloud session's access to environments is blocked; do not work around it).
3. `Maps deploy` → `production` with the owner's approval: creates D1 (migrations 0001–0004), the job, the doorman.
4. Planner host: a production environment with its own binding and map key (does not exist).
5. App: the release build points to the production server (today debug and Play point to test).
6. Maps: copy the test cells or build them; the country extracts in stock (owner 13:30: Europe + North America).
7. Smoke test that builds one real area.

Open question for the owner, when the Play start comes: copy the test maps, or keep one set of data for both.

## Owner's decisions 05.12.2026 (cards in the captain thread, UTC)

Plan with numbers: `/mnt/project-files/produktion-plan-2026-12-05.md` (donald). 14:06: "start building production now".

- 14:20 cost limits: as on the test server (30 at once, 80 runs an hour, 160 a day, 1 area per run), budget alarm
  30 € a month (he sets the alarm himself).
- 14:20 planner address: production gets `plan.onpath.earth` (built into the app); the test planner moves to
  `plan-test.onpath.earth` at the Play start.
- 14:20 app: only the Play app moves, at the Play start; the GitHub APK of the testers stays on the test server.
  **So the PR that points build type `play` to production must not be merged before the Play start** – he builds the
  Play bundle from `main` for the closed test.
- 14:20 maps: copy Germany from the test bucket shortly before the start (one-time key from him, deleted after).
- 14:21 planner move: paired plans and live tours are not taken along; testers pair again.
- Captain's defaults, not asked: `INDEXING` on only at the start day; production deploy stays by hand.
- Open, only he can look: the four secrets and `GCP_DEPLOYER_SA` in the GitHub environment `production`; the
  production app key on his computer.

## Note for the Google Play variant: what to mind when testers change over (owner 2026-12-06 20:23 CET)

The owner: no emulator check now, only a note for the day the Play variant is made. The internal testers pause, the closed
group is not open yet; the many tours on the owner's own phone are test data (their loss is no problem).

- The GitHub variant and the Play variant are both `com.onpath.app` with different signatures: a tester who has the
  GitHub variant must uninstall it first. That deletes the app's data (tours, tracks, plans, imports, maps, pairing,
  settings). What stays: the folder Documents/OnPath (a GPX per tour / plan / import, the places file).
- The way that keeps the data exists already: „Alle jetzt sichern“ → uninstall → install from Play → „Wiederherstellen“
  (the app asks on the first start without tours) → pair with the browser again; the maps load anew.
- Before testers are told to do it: walk this way once from start to end (not done), and put it into the tester note.
- Option, not decided: give the GitHub variant its own id (`com.onpath.app.test`, „OnPath Test“) so both can be
  installed side by side – useful for the owner's own phone, it does not spare the testers the restore.
- Never name „uninstall“ as a step to anybody before this note is in the tester note.
