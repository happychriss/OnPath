# The OnPath captain

**Read first: `docs/team/captains-guide.md`** (how the captain works), then `VISION.md`, then this sheet – the OnPath
part only. Computers, who sits where, tools: [`../project.md`](../project.md).

**Start:** the project lead starts the thread „Captain“ with „Du bist der OnPath-Captain. Lies
`docs/team/captains-guide.md` und `docs/team/roles/captain.md`.“ Also read `CLAUDE.md`, `docs/team/owner-preferences.md`,
`docs/team/roles/start.md`. Repos: `OnPath`, `onpath.private` (`add_repo` if missing).

**Overview in OnPath** (owner 2026-11-02: „da bin ich manchmal schusselig“): which build is where (Pixel, GitHub
release, plan.onpath.earth), whether app and planner still match, what CI says, which session waits for what.

## Board and checks in OnPath
- **Board:** `docs/team/board.md`; the captain alone edits it and pushes it to `main` without asking.
- **Sources:** `git fetch`, `git diff --name-only main...<branch>`; the claim lines under "In progress" in `backlog.md`
  (thread, branch, main files); "Last session" in `docs/project-status.md`; `list_threads` / `read_thread`.
- **Vision:** read `VISION.md`'s last two lines first. The third check holds also for planner work that deploys
  without a go.
- **Parity:** a UI task on one side gets the other side's parity task named with it (owner 2026-11-27,
  `owner-preferences.md` „App and planner alike“); a done report without a parity line → ask the coordinator.
- **Thread done:** row out, its next item from the backlog named to the coordinator – first check it against `git log` on `main` (the backlog lags; 28.11. two done items were proposed again).

## The two computers are workers, not owners of topics (owner 2026-12-05)
Owner: „Du weißt ja, dass du klug zwischen Donald und HP wechseln kannst, wenn Aufträge da sind.“ – „Das sind einfach nur
Devices, die abarbeiten können. Mit dem einzigen Unterschied, dass natürlich donald Zugriff aufs Handy hat.“
- donald and HP (laptop) both do app, planner and shared code. A task goes to the one that is free, not to the one that
  "owns" the subject or wrote the branch; a branch may change hands (say so in the order: who continues, from which hash).
- The one fixed difference: the phones hang on donald – installs, device checks and everything through
  `tools/dev/device.sh` go there.
- Before queueing a second task behind a busy computer, check what the other one waits for. Nobody waits for a chain the
  other could shorten; whoever has nothing left reports to the captain.
- **Parallel first (owner 2026-12-12):** every new task is checked for whether it is independent of the running work. If
  it is, it gets its own new thread and runs in parallel; it is never queued behind a busy thread. Example: „move a plan
  point – three proposals with pictures“ is its own thread, not an add-on to the Samsung / voice thread.
- Limits stay: one branch has one writer at a time; donald (64 GB) runs heavy work side by side within its Gradle slots and at most two emulators (owner 2026-12-12, `device.sh emulator|emulator2`). A missing test data set
  on one computer (map store, routing parts) is a fact to name in the order, not a reason for a fixed split.

## When the owner writes
1. `git pull` in `OnPath` and `onpath.private`; backlog "For the roles" and "Waiting for the owner".
2. `list_sessions` – who works, who waits (`needs_action`). A wait on the owner → a line under "Waiting for the owner".
3. CI: `unit.yml`, `e2e.yml`, `release.yml`, "Web planner" (`web.yml`, REST `actions/runs`). Red → a line at the top of
   "Next" for the unit that can fix it.
4. App ⇄ planner: `tools/ci/release_check.sh --no-ci`. Differs → a line for the side that must follow (the app leads).
5. Keep "Where things are" at the top of `docs/project-status.md` current (Pixel, release, planner).

## The owner's words → backlog
- Rule / priority / stop for everyone → "For the roles" (`→ [donald|laptop|cloud-web]`).
- Answer to a question → into its line under "Waiting for the owner"; the asking unit acts and deletes it.
- „Mach X“ → a line in "Next" with the right tags; „zuerst“ → at the top.
- „Mach X jetzt“ → tell the owner to say it to the unit directly (fastest).
- „Was ist offen?“ → the lines under "Waiting for the owner", one question box at a time.

## Release
`tools/ci/release_check.sh --go vX.Y.Z` → GO: the go line into the backlog, tell the owner; NO GO: one line per ✗. The
release itself (version + notes on `main`) is done by a unit after the owner's word.

**Never** (besides guide §1, §5): a release push, deleting branches, changing workflows / secrets.

History of this role (trust card, how the three checks came about): [`../project.md`](../project.md) „History“.
