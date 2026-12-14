# OnPath – the project sheet

**Read first: `docs/team/captains-guide.md`** (how we work – roles, loop, board, the three checks, the vision, working
with the owner), **then `VISION.md`** (what we build). This sheet is the OnPath part the guide leaves to the project:
computers, who sits where, tools, hot files, parity, release, map build, repos. Each role's own sheet is in
[`roles/`](roles/README.md); how to ask the owner and his standing permissions are in
[`owner-preferences.md`](owner-preferences.md).

## The product
Offline hiking and biking app for Android (Kotlin, Compose, MapLibre, BRouter) plus the browser planner (`web/` on
`main`, served at plan.onpath.earth). Owner: Chriss (`happychriss`). Priorities and code rules: `CLAUDE.md`.
Requirements with stable IDs: `docs/requirements.md`. Product decisions: `docs/project-status.md` "Decisions" and the
design documents in `docs/design/`.

## The Claude project
- **Project lead** = the coordinator in the Claude project chat ([`roles/projektleiter.md`](roles/projektleiter.md)).
- **Captain** = one cloud thread, always named **„Captain“** ([`roles/captain.md`](roles/captain.md)); it keeps
  [`board.md`](board.md).
- **Merge thread** = one cloud thread that brings branches with the captain's go to `main`
  ([`roles/merge.md`](roles/merge.md)).
- **Role threads** = Remote Control sessions on donald or HP, or cloud threads. Every other thread is renamed after its
  current or main task, with the computer in brackets – „… (donald)“, „… (HP)“.
- Language: German toward the owner; the documents in the repo are English.

## The computers
donald and HP are workers, not owners of topics: a task goes to the one that is free (`roles/captain.md`). Order for a
new task: donald, then HP, the cloud last.

| Computer | RAM | What it has |
| --- | --- | --- |
| **donald** | 64 GB | Android builds with a device, two emulators, the test phone (**Pixel 7 over adb**), map builds (cells) |
| **HP** | 16 GB | the planner deploy to the test server; the map smokes against the real map cells |
| cloud | – | reading, docs, reviews, GitHub – **no Android build**, no routing data |

## Who sits where
Everything on the computers lives under `/home/development/Projects/work/`.

| Session | Runs on | Folder / repos | Reads |
| --- | --- | --- | --- |
| **donald** | donald, Remote Control host | `onpath-app` (`main`) | [start.md](roles/start.md) |
| **HP** | HP, Remote Control host | `onpath-plan` (`main`) | [start.md](roles/start.md) + [cloud-plan.md](roles/cloud-plan.md) |
| **project lead** (coordinator) | the Claude project chat | – | [projektleiter.md](roles/projektleiter.md) |
| **captain** | cloud thread | all, mostly read-only; keeps [board.md](board.md) | [captain.md](roles/captain.md) |
| **merge thread** | cloud thread | `OnPath` | [merge.md](roles/merge.md) |
| **cloud threads** (one task each; website and marketing: cloud-web) | cloud | by the task; cloud-web: `onpath.earth`, `onpath.private` | the order; [cloud-web.md](roles/cloud-web.md) |

Rule: one session per computer folder; helpers use their own worktrees.
Backlog tags = session names (`[donald]`, `[hp]`, `[cloud-web]`, `[captain]`). Item tags: `[pixel]`, `[emu]`,
`[karten]`, `[ram]` → donald (`roles/start.md`).

## Tools
- `tools/ci/gate.sh` before every push; other Gradle runs only in a slot: `tools/dev/gradle_slot.sh -- ./gradlew …`
  (`working-agreement.md` §4).
- Emulator and Pixel only through `tools/dev/device.sh emulator|emulator2|pixel -- <command>` (at most two emulators); phone rules in
  `owner-preferences.md` "The phones".
- Remote Control host of a computer: `tools/dev/unit.sh run <name>` (`roles/start.md`).
- E2E: one test locally, big runs on GitHub with `tools/ci/e2e_github.sh` (`working-agreement.md` §6).
- App ⇄ planner equal (routing, sync, shared files): `tools/ci/release_check.sh` (`testing.md`).
- Old branches only with `tools/dev/prune_branches.sh` after the owner's yes (`roles/start.md` round step 4).
- Cloud session: `tools/cloud/session_setup.sh` once.

## Hot files and ownership
- The current hot files (several threads touch them) are listed at the top of [`board.md`](board.md); rule (owner
  2026-11-27): new UI goes into its own file.
- Generated files and how to resolve their conflicts: `working-agreement.md` §3. Who owns which area by default:
  `working-agreement.md` §2.

## Parity app ⇄ planner
App and planner alike (owner 2026-11-27, `VISION.md`); every UI change on one side gets a parity line for the other
side; ridden tours stay phone-only. The rule: `owner-preferences.md` „App and planner alike“. Mirrored files:
`web/parity.json`, `node web/parity/check.mjs` (`roles/cloud-plan.md`).

## Release and deploy
What needs the owner's word and what is done on a standing approval: `CLAUDE.md` „Standing approvals“ – the one place.
The app release flow: `.claude/rules/release.md`; the cycle and the two apps: [`release-cycle.md`](release-cycle.md),
[`go-live.md`](go-live.md).

## Map build
Map builds (cells) run on **donald**. A paused map build is resumed there with
`systemctl --user stop onpath-germany-pause`.

## Repos and the private rule
- `happychriss/OnPath` – app and planner, **public**.
- `happychriss/onpath.earth` – the finished website, **public**.
- `happychriss/onpath.private` – private notes, marketing, ideas, Google Play texts, website planning. Nothing from it
  is copied into a public repo (`working-agreement.md` §5, `roles/cloud-web.md`).
