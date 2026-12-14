# Start – how a session on donald or HP works

Reading order: `CLAUDE.md` „Working together“. Computers and who sits where: [`../project.md`](../project.md).

The session on a computer is named after it: **donald**, **HP**. Both work from `main`; what the planner side keeps an
eye on: `cloud-plan.md`.

## How it runs
- The computer runs a **host**: `tools/dev/unit.sh run <name>` in the checkout (`claude remote-control`, spawn mode
  worktree, permission mode auto). A restart of the host reconnects its sessions.
- The project lead starts a thread on the computer for each order; it does the work itself and splits long steps over
  background agents in their own worktrees (`CLAUDE.md`). It works when an order or the owner's message arrives; it
  creates no scheduled task or `/loop` itself.
- When the context runs full: a handoff (state, open points, next step, hash) in the thread's last reply; a fresh thread
  starts from the repository.

## Who takes what (tags in `docs/team/backlog.md` "Next")
`[pixel]`, `[emu]`, `[karten]`, `[ram]` → donald · no tag → any unit that is free. The owner does not route:
an item said to the wrong session goes into the backlog for the right one.

## The round (for every order)
1. `git pull --rebase origin main`.
2. Owner's word: `docs/team/backlog.md` "For the roles" – a line with your tag → do it, then remove your tag (the line
   when no tag is left).
3. Claim under "In progress", push (`docs/team/working-agreement.md` §1).
4. Work on a branch: small green commits, `tools/ci/gate.sh`, push. Gradle only in a slot (`gate.sh` /
   `tools/dev/gradle_slot.sh`), devices only via `tools/dev/device.sh`, phone rules in
   `docs/team/owner-preferences.md` „The phones“.
5. UI change on one side (app or planner): the parity line (`owner-preferences.md` „App and planner alike“).
6. Done: the done report with the hash in your thread (guide §0); the branch reaches `main` after the captain's go,
   through the merge thread. Remove the claim.

Old branches go only with `tools/dev/prune_branches.sh`: `list` → one question box to the owner with exactly that list
("Alle löschen" / "Nein"; branches checked by hand marked as such) → on yes `delete [--by-hand "<why>"] <branches…>`,
then commit + push `docs/team/deleted-branches.md`. Never the bare git delete commands; `restore <branch>` undoes one.

**Before switching the computer off / when asked to stop:** push everything; half-done work on a `wip/<name>-<date>-<topic>`
branch.

## Questions to the owner
In your own chat as a question box (rules: `docs/team/owner-preferences.md`). Push first if the answer blocks you. Still
open when you stop → one line under "Waiting for the owner" in `docs/team/backlog.md` (who, date, question, recommendation).
Not urgent → take the recommendation, note it, go on.

## Never
Delete branches other than through `tools/dev/prune_branches.sh` after the owner's yes to the list; anything
`CLAUDE.md` „Standing approvals“ keeps for the owner's own word.
