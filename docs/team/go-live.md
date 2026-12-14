# Go-live structure: who gets which app from where

One page for the whole picture. Details stay in the linked files; where they differ from this page, this page holds and
the other file is to be corrected.

## Where we are

The Play app is in the **closed test**, on the production servers. Next, as its own step: the **public start** on Play.

## Two apps side by side (owner 2026-12-06)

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
| map server | rolled out by every push on `main` (`tools/cloud/**`, `tools/cells/**`, `tools/*.py`); OnPath Test | only by the owner's dispatch; the Play app |
| planner | `plan-test.onpath.earth`: every TEST ship (OnPath Test), own sync mailbox store | `plan.onpath.earth` (env `production`, D1 `onpath-sync-production`): the Play app's planner, new only with a release on the owner's word |
| maps | what is there; no new areas (saves storage) | new areas are built on donald and loaded straight to production, never through test; built on demand there as well (owner 2026-12-14) |

The closed test runs on production: a change of the map server or the planner reaches the testers only with a
release on the owner's word.

## Who does what

- **Owner only:** the Play Console (data safety, foreground services, testers), the first upload by hand, the upload
  key, every secret, every production deploy, the word "release".
- **donald:** the Play bundle by hand when needed (`tools/dev/play_bundle.sh`, needs a higher version number), the
  device checks.
- **HP:** the planner deploys.
- **GitHub:** the Play upload after a release (`play.yml`, `docs/play-build.md`).
- **Captain:** reads every branch, shows the list and the release notes, asks one last time.

## A phone that changes from a GitHub build of `com.onpath.app` to the Play app

It cannot update to the Play build (other signature): back up („Jetzt alles sichern“), uninstall, install from Play,
„Wiederherstellen“, pair again. Never name "uninstall" to a tester before it is in the tester note.

## Routing profiles are frozen

The routing profiles are frozen: `lookups.dat`, the four `.brf` in `app/src/main/assets/brouter/` and WayClass
`VERSION` / `GOOD`; their fingerprint is `RouterClassHash.FROZEN`. Why: every map cell carries the fingerprint of the
profiles its allowed / forbidden ways were made with; an app with another one asks for the cell again
(`RouterClassCheck`), so a profile change makes every phone load its maps a second time.

- `RouterClassHashTest.shippedProfilesHaveTheFrozenFingerprint` turns red on any profile change that moves the hash
  (comments and blank lines do not count). `tools/dev/publish_area.sh` refuses a pipeline with another fingerprint and
  rebuilds a published cell whose manifest names another one (`other-wayclass`).
- A profile change needs the captain's go with its cost (cells × MB loaded again); then `FROZEN` moves with it on
  purpose.

## Where the details are

- The Play build, the bundle script, the upload: `docs/play-build.md`
- The cycle (chain, newcomer run, pre-releases): `docs/team/release-cycle.md`
- How we test (risk classes, the order of a change, the rules): `docs/team/testing.md`
- Production: what a first rollout needs and the owner's decisions: `items/2026-12-05-production-map-server-first-rollout.md`
- Step-by-step instructions for the owner: private repo, `auftraege/go-live-produktion.md`
