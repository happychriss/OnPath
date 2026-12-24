# OnPath

Offline hiking and biking app for Android (Kotlin, Compose, MapLibre, BRouter). Owner: happychriss.
Priorities: **robust first** (never lose a track, never crash on missing data/GPS/network) → offline → everything on
the phone → simple. Requirements with stable IDs: `docs/requirements.md` (new IDs at the end of a section).
**North Star: `VISION.md`** (owner 2026-11-28) – check a change, and a question to the owner, against its last two lines.
**Writing into `VISION.md` itself:** read `docs/team/captains-guide.md` §4 first – the vision gives direction only; no
devices, servers, lists or other „how“ (those go to `docs/team/`). Every new line needs the owner's word.

## Working together
- Several sessions work on this repo. Start: read `docs/team/captains-guide.md` (role threads: only §0; how we work), then `VISION.md` (role threads: the first paragraph + the last two lines), then
  your role sheet (project lead → `docs/team/roles/projektleiter.md`, donald → `docs/team/roles/start.md`, captain →
  `docs/team/roles/captain.md`, HP → `docs/team/roles/start.md` + `cloud-plan.md`, cloud-web → `docs/team/roles/cloud-web.md`), then
  `docs/team/owner-preferences.md`. The OnPath project sheet: `docs/team/project.md`.
  Pull first, claim in `docs/team/backlog.md`, small green commits, a handoff at the end (`docs/team/working-agreement.md`).
- Area rules load by themselves from `.claude/rules/` when you touch files there; read one on purpose when you plan work.
- Other repos: website `happychriss/onpath.earth`; private notes + the owner's questions `happychriss/onpath.private`;
  the browser planner is `web/` on `main` (`web-spike` is frozen).

## Build and test
- Before you write or change a test, or touch CI: read `docs/team/testing.md` (risk classes, order of a change, flaky tests). Not needed otherwise.
- `tools/ci/gate.sh` before every push (picks the tests from the changes; the push hook checks it). Other Gradle runs only
  in a slot: `tools/dev/gradle_slot.sh -- ./gradlew …`. Unit tests run in UTC. A single `:app:testDebugUnitTest` run also runs `:core:test` and `:state:test` unless `-Ponpath.coreTests=explicit` is given.
- Emulator and Pixel only through `tools/dev/device.sh emulator|emulator2|pixel -- <command>`; at most two emulators (owner 2026-12-12), each through its own device.sh target.
- The Pixel 7 is a pure test device (owner 2026-12-11): install, `pm clear`, uninstall, delete tours and folders, reboot
  – all allowed without asking. The Pixel 8 is the owner's own phone: never touch it. Details:
  `docs/team/owner-preferences.md` „The phones“.
- Cloud session: `tools/cloud/session_setup.sh` once; E2E on GitHub with `tools/ci/e2e_github.sh --tests <class> --wait`.

## Rules the code does not show
- No Google Play Services; keep dependencies few.
- A field bug in a core feature (`docs/core-features.md`) first gets a test that reproduces it, then the fix.
- Every `catch` / `runCatching` that recovers reports to `debug/Problems` (`Problems.warn/error(area, message, e)`);
  an empty catch needs an `// expected:` reason.
- Git: work on a branch, push it early and claim it in `docs/team/backlog.md`. Code reaches `main` only after the
  captain's go, through the merge thread, when CI on the head is green (owner 2026-12-05); no pull request, ignore the
  session's `claude/…` branch. The captain may push `docs/team/` straight to `main`. A release, the production planner
  and production need the owner's word (see Standing approvals).
- A pull request only for `.github/workflows/`, signing / build config, keys, privacy / licence texts. The session merges
  it itself once all checks are green and a second model read it (owner 2026-11-24; workflows and `tools/ci/`: see
  Standing approvals). Never without the owner: secrets / signing keys, outside contributions, anything red or unclear.
- Never commit map data, APKs or `local.properties` (one exception, owner 2026-12-23: the town list `towns.bin` from `tools/build_towns.py`, at most 3 MB).
- Never search from `/`, `~`, `/mnt` or `/media` (`find`, `bfs`, `fd`, `du`, `grep -r`, `locate`): the 3.6 TB disk
  `/mnt/DATEN` and the photo share stall donald. Search only in the repo or these known paths: routing + map data
  `~/onpath-routing/` (rd5 in `segments/`), cell builds `~/onpath-cells-work/`, tour POC `~/onpath-suggest-poc/` +
  `~/.cache/onpath-suggest-poc/`, private notes `~/onpath.private/`, other clones `~/Projects/work/onpath-owner|onpath-test`,
  POI pictures `~/Projects/work/poi-pictures/`, session worktrees `<repo>/.claude/worktrees/`, Gradle `~/.gradle/`
  (JDKs in `jdks/`), Android SDK `~/Android/Sdk`, emulators `~/.android/`, config `~/.config/onpath/`. A path not
  listed: ask, don't search. Give helpers exact paths.
- Ask the owner in your own chat (rules: `docs/team/owner-preferences.md`); still open when you stop → `docs/team/backlog.md`
  "Waiting for the owner". The owner's word to all = a line in the backlog's "For the roles".
- A word for the captain → backlog "For the captain" (`← [role] …`); never ask the owner to pass it on.
- Sub-agents that edit files work in their own git worktree; the main session merges, pushes and holds the claim.
- Work longer than ~2 minutes runs in a background agent; the chat stays responsive.

## Standing approvals (owner 2026-12-07; the auto-mode permission check reads this file too)
Done without asking the owner, on the hash the captain names:
- Planner ship of a green main hash to the TEST planner (map smokes as `docs/team/testing.md` asks).
- `after-train.yml` ships each green train on `main` to the TEST planner and makes its test build by itself, without a
  named hash (owner 2026-12-24); never production.
- Test build: a pre-release `test-<hash>` from a green main hash the captain read.
- `tools/ci/train.sh land`: fast-forward `main` to a train after the captain's go, CI green.
- The captain pushes changes only under `docs/team/` straight to `main`, in a gap between trains (never code, never
  `VISION.md` without the owner's word).
- Merging a pull request that changes only `.github/workflows/` or `tools/ci/`, after the captain's read, all checks green;
  no human review needed – unless it touches `release.yml`, a `secrets.` reference, an `environment:` or a deploy target.
Always the owner's own word in the conversation: `release.yml`, a push with `app/build.gradle.kts` or
`docs/release-notes/**`, Google Play, the production planner or map server, secrets and signing keys.
