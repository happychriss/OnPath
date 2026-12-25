# Release cycle

The whole go-live picture (two apps, which server): [`go-live.md`](go-live.md). The runs a release needs:
[`testing.md`](testing.md) „Runs before a release“. What needs the owner's word: `CLAUDE.md` „Standing approvals“.

## Words

| Word | What |
| --- | --- |
| dev / internal | „OnPath Test“ on the test phone (by cable or as a pre-release `test-<hash>`), and Play's internal test |
| closed test | the testers' Play app, on the production servers |
| public | not yet |

## How a change goes out (owner 2026-12-24 – the only way)

**App and planner always go together** (owner 2026-12-24): the same `main` hash reaches „OnPath Test“ and the test
planner (step 1), and the release and the production planner (step 2). Neither side ships alone.

1. **Test app.** A branch lands on `main` in a train after the captain's go (merge thread). Each green `main`
   commit (train or merged pull request) with app or planner code that is not out yet gives a `test-<hash>` pre-release
   (full hash) and the same hash on the **test** planner by itself (`after-train.yml`, once unit and web are green on
   `main`); `main` rolls out the test map
   server by itself (`tools/cloud/**`, `tools/cells/**`, `tools/*.py`). The owner taps Update in „OnPath Test“
   (Developer tools → „Interne Updates“; Android asks for one tap on Install). The same from the cloud and from donald:
   everything runs in GitHub.
2. **„Bereit für den internen Test“** (the owner's word): the release branch (version + notes) is pushed to `main` –
   that push **is** the release; `play.yml` uploads the bundle of the same commit to Play's internal test, and the
   production planner ships the same hash (his approval in the environment `production`). He checks on the Pixel 7
   (internal tester).
3. **„Freigabe für die geschlossene Gruppe“** (the owner's word): the `promote` run of `play.yml`; it waits until he
   approves it on GitHub (environment `play-closed`, required reviewer). Then it is in the closed test.

**Release condition – routing data through our server:** the app loads rd5 files only from `https://<planner host>/segments/`
and has no other address. An app with that address reaches testers (Play internal test included) only when the
**production** planner runs a build with `web/host/src/segments.js`; an older one lets 30 requests a minute per IP through
and a long trip's download stops. Step 2 therefore ships the production planner first, then the bundle. Check:
`node web/host/live-smoke.mjs https://plan.onpath.earth/` is green after that ship. In the same release, with the owner's
word: the website's privacy notice says the same as the app, then the Play data safety form.

Before the production planner ships, the captain checks whether a sync or code format changed (`core/…/wire`,
`sync`, plan / pair / track codes). The formats only grow (an older reader skips new fields); if one changed otherwise,
that change is not released until the older app can read it (the release waits; app and planner stay together).

A bug fix takes the same way, only narrower: a test that shows the bug, the fix, the runs, his word.

**Collected releases** (owner 2026-12-14): app and production planner go out together as one collected version, when
some good points or users' notes have come together. A fix ready for production waits for that version; only a really
bad bug (the owner's word) goes out alone.

## Test builds through the updater

A test build always looks for newer test builds (Chriss 2026-12-25; `app/…/update/UpdateChoice.kt`). A release of
„OnPath Test“ does so with Developer tools → „Interne Updates“ on (default off); off = only releases.
- Every pre-release must carry the line `base: <versionName> (<versionCode>)` in its release text, for example
  `base: 0.18.19 (1819)`; without it the app does not offer the build and passes on to the next one.
- The app finds its own tag (Settings → About) in the release list: every entry published after it is newer. A build
  that is not in the list (made by hand, deleted) is offered the newest one.
- An update stopped in Android's dialogs (Cancel, Play Protect „Nicht installieren“) is offered again at the next check.
- Android may show Google Play Protect „App-Scan empfohlen“ for a test build. Its „Ohne Scan installieren“ takes no
  automated tap; the owner taps it himself. Never „App scannen“ (it uploads the APK to Google), never a way around it.

## A release train (owner 2026-12-13)

- The integration branch `integ/release-<version>` stands from the **first** go. Each branch is merged into it right after
  its go; conflicts are solved then, not at the end (docs and `parity.json` by the merge thread, code by the branch's
  machine, the captain reads `git show --cc`).
- The full CI (unit + web) runs **once**, on the last head; a branch that is not ready by then waits for the next train.
- Every order names its machine from the start: donald, then HP, the cloud last. App UI, screenshots and planner work
  with routing never go to the cloud.
- After landing: the test ship of the same hash, and on the Pixel 7 only what the train changed.

## One main, a switch for what is not ready (owner 2026-12-12)

There is no second long-lived branch for the test app. A new feature lands on `main` behind a switch in the Developer
tools: on by default in „OnPath Test“ (debug, `com.onpath.app.test`), off by default in the Play build but switchable
there, until the owner says it ships. A fix also lands on `main`, the owner tests it in OnPath Test, and it reaches
Play with the next release. Only an urgent Play fix while `main` holds unfinished work gets a short branch from the
last Play tag with that fix alone; the same fix lands on `main` too.

## The chain

One run like a user, end to end: an area nobody built yet, plan a tour on the phone, sync to the browser, change the
tour there, back to the phone, navigate, save, the tour shows under "My tours". Automated as `ChainE2ETest` +
`tools/ci/chain.sh`, `CHAIN_TARGET=test|production`; donald starts it on the emulator (the device check of a release
runs on the Pixel 7), there is no workflow for it.

- Against **test**: before a release.
- Against **production**: the owner's "test before production". donald starts it only after the owner's word
  (`CHAIN_PRODUCTION_OK`); the area it builds there is real, stays, costs a few cents and counts against the limits.
- The chain installs an APK made from the same bundle, not the file Google signs: the same code, not the same file.

## The newcomer run

A beginner must find everything in order (owner 2026-12-05: "otherwise you lose trust"). A fresh install on a clean
emulator – no maps, no routing data, no pairing, no permissions: first start, location permission denied and then
granted, the first map, the first goal, a route, start, save, the tour under "My tours"; once also a first start
without network. One picture per screen for the owner (`NewcomerE2ETest`). The owner's own round on the phone starts
with: uninstall, install, the first five minutes as a beginner.

## Limits of the Play way

- "To everyone" is reviewed by Google, and a new personal developer account needs 12 testers for 14 days in the closed
  test first. That step is not our button.
- The production deploy of the map server is the owner's own dispatch. Before it: check what the deploy takes along
  (variables of the environment `production`, e.g. `JOB_CPU` / `JOB_MEMORY`).
