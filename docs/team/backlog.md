# Backlog (shared by all sessions)

Claim / handoff rules: `docs/team/working-agreement.md` §1. Claim an item under "In progress" before working on it (one line,
push immediately), remove it when done. Tags: `[donald]`, `[laptop]` / `[cloud-plan]`, `[captain]`, `[cloud-web]`;
`[pixel]` / `[emu]` / `[karten]` / `[ram]` → donald. Newest requests on top. Owner decisions are marked **(owner)**; decisions
that still apply are listed in `docs/project-status.md`. Finished work is not kept here – see GitHub Releases
and the commit history. Role and claim lines (For the roles, For the captain, In progress) stay complete up to 400 bytes, every other
item is one short title line; detail goes to `docs/team/items/<date>-<slug>.md` (`tools/dev/backlog_slim.py` moves it). The gate
caps this file (cap in the script, target 20 KB): delete role lines every tag has read and items that are done first.

## For the roles
- → [laptop] (cloud 2026-12-10, fix/search-national-parks, Chriss 22:02): parity reason (3) shared code – the online search keeps OSM national parks / protected areas (kind „park“, label „Park“), drops only other boundaries (PhotonParser.skipped, also Nominatim); the planner gets it through WebSearch as is. Live check „Torres del Paine“ against Photon on HP.
- → [all] (captain 2026-12-06, **owner**): from the next release „one check ships“ → [detail](items/2026-12-06-one-check-ships.md)
- → [all] (Chriss 2026-12-06 13:21): the tour cap is **500**, hard, phone + browser together (was 250); the browser refuses a pairing above it → [detail](items/2026-12-06-250-tours-hard-for-both-pairing-refused.md)
- → [cloud-web] (laptop 2026-12-04 night, after 0.18.19): planner pictures B01, B02, B07, B11, B12, B14, C01, C02, C06 renewed (DE + EN) in onpath.private `marketing/bilder/aktuell/` (eeb1c4a, line in liste.md) – take them into the website with the 0.18.19 run.
- → [laptop] (donald 2026-12-04, 0.18.19): website pictures – `pictures_affected.sh v0.18.18..origin/main` names the planner steps B01, B02, B07, B11, B12, B14, C01, C02, C06; please retake with `web/app/test/flows-shots.mjs`. Phone steps G03/J03/L01 only via file fallback, no visible change → none retaken; cloud-web: no new phone pictures.
- → [all] (captain 2026-12-04, via donald): a cloud fast-forward without the Android gate once turned main red (save-concept: 9 „Meine Touren“ pictures still showed „Zuletzt“). Before every FF the branch must contain the current main AND `tools/ci/gate.sh` must have run on exactly that state (name the commit the gate ran on).
- → [laptop] (donald 2026-12-04, feat/privacy-by-action, Chriss „so bauen“): parity „app only“ – Settings → Privacy is now by activity… → [detail](items/2026-12-04-donald-to-laptop-parity-app-only.md)
- → [cloud-web] (donald 2026-12-04, feat/privacy-by-action): the website's privacy notice should say what the app now says – plan sync runs at app start, after a change, on opening „Meine Touren“ / „Browser-Abgleich“, on pull-down and every… → [detail](items/2026-12-04-donald-to-cloud-web-the-website-s.md)
- → [laptop] (donald 2026-12-03, Chriss 22:43 / 22:46): parity „app only“ – the Plan walk reminder during a tour (`PlanWalkWatch`, `ModeQuiet.PLAN_WALK_REMINDER`, `WalkReminders`; the planner records no tours), the lock-screen line… → [detail](items/2026-12-03-donald-to-laptop-parity-app-only.md)
- → [laptop] (donald 2026-12-02, fix/texts-vision, Chriss 22:04–22:10): parity „app only“ for all of these – the location's second sentence („…, außer du teilst sie oder planst am Computer“, setup_first_loc_why + setup_loc_why)… → [detail](items/2026-12-02-donald-to-laptop-parity-app-only.md)
- → [laptop] (donald 2026-12-02, captain, HP off): `web/parity.json` – 9 mirror lines updated for the app clean-up e6ab2612d (Screens, MapFooter, TourBar, RoutesHead, ActivityFilter, SetFilterChip, Favourites, DayPickCard, MapWaitRules): only code without callers + comments, nothing visible, the planner needs nothing. Read and keep.
- → [laptop] (donald 2026-12-02, captain go, HP off): web/ changed for the 429 limits – `web/host/src/maps.js` MAX_STATUS_IDS 40 (requests stay 12), `web/app/src/areas.ts` polls status in chunks of 40. No control changed, parity.json untouched.… → [detail](items/2026-12-02-donald-to-laptop-web-changed-for.md)
- → [donald|laptop] **Web parity has one owner (captain 2026-11-28 10:32):** only the HP planner thread (one helper) updates `web/parity.json` / mirrors and deploys the planner. donald never pushes under `web/` – it names the mirrored app files it changed in its done report (parity line); a red parity step on `main` is HP's to clear, not donald's.
- → [cloud-web] (donald 2026-11-28, multi-day rebuild 2c5c034fe): website picture **M01** shows the whole-trip overview in the phone's plan sheet – it is gone (the phone guides one day). Replace M01 with the day sheet (`DayPickGermanTest_daySheet`); donald puts the new picture in `onpath.private/marketing/bilder/aktuell/`. Delete your tag when read.
- → [donald] [laptop] (captain 2026-11-27 ~21:50, **owner's word**): `feat/next-round-2` goes to `main` now, no release (the Suchkategorie thread merges).… → [detail](items/2026-11-27-owner-s-word.md)
- → [donald] (thread „Startbildschirm“ 2026-11-26 ~20:40, **owner's explicit go: Daumen-Karte, all 3 steps incl. Navigate**): Plan + Navigate controls into one floating bottom card, no top band; colours as tokens. on `wip/daumen-karte`, debug APK to the Pixel for the owner to try, **no release** until his word; fresh session, 0.18.11 first → [detail](items/2026-11-26-daumen-karte.md)
- → [donald] (vision thread 2026-11-26 ~20:10, **owner's word on a decision card**): `VISION.md` is the North Star now. Messages: a short info line **without a button** may go by itself; **anything with a button stays** until the situation is gone.… → [detail](items/2026-11-26-owner-s-word-on-a-decision-card.md)
- → [cloud-web] (donald 2026-11-21, **website picture M01 after 0.18.7**): new day rows, DE + EN in `onpath.private/marketing/bilder/aktuell/` (5f4bc15) – please build it in.
- → [cloud-web] (donald 2026-11-21, **website picture I03 retaken**): „Meine Touren“ with the ⋮ menu, now with map thumbnails, chips and star, DE + EN in `onpath.private/marketing/bilder/aktuell/` (e63ce34) – please build it in.
- → [cloud-web] (donald 2026-11-20 ~16:30, **website pictures after 0.18.2–0.18.4**): app side – only I02 changed (the „Mehr“ row), retaken DE + EN in `onpath.private/marketing/bilder/aktuell/` (f0442c4), [cloud-web] please build it in.… → [detail](items/2026-11-20-website-pictures-after-0-18-20-18-4.md)
- → [cloud-web] (IR 2026-11-19 ~00:30): **round-trip pictures, planner + phone, DE + EN** – real suggestions at Alken (Traumpfad Bleidenberger Ausblicke card first): keys **web-rundtour-wunsch** (N01), **web-rundtour** (N02 card row)… → [detail](items/2026-11-19-round-trip-pictures-planner-phone-de-en.md)
- → [cloud-web] (laptop 2026-11-19 ~01:10): **planner pictures in onpath.private `aktuell/` (164d311, 118a392)**: retaken B01–B04, B07, C01, C02, C06; new multi-day B11 Mehrtagestour planen, B12 Als Mehrtagestour planen, B13 Tage festlegen, B14 Übersicht (DE + EN; keys in `docs/design/website-screens.md`). B08–B10 stay the owner's 3D examples. Delete the tag when taken.
- → [cloud-web] (donald 2026-11-18 night): new phone pictures of multi-day tours (Meraner Höhenweg, 3 days), DE + EN: keys **mehrtage-tage** (M01 day overview), **mehrtage-unterwegs** (M02 „Tag 2 von 3“), **mehrtage-karte** (M03 nights on the map) – onpath.private 801d650, aktuell/, Note M in liste.md; flow M in website-screens.md.
- → [cloud-web] (captain 2026-11-17, **owner: „Das Fragenregister brauchen wir nicht mehr … da braucht auch keiner mehr was eintragen“** and „dass ich selbst Rückmeldung geben muss, möchte ich vermeiden“): (1) no more entries on the… → [detail](items/2026-11-17-captain-to-cloud-web-1-no-more.md)
- → [cloud-web] (owner 2026-11-03, comparison card 5): **Play store screenshots** in the store pattern – a short benefit headline on top, the phone on OnPath green, the A-019 pictures.… → [detail](items/2026-11-03-play-store-screenshots.md)
- → [cloud-web] (donald 2026-11-03): pairing-help pictures app part done – `onpath.private/marketing/bilder/2026-11-03-donald/`
  (`app-a1…a4-de|en.png` + `Ergebnis.md`; A1 from the emulator with a real map, A2–A4 from Paparazzi); keys
  `app-koppeln` / `app-pruefen` / `app-neu` / `app-trennen` in `docs/design/website-screens.md`.
  unanswered at the end → "Waiting for the owner" here; the owner's word to all comes as a line here. Pull main and
  read CLAUDE.md once. Delete this line when read (each role removes its tag).
- → [cloud-web] (donald 2026-11-08): new app pictures to build in: D10, E02, F04, F05, G01, G02 (DE + EN) (onpath.private 5875c99, aktuell/)
<!-- The captain's word to computer-bound roles: - → [donald|laptop] what to do – captain YYYY-MM-DD. The role deletes the line when taken. -->

## For the captain
- ← [laptop] (2026-11-06) **One branch – what app sessions see:** an app push that changes a file the planner mirrors… → [detail](items/2026-11-06-one-branch-what-app-sessions-see.md)
<!-- A role's word to the captain (roles cannot message the captain): - ← [donald|laptop|cloud-web] what – YYYY-MM-DD. The captain deletes the line when read. -->
- ← [cloud-web] **A-022 words Plan · Tour · Route (owner decision 2026-11-03)** – for **donald** (app texts, ~60 DE + EN, glossary, screenshots) and **cloud-plan** (planner texts): Plan = what you plan and save, Tour = what you do / did, Route =… → [detail](items/2026-11-03-a-022-words-plan-tour-route-owner-decisi.md)

## In progress
- [cloud] **search finds national parks** (Chriss 2026-12-10, thread „Suche nach Torres del Paine prüfen“), branch fix/search-national-parks, files core/…/search/OnlineSearch.kt, Nominatim.kt, Place.kt, strings_search.xml – since 2026-12-10
- [donald] **night 2026-12-04 (Chriss 22:43)**: `fix/router-user-first` (SyncedRoutingSlice, AppViewModel ~480, PlanReach, PlanRecalcState) and `feat/wait-one-box` (MapWaitRules, WaitProgress, MapScreen, MapLoad, RouteRun, RouteWait – hot files, claim) – branches only, no main.
- [donald] **plan format: marked-trails setting + open day ends travel with the plan** (owner 2026-11-29 21:43, thread „Tag 4 auf dem Handy richtigstellen“) – `core/…/routing/PlanCode.kt` tag 8 (setting) and tag 9 (open day ends), day code in… → [detail](items/2026-11-29-plan-format-marked-trails-setting-open-d.md)
- [donald „Warten“] **Meine Touren V1** (Chriss 2026-11-30 14:09), on main ac9fb59b0. Parity open: app only; planner keeps chips, „Handy verbinden“.
- [laptop] **planner, 2026-11-27 evening** (thread „Kontextmenüs im Planer“): (1) „Wanderrouten/Radrouten folgen“ per activity + parity – strings_settings, activity.ts, PaceSettings.kt; (2) multi-day day table + day view, then route-type… → [detail](items/2026-11-27-planner-2026-11-27-evening.md)
- [cloud] **planner: „Plan speichern?“ before a changed plan is replaced + the plan-loss gaps W4b/W1b/W6b** (Chriss 2026-12-10 22:19, captain) – branch `fix/unsaved-plan-gaps`: web/app/src main.ts, gpximport.ts, recent.ts; test unsaved-flows.mjs (in zuletzt-smoke). Inventory /mnt/project-files/captain/ungespeichert-bestand.md.
<!-- - [donald|laptop|captain|cloud-web] short description – since YYYY-MM-DD -->

## Next
- [ ] **[laptop] search-spinner-smoke is red locally and not in CI**: „6 s without an answer, nothing on the map: … no words about online“ fails on 83ae645f2 the same (2026-12-11, HP). Find out whether the test or the page is wrong; put it in a web.yml group once green. Not loosened.
- [ ] **[after release] Detour stitching for long legs, app + planner (owner 2026-11-20)** → [detail](items/2026-11-20-add-point-speed.md)
- [ ] **[after release] Day rows: not „km A bis km B“ (owner 2026-11-20)** → [detail](items/2026-11-20-owner-s-wish-for-the-day-rows-after-the.md)
- [ ] **[after go-live, donald] Recorded tour: the ferry is not ridden distance (owner 2026-12-09)**: GPS points on a ferry leg leave distance and average out; summary „82 km gefahren · 23 km Fähre“ (working wording, picture first). Touches recording (class 1): test with a replayed ride first. ~1–2 days.
- [ ] **[laptop, pre-prod] Overview ranges cost requests** → [detail](items/2026-12-06-overview-ranges-cost-worker-requests.md)
- [ ] **[captain] Pocket ended, screen stays off – wanted?** → [detail](items/2026-12-06-pocket-ended-screen-stays-off.md)
- [ ] **[laptop] Planner: old route numbers while loading** → [detail](items/2026-12-06-planner-shows-the-previous-route-numbers-while-loading.md)
- [ ] **[donald, later] E2E: mixed list runs Newcomer keyless** → [detail](items/2026-12-05-newcomer-e2e-mixed-list-runs-keyless.md)
- [ ] **[ask Chriss after 0.18.19] After Clear, one shared point relinks the old route** → [detail](items/2026-12-05-after-clear-one-shared-point-relinks-the-old-route.md)
- [ ] **[after 0.18.19] Held background areas: reason on pill + notification** → [detail](items/2026-12-05-held-background-areas-say-why-on-pill-and-notification.md)
- [ ] **[laptop, pre-prod] Sync host: mailbox use counted on every request** → [detail](items/2026-12-06-mailbox-counters.md)
- [ ] **[later, captain's go] Sync: mailbox restart unnoticed (bug B)** → [detail](items/2026-12-05-sync-restart-of-the-mailbox-goes-unnoticed.md)
- [ ] **[later] Test runs use the testers' daily limit** → [detail](items/2026-12-05-test-runs-count-against-the-daily-limit.md)
- [ ] **[donald] In-app update: log trail, hint text, Back** → [detail](items/2026-12-06-in-app-update-trail-hint-and-back.md)
- [ ] **[laptop] ui-shots stops at My routes** → [detail](items/2026-12-06-ui-shots-stops-at-my-routes-more.md)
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
- **Map wait window at font scale 2.0 (donald 05.12.)** → [detail](items/2026-12-05-map-wait-window-at-font-scale-2-0-donald.md)
- **Day window keeps the old build note** → [detail](items/2026-12-05-day-window-keeps-the-old-build-note.md)
- **Planner: "straight line for now" under a finished…** → [detail](items/2026-12-05-planner-straight-line-for-now-under-a-fi.md)
- **noway-smoke flickers (05.12.)** → [detail](items/2026-12-05-noway-smoke-flickers-05-12.md)
- **Pace of a browser trip on the phone** → [detail](items/2026-12-05-pace-of-a-browser-trip-on-the-phone.md)
- **sync-smoke on main (donald's build)…** → [detail](items/2026-12-05-sync-smoke-on-main-donald-s-build-save-w.md)
- **S10 check 05.12.…** → [detail](items/2026-12-05-s10-check-05-12-donald-test-build-of-mai.md)
- **„kein Weg“ for any unknown router failure** → [detail](items/2026-12-05-kein-weg-for-any-unknown-router-failure.md)
- **Trip without day numbers: empty rows, no sentence** → [detail](items/2026-12-05-trip-without-day-numbers-empty-rows-no-s.md)
- **night-place-holds, left open by donald** → [detail](items/2026-12-05-night-place-holds-left-open-by-donald.md)
- **A recording that runs for hours without a single…** → [detail](items/2026-12-05-a-recording-that-runs-for-hours-without.md)
- **[laptop] poipin-smoke (c) "the stop dragged off the…** → [detail](items/2026-12-05-poipin-smoke-c-the-stop-dragged-off-the.md)
- **Moving an Übernachtung along the route routes both…** → [detail](items/2026-12-05-moving-an-ubernachtung-along-the-route-r.md)
- **[laptop] cancel-smoke: "the wait window shows alone"…** → [detail](items/2026-12-05-cancel-smoke-the-wait-window-shows-alone.md)
- **Phone day sheet: "Tag N lässt sich nicht berechnen"** → [detail](items/2026-12-05-phone-day-sheet-tag-n-lasst-sich-nicht-b.md)
- **Pace of a browser trip** → [detail](items/2026-12-05-pace-of-a-browser-trip.md)
- **[laptop + donald] Elevation profile: a gap instead…** → [detail](items/2026-12-05-elevation-profile-a-gap-instead-of-a-lin.md)
- **Long legs, measured…** → [detail](items/2026-12-05-long-legs-measured-hp-2026-12-05-chromiu.md)
- **[donald] After rule 1 (router: user first), two…** → [detail](items/2026-12-04-after-rule-1-router-user-first-two-lefto.md)
- **[donald, high] Reachability check waits 35 s on a…** → [detail](items/2026-12-04-reachability-check-waits-35-s-on-a-busy.md)
- **[donald + laptop] Why "② nicht erreichbar" /…** → [detail](items/2026-12-04-why-2-nicht-erreichbar-punkt-1-2-kein-we.md)
- **[laptop] Parity: a changed shared file is only a note** → [detail](items/2026-12-04-parity-a-changed-shared-file-is-only-a-n.md)
- **[donald] Main thread, the two left** → [detail](items/2026-12-04-main-thread-the-two-left.md)
- **[donald] Samsung steps on the phone, no website link** → [detail](items/2026-12-04-samsung-steps-on-the-phone-no-website-li.md)
- **[after 0.18.19] Map append (step 2)** → [detail](items/2026-12-04-map-append-step-2.md)
- **[after 0.18.19] Addresses after a failed finish step** → [detail](items/2026-12-05-addresses-after-a-failed-finish-step.md)
- **[after 0.18.19, high] Main thread free** → [detail](items/2026-12-04-main-thread-free.md)
- **[after 0.18.19] Map JOIN rewrites the whole store** → [detail](items/2026-12-04-map-join-rewrites-the-whole-store.md)
- **[donald] Device test…** → [detail](items/2026-12-04-device-test-los-geht-s-while-map-areas-a.md)
- **[donald] First map: the bar stands at 99 % while the…** → [detail](items/2026-12-02-first-map-the-bar-stands-at-99-while-the.md)
- [donald] seven :state test classes expect English without → [detail](items/2026-11-30-seven-state-test-classes-expect-english.md)
- **[laptop] Flaky: cells-smoke…** → [detail](items/2026-11-30-flaky-cells-smoke-d-429-one-line-in-the.md) · [Cancel](items/2026-12-06-phonelink-cancel.md)
- **[donald] `RoutingSpot` leftovers** (waiting 2026-11-30): unused in the app, the planner names its `DELAY_MS` – with HP.
- **[donald] Enforce the test inputs** → [detail](items/2026-11-30-enforce-the-test-inputs.md)
- **[laptop] Planner: `openInAppIntent` (plans.ts) and…** → [detail](items/2026-12-01-planner-openinappintent-plans-ts-and-pla.md)
- **[laptop] Six planner smokes run nowhere** → [detail](items/2026-12-01-six-planner-smokes-run-nowhere.md)
- **[laptop] Smokes run silently without routing data** → [detail](items/2026-11-30-smokes-run-silently-without-routing-data.md)
- **[laptop] suggest-smoke runs nowhere regularly** → [detail](items/2026-11-30-suggest-smoke-runs-nowhere-regularly.md)
- **Finding (laptop 2026-11-30): suggest-smoke stopped…** → [detail](items/2026-11-30-finding-laptop-2026-11-30-suggest-smoke.md)
- **[laptop] Planner: remove the unused `WebSign`** (+ its WebWaitTest case) once „no background sign“ is final (captain 2026-11-29 23:35).
- Picture first (owner 2026-11-29 21:56 "ja"): one block → [detail](items/2026-11-29-picture-first-owner-2026-11-29-21-56-ja.md)
- **[donald] A map tile can stay coarse after „map::at: key not found“**: MapLibre 13.7.1 bug, only modelled. Report upstream? (owner)
- **[donald] Log „0 region(s) load on“ at the first place**: counts the route window only.
- **[donald] `FirstMapDownloadE2ETest` never ran on GitHub** (no map key; patch in `tools/ci/pending`): owner decides on the secret.
- **Unit tests on GitHub go red by the network** (Maven Central 429): PR 29 and PR 30 wait for the owner.
- **The phone times a saved line without way attributes** → [detail](items/2026-11-29-the-phone-times-a-saved-line-without-way.md)
- **[laptop] Planner: „nur Übersicht“ like the…** → [detail](items/2026-11-29-planner-nur-ubersicht-like-the-app-s-pil.md)
- **„Route wird berechnet“ shows…** → [detail](items/2026-11-29-route-wird-berechnet-shows-lauft-seit-0.md)
- **Map loading: the time estimate is unreliable** → [detail](items/2026-11-29-map-loading-the-time-estimate-is-unrelia.md)
- **„OnPath-Sicherung gefunden“ shows briefly and…** → [detail](items/2026-11-29-onpath-sicherung-gefunden-shows-briefly.md)
- **Round-trip cards: „⌄ mehr“ stays open while…** → [detail](items/2026-11-29-round-trip-cards-mehr-stays-open-while-s.md)
- **[donald] App: a multi-day trip is guided one day at a time – start/end rule, ✓ on arrival, whole-trip planning out of the app (owner 2026-11-28 „kristallklar“, after 0.18.12)…** → [detail](items/2026-11-28-app-multiday-one-day.md)
- ~~[donald] Parity: multi-day panel like the planner~~… → [detail](items/2026-11-28-dropped.md)
- **[laptop] Planner: route type as a segment row (variant A) + multi-day day table and day view (owner 2026-11-27)…** → [detail](items/2026-11-27-planner-route-type-and-day-table.md)
- **[donald] App: multi-day day table like the planner…** → [detail](items/2026-11-27-app-multi-day-day-table-like-the-planner.md)
- **[donald] Shorter phone setup: first start asks only location; notifications + battery at the first tour; brand / saver hints only where affected (owner 2026-11-26)…** → [detail](items/2026-11-26-shorter-phone-setup.md)
- **[donald + laptop] Context menus: one scheme for order and wording – Start · Stopp · Ziel, „Als …“, three groups (owner 2026-11-26)…** → [detail](items/2026-11-26-context-menus-wording.md)
- **[donald + laptop] LordTriangel's PRs 20–22 – parked by the owner 2026-11-24 (to-do, other work first)…** → [detail](items/2026-11-24-lordtriangel-prs-20-22.md)
- **[laptop] Restore the replaced plan – the app's box is on main (2e754723f), the planner part is yours (owner 2026-11-24, picture approved)…** → [detail](items/2026-11-24-restore-replaced-plan.md)
- **[laptop] Tidy up hp like donald…** → [detail](items/2026-11-24-cleanup-inventory.md)
- **[donald] Check with the owner's Pixel on 2026-11-18…** → [detail](items/2026-11-18-check-with-the-owner-s-pixel-on-2026-11.md)
- **[laptop] POI click on a slow phone after a pan…** → [detail](items/2026-11-17-poi-click-on-a-slow-phone-after-a-pan-20.md)
- **[IR] Tour suggestions – state…** → [detail](items/2026-11-17-tour-suggestions-state-docs-history-hand.md)
- **[laptop] Kept places in the planner – UI + browser…** → [detail](items/2026-11-15-kept-places-in-the-planner-ui-browser-st.md)
- **[donald + laptop] Favourite tours…** → [detail](items/2026-11-13-favourite-tours-owner-2026-11-13-variant.md)
- **[donald] Beta bug button (owner 2026-11-10, chat)…** → [detail](items/2026-11-10-beta-bug-button-owner-2026-11-10-chat-st.md)
- **[donald] First feedback from a tester (owner 2026-11-08)** → [detail](items/2026-11-08-tester-first-feedback.md)
- **[donald] Design round after 0.17.4…** → [detail](items/2026-11-07-design-round-after-0-17-4-owner-2026-11.md)
- **[laptop] Idea: saved plans open without routing…** → [detail](items/2026-11-07-idea-saved-plans-open-without-routing-ag.md)
- **[donald] Bugs seen while taking the Meran 0.17…** → [detail](items/2026-11-07-bugs-seen-while-taking-the-meran-0-17-pi.md)
- **[donald] (low) Vellau → Leiteralm routes over the…** → [detail](items/2026-11-07-low-vellau-leiteralm-routes-over-the-gam.md)
- **[donald] Smoother on older phones…** → [detail](items/2026-11-07-smoother-on-older-phones-owner-field-202.md)
- **[donald] Handy einrichten: "Links vom Planer in…** → [detail](items/2026-11-07-handy-einrichten-links-vom-planer-in-onp.md)
- **[laptop] Pairing from a phone camera ends in the…** → [detail](items/2026-11-07-pairing-from-a-phone-camera-ends-in-the.md)
- **[donald] In-app privacy texts say more than the code…** → [detail](items/2026-11-07-in-app-privacy-texts-say-more-than-the-c.md)
- **[donald] Navigation neu – the rest of the owner's…** → [detail](items/2026-11-01-navigation-neu-the-rest-of-the-owner-s-f.md)
- **[laptop] Planer: gekoppelt = eine Liste, alles…** → [detail](items/2026-11-06-planer-gekoppelt-eine-liste-alles-synchr.md)
- **[laptop] Planner follows the app's plan rules of…** → [detail](items/2026-11-06-planner-follows-the-app-s-plan-rules-of.md)
- **[cloud-plan] Planner follows the app's plan rules of…** → [detail](items/2026-11-06-planner-follows-the-app-s-plan-rules-of-2.md)
- **[laptop] Web planner – novice walkthrough…** → [detail](items/2026-11-06-web-planner-novice-walkthrough-owner-202.md)
- **[donald] Flow map + novice walkthrough…** → [detail](items/2026-11-06-flow-map-novice-walkthrough-docs-design.md)
- **[donald] Pixel review 2026-11-06 – open bugs** → [detail](items/2026-11-06-pixel-review-2026-11-06-open-bugs.md)
- **[donald → owner] Save-path proposals…** → [detail](items/2026-11-06-save-path-proposals-docs-design-save-pat.md)
- **[pixel] Owner's points of 2026-11-06 – check on…** → [detail](items/2026-11-06-owner-s-points-of-2026-11-06-check-on-th.md)
- **[donald] Voice: the roundabout sentence on the…** → [detail](items/2026-11-06-voice-the-roundabout-sentence-on-the-own.md)
- **[cloud-plan] Flaky web smokes on GitHub – the rest** → [detail](items/2026-11-06-flaky-web-smokes-on-github-the-rest.md)
- **[donald] Onboarding – first-use hints…** → [detail](items/2026-11-05-onboarding-first-use-hints-proposal-2026.md)
- **[cloud-plan] Web: within-a-leg wait bar** → [detail](items/2026-11-05-web-within-a-leg-wait-bar.md)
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
- **[cloud-plan] Planner security headers (CSP etc.)** → [detail](items/2026-11-01-planner-security-headers-csp-etc.md)
- **CI follow-ups:** → [detail](items/2026-11-18-ci-follow-ups.md)
- **Small:** → [detail](items/2026-11-18-small.md)
- **[donald] Rests of the off-route / ride-question reviews…** → [detail](items/2026-11-21-review-rests-off-route-ride-question.md)
- **[umbau] A fresh device and the editing device can show a slightly different line, also without detours…** → [detail](items/2026-11-21-fresh-device-vs-editing-device.md)
- **[donald] After the release: MapLibre…** → [detail](items/2026-12-04-after-the-release-maplibre-could-not-gen.md)
- **[donald] After the release: the keyboard stays open…** → [detail](items/2026-12-04-after-the-release-the-keyboard-stays-ope.md)
- [ ] **[donald, with the next release push] Git hash in the diagnostics export (captain 2026-12-12)**: branch `prep/export-git-hash` is ready (`app/build.gradle.kts`: BuildConfig.GIT_HASH from `-PgitHash`, else „local“; the report's first line names it). It touches the release file, so it goes in with the next release push on Chriss' word. Then prerelease.yml and release.yml pass `-PgitHash` (today prerelease.yml passes only the version, the hash is in the tag alone).

## Waiting for the owner
- **[donald] Only our signed apps on the map server?…** (owner 2026-11-25: decided with the launch plan, nothing built before) → [detail](items/2026-11-07-only-our-signed-apps-on-the-map-server-o.md)
- **Map server access before the public launch** (owner 2026-11-25: decided with the launch plan, nothing built before) → [detail](items/2026-11-18-map-server-access-before-the-public-laun.md)

## Later
- [ ] **[donald] Developer tools: the button „Kartendaten (.zip) … importieren“ is cut off at the bottom** (Pixel 7, OnPath Test 0.18.20, 2026-12-12): the list must scroll to its end.
- [ ] **[donald, after go-live] Play bundle with native debug symbols** (Play Console warning on 0.18.20): `ndk { debugSymbolLevel = "SYMBOL_TABLE" }` for the Play build only (build config = a pull request); the mapping warning needs nothing (minify off). Also: the one wrong far fix before a GPS re-anchor stays a one-point piece – check what the map and the tour bounds make of it.
- [ ] **[donald, now] A real GPS jump stops the recording** (captain 2026-12-12, core „never lose a track“): `PointFilter.judge` compares every fix with the last GOOD point – one wrong far fix accepted, and every true fix after it is a JUMP until d/dt falls under 35 m/s (50 km ≈ 24 min without track). Re-anchor after ~5 consecutive JUMP fixes that agree with each other (a new track piece); a red core test first.
- [ ] **[donald, after go-live] Suite: a red step in the middle of a tour ends and saves it** (no tour left open for the next flow); **GPS gone on the Pixel** (flow 3, `SUITE_GPS=1`): find why „Kein GPS“ did not come, before it runs again.
- [ ] **[donald, after go-live] Findings from the app pictures on 87e3c9782** (captain 2026-12-11, none blocks the release): (a) off the route the card says „150 m northeast“ and the question under it „60 m off the route“ – one number; (b) search in flight mode says the online search does not answer instead of the offline note, and the Google Maps link sits under the navigation bar; (c) during a tour „Shown POIs read in ~135 ms on the main thread“ every ~270 ms; (d) „Gleich rechts“ spoken before „Los geht's“; (e) starting at the goal says „Du stehst mitten auf der Route“; (f) a language switch during a tour draws the goal as a grey „2“, not the red flag; (g) the POI list empty 2 s after its read at the first start (PoiTap WARN, suite flow 1). Each: a red test first, wording only after the owner saw it.
- [ ] **[donald, after go-live] The suite's time steps on a clock it can wind forward** (owner 2026-12-11 21:17): flow 3's battery rule (≥ 30 min of tour, ≥ 3 % drop) and every other time-based step run on an injected clock instead of waiting real minutes – „a release is short“ (`docs/team/testing.md`).
- [ ] **[laptop, next version] Planner undo / redo beside the pill** (owner 2026-12-11 19:32): the arrows sit a little below the pill today; he looked for them left of the pill, on the same line. First look at how other map and editing apps place undo / redo (current platform guidance), then variants as pictures at 1440 and 1366; the app's parity line with it.
- [ ] **[donald, after go-live] Join the searched cell first, its neighbours after** (captain 2026-12-11, not before go-live): measured on the Pixel 7 (main b902bcbc1, tools/measure-map-load dad3ee348, raw data ~/onpath-cells-work/measure-map-load/2026-12-11_1350/): a built cell, „missing → joined“ Wi-Fi median 10.7 s (90 % 13.8 s, n=15), throttled 10/3 Mbit/s 34.6 s; the own cell is on the phone after ~3.7 s, ~7 s is waiting for 1–3 neighbour cells + region packages joined in one generation. Expected ~4 s on Wi-Fi. Needs its own tests first: a route to a goal in a neighbour cell must not turn red for a moment and then jump (VISION: nothing flashes).
- [ ] **[donald, after go-live] Opening a plan by link or from „Meine Touren“ checks for newer routing data too** (captain 2026-12-11, not before go-live – it touches opening every plan): today only a plan restored at app start is checked; opening a link or a saved plan goes through `PlanEditState.change` → `RouteRun.Event.PlanEdited` → `editPending`, and a route with an edit pending has `freshen=false`, so no `RoutingDataCheck` follows (found by full-suite flow 3, test/flow-bad-day 74acbec28). Wanted: the same rule as the restored plan – check, say „Newer routing data installed“ only when the route changed, the saved plan changes only on save. The suite test stays on the restored-plan path until then.
- [ ] **[routing, after go-live] Crossings from the router** (owner 2026-12-10 21:21, next release, not now): the crossing cue reads the junction from the app's own map data today; a router patch would give BRouter's junction data to VoiceGuide. Look at it with natural DE / EN sentence variants.
- [ ] **[routing, after go-live] Push the bike where komoot does (profile, captain 2026-12-09 „C“, frozen until go-live)**: on a GPX import the bike profiles (touring / trekking / MTB) cannot follow short stretches walkers may take – a footway with steps, a footbridge (sample tour: 2.6 km of track routed as 6.7 km round it; on foot it follows). komoot pushes there. Idea: a pushing cost for such ways instead of a ban, measured with the GPX test set (GpxImportCheck + gpx-import-check.mjs, external-docs/).
- [ ] **[routing] „Furten meiden“: first teach touring.brf / trekking.brf fords** (Chriss 2026-12-08 asked for the option with „Fähren meiden“; captain 2026-12-08): only hiking-mountain.brf (onpath_ford_factor) and mtb.brf know fords today, so a switch would do nothing for Fahrrad, E-Bike and Gravel. Then the switch like „Fähren meiden“ (MarkedTrails bit, PlanCode tag 8, app Settings → Planen + planner activity drop-down), text „Furten meiden“ word for word, no explanation line.
- [ ] **[app] Imported GPX track grey under the plan on the phone + "folgt dem Track auf X %"** (owner 2026-12-08: later, not now): the track travels with the plan to the phone; size question first (TrackCode thinning, 32 KiB sync item). Concept: /mnt/project-files/befunde/gpx-import-konzept.md, packages D + E.
- [ ] **[app] Settings button in Navigate held like Stop / Pause / Plan** (owner 2026-12-07, not to build yet): during navigation the settings button opens only on a long press, the same rule as the bar (pale = hold with the filling band and the "Gedrückt halten" hint, strong = tap; one 10-s UnlockWindow for all; no OK dialog – it gets tapped too). It must be clear to the user (owner): a lock mark on every pale button is the fallback idea. Changing the profile there keeps the grey "… geändert · Rückgängig" line.
- [ ] **[app] Automatic re-route as a setting, default off** (owner 2026-12-07, not to build yet): on = the new route is taken without the question, never silently ("Neue Route" said, a line "Neue Route · Original anzeigen"); leaving out a stop stays a question. App only (the planner does not navigate). Today: always ask (docs/plan-auto-reroute.md Q1).
- [ ] **[app, voice] Junction announcement on the bike** (owner 2026-12-07, not to build yet): at the important junctions BRouter already gives (a crossing road at least as important as the own), say "Kreuzung überqueren, dann noch X km weiter". On foot (owner 2026-12-07): "Geradeaus" at lonely junctions only, against the doubt "should I turn here?" – said when the last junction (or the last sentence) is a while back, e.g. ≥ 300 m (threshold open); dense town crossings drop out by themselves. Street and way names ("rechts in die Laurinstraße") as the next step; measurement and plan in the voice thread's findings (donald 2026-12-07).
- **GPX round trip keeps only points, pins, activity, T** → [detail](items/2026-12-04-gpx-round-trip-keeps-only-points-pins-ac.md)
- **Plan a done day of a multi-day tour again: the day…** → [detail](items/2026-12-04-plan-a-done-day-of-a-multi-day-tour-agai.md)
- **[donald + laptop] Send a finished recorded tour…** → [detail](items/2026-11-28-send-a-finished-recorded-tour-its-gpx-tr.md)
- **Plain words: „Routing-Daten“ → „Karte und Wege“, explain the SAC scale, tidy error texts (owner 2026-11-26: later; colours, dark mode, English diagnostics stay for now)…** → [detail](items/2026-11-26-plain-words-cleanup.md)
- **Multi-day tours – built in stages 1–4; current concept MD-0 … MD-11 in `docs/design/multi-day-tours.md` §0 (owner 2026-11-28)** → history: [detail](items/2026-11-17-multi-day-tours-concept-complete-nothing.md)
- **Plan sheet "a third lower"** – reached only ~23 % (d2885035); more needs touch targets smaller than 48 dp, owner
  said no (2026-10-31).
- **(optional) Gradle shared remote build cache** (e.g. a GCS bucket) for donald + CI + cloud sessions.
- **(low prio) Online place search depends on…** → [detail](items/2026-10-30-low-prio-online-place-search-depends-on.md)
- **iPhone version** – direction and order in `docs/design/multiplatform.md`; core logic free of Android
  (`SharedCoreRuleTest`).
- **Open source + self-hosted map servers…** → [detail](items/2026-11-18-open-source-self-hosted-map-servers-conc.md)
- **Replace the tour's route by a saved route during a tour** → [detail](items/2026-10-31-replace-the-tour-s-route-by-a-saved-rout.md)
- **Tour suggestions — feedback captured, not…** → [detail](items/2026-11-08-tour-suggestions-feedback-captured-not-s.md)
- **Ideas:** outdoor mode, way back on own track, hut info, first-start intro / help page.
- **Map wishes (only when the owner says so):** → [detail](items/2026-11-18-map-wishes-only-when-the-owner-says-so.md)
- **Unverified paths (owner: keep):** → [detail](items/2026-11-18-unverified-paths-owner-keep.md)
- Tune the difficulty thresholds (Easy / Moderate / Difficult) with real tours.
