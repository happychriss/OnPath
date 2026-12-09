# Go-live structure: who gets which app from where

One page for the whole picture (owner 2026-12-06: "not only in our heads"). Details stay in the linked files; where they
differ from this page, this page holds the newer decision and the other file is to be corrected.

## The order

1. **Sammelversion** (the owner's word, 2026-12-06 19:19 / 21:55 UTC – a version, not a release): one pre-release `test-<hash>` + one planner deploy, phone and
   planner consistent, with everything of the question round (`items/2026-12-06-owner-test-findings.md`).
2. **The owner tests it** in one go.
3. **Go-live release** (owner 2026-12-06 21:55 UTC): the first release, through Google Play to the closed group (not
   through GitHub any more), on his word. Before it: „OnPath Test“ (PR 39), the Play bundle, the videos for the
   foreground services, his steps in the Play Console.
4. Later, its own step: **public start** on Play, with the production servers.

## Two apps side by side (owner 2026-12-06 19:24 / 19:25 UTC)

Introduced **with the Play release**, not before. Draft pull request by the go-live thread; merged only with the release.

| | OnPath (official) | OnPath Test (dev) |
| --- | --- | --- |
| id | `com.onpath.app` | `com.onpath.app.test` |
| comes from | Google Play (closed test, later public) | GitHub: releases `vX.Y.Z`; with the developer switch „Interne Updates“ also `test-<hash>` |
| updates | only through Play (Play forbids any own updater; build type `play`, `SELF_UPDATE = false`) | the app's own update button |
| folder on the phone | Documents/OnPath | its own folder (name: open, the owner chooses) |
| planner | `plan.onpath.earth` | `plan-test.onpath.earth` |
| data | the two apps share nothing: tours, maps, pairing are separate | |

Both can be installed on one phone. The test app is for the owner and the developers; testers use the Play app.

## Servers

| | Test | Production |
| --- | --- | --- |
| map server | rolled out by every push on `main` (`tools/cloud/**`, `tools/cells/**`, `tools/*.py`) | deployed 2026-12-05, only by the owner's dispatch; no app points to it yet |
| planner | today at `plan.onpath.earth`; deploy only with the owner's word; moves to `plan-test` at the public start | does not exist yet; gets `plan.onpath.earth` |
| maps | Germany complete | empty; Germany is copied shortly before the public start |

**The closed test on Play needs no production** (owner 2026-12-05 14:20 UTC): the Play build is made from `main` and runs
on the test map server. The pull request that points build type `play` to production (PR 35) waits for the public
start. (`release-cycle.md` still says "closed test on the production map server"; that is older.)

## Who does what

- **Owner only:** the Play Console (data safety, foreground services, testers), the first upload by hand, the upload
  key, every secret, every production deploy, the word "release".
- **donald:** the Play bundle (`tools/dev/play_bundle.sh`, needs a higher version number), the videos for the
  foreground-service declaration, the pre-releases.
- **HP:** the planner deploys.
- **Captain:** reads every branch, shows the list and the release notes, asks one last time.

## Testers who change from the GitHub app to the Play app

The internal testers pause; the closed group is not open yet. A phone with the GitHub build of `com.onpath.app` cannot
update to the Play build (other signature): back up („Alle jetzt sichern“), uninstall, install from Play,
„Wiederherstellen“, pair again. Walk this way once before any tester is told; never name "uninstall" before it is in
the tester note. Details: `items/2026-12-05-production-map-server-first-rollout.md`, last section.

## Routing profiles frozen (captain 2026-12-09)

From main 4f1e5fba0 until go-live the routing profiles are frozen: `lookups.dat`, the four `.brf` in
`app/src/main/assets/brouter/` and WayClass `VERSION` / `GOOD`. Their fingerprint is **`2-470dd5e2c5d29ad9`**
(`RouterClassHash.FROZEN`). Why: every map cell carries the fingerprint of the profiles its allowed / forbidden ways were
made with; an app with another one asks for the cell again (`RouterClassCheck`), so a profile change after the
pre-build makes every phone load its maps a second time.

- Maps are pre-built with exactly this fingerprint; the go-live app comes from a state with exactly this fingerprint.
- `RouterClassHashTest.shippedProfilesHaveTheFrozenFingerprint` turns red on any profile change that moves the hash
  (comments and blank lines do not count). `tools/dev/publish_area.sh` refuses a pipeline with another fingerprint and
  rebuilds a published cell whose manifest names another one (`other-wayclass`).
- A later profile change needs the captain's go with its cost (cells × MB loaded again); then `FROZEN` moves with it on
  purpose. Before go-live: none.

## Where the details are

- The Play build, the bundle script, the upload: `docs/play-build.md`
- The cycle (chain, newcomer run, pre-releases, two approvals later): `docs/team/release-cycle.md`
- How we test (risk classes, the order of a change, the rules): `docs/team/testing.md`
- Production: what a first rollout needs and the owner's decisions: `items/2026-12-05-production-map-server-first-rollout.md`
- Step-by-step instructions for the owner: private repo, `auftraege/go-live-produktion.md`
