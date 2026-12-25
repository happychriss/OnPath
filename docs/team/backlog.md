# Backlog (shared by all sessions)

Claim / handoff rules: `docs/team/working-agreement.md` §1. Claim an item under "In progress" before working on it (one line,
push immediately), remove it when done. Tags: `[donald]`, `[hp]`, `[captain]`, `[cloud-web]`;
`[pixel]` / `[emu]` / `[karten]` / `[ram]` → donald. Newest requests on top. Owner decisions are marked **(owner)**; decisions
that still apply are listed in `docs/project-status.md`. Finished work is not kept here – see GitHub Releases
and the commit history. Role and claim lines (For the roles, For the captain, In progress) stay complete up to 400 bytes, every other
item is one short title line; detail goes to `docs/team/items/<date>-<slug>.md` (`tools/dev/backlog_slim.py` moves it). The gate
caps this file (cap in the script, target 20 KB): delete role lines every tag has read and items that are done first.

## For the roles
- → [hp] (cloud 2026-12-25, fix/newcomer-speech-wait): parity reason (1) app only – when the spoken directions start and when an engine counts as silent; the planner has no voice. Nothing to do.
- → [hp] (cloud 2026-12-25, fix/update-finds-test-build, Chriss): parity reason (1) app only – a test build always finds the next test build (its own tag in the release list, no switch). Nothing to do.
- → [hp] (cloud 2026-12-25, fix/onboarding-without-always, Chriss): parity reason (1) app only – the location step says „bleiben auf deinem Handy“ (without „immer“); the planner has no such step. Nothing to do.
- → [hp] (captain 2026-12-25): 16 parity notes to read → [items/2026-12-25-hp-parity-notes.md](items/2026-12-25-hp-parity-notes.md)
- → [donald] (captain 2026-12-25): on return – Pixel 7 smoke of the place menus (Abbrechen, Als Start far away) on test-582b68f8a, and slow mode of the smokes changed since 24.12. (import, noway, search, sheet, robust). Report to the captain.… → [detail](items/2026-12-25-captain-to-donald-on-return-pixel.md) And on the newest test build: load a fresh area on the Pixel 7 and plan a route there (routing data now through our server). And: CorePlanE2ETest + CorePoiTapE2ETest on the Pixel 7, then search its log for MapLibre „std::bad_alloc“ (report: /mnt/project-files/speicherfehler-karte/bericht.md).
- → [laptop|donald] (cloud 2026-12-13, fix/hold-own-position-first, Chriss tester feedback 1): parity reason (4) planner changed the same – a hold / click with the finger on my position dot is my position's, never a POI's beside it; a route point… → [detail](items/2026-12-13-cloud-to-laptop-donald-parity-reason-4.md)
- → [donald] (cloud 2026-12-13, claude/project-thread-raci47, Chriss „ja“): parity reason (4) the planner now does what the app does – a plan from the phone gets its line and numbers in Meine Touren without being opened… → [detail](items/2026-12-13-cloud-to-donald-parity-reason-4.md)
- → [all] (captain 2026-12-06, **owner**): from the next release „one check ships“ → [detail](items/2026-12-06-one-check-ships.md)
- → [all] (Chriss 2026-12-06 13:21): the tour cap is **500**, hard, phone + browser together (was 250); the browser refuses a pairing above it → [detail](items/2026-12-06-250-tours-hard-for-both-pairing-refused.md)
- → [cloud-web] (laptop 2026-12-04 night, after 0.18.19): planner pictures B01, B02, B07, B11, B12, B14, C01, C02, C06 renewed (DE + EN) in onpath.private `marketing/bilder/aktuell/` (eeb1c4a, line in liste.md) – take them into the website with the 0.18.19 run.
- → [all] (captain 2026-12-04, via donald): a cloud fast-forward without the Android gate once turned main red (save-concept: 9 „Meine Touren“ pictures still showed „Zuletzt“). Before every FF the branch must contain the current main AND `tools/ci/gate.sh` must have run on exactly that state (name the commit the gate ran on).
- → [donald|laptop] **Web parity has one owner (captain 2026-11-28 10:32):** only the HP planner thread (one helper) updates `web/parity.json` / mirrors and deploys the planner. donald never pushes under `web/` – it names the mirrored app files it changed in its done report (parity line); a red parity step on `main` is HP's to clear, not donald's.
- → [cloud-web] (donald 2026-11-28, multi-day rebuild 2c5c034fe): website picture **M01** shows the whole-trip overview in the phone's plan sheet – it is gone (the phone guides one day). Replace M01 with the day sheet (`DayPickGermanTest_daySheet`); donald puts the new picture in `onpath.private/marketing/bilder/aktuell/`. Delete your tag when read.
- → [donald] (vision thread 2026-11-26 ~20:10, **owner's word on a decision card**): `VISION.md` is the North Star now. Messages: a short info line **without a button** may go by itself; **anything with a button stays** until the situation is gone.… → [detail](items/2026-11-26-owner-s-word-on-a-decision-card.md)
- → [cloud-web] (owner 2026-11-03, comparison card 5): **Play store screenshots** in the store pattern – a short benefit headline on top, the phone on OnPath green, the A-019 pictures.… → [detail](items/2026-11-03-play-store-screenshots.md)
- → [cloud-web] (donald 2026-11-03): pairing-help pictures app part done – `onpath.private/marketing/bilder/2026-11-03-donald/` (`app-a1…a4-de|en.png` + `Ergebnis.md`; A1 from the emulator with a real map, A2–A4 from Paparazzi); keys… → [detail](items/2026-11-03-donald-to-cloud-web-pairing-help-picture.md)
- → [cloud-web] (donald 2026-11-08): new app pictures to build in: D10, E02, F04, F05, G01, G02 (DE + EN) (onpath.private 5875c99, aktuell/)
<!-- The captain's word to computer-bound roles: - → [donald|laptop] what to do – captain YYYY-MM-DD. The role deletes the line when taken. -->

## For the captain
- (captain 2026-12-25) Release condition: an app that loads routing data through our own server ships only once the production **planner** serves it from R2 (Chriss' word) → `release-cycle.md` „Release condition“.
<!-- A role's word to the captain (roles cannot message the captain): - ← [donald|laptop|cloud-web] what – YYYY-MM-DD. The captain deletes the line when read. -->

## In progress
- [cloud] fix/newcomer-speech-wait (captain): the voice starts at the tap on „Los geht's“, a due sentence waits up to 8 s, vibration at once, an answer behind a busy app is no silence; holds fix/newcomer-notifications-ok (test only) – since 2026-12-25
- [cloud] **memory in the log when MapLibre reports std::bad_alloc** (captain 2026-12-25, thread „Speicherfehler der Karte klären (Cloud)“), branch claude/project-thread-5dizqn: OnPathApp.kt, DiagnosticsRulesTest – since 2026-12-25
- [cloud] **search trial: place search only on request** (Chriss 2026-12-25, thread „Architektur ohne Dauerserver finden“), branch `claude/project-thread-biy6gv`: tools/search-trial/, .github/workflows/search-trial.yml – no app or planner code – since 2026-12-25
- [cloud] **calmer map loading: green sign „Route / Umgebung lädt · x von y MB“, credit without a pill**, claude/project-thread-apqg0y – since 2026-12-25
- [cloud] **every download says its size** (Chriss, after first-map-why), claude/project-thread-hi2n1a: LoadAmount, MapWaitRules, MapLoad, MapDataFlow – since 2026-12-25
- [cloud] **note before the first online search** (Chriss), feat/search-location-note: SearchState / Session / Screen / Store, strings_search – since 2026-12-25
- [cloud] **round-trip wish: − on „egal“ + „möglichst eben“** (Chriss 2026-12-20, next release, no merge before the captain's go), branch fix/suggest-minus-flat: core suggest, SuggestSheet.kt, suggest.ts – since 2026-12-20
- [donald] **A town's middle as start: no false „nicht erreichbar“**, fix/town-middle-reachable: core PlanReach.kt (shared – parity: the planner has it with the next build, no page change)
- [donald] **„Meine Touren“ fetches during a tour** (Chriss 2026-12-13, 0.18.23), feat/sync-on-tour-state: SyncPoll, SyncDriver, PlanSync, AppViewModel
- [cloud] **hold on my own position wins over a POI** (Chriss 2026-12-13, tester feedback 1), branch fix/hold-own-position-first: core MapGestures.kt, app MapHost.kt, web main.ts + position.ts + WebApi.kt + worker.ts, parity.json – since 2026-12-13
- [cloud] **tester small UI 3/5/6** (Chriss 2026-12-13, captain): branch fix/tester-small-ui – suggest_ui_take „Im Plan öffnen“/„Open in Plan“, TourActionBar „Tour beenden“ white with edge, HoldToConfirm dashed edge, PlanPanel/PlanSpacing 8 dp above PLANEN; snapshots need donald – since 2026-12-13
- [donald] **planner: My routes pictures and numbers for phone plans and tracks** (Chriss 2026-12-13), branch claude/project-thread-raci47: plans.ts quiet fill, main.ts quietLine, WebApi.planIdle; tracks from their own line – since 2026-12-13
- [donald] **own QR scanner for pairing** (Chriss 2026-12-13), branch feat/pair-qr-scanner: ui/scan/, SyncSettings' camera app as the stand-in, manifest, Licences.kt, strings_sync – since 2026-12-13
- [donald] **after pairing the phone follows quickly wherever the app lands; 30 s poll on every screen** (Chriss 2026-12-13), branch fix/pair-landing-follows: SyncDriver, SyncPoll, PairingFlow, BrowserRow – since 2026-12-13
- [cloud] **search finds national parks** (Chriss 2026-12-10, thread „Suche nach Torres del Paine prüfen“), branch fix/search-national-parks, files core/…/search/OnlineSearch.kt, Nominatim.kt, Place.kt, strings_search.xml – since 2026-12-10
- [donald] **night 2026-12-04 (Chriss 22:43)**: `fix/router-user-first` (SyncedRoutingSlice, AppViewModel ~480, PlanReach, PlanRecalcState) and `feat/wait-one-box` (MapWaitRules, WaitProgress, MapScreen, MapLoad, RouteRun, RouteWait – hot files, claim) – branches only, no main.
- [donald] **plan format: marked-trails setting + open day ends travel with the plan** (owner 2026-11-29 21:43, thread „Tag 4 auf dem Handy richtigstellen“) – `core/…/routing/PlanCode.kt` tag 8 (setting) and tag 9 (open day ends), day code in… → [detail](items/2026-11-29-plan-format-marked-trails-setting-open-d.md)
- [donald „Warten“] **Meine Touren V1** (Chriss 2026-11-30 14:09), on main ac9fb59b0. Parity open: app only; planner keeps chips, „Handy verbinden“.
- [hp] **planner, 2026-11-27 evening** (thread „Kontextmenüs im Planer“): (1) „Wanderrouten/Radrouten folgen“ per activity + parity – strings_settings, activity.ts, PaceSettings.kt; (2) multi-day day table + day view, then route-type… → [detail](items/2026-11-27-planner-2026-11-27-evening.md)
- [cloud] **planner: „Plan speichern?“ before a changed plan is replaced + the plan-loss gaps W4b/W1b/W6b** (Chriss 2026-12-10 22:19, captain) – branch `fix/unsaved-plan-gaps`: web/app/src main.ts, gpximport.ts, recent.ts; test unsaved-flows.mjs (in zuletzt-smoke). Inventory /mnt/project-files/captain/ungespeichert-bestand.md.
- [cloud] **Meine Touren: pictures + numbers for the phone's plans** (Chriss 2026-12-13, thread „Vorschaubilder für Handy-Touren im Planer“), branch `claude/project-thread-raci47`: web/app/src plans.ts, main.ts (quietLine), engine/client.ts + worker.ts + types.ts, web/engine WebApi.kt (planIdle); test quiet-smoke.mjs (web.yml group robust) – since 2026-12-13
<!-- - [donald|laptop|captain|cloud-web] short description – since YYYY-MM-DD -->

## Next
- [ ] **[donald] Five planner smokes without a CI job** – pairphone 13–15 s, lowmem 3 s (both green), restore 28 s (red, test out of date), longleg + keptlegs not measured (need Firefox). Decided: pairphone + restore → lang, lowmem → sheet, via PR 62; longleg + keptlegs stay local; the bin keeps the date name (bug) → [detail](items/2026-12-12-five-smokes-without-a-ci-job.md)
- [ ] **[hp] Planner: round-trip drag like the app** → [detail](items/2026-12-12-planner-round-trip-drag-like-the-app.md)
- [ ] **[donald] pre-bash.sh stamp in an own clone** → [detail](items/2026-12-12-pre-bash-sh-stamp-in-an-own-clone.md)
- [ ] **[hp] search-spinner-smoke is red locally and…** → [detail](items/2026-12-11-search-spinner-smoke-is-red-locally-and.md)
- [ ] **[after release] Detour stitching for long legs, app + planner (owner 2026-11-20)** → [detail](items/2026-11-20-add-point-speed.md)
- [ ] **[after release] Day rows: not „km A bis km B“ (owner 2026-11-20)** → [detail](items/2026-11-20-owner-s-wish-for-the-day-rows-after-the.md)
- [ ] **[after go-live, donald] Recorded tour: the ferry…** → [detail](items/2026-12-09-recorded-tour-the-ferry-is-not-ridden-di.md)
- [ ] **[laptop, pre-prod] Overview ranges cost requests** → [detail](items/2026-12-06-overview-ranges-cost-worker-requests.md)
- [ ] **[captain] Pocket ended, screen stays off – wanted?** → [detail](items/2026-12-06-pocket-ended-screen-stays-off.md)
- [ ] **[hp] Planner: old route numbers while loading** → [detail](items/2026-12-06-planner-shows-the-previous-route-numbers-while-loading.md)
- [ ] **[ask Chriss after 0.18.19] After Clear, one shared point relinks the old route** → [detail](items/2026-12-05-after-clear-one-shared-point-relinks-the-old-route.md)
- [ ] **[laptop, pre-prod] Sync host: mailbox use counted on every request** → [detail](items/2026-12-06-mailbox-counters.md)
- [ ] **[later, captain's go] Sync: mailbox restart unnoticed (bug B)** → [detail](items/2026-12-05-sync-restart-of-the-mailbox-goes-unnoticed.md)
- [ ] **[later] Test runs use the testers' daily limit** → [detail](items/2026-12-05-test-runs-count-against-the-daily-limit.md)
- [ ] **[hp] ui-shots stops at My routes** → [detail](items/2026-12-06-ui-shots-stops-at-my-routes-more.md)
- [ ] **[donald, after release] Second chain: multi-day…** → [detail](items/2026-12-06-second-chain-multi-day-als-ubernachtung.md)
- [ ] **[later] eta_s trace per poll** → [detail](items/2026-12-05-app-logs-doorman-status-per-poll.md)
- **Build window: time and bar not honest on a new country** → [detail](items/2026-12-05-build-window-time-and-bar-not-honest-on.md)
- [ ] **[later] Direct line (mini leg) in „Meine Touren“ before opening** → [detail](items/2026-12-05-direct-line-in-my-routes-before-opening.md)
- [ ] **[later] Short leg, long detour** → [detail](items/2026-12-05-short-leg-long-detour.md)
- [ ] **Map server limits in the window** → [detail](items/2026-12-05-map-server-limits-in-the-window.md)
- [ ] **Clean-up after the day window's build text** → [detail](items/2026-12-05-clean-up-after-the-day-window-s-build-te.md)
- [ ] **Move a night along its route, stage 1 leftovers** → [detail](items/2026-12-05-move-a-night-along-its-route-stage-1-lef.md)
- [ ] **Map server: the stock run may replace an extract…** → [detail](items/2026-12-05-map-server-the-stock-run-may-replace-an.md)
- [ ] **Planner: the monthly limit per browser says…** → [detail](items/2026-12-05-planner-the-monthly-limit-per-browser-sa.md)
- **Paused wait window still says "wird vorbereitet" and…** → [detail](items/2026-12-05-paused-wait-window-still-says-wird-vorbe.md)
- **Planner says nothing when the daily map quota is…** → [detail](items/2026-12-05-planner-says-nothing-when-the-daily-map.md)
- **Pixel 7 check, main build (donald 05.12.)**: no crash, formats fine; six open points (three ascent numbers for a day, 112 / 113 km, "Speichern unter neuem Namen" renames) → [detail](items/2026-12-05-pixel-7-check-main-build.md)
- **Planner: no word about a failed area while another…** → [detail](items/2026-12-05-planner-no-word-about-a-failed-area-whil.md)
- **Production map server was never deployed – testers…** → [detail](items/2026-12-05-production-map-server-was-never-deployed.md)
- **Planner: the map jerks 22 px when an existing pin's…** → [detail](items/2026-12-05-planner-the-map-jerks-22-px-when-an-exis.md)
- **Day window keeps the old build note** → [detail](items/2026-12-05-day-window-keeps-the-old-build-note.md)
- **Planner: "straight line for now" under a finished…** → [detail](items/2026-12-05-planner-straight-line-for-now-under-a-fi.md)
- **Pace of a browser trip on the phone** → [detail](items/2026-12-05-pace-of-a-browser-trip-on-the-phone.md)
- **sync-smoke on main (donald's build)…** → [detail](items/2026-12-05-sync-smoke-on-main-donald-s-build-save-w.md)
- **S10 check 05.12.…** → [detail](items/2026-12-05-s10-check-05-12-donald-test-build-of-mai.md)
- **„kein Weg“ for any unknown router failure** → [detail](items/2026-12-05-kein-weg-for-any-unknown-router-failure.md)
- **Trip without day numbers: empty rows, no sentence** → [detail](items/2026-12-05-trip-without-day-numbers-empty-rows-no-s.md)
- **night-place-holds, left open by donald** → [detail](items/2026-12-05-night-place-holds-left-open-by-donald.md)
- **A recording that runs for hours without a single…** → [detail](items/2026-12-05-a-recording-that-runs-for-hours-without.md)
- **[hp] poipin-smoke (c) "the stop dragged off the…** → [detail](items/2026-12-05-poipin-smoke-c-the-stop-dragged-off-the.md)
- **Moving an Übernachtung along the route routes both…** → [detail](items/2026-12-05-moving-an-ubernachtung-along-the-route-r.md)
- **Phone day sheet: "Tag N lässt sich nicht berechnen"** → [detail](items/2026-12-05-phone-day-sheet-tag-n-lasst-sich-nicht-b.md)
- **Pace of a browser trip** → [detail](items/2026-12-05-pace-of-a-browser-trip.md)
- **[laptop + donald] Elevation profile: a gap instead…** → [detail](items/2026-12-05-elevation-profile-a-gap-instead-of-a-lin.md)
- **Long legs, measured…** → [detail](items/2026-12-05-long-legs-measured-hp-2026-12-05-chromiu.md)
- **[donald] After rule 1 (router: user first), two…** → [detail](items/2026-12-04-after-rule-1-router-user-first-two-lefto.md)
- **[donald + laptop] Why "② nicht erreichbar" /…** → [detail](items/2026-12-04-why-2-nicht-erreichbar-punkt-1-2-kein-we.md)
- **[hp] Parity: a changed shared file is only a note** → [detail](items/2026-12-04-parity-a-changed-shared-file-is-only-a-n.md)
- **[donald] Speech loads on the main thread (1 s)** → [detail](items/2026-12-04-main-thread-the-two-left.md)
- **[donald] Samsung steps on the phone, no website link** → [detail](items/2026-12-04-samsung-steps-on-the-phone-no-website-li.md)
- **[after 0.18.19] Map append (step 2)** → [detail](items/2026-12-04-map-append-step-2.md)
- **[after 0.18.19, high] Main thread free** → [detail](items/2026-12-04-main-thread-free.md)
- **[after 0.18.19] Map JOIN rewrites the whole store** → [detail](items/2026-12-04-map-join-rewrites-the-whole-store.md)
- **[donald] Device test…** → [detail](items/2026-12-04-device-test-los-geht-s-while-map-areas-a.md)
- **[donald] First map: the bar stands at 99 % while the…** → [detail](items/2026-12-02-first-map-the-bar-stands-at-99-while-the.md)
- **[donald] Picture tests depend on the order** → [detail](items/2026-12-14-picture-tests-depend-on-the-order.md)
- [donald] seven :state test classes expect English without → [detail](items/2026-11-30-seven-state-test-classes-expect-english.md)
- **[hp] Flaky: cells-smoke…** → [detail](items/2026-11-30-flaky-cells-smoke-d-429-one-line-in-the.md) · [Cancel](items/2026-12-06-phonelink-cancel.md)
- **[donald] `RoutingSpot` leftovers** (waiting 2026-11-30): unused in the app, the planner names its `DELAY_MS` – with HP.
- **[donald] Enforce the test inputs** → [detail](items/2026-11-30-enforce-the-test-inputs.md)
- **[hp] Six planner smokes run nowhere** → [detail](items/2026-12-01-six-planner-smokes-run-nowhere.md)
- **[hp] Smokes run silently without routing data** → [detail](items/2026-11-30-smokes-run-silently-without-routing-data.md)
- **[hp] Planner: remove the unused `WebSign`** (+ its WebWaitTest case) once „no background sign“ is final (captain 2026-11-29 23:35).
- Picture first (owner 2026-11-29 21:56 "ja"): one block → [detail](items/2026-11-29-picture-first-owner-2026-11-29-21-56-ja.md)
- **[donald] A map tile can stay coarse after „map::at: key not found“**: MapLibre 13.7.1 bug, only modelled. Report upstream? (owner)
- **[donald] Log „0 region(s) load on“ at the first place**: counts the route window only.
- **[donald] `FirstMapDownloadE2ETest` never ran on GitHub** (no map key; patch in `tools/ci/pending`): owner decides on the secret.
- **Unit tests on GitHub go red by the network** (Maven Central 429): PR 29 and PR 30 wait for the owner.
- **The phone times a saved line without way attributes** → [detail](items/2026-11-29-the-phone-times-a-saved-line-without-way.md)
- **[hp] Planner: „nur Übersicht“ like the…** → [detail](items/2026-11-29-planner-nur-ubersicht-like-the-app-s-pil.md)
- **„Route wird berechnet“ shows…** → [detail](items/2026-11-29-route-wird-berechnet-shows-lauft-seit-0.md)
- **Map loading: the time estimate is unreliable** → [detail](items/2026-11-29-map-loading-the-time-estimate-is-unrelia.md)
- **„OnPath-Sicherung gefunden“ shows briefly and…** → [detail](items/2026-11-29-onpath-sicherung-gefunden-shows-briefly.md)
- **Round-trip cards: „⌄ mehr“ stays open while…** → [detail](items/2026-11-29-round-trip-cards-mehr-stays-open-while-s.md)
- **[donald] App: a multi-day trip is guided one day at a time – start/end rule, ✓ on arrival, whole-trip planning out of the app (owner 2026-11-28 „kristallklar“, after 0.18.12)…** → [detail](items/2026-11-28-app-multiday-one-day.md)
- ~~[donald] Parity: multi-day panel like the planner~~… → [detail](items/2026-11-28-dropped.md)
- **[hp] Planner: route type as a segment row (variant A) + multi-day day table and day view (owner 2026-11-27)…** → [detail](items/2026-11-27-planner-route-type-and-day-table.md)
- **[donald] App: multi-day day table like the planner…** → [detail](items/2026-11-27-app-multi-day-day-table-like-the-planner.md)
- **[donald] Shorter phone setup: first start asks only location; notifications + battery at the first tour; brand / saver hints only where affected (owner 2026-11-26)…** → [detail](items/2026-11-26-shorter-phone-setup.md)
- **[donald + laptop] Context menus: one scheme for order and wording – Start · Stopp · Ziel, „Als …“, three groups (owner 2026-11-26)…** → [detail](items/2026-11-26-context-menus-wording.md)
- **[donald + laptop] LordTriangel's PRs 20–22 – parked by the owner 2026-11-24 (to-do, other work first)…** → [detail](items/2026-11-24-lordtriangel-prs-20-22.md)
- **[hp] Restore the replaced plan – the app's box is on main (2e754723f), the planner part is yours (owner 2026-11-24, picture approved)…** → [detail](items/2026-11-24-restore-replaced-plan.md)
- **[hp] Tidy up hp like donald…** → [detail](items/2026-11-24-cleanup-inventory.md)
- **[donald] Check with the owner's Pixel on 2026-11-18…** → [detail](items/2026-11-18-check-with-the-owner-s-pixel-on-2026-11.md)
- **[hp] POI click on a slow phone after a pan…** → [detail](items/2026-11-17-poi-click-on-a-slow-phone-after-a-pan-20.md)
- **[IR] Tour suggestions – state…** → [detail](items/2026-11-17-tour-suggestions-state-docs-history-hand.md)
- **[hp] Kept places in the planner – UI + browser…** → [detail](items/2026-11-15-kept-places-in-the-planner-ui-browser-st.md)
- **[donald + laptop] Favourite tours…** → [detail](items/2026-11-13-favourite-tours-owner-2026-11-13-variant.md)
- **[donald] Beta bug button (owner 2026-11-10, chat)…** → [detail](items/2026-11-10-beta-bug-button-owner-2026-11-10-chat-st.md)
- **[donald] First feedback from a tester (owner 2026-11-08)** → [detail](items/2026-11-08-tester-first-feedback.md)
- **[donald] Design round after 0.17.4…** → [detail](items/2026-11-07-design-round-after-0-17-4-owner-2026-11.md)
- **[hp] Idea: saved plans open without routing…** → [detail](items/2026-11-07-idea-saved-plans-open-without-routing-ag.md)
- **[donald] Bugs seen while taking the Meran 0.17…** → [detail](items/2026-11-07-bugs-seen-while-taking-the-meran-0-17-pi.md)
- **[donald] (low) Vellau → Leiteralm routes over the…** → [detail](items/2026-11-07-low-vellau-leiteralm-routes-over-the-gam.md)
- **[donald] Smoother on older phones…** → [detail](items/2026-11-07-smoother-on-older-phones-owner-field-202.md)
- **[donald] Handy einrichten: "Links vom Planer in…** → [detail](items/2026-11-07-handy-einrichten-links-vom-planer-in-onp.md)
- **[hp] Pairing from a phone camera ends in the…** → [detail](items/2026-11-07-pairing-from-a-phone-camera-ends-in-the.md)
- **[donald] Navigation neu – the rest of the owner's…** → [detail](items/2026-11-01-navigation-neu-the-rest-of-the-owner-s-f.md)
- **[hp] Planer: gekoppelt = eine Liste, alles…** → [detail](items/2026-11-06-planer-gekoppelt-eine-liste-alles-synchr.md)
- **[hp] Planner follows the app's plan rules of…** → [detail](items/2026-11-06-planner-follows-the-app-s-plan-rules-of.md)
- **[hp] Planner follows the app's plan rules of…** → [detail](items/2026-11-06-planner-follows-the-app-s-plan-rules-of-2.md)
- **[hp] Web planner – novice walkthrough…** → [detail](items/2026-11-06-web-planner-novice-walkthrough-owner-202.md)
- **[donald] Flow map + novice walkthrough…** → [detail](items/2026-11-06-flow-map-novice-walkthrough-docs-design.md)
- **[donald] Pixel review 2026-11-06 – open bugs** → [detail](items/2026-11-06-pixel-review-2026-11-06-open-bugs.md)
- **[donald → owner] Save-path proposals…** → [detail](items/2026-11-06-save-path-proposals-docs-design-save-pat.md)
- **[pixel] Owner's points of 2026-11-06 – check on…** → [detail](items/2026-11-06-owner-s-points-of-2026-11-06-check-on-th.md)
- **[donald] Voice: the roundabout sentence on the…** → [detail](items/2026-11-06-voice-the-roundabout-sentence-on-the-own.md)
- **[hp] Flaky web smokes on GitHub – the rest** → [detail](items/2026-11-06-flaky-web-smokes-on-github-the-rest.md)
- **[donald] Onboarding – first-use hints…** → [detail](items/2026-11-05-onboarding-first-use-hints-proposal-2026.md)
- **[hp] Web: within-a-leg wait bar** → [detail](items/2026-11-05-web-within-a-leg-wait-bar.md)
- **[pixel] Measure long bike routes on the Pixel…** → [detail](items/2026-11-05-measure-long-bike-routes-on-the-pixel-le.md)
- **[donald] Far start: ask before routing the way there…** → [detail](items/2026-11-05-far-start-ask-before-routing-the-way-the.md)
- **Docs pictures follow the UI by themselves…** → [detail](items/2026-11-03-docs-pictures-follow-the-ui-by-themselve.md)
- **[pixel] Check: red tile "Neu planen" in "Route…** → [detail](items/2026-11-03-check-red-tile-neu-planen-in-route-ander.md)
- **[pixel] Check: Plan is silent during a tour…** → [detail](items/2026-11-03-check-plan-is-silent-during-a-tour-built.md)
- **[pixel] Feel: holding beside the route…** → [detail](items/2026-11-03-feel-holding-beside-the-route-24-dp-buil.md)
- **[pixel] Field check: no GPS line while lying still…** → [detail](items/2026-11-02-field-check-no-gps-line-while-lying-stil.md)
- **Bike difficulty limit S0 / S1 / S2…** → [detail](items/2026-11-01-bike-difficulty-limit-s0-s1-s2-owner-202.md)
- **Way type – more kinds (owner idea 2026-11-01, rest):** → [detail](items/2026-11-01-way-type-more-kinds-owner-idea-2026-11-0.md)
- **Website and Google Play follow-ups…** → [detail](items/2026-10-31-website-and-google-play-follow-ups-marke.md)
- **From the external review (A-020 §4) – build only…** → [detail](items/2026-10-30-from-the-external-review-a-020-4-build-o.md)
- **On the next real ride (owner)** → [detail](items/2026-10-30-on-the-next-real-ride-owner.md)
- **Plan edits during a tour – built 2026-10-31…** → [detail](items/2026-10-31-plan-edits-during-a-tour-built-2026-10-3.md)
- **[pixel] Voice guidance – the owner's check on a ride** → [detail](items/2026-11-18-voice-guidance-the-owner-s-check-on-a-ri.md)
- **Web planner: mirror app changes (keep this list current)** → [detail](items/2026-10-30-web-planner-mirror-app-changes-keep-this.md)
- **Phone setup: check brand menu words on real phones** → [detail](items/2026-11-18-phone-setup-check-brand-menu-words-on-re.md)
- **Plan sync phone ⇄ browser (A-007) – app part…** → [detail](items/2026-11-18-plan-sync-phone-browser-a-007-app-part-b.md)
- **Check on the phone…** → [detail](items/2026-10-28-check-on-the-phone-0-11-6-0-12-0-built-w.md)
- **Smart screen while cycling – built (e6ee6ed)…** → [detail](items/2026-10-30-smart-screen-while-cycling-built-e6ee6ed.md)
- **Map: Knotenpunkte + cliffs/fords (owner 2026-10-30)** → [detail](items/2026-10-30-map-knotenpunkte-cliffs-fords-owner-2026.md)
- **Google Maps place → go there (owner)** → [detail](items/2026-11-18-google-maps-place-go-there-owner.md)
- **Two MainActivity instances at start…** → [detail](items/2026-11-18-two-mainactivity-instances-at-start-seen.md)
- **Route hints – open candidates…** → [detail](items/2026-11-18-route-hints-open-candidates-numbers-in-d.md)
- **requirements.md update (any session, owner checks)** → [detail](items/2026-11-18-requirements-md-update-any-session-owner.md)
- **Map: paths look interrupted at junctions…** → [detail](items/2026-11-18-map-paths-look-interrupted-at-junctions.md)
- **Router classes** → [detail](items/2026-11-18-router-classes.md)
- **[hp] Planner security headers (CSP etc.)** → [detail](items/2026-11-01-planner-security-headers-csp-etc.md)
- **CI follow-ups:** → [detail](items/2026-11-18-ci-follow-ups.md)
- **Small:** → [detail](items/2026-11-18-small.md)
- **[donald] Rests of the off-route / ride-question reviews…** → [detail](items/2026-11-21-review-rests-off-route-ride-question.md)
- **[umbau] A fresh device and the editing device can show a slightly different line, also without detours…** → [detail](items/2026-11-21-fresh-device-vs-editing-device.md)
- **[donald] After the release: MapLibre…** → [detail](items/2026-12-04-after-the-release-maplibre-could-not-gen.md)

## Waiting for the owner
- **Privacy page before the next release** → [detail](items/2026-12-25-privacy-page-before-the-next-release.md)
- (captain 2026-12-24) Delete the probe branches → [detail](items/2026-12-24-captain-2026-12-24-delete-the-probe-bran.md)
- **[donald] Words when an update does not install** – `msg_update_download_failed` says „Download … fehlgeschlagen – prüfe die Internetverbindung“ also when the file was damaged or Android's installer did not open → [detail](items/2026-12-06-in-app-update-trail-hint-and-back.md)
- **[donald] Only our signed apps on the map server?…** (owner 2026-11-25: decided with the launch plan, nothing built before) → [detail](items/2026-11-07-only-our-signed-apps-on-the-map-server-o.md)
- **Map server access before the public launch** (owner 2026-11-25: decided with the launch plan, nothing built before) → [detail](items/2026-11-18-map-server-access-before-the-public-laun.md)

## Later
- (captain 2026-12-25) prerelease.yml „Changes since“ takes the first test build of GitHub's unsorted release list – sort by published_at.
- (captain 2026-12-25) Loads still without an exact size: the weekly routing data refresh (silent), „Karten jetzt aktualisieren“ (size only while loading), the ask from 300 MB (an estimate). Rule: docs of LoadAmount (data-size branch).
- **Smoother map moves (owner, low priority, structural changes need his word)** – [cloud] far flights on feat/smoother-map-moves (core MapFlight.kt) → [detail](items/2026-12-25-smoother-map-moves.md)
- [pixel] Main thread blocked 762 ms when a far plan's route arrives – measure with the smoother map moves → [detail](items/2026-12-25-main-thread-at-route-arrival.md)
- NotRoutedBar grey, not red as the concept's „nicht berechnet“ – compare with the planner, ask the owner with a picture.
- **two-stage place search** → [detail](items/2026-12-23-two-stage-place-search.md)
- **offline address search may miss „Calle X“** → [detail](items/2026-12-24-offline-address-search-may-miss-calle-x.md)
- **search small leftovers** → [detail](items/2026-12-24-search-small-leftovers.md)
- **screenshots.yml (PR 74)** → [detail](items/2026-12-24-screenshots-yml-pr-74.md)
- **planner: first search of a session can lift the town…** → [detail](items/2026-12-24-planner-first-search-of-a-session-can-li.md)
- **old installs leftovers** → [detail](items/2026-12-24-old-installs-leftovers.md)
- **country name of a town-list place**: app Locale.getDisplayCountry vs planner Intl.DisplayNames can differ slightly.
- **FIRST for the next release: typos in the town list** → [detail](items/2026-12-23-first-for-the-next-release-typos-in-the.md)
- **ChainE2ETest openMyRoutes** → [detail](items/2026-12-24-chaine2etest-openmyroutes.md)
- **planner: town list missing when the network drops while the page loads** – fetch it again when the network is back.
- **first search after the app start ~4 s** on the Pixel 7 (map index ~2.1 s + word list ~2.0 s, 71 areas).
- flow 4 enters the same name twice („Suite München–Venedig“) – test only.
- **opening a tour sets the user's own T level** → [detail](items/2026-12-24-opening-a-tour-sets-the-user-s-own-t-lev.md)
- **OverviewSwipeE2ETest :79 again** → [detail](items/2026-12-24-overviewswipee2etest-79-again.md)
- **E2E: „skipped“ shows as green** (emulator/first-map skipped on 17./19./22./23.12.) – show skipped as skipped.
- **Product ideas for later releases** (features, wishes, tester ideas) live in `docs/ideas.md`; this list keeps technical and clean-up work only.
- [ ] **[donald] A net for…** → [detail](items/2026-12-15-a-net-for-appsyncedroutinghost-tourchang.md)
- [ ] **[hp] Planner: activity.ts OWN fallback names have no direct test** since WebActivityNamesTest went (W-3) (captain 2026-12-15)
- [ ] **[hp] Planner: keep the detour worker warm** → [detail](items/2026-12-15-planner-keep-the-detour-worker-warm.md)
- [ ] **CI: robolectric nativeruntime download fails often in unit.yml** (4× on 2026-12-15) – cache it (workflow PR) (captain 2026-12-15)
- [ ] **A2 tour store port, A3 BRouter module, A4 one…** → [detail](items/2026-12-15-a2-tour-store-port-a3-brouter-module-a4.md)
- [ ] **[hp] Planner: areas.ts tells „no network“ by…** → [detail](items/2026-12-14-planner-areas-ts-tells-no-network-by-its.md)
- [ ] **[hp] Planner: Save grey for a few seconds after…** → [detail](items/2026-12-14-planner-save-grey-for-a-few-seconds-afte.md)
- [ ] **After go-live, the open list** (app pictures, suite, Play, map loading; captain 2026-12-12) → [detail](items/2026-12-12-after-go-live.md)
- **Plan a done day of a multi-day tour again: the day…** → [detail](items/2026-12-04-plan-a-done-day-of-a-multi-day-tour-agai.md)
- **Plain words: „Routing-Daten“ → „Karte und Wege“, explain the SAC scale, tidy error texts (owner 2026-11-26: later; colours, dark mode, English diagnostics stay for now)…** → [detail](items/2026-11-26-plain-words-cleanup.md)
- **Multi-day tours – built in stages 1–4; current concept MD-0 … MD-11 in `docs/design/multi-day-tours.md` §0 (owner 2026-11-28)** → history: [detail](items/2026-11-17-multi-day-tours-concept-complete-nothing.md)
- **Plan sheet "a third lower"** – reached only ~23 % (d2885035); more needs touch targets smaller than 48 dp, owner
  said no (2026-10-31).
- **(optional) Gradle shared remote build cache** (e.g. a GCS bucket) for donald + CI + cloud sessions.
- **(low prio) Online place search depends on…** → [detail](items/2026-10-30-low-prio-online-place-search-depends-on.md)
- Tune the difficulty thresholds (Easy / Moderate / Difficult) with real tours.
- **Planner: a click on the route while the days are…** → [detail](items/2026-12-24-planner-a-click-on-the-route-while-the-d.md)
