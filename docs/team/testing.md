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

- **Texts by their key, never by their wording** (owner 2026-12-11): a test checks behaviour and reads every UI text
  through its key (app `Txt.s` / `Res.string`, planner `t()` / the web strings), never a wording typed into the test. A
  changed text must not break a test. `tools/ci/ui_text_in_tests.py` enforces it in the gate: a text from the strings
  (≥ 12 characters, two words, outside comments) inside a test's string literal is named; the 1447 written out before
  the check stand in `tools/ci/ui_text_baseline.tsv`, cleaned up after the release (until then a report, not red).
- **The full suite = functional end-to-end stories** (owner 2026-12-11): a few process chains a user really goes
  through, each told as a story (who, where, what they do, what they see), weaving many functions into one run – never a
  list of single requirements. Story first, technique and step ids after. It runs on the owner's word before a release,
  as real as possible: the Pixel 7, the TEST map server, the TEST planner in real Chrome; only walking is faked (mock GPS).
  One command (`tools/test/full-suite.sh`), no babysitting, a short report with one line per step; expected texts come
  from the strings, places from one config file, so a change is one line. The captain reads every test and the report.
- **A release is short** (owner 2026-12-11: „ein Release soll nicht so lange dauern“): the full suite runs once, in
  parallel to everything else on the release path (notes, bundle, pictures); a step that waits for something that does
  not come fails fast with the state it waited for, never hangs for minutes; after a fix only the steps it can break run
  again, never the whole suite; nothing touches the phone beyond its story.
- **Two groups for a release** (owner 2026-12-11): group 1 needs nothing from the owner and runs without him (CI, the
  suite without GPS loss and restart, notes, bundle, pictures); group 2 needs him (his test, unlocking, the restart,
  the release word, Play) – small, short, asked once as one bundle, never spread over the evening.
- **GPS loss and the phone restart run only on request** (owner 2026-12-11): flow 3's real GPS-gone / battery steps
  (`SUITE_GPS=1`) and the Pixel restart (`SUITE_REBOOT=1`, the owner beside the phone) are off by default; before every
  full run the captain asks the owner whether they run this time.

- **Only what the change can break.** Planner only → no app tests. App only → only the smokes that run shared code. One
  smoke changed → its group. Docs → the doc checks. Shared code (`core`, strings, `parity.json`) → both sides.
- **Everything runs once before something leaves:** before a pre-release, before a planner deploy, before a release – a
  full run on the head of `main`.
- **Nobody repeats what CI runs.** No local repetition of a CI smoke before a deploy.
- **Map smokes** (search, kept, poipin) run in CI (web.yml groups maps and kept, on the pre-release map cells); before every
  planner deploy they run once more on the laptop against the real map cells.
- **GPX import test set** (Chriss 2026-12-09): before every change to the GPX import (TrackToPlan, TrackCorridor, the
  import's callers) the laptop runs `tools/routing/jvm-test/GpxImportCheck.kt` over the owner's sample tours in
  `external-docs/` (git-ignored, private – never into the repo, tests or pictures), in both ways: the JVM check and the
  real planner import (`web/app/test/gpx-import-check.mjs`), with equal numbers. A day tour follows its track ≥ 99 %, or
  every deviation is a spot where the map has no legal way for the activity (shown red); no straight leg where a way
  exists; plan length at most +3 % outside such spots; no leg under 75 m. The table before / after goes to the captain.
  Never dropped for speed. `routes` runs in CI (group lang).
- **A red run is looked at, never just started again.** One exception: the red test is in the list of known flaky tests
  and no branch of the train touched it → exactly that job runs once more. Red again = a real bug; the train stops.
  Every such case is counted in the flaky item. Never for class 1 (recording, storage, sync, migrations): a red test there
  is always looked at first, also when it is in the list.
- **A flaky test is repaired, not hidden:** a controlled clock instead of measured time, waiting for the event instead of
  a fixed pause; where the order of two things is really open, first check whether the app handles it – if not, it is a
  bug. Never: `@Ignore`, a wider bound, an automatic retry rule. The forms that flaked so far, and their repair:
  wait for a state, never read at a fixed moment; wait for „at least“, then check „exactly“; „closed“ means cancel and
  join; every timeout prints the state it waited for; clear a field as a user does (✕), not by `fill('')`.
- **How a planner smoke waits:** every click waits by itself for a drawing page (`test/drawing.mjs`, hooked in for every
  smoke; software GL under load draws one frame in seconds); a state that comes is polled for everything its check reads
  (`waitUntil` / `waitTrue`); a fixed pause only where a state must stay off, marked `// stays off: …`. A new or changed
  smoke passes once in slow mode (`SMOKE_CPU_SLOW=4`, web.yml dispatch input `slow`) before its merge.
- MapLibre line-dasharray is not painted on the emulator (SwiftShader); a pixel check on dashed lines runs on a real phone only (2026-12-11, Pixel 7 vs emulator).
- **A Robolectric test with `@Config(sdk = …)` never shares a fork with Paparazzi:** it breaks layoutlib („Failed to
  init Bridge“) and turns hundreds of picture tests red. Write logic tests as plain JVM tests with injected functions.
- **On a device only the affected flows.** The chain and the newcomer run only before a release and on request.
- **Never push docs to `main` while a train is in CI** (it breaks the fast-forward).
- A release, a planner deploy, production: only with the owner's word.

## What the tests are worth (measured 2026-12-06/07, about 20 trains)

| Found real faults before `main` | Cost time only (test-side, repaired) |
| --- | --- |
| areas-smoke: the neighbour request left the bar empty; parity-smoke: a lost no-break space wrapped „2 h 15 min“; every red-first test of a fix | RealLife, PoiTilesRebuild (2×), CellReuse, MapAreaNetworkLost, cells „E generation“, ui-smoke #sheetTab, routes-smoke „Alle“, import-smoke Cancel, kept-smoke empty field, sync-smoke tooltip |
| Monkey on the emulator: a crash in the system long screenshot, an address-database leak | E2E without map drawing: measured no gain, not used |
| The captain's eye on real pictures: the GPX track under the plan was not visible; a picture script faked the deviation | |

- All repaired flaky tests ran real threads or a software-drawn browser against the wall clock. The rules above are the result.
- One class-1 case stays open and is never repeated: sync-smoke „after a reload … Save not dark“ (once; diagnosis in the
  test, flaky item).
- Weakest place: „looks right“ on a real map. Pictures are generated from the real code path only, and the captain looks at
  them before the owner does.
- Proposals for the owner (nothing deleted without his word): MapCells tests on a virtual clock like RealLifeTest; no test
  is proposed for deletion.

## Who

The captain keeps this page. A new rule about testing goes here first, then into the role sheets.
