# One check ships – a small change in 15–20 minutes, fewer tokens (2026-12-06)

**Owner 2026-12-06 14:20–14:38 UTC:** „so kann ich nicht weiter privat entwickeln … 15–20 min sind Ziel“; tokens down,
the control central; „das aktuelle Release bauen wir noch so, wie es jetzt läuft … Punkt 1 bis 4 vorbereiten und
komplett vom Captain absegnen lassen. Nur bei dringenden Fragen möchte ich noch eingreifen.“
**State:** prepared on branch `claude/project-thread-9hsii7` (thread „Entwicklungsablauf auf 15–20 Minuten bringen“).
Nothing takes effect before the current release; the captain reads and decides each package. Concept with all numbers:
the doc „Kleine Änderung in 15–20 Minuten – Konzept“ (linked in that thread).

## Measured (one real change: tour limit 500, decision 13:21 → planner live ~14:54 UTC = 93 min)
| Block | Minutes |
| --- | --- |
| Queue: HP busy with two other orders; branch waits for two other branches on main (same files) | 24 |
| Build + local smokes + gate | 18 |
| Measurement the owner asked for first | 6 |
| Captain review | 2 |
| CI: branch, train head, main, deploy run – four runs of ~17–19 min on nearly the same code | ~36 on the path |
15 coordinator messages to HP in those 93 min. Pre-release by hand on donald: 24–28 min more.

Tokens (session data, list prices): captain since 28.11. 385 $, 861 M tokens read vs 2 M written, 345 k context read on
every wake; merge thread 75 $ since 02.12.; coordinator 19 $ in one day. Nearly all of it is context re-read on each
wake, not work. The weekly limit already shows „allowed_warning“. donald / HP usage is not visible from the cloud.

## Package 1 – tools (one workflow PR, on the branch)
- `.github/workflows/planner-ship.yml`: deploys the `web-build` artifact of the green Web planner run that covers a main
  commit (`tools/ci/green_run.sh`); no second run of the same checks (−17 min). Test planner only; same secrets as web.yml.
  `.github/actions/deploy-planner` takes `run-id` + `github-token` (empty = the run's own artifact, as before).
- `.github/workflows/prerelease.yml` („Test build“): `test-<hash>` from a main commit with a green unit run: debug APK,
  test key, test map server, `base: <versionName> (<versionCode>)`, prerelease, never latest, pushes nothing (−23 min;
  the Pixel 7 check on donald follows after the link instead of before).
- `web.yml` smokes on 9 machines balanced by measured medians (~7–8 min a job); `robust-smoke` its own step.
  `link` (phonelink alone) stays ~11 min until package 2 fixes its waits.
- Checkable only after the merge (a dispatch needs the file on main): `Planner ship` with `dry_run`, then one real test.

### The gap: the four map smokes (captain 2026-12-06 ~15:53 CET)
`search-`, `kept-`, `poipin-` and `routes-smoke` run in no CI (web.yml comment above `smokes:`), only locally through
`web/parity/check-web.sh` – a regression went live on 06.12. this way (routes: the list empty for a moment after the
filter ×). Measured on HP (df3d31554, each alone): search 89 s, kept 152 s, poipin 94 s, routes 44 s ≈ 6.5 min in a row;
most of it is the page start (engine + first map) per context, fixed pauses 22 s in search.
Proposal (the captain decides):
1. `routes-smoke` into web.yml now, in group `lang` (+44 s): it already runs without a cell store (`dataDir` null →
   the picture check only asks for the line, not the map under it).
2. `search`, `kept`, `poipin` need the Meran cells. Two ways:
   a. CI gets them: a weekly cached download of the Meran cells from the test map server, like the rd5 segments. It
      needs a read-only map key as a **repository** secret – the `test` environment only serves `main`, so branch and
      train runs would not get it. Only Chriss sets secrets (~2 min). Then the three go into two groups (~+2 min each).
   b. Until then a fixed local run before every planner deploy, **started on the train head while CI runs**
      (HP, the three smokes on two contexts ≈ 4 min), so it costs no waiting time; the deploy waits for its green line
      in the train thread. Never repeated after CI.
   Recommendation: 1 now, b at once, a once Chriss set the secret; then b ends.

### After the merge (captain's second reading, 2026-12-06 16:06 CET: approved, merge only on his word after the release)
- The first `Planner ship` run is a `dry_run`; its result goes to the captain before a real deploy. A planner deploy still
  needs Chriss' word or his standing pre-approval.
- `prerelease.yml` publishes without a device check. Until the E2E runs without map drawing stand, donald installs every
  `test-<hash>` once on the Pixel 7 (start, map, one plan) before Chriss gets the link.
- Known gap: search-, kept- and poipin-smoke stay out of CI (above); before every planner deploy they are a must on HP
  until a cell store is in CI.

## Package 2 – flaky tests (orders for after the release; red runs 29.11.–06.12.)
| Test | Red | Evidence | Likely cause |
| --- | --- | --- | --- |
| phonelink-smoke „routing data fails“ (4 cases) | never red, but 4 × 124 s | run 47657923995 | `routed()` waits 120 s: after an aborted segment the page shows none of the matched texts. Product question first: what does the user see then, and for how long? Then wait for that end state, and check it |
| robust-smoke „long plan: the time left once it can be estimated“ | 3 (main) | f99fb3ee1, f6a18800e, a8775b599 | timing of the estimate on a slow runner |
| core `NoStaleDownloadsTest` (:71, :106) | 3 | e80b07aab, 2c1c94dba, 78901997c | race: download starts before `keepCorridor`; `Thread.sleep(200)` |
| state `MapAreaNetworkLostFlowTest` :132/133 | 2 | ee5142d14, c9b69d733 | timing (known wobbler) |
| sync-smoke „Save with a new name renames the open route“ | 1 (main, green on its branch) | 7fbcea330 | unknown – green and red on the same commit |
| core `RouterClassCheckTest` :162, areas-parity B2 | 1 each | 9332c7595, 27808810a | known wobblers |
Rule stays: never loosen or skip a test to get green; a timing test gets a real wait for the state, not a longer sleep.

## Package 3 – how we work (proposed text, the captain decides and writes it into his guide / role sheets)
1. **Small-change lane.** A change on one side, no sync / storage format / routing core: one thread from order to
   „ready to ship“; the captain reads the diff while CI runs; go = merge. Others keep today's way.
2. **One check counts.** The run on the train head is the check; main moves by fast-forward to exactly that commit; deploy
   and test build ship that run's artifacts. No local repeat of what CI runs (local only for what CI cannot: map-store smokes).
3. **The train.** Branches with a go ride together every ~20 min (`tools/ci/train.sh build/land`); red → the branch that
   broke steps off, the rest rides again. Hot files: one branch at a time, as today.
4. **Fewer wakes.** No status-only messages between threads; one order with all points, one done report. The coordinator
   relays results, not progress. Questions to the owner only for what the vision does not settle.
5. **Small contexts.** A thread hands over and a fresh one starts at ~150 k context (today 240–345 k); the board stays
   under 10 KB.
6. **Where work runs (owner 2026-12-06 „gut“, a fixed table, no weighing per case).**

   | What | Where |
   |---|---|
   | The check whether something may ship | CI, one run on the train head |
   | Test build (`test-<hash>`) and planner deploy | from exactly that run (`prerelease.yml`, `planner-ship.yml`) |
   | Everything on a phone (install, Pixel 7 check, chain) | donald – installs, does not build for it |
   | Quick builds while developing | HP (warm Gradle), donald when HP is busy |
   | Emulator | the nightly E2E in CI; by day at most one, on donald |
   | search-/kept-/poipin-smoke | HP, on the train head while CI runs, before a planner deploy (until a cell store is in CI) |

## Package 4 – tokens (on the branch / for the captain)
- `tools/ci/pruefschein.sh [commit]`: every run on a commit in a few lines, red jobs with their FAIL lines. Every role
  reads this instead of logs.
- `tools/ci/train.sh`: the merge thread's work as a script (waiting costs no tokens); later possibly a scheduled workflow.
- Board: `docs/team/board.md` is 128 KB, of which lines 54–end (124 KB) are history from 27./28.11. Proposal: move them to
  `docs/team/board-archive-2026-11.md`; the board keeps ~4 KB. The captain alone edits the board.

## The captain's reading (2026-12-06 ~15:50 CET)
- **Package 4, board:** done – `board.md` is 4.6 KB, the history lives in `board-archive-2026-11.md`.
- **Package 3:** points 1–5 accepted as the way of working from the next release; the captain writes them into
  `captains-guide.md` and the role sheets after the current release is out.
- **Package 1:** a workflow change – it goes as a pull request with green checks and the captain's second reading,
  after the current release (the owner: this release is built the way it runs now). Not read yet.
- **Package 2:** orders to the laptop after the release; the product question of „routing data fails“ (what does the
  user see, for how long) is the captain's to settle first.

## Measured after the merge (2026-12-06 evening)
- phonelink-smoke 11.3 → 5.8 min (`test/phonelink-notice-wait` 908339cc2): the four „routing data fails“ cases waited on
  `#summary`/`#status`, the grey line of missing data is in `#infoline`; now each checks that line within 30 s.
- E2E without map drawing (`test/e2e-without-map-drawing` 44f8d7861, not merged, kept as evidence): per shard 12.1 / 10.6 /
  14.5 / 16.7 min against 13.1 / 11.1 / 13.9 / 14.3 drawn – noise; the E2E map package is tiny. The time is in the tests'
  own waits: 139 fixed `pause(...)` ≈ 250 s plus 3 s after each map start → own item after the release (captain).
