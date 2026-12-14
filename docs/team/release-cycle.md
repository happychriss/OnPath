# Release cycle

Owner 2026-12-05 (18:00–18:16 UTC), agreed with the captain. Two parts: what holds **today**, and the cycle **from the
Play start on**, which is a concept. Nothing of the second part is ordered yet; workflow changes come by pull request.

## Words

| Word | Today | From the Play start on |
| --- | --- | --- |
| dev / internal | the debug app on the test phone, installed by cable (adb, donald) | Play track "Internal testing" |
| beta (for the owner: production) | the closed group, APK from the GitHub release, on the test map server | Play closed test, on the test map server (owner 2026-12-05 14:20 UTC; production only from the public start, see `go-live.md`) |
| public | not yet | Play production track |

Internal updates (owner 2026-12-05 22:04–22:09, replaces his 18:13 „no internal update channel, no switch“): the update path
is „so schön praktisch“ – the developer switch „Interne Updates“ (Settings → About, 7×, Developer tools; default off)
also offers pre-releases `test-<hash>`; off = exactly the old `/releases/latest` path. The dev app stays the internal test.

## Today, until the Play start

1. A branch goes to `main` after the captain read it (merge thread). `main` rolls out the **test** map server by itself
   (`tools/cloud/**`, `tools/cells/**`, `tools/*.py`); the planner only with the owner's word.
2. The flows run on every push; the chain (below) runs on the Pixel 7 before a release.
3. The owner tests the dev app himself (by cable).
4. The captain shows him the list and the release notes and asks one last time.
5. His word "release": the push with `app/build.gradle.kts` / `docs/release-notes/**` **is** the release. The closed
   group gets it through the app's update check.

A bug fix takes the same way, only narrower: a test that shows the bug, the fix, the flows, the chain, his word.

**Collected releases** (owner 2026-12-14): app and production planner go out together as one collected version, when
some good points or users' notes have come together. A fix ready for production waits for that version; only a really
bad bug (the owner's word) goes out alone. The test planner (`plan-test`) follows `main` as before.

**Test builds through the updater** (Developer tools → „Interne Updates“, default off; captain 2026-12-05,
`app/…/update/UpdateChoice.kt`): with the switch on, the app also offers a `test-<hash>` pre-release.
- Every pre-release (`test-<hash>`) must carry the line `base: <versionName> (<versionCode>)` in its release text, for
  example `base: 0.18.19 (1819)`. This is mandatory from now on; without it the app does not offer the build.
- The known limit: rule (a) compares times, not commits (published later than the running APK's install time + 2 min).
  A newer build installed by cable can still be offered an older pre-release that was published later. That is
  acceptable for a developer switch.
- Only rules (a) and (c) decide; the app remembers no tag at the tap (rule b, dropped 2026-12-06). An update stopped in
  Android's dialogs (Cancel, Play Protect „Nicht installieren“) is offered again at the next check.
- Android may show Google Play Protect „App-Scan empfohlen“ for a test build. Its „Ohne Scan installieren“ takes no
  automated tap; the owner taps it himself. Never „App scannen“ (it uploads the APK to Google), never a way around it.

## A release train (owner 2026-12-13: „das war jetzt über eine Stunde“)

- The integration branch `integ/release-<version>` stands from the **first** go. Each branch is merged into it right after
  its go; conflicts are solved then, not at the end (docs and `parity.json` by the merge thread, code by the branch's
  machine, the captain reads `git show --cc`).
- The full CI (unit + web) runs **once**, on the last head; a branch that is not ready by then waits for the next train.
- Every order names its machine from the start: donald, then HP, the cloud last (owner 2026-12-13). App UI, screenshots
  and planner work with routing never go to the cloud.
- After landing, group 1 is short: the test ship of the same hash, and on the Pixel 7 only what the train changed.

## One main, a switch for what is not ready (owner 2026-12-12)

There is no second long-lived branch for the test app. A new feature lands on `main` behind a switch in the Developer tools: on by
default in „OnPath Test“ (debug, `com.onpath.app.test`), off by default in the Play build but switchable there, until the
owner says it ships. A fix also lands on `main`, the owner
tests it in OnPath Test, and it reaches Play with the next release. Only an urgent Play fix while `main` holds unfinished
work gets a short branch from the last Play tag (today `v0.18.20`) with that fix alone; the same fix lands on `main` too.

## The chain

One run like a user, end to end: an area nobody built yet, plan a tour on the phone, sync to the browser, change the
tour there, back to the phone, navigate, save, the tour shows under "My tours". Automated as `ChainE2ETest` +
`tools/ci/chain.sh`, `CHAIN_TARGET=test|production`, on the branch `test/chain-e2e` (not on `main`); donald starts it
on the emulator, there is no workflow for it.

- Against **test**: before a release.
- Against **production**: this is the owner's "test before production". donald starts it only after the owner's word
  (`CHAIN_PRODUCTION_OK`); the area it builds there is real and stays. Never without him.

## The newcomer run

Owner 2026-12-05 19:53 / 19:59 UTC: a beginner must find everything in order, "otherwise you lose trust". A fresh
install on a clean emulator – no maps, no routing data, no pairing, no permissions: first start, location permission
denied and then granted, the first map, the first goal, a route, start, save, the tour under "My tours"; once also a
first start without network. One picture per screen for the owner (`NewcomerE2ETest`).

It takes long, so it runs **only on request and before a release**, not on every push. The owner's own round on the
phone starts with: uninstall, install, the first five minutes as a beginner (only he can do that on a phone).

## From the Play start on (concept)

The whole go-live picture (two apps, which server when, order): [`go-live.md`](go-live.md). Until the public start the
Play build runs on the test map server; the production steps below apply from the public start on.

1. Branch → `main` → the test map server and the test planner, by themselves.
2. Nightly the chain against test; the owner in the dev app.
3. **Approval 1 "release":** first the production map server and the production planner go to this state, then the
   Play build goes to "Internal testing". The server comes first because it must keep serving older apps.
4. The chain runs against production with this build; the result goes to the owner.
5. **Approval 2:** the same build is promoted to the beta, later to everyone (Play API, no rebuild).

Two approvals for now; one button for 3–5 is possible later.

### What this needs, and its limits

- The Play API needs a service account in the Play Console and its key as a GitHub secret. Only the owner can create
  them. The very first upload of the app is done by hand in the Console; the API works only after that.
- Internal → closed goes without a rebuild. "To everyone" is reviewed by Google, and a new personal developer account
  needs 12 testers for 14 days in the closed test first. That step is not our button.
- The production deploy of the map server stays the owner's own dispatch until he says otherwise. Before it: check what
  the deploy takes along (variables of the environment `production`, e.g. `JOB_CPU` / `JOB_MEMORY`).
- "This build": the chain installs an APK made from the same bundle on the emulator, not the file Google signs. The
  same code, not the same file.
- Every chain run against production builds a real area: a few cents, and it counts against the limits.
- The Play build type (PR 35) stays a draft until the Play start. Only the Play app moves to the production server.

See also: `docs/team/items/2026-12-05-production-map-server-first-rollout.md`.
