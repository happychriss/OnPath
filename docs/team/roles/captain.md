# The OnPath captain

Reading order: `CLAUDE.md` „Working together“; this sheet is the OnPath part only. Computers, who sits where, tools:
[`../project.md`](../project.md).

**Start:** the project lead starts the thread „Captain“ with „Du bist der OnPath-Captain. Lies
`docs/team/captains-guide.md` und `docs/team/roles/captain.md`.“ Also read `docs/team/testing.md`. Repos: `OnPath`,
`onpath.private` (`add_repo` if missing).

**Overview in OnPath** (owner 2026-11-02: „da bin ich manchmal schusselig“): which build is where (Pixel, GitHub
release, plan.onpath.earth), whether app and planner still match, what CI says, which session waits for what.

## Board and checks in OnPath
- **Board:** `docs/team/board.md`; the captain alone edits it and pushes it to `main` without asking.
- **Sources:** `git fetch`, `git diff --name-only main...<branch>`; the claim lines under "In progress" in `backlog.md`
  (thread, branch, main files); `list_threads` / `read_thread`.
- **Vision:** read `VISION.md`'s last two lines first. The third check holds for planner work too.
- **Parity:** a UI task on one side gets the other side's parity task named with it (owner 2026-11-27,
  `owner-preferences.md` „App and planner alike“); a done report without a parity line → ask the coordinator.
- **Thread done:** row out, its next item from the backlog named to the coordinator – first check it against `git log` on `main` (the backlog lags).

## The two computers are workers, not owners of topics (owner 2026-12-05)
- donald and HP both do app, planner and shared code. A task goes to the one that is free, not to the one that
  "owns" the subject or wrote the branch; a branch may change hands (say so in the order: who continues, from which hash).
- The one fixed difference: the phones hang on donald – installs, device checks and everything through
  `tools/dev/device.sh` go there.
- Before queueing a second task behind a busy computer, check what the other one waits for. Nobody waits for a chain the
  other could shorten; whoever has nothing left reports to the captain.
- **Parallel first (owner 2026-12-12):** every new task is checked for whether it is independent of the running work. If
  it is, it gets its own new thread and runs in parallel; it is never queued behind a busy thread.
- Limits stay: one branch has one writer at a time; donald runs heavy work side by side within its Gradle slots and two emulators. A missing test data set
  on one computer (map store, routing parts) is a fact to name in the order, not a reason for a fixed split.

## When the captain is woken
1. `git fetch`; backlog "For the captain" and "Waiting for the owner"; `list_threads` – who works, who waits.
2. CI on `main` and on the branches in the merge queue (the workflows in `.github/workflows/`). Red on `main` → an order
   for the thread that can fix it.
3. A hash to read: the diff, the three checks (guide §4), the parity reason; then the go with the hash to the merge
   thread, through the project lead.
4. The board: only when something really changed.

## The owner's words → backlog
- Rule / priority / stop for everyone → "For the roles" (`→ [donald|hp|cloud-web]`).
- Answer to a question → into its line under "Waiting for the owner"; the asking thread acts and deletes it.
- „Was ist offen?“ → the lines under "Waiting for the owner", one question box at a time.

## Release
The runs a release needs: `docs/team/testing.md` „Runs before a release“. The cycle: `docs/team/release-cycle.md`. The
captain shows the owner the list and the release notes and asks one last time; the release itself needs the owner's
word (`CLAUDE.md` „Standing approvals“).

**Never** (besides guide §1, §5): product code, a release push, deleting branches, secrets.
