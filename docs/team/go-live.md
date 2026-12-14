# Go-live structure: who gets which app from where

One page for the whole picture (owner 2026-12-06: "not only in our heads"). Details stay in the linked files; where they
differ from this page, this page holds the newer decision and the other file is to be corrected.

## The order

1. **Go-live release 0.18.20** (versionCode 1820, main 23a643432): on Google Play in the closed test, available to
   testers since 2026-12-12 (6 countries); the GitHub release v0.18.20 is „OnPath Test“.
2. **Now: the Play test moves to production** (owner 2026-12-12 „wir sollten das jetzt machen“): release 0.18.21 =
   0.18.20 + PR 35 (build type `play` → production map server and `plan.onpath.earth`) + the version, from the branch
   `release/0.18.21` (owner: „klein“). Order: production map server → copy Germany → production planner → Play internal
   test → promote to the closed test. Testers pair phone and browser once more. Plan: `/mnt/project-files/release-0.18.21/`.
3. Later, its own step: **public start** on Play.

## Two apps side by side (owner 2026-12-06 19:24 / 19:25 UTC)

In place since release 0.18.20.

| | OnPath (official) | OnPath Test (dev) |
| --- | --- | --- |
| id | `com.onpath.app` | `com.onpath.app.test` |
| comes from | Google Play (closed test, later public) | GitHub: releases `vX.Y.Z`; with the developer switch „Interne Updates“ also `test-<hash>` |
| updates | only through Play (Play forbids any own updater; build type `play`, `SELF_UPDATE = false`) | the app's own update button |
| folder on the phone | Documents/OnPath | Documents/OnPath Test |
| planner | `plan.onpath.earth` | `plan-test.onpath.earth` |
| data | the two apps share nothing: tours, maps, pairing are separate | |

Both can be installed on one phone. The test app is for the owner and the developers; testers use the Play app.

## Servers

| | Test | Production |
| --- | --- | --- |
| map server | rolled out by every push on `main` (`tools/cloud/**`, `tools/cells/**`, `tools/*.py`); OnPath Test | deployed again 2026-12-12, only by the owner's dispatch; the Play app from 0.18.21 |
| planner | `plan-test.onpath.earth`: every TEST ship (OnPath Test), own sync mailbox store | `plan.onpath.earth` (PR 58, env `production`, D1 `onpath-sync-production`): the Play app's planner, new only with a release on the owner's word |
| maps | only what development needs; no new areas (owner 2026-12-14: saves storage) | new areas are built on donald and uploaded straight to production, never through test; built on demand there as well |

The closed test runs on production from 0.18.21: a change of the map server or the planner reaches the testers only with a
release on the owner's word.

## Who does what

- **Owner only:** the Play Console (data safety, foreground services, testers), the first upload by hand, the upload
  key, every secret, every production deploy, the word "release".
- **donald:** the Play bundle (`tools/dev/play_bundle.sh`, needs a higher version number), the videos for the
  foreground-service declaration, the pre-releases.
- **HP:** the planner deploys.
- **Captain:** reads every branch, shows the list and the release notes, asks one last time.

## Testers who change from the GitHub app to the Play app

The internal testers pause; the closed group is not open yet. A phone with the GitHub build of `com.onpath.app` cannot
update to the Play build (other signature): back up („Jetzt alles sichern“), uninstall, install from Play,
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
