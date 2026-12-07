# How we test – the rules on one page

Owner 2026-12-05 / 2026-12-06 („risikobasiert, nicht zu Tode testen“, „wir wollen intelligent testen“, „diese Maßnahmen
sollen immer gelten“). The goal: a small change is live in 15–20 minutes, and nothing a user depends on breaks.
Where another file differs from this page, this page holds the newer rule. Details: `working-agreement.md` §4–6,
`release-cycle.md`, `items/2026-12-06-one-check-ships.md`, the known flaky tests `items/2026-11-24-flaky-tests.md`.

## What is tested how (risk first)

| Class | What | How |
| --- | --- | --- |
| 1 „must never happen“ | a lost track, a crash, lost or mixed tours, sync, storage formats and migrations, the recording | full tests, never deleted, never loosened |
| 2 the user's ways | plan, save, sync, navigate, load maps | flows (one test = one way of a user, with realistic fakes) |
| 3 „looks right“ | texts, layouts, pictures | samples only |

New tests are written as flows. A field bug in a core feature first gets a test that shows it, then the fix.

## The order of a change

1. **On the branch:** `tools/ci/gate.sh` – it picks the tests from the changed files. Not more, not everything.
2. **The captain reads** the diff (while CI runs, not after it) and gives the go with the hash.
3. **The train:** the merge thread puts the branches with a go on one head; one CI run; green = fast-forward to `main`.
   Several branches = one head, one run.
4. **From the same green run:** the planner deploy and the pre-release. Nothing is built or tested a second time for them.
5. **After shipping:** the device round (emulator, test phone) and the owner's own test.

## Rules that always hold

- **Only what the change can break.** Planner only → no app tests. App only → only the smokes that run shared code. One
  smoke changed → its group. Docs → the doc checks. Shared code (`core`, strings, `parity.json`) → both sides.
- **Everything runs once before something leaves:** before a pre-release, before a planner deploy, before a release – a
  full run on the head of `main`.
- **Nobody repeats what CI runs.** No local repetition of a CI smoke before a deploy.
- **Three map smokes** (search, kept, poipin) do not run in CI yet: before every planner deploy they run on the laptop.
  Never dropped for speed. `routes` runs in CI since 2026-12-06 (group lang). (To do: bring the three into the one run.)
- **A red run is looked at, never just started again.** One exception: the red test is in the list of known flaky tests
  and no branch of the train touched it → exactly that job runs once more. Red again = a real bug; the train stops.
  Every such case is counted in the flaky item. Never for class 1 (recording, storage, sync, migrations): a red test there
  is always looked at first, also when it is in the list.
- **A flaky test is repaired, not hidden:** a controlled clock instead of measured time, waiting for the event instead of
  a fixed pause; where the order of two things is really open, first check whether the app handles it – if not, it is a
  bug. Never: `@Ignore`, a wider bound, an automatic retry rule.
- **On a device only the affected flows.** The chain and the newcomer run only before a release and on request.
- **Never push docs to `main` while a train is in CI** (it breaks the fast-forward).
- A release, a planner deploy, production: only with the owner's word.

## Who

The captain keeps this page. A new rule about testing goes here first, then into the role sheets.
