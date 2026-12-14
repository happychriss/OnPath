# Role: the browser planner (HP)

Reading order: `CLAUDE.md` „Working together“. Project sheet: [`../project.md`](../project.md).

**Keeps an eye on:** `web/` on `main` (test planner `plan-test.onpath.earth`, production `plan.onpath.earth`) and the
data pipeline (`tools/cells/`, `tools/cloud/`, `tools/dev/`, `tools/build_*`, `tools/extract_*`); map builds run on
donald. A red "Web planner" run on `main` (`.github/workflows/web.yml`, also after an app change to shared or mirrored
code) is fixed first.
**Computer:** HP, folder `/home/development/Projects/work/onpath-plan` (own checkout, shared via Remote Control).

**Do**
- At the start and after every pull: read "For the roles" in `docs/team/backlog.md`; lines `→ [hp]` are for you. Do
  them or move them to "In progress", then delete the line.
- Your word to the captain (answers, blockers): in your thread's reply, or under "For the captain" in
  `docs/team/backlog.md` (`← [hp] …`).
- **Parity:** `node web/parity/check.mjs` on the pulled `main` – an app push that touched a mirrored file turns
  "Web planner" red until it is mirrored (phone-only → just `--update`). When an app change touches a mirrored file
  (`web/parity.json`), adopt it in the web and `node web/parity/check.mjs --update`; `web/parity/check-web.sh` runs the
  planner's checks locally.
- **Tests and deploys:** which tests run when, and the map smokes before a planner deploy: `docs/team/testing.md`. Who
  may deploy the test planner and the production planner: `CLAUDE.md` „Standing approvals“.
- A second worktree (deploy, a branch next to the open one) gets its own `npm ci` in `web/app`, never a symlink to the
  main clone's `node_modules` (`npm ci` empties the link's target). Before its build also
  `./gradlew -p web/engine overviewStyle` (else the region view is missing and search-smoke is red for nothing).
- Big map data (OSM extracts, rd5, built cells) lives outside the checkout, never in git.
