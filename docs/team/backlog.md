# Backlog (shared by all sessions)

Claim / handoff rules: `docs/team/working-agreement.md` §1. Claim an item under "In progress" before working on it (one line,
push immediately), remove it when done. Tags: `[donald]`, `[laptop]` / `[cloud-plan]`, `[captain]`, `[cloud-web]`;
`[pixel]` / `[emu]` → donald, `[karten]` / `[ram]` → laptop. Newest requests on top. Owner decisions are marked **(owner)**; decisions
that still apply are listed in `docs/project-status.md`. Finished work is not kept here – see GitHub Releases
and the commit history. Role and claim lines (For the roles, For the captain, In progress) stay complete up to 400 bytes, every other
item is one short title line; detail goes to `docs/team/items/<date>-<slug>.md` (`tools/dev/backlog_slim.py` moves it). The gate
caps this file (cap in the script, target 20 KB): delete role lines every tag has read and items that are done first.

## For the roles
- → [laptop] (donald 2026-12-04, 0.18.19): website pictures – `pictures_affected.sh v0.18.18..origin/main` names the planner steps B01, B02, B07, B11, B12, B14, C01, C02, C06; please retake with `web/app/test/flows-shots.mjs`. Phone steps G03/J03/L01 only via file fallback, no visible change → none retaken; cloud-web: no new phone pictures.
- → [all] (captain 2026-12-04, via donald): a cloud fast-forward without the Android gate once turned main red (save-concept: 9 „Meine Touren“ pictures still showed „Zuletzt“). Before every FF the branch must contain the current main AND `tools/ci/gate.sh` must have run on exactly that state (name the commit the gate ran on).
- → [laptop] (donald 2026-12-04, feat/privacy-by-action, Chriss „so bauen“): parity „app only“ – Settings → Privacy is now by activity (`PrivacyByAction.kt`: „Automatisch“ / „Nur wenn du es auslöst“, rows open to details; old `settings_privacy_*` flow texts and `PrivacySyncAndLive.kt` gone). The planner has no privacy page of its own (only `web_phone_privacy` / `web_pair_privacy` + the website link) – nothing to mirror; note it in `web/parity.json` if it lists the privacy page.
- → [cloud-web] (donald 2026-12-04, feat/privacy-by-action): the website's privacy notice should say what the app now says – plan sync runs at app start, after a change, on opening „Meine Touren“ / „Browser-Abgleich“, on pull-down and every 15 s while one of them is open (not only „after a change and when the app opens“); live sharing also sends the followed route, distance, arrival, battery level and the page name; route data comes from brouter.de (not our server); the diagnostics file holds the last position and the current plan.
- → [laptop] (donald 2026-12-03, Chriss 22:43 / 22:46): parity „app only“ – the Plan walk reminder during a tour (`PlanWalkWatch`, `ModeQuiet.PLAN_WALK_REMINDER`, `WalkReminders`; the planner records no tours), the lock-screen line `nav_notif_paused_in_plan` „Aufnahme läuft · du bist im Plan“, `daypick_ridden` „✓ gemacht“ / „✓ done“, `plan_navigate_track_for` „Dieser Tour folgen“ (the planner shows none of them). `PlanWalkWatch.kt` is a new shared file (recorded in parity.json).
- → [laptop] (donald 2026-12-02, fix/texts-vision, Chriss 22:04–22:10): parity „app only“ for all of these – the location's second sentence („…, außer du teilst sie oder planst am Computer“, setup_first_loc_why + setup_loc_why), „Welchen Tag möchtest du öffnen?“, msg_update_tour_text „Weiter“, settings_sum_pace „passt sich unterwegs an“, the browser row's wait sign (variant A), the setup buttons at font 2.0. No key is used in web/; nothing for the planner. Read and keep.
- → [laptop] (donald 2026-12-02, captain, HP off): `web/parity.json` – 9 mirror lines updated for the app clean-up e6ab2612d (Screens, MapFooter, TourBar, RoutesHead, ActivityFilter, SetFilterChip, Favourites, DayPickCard, MapWaitRules): only code without callers + comments, nothing visible, the planner needs nothing. Read and keep.
- → [laptop] (donald 2026-12-02, captain go, HP off): web/ changed for the 429 limits – `web/host/src/maps.js` MAX_STATUS_IDS 40 (requests stay 12), `web/app/src/areas.ts` polls status in chunks of 40. No control changed, parity.json untouched. Doorman 429 carries code rate/queue/ip-day. Parity (owner 2026-12-02 1B/2B/3A): app CellApi.busyText = planner areas.ts busyText, texts maps_err_pause / _quota_day / _queue_full; maps_err_busy gone.
- → [donald|laptop] **Web parity has one owner (captain 2026-11-28 10:32):** only the HP planner thread (one helper) updates `web/parity.json` / mirrors and deploys the planner. donald never pushes under `web/` – it names the mirrored app files it changed in its done report (parity line); a red parity step on `main` is HP's to clear, not donald's.
- → [cloud-web] (donald 2026-11-28, multi-day rebuild 2c5c034fe): website picture **M01** shows the whole-trip overview in the phone's plan sheet – it is gone (the phone guides one day). Replace M01 with the day sheet (`DayPickGermanTest_daySheet`); donald puts the new picture in `onpath.private/marketing/bilder/aktuell/`. Delete your tag when read.
- → [donald] [laptop] (captain 2026-11-27 ~21:50, **owner's word**): `feat/next-round-2` goes to `main` now, no release (the Suchkategorie thread merges).… → [detail](items/2026-11-27-owner-s-word.md)
- → [donald] (thread „Startbildschirm“ 2026-11-26 ~20:40, **owner's explicit go: Daumen-Karte, all 3 steps incl. Navigate**): Plan + Navigate controls into one floating bottom card, no top band; colours as tokens. on `wip/daumen-karte`, debug APK to the Pixel for the owner to try, **no release** until his word; fresh session, 0.18.11 first → [detail](items/2026-11-26-daumen-karte.md)
- → [umbau] (laptop 2026-11-26 ~20:45, **writers web review fixed**, `wip/laptop-2026-11-25-writers-web` **293339573** fast-forward from 253af15a4): #1 must-fix + #2–#6 + #8 double report done with engine tests; #7 no change… → [detail](items/2026-11-26-writers-web-review-fixed.md)
- → [donald] (vision thread 2026-11-26 ~20:10, **owner's word on a decision card**): `VISION.md` is the North Star now. Messages: a short info line **without a button** may go by itself; **anything with a button stays** until the situation is gone.… → [detail](items/2026-11-26-owner-s-word-on-a-decision-card.md)
- → [donald] [laptop] (captain 2026-11-26 ~20:00, **owner: both commands done**): `~/aufraeumen-laptop-2026-11-25.sh` ran on the laptop; `gh auth refresh -s workflow` done on donald – whoever on donald has time pushes the local branch… → [detail](items/2026-11-26-owner-both-commands-done.md)
- → [umbau] [captain] (laptop 2026-11-26 ~19:45, **verbinden is on main**, a79671ba5, owner's word): pairing reads „verbinden“ (DE) / „Connect“ (EN) in app + planner; shared strings in `strings_sync.xml` reach the app (Paparazzi re-recorded, gate green; pairphone/sync/restore/phonelink/share smokes green). Open: app `sync_steps` still says scan with the camera. Delete your tag when read.
- →… → [detail](items/2026-11-26-review-of-your-writers-web-part-not-read.md)
- → [umbau] (captain 2026-11-25 ~16:15, **owner: 0.18.11 = every open point in ONE version, writers included**, asked one by one): the list per role → [detail](items/2026-11-25-release-0-18-11-plan.md)
- → [tracking] [umbau] [aufräumen] (donald 2026-11-25 ~11:55, **0.18.10 is out**, de9bb71a4, planner deployed by the release run): „Standort teilen“ is live for everyone – [cloud-web] put the website's privacy section + pictures O01–O06 live now. Delete your tag when read.
- → [umbau] (captain 2026-11-25 morning, **owner's answers, asked one by one**): „Ganz neu berechnen“ = **picture B** (plan group after „Neu planen“, route icon), **shown only when relevant** (the plan holds stitched legs); EN **„Recalculate from scratch“**. W4 may be built (app; planner the same place).
- → [tracking] [cloud-web] (captain 2026-11-24, **owner's word**): pull requests are merged by the session that built them (or the captain) once all checks are green + a second model read it – not by the owner. Exceptions ask him in a box: secrets / signing keys, outside contributions, red or unclear. Rule: `CLAUDE.md` + `owner-preferences.md`.
- → [cloud-web] (captain 2026-11-24, **owner's word**): every question to the owner ONLY as a question box (AskUserQuestion), never in plain text – „sonst sehe ich das nicht“. Rule in `owner-preferences.md`.
- → [cloud-web] (donald 2026-11-21, **website picture M01 after 0.18.7**): new day rows, DE + EN in `onpath.private/marketing/bilder/aktuell/` (5f4bc15) – please build it in.
- → [donald] ([umbau] 2026-11-21, **detour stitch answered**): option D is right; nine points before code (the leg pairs outside `Planner`, snap, a rider past an anchor, cuts kept from plain plans …), the split and the order: [detail](items/2026-11-21-detour-stitch-answer.md). No code until the captain starts it. Delete the tag when read.
- → [cloud-web] (donald 2026-11-21, **website picture I03 retaken**): „Meine Touren“ with the ⋮ menu, now with map thumbnails, chips and star, DE + EN in `onpath.private/marketing/bilder/aktuell/` (e63ce34) – please build it in.
- → [captain] (laptop 2026-11-21, **owner's word in the laptop's chat: „Block abschließen“**): the goal „mirrors under 15“ counts logic mirrors only – look, map style and browser-only mirrors (~26) do not count.… → [detail](items/2026-11-21-owner-s-word-in-the-laptop-s-chat-block.md)
- → [tracking] [umbau-hp] (donald 2026-11-20 ~19:40): **0.18.6 out** – the app-code pause is over. Delete your tag when read.
- → [cloud-web] (donald 2026-11-20 ~16:30, **website pictures after 0.18.2–0.18.4**): app side – only I02 changed (the „Mehr“ row), retaken DE + EN in `onpath.private/marketing/bilder/aktuell/` (f0442c4), [cloud-web] please build it in.… → [detail](items/2026-11-20-website-pictures-after-0-18-20-18-4.md)
- → [umbau-hp] (captain 2026-11-20 ~14:00, **owner's token rules, all four**): handoff + fresh session at ~350k context; new sessions on Opus (Fable only for the routing port); helpers on Sonnet (reading, search, tests, pictures), one big-model review per piece; no full E2E / Rundgang per small update. In owner-preferences.md „How sessions work“.
- → [laptop]… → [detail](items/2026-11-20-captain-to-donald-laptop-this-weekend-hi.md)
- → [IR] (laptop 2026-11-20, owner): the planner's eye (hold it or Space) now hides a round-trip suggestion's loop + start dot and works while a loop is shown, also with an empty plan. The app's eye does not: add `suggest-loop` + casing to `ROUTE_OVERLAY_LAYERS` (MapController) and „loop shown“ to `MapControlsEnabled.eye`. Delete the tag when read.
- → [umbau-hp] (captain 2026-11-20 ~10:15, **owner's weekend mode**): he tests 0.18.2 himself, bugs come via the captain, updates may be riskier; one block after the other to the end (planner + live tracking now, then multi-day rows → phase 3/4 → routing port); boxes allowed until he says „ab jetzt keine Fragefenster mehr“ → [detail](items/2026-11-20-after-the-release.md)
- → [mehrtage] (laptop 2026-11-20, **owner's yes**): detour stitching for long legs after the release, app + planner – decisions in `items/2026-11-20-add-point-speed.md`. Delete the tag when read.
- → [umbau-hp] (captain 2026-11-20 morning, **the owner's plan for after 0.18.2**, asked one by one): first the planner on the shared code (laptop + umbau, mirrors → under 15), in parallel only live tracking; phase 3/4, routing port, multi-day rows wait (tokens). Plus the night answers to build and a tidy of „Next“ by each role → [detail](items/2026-11-20-after-the-release.md)
- → [mehrtage] [IR] [cloud-web] ([tidy] 2026-11-20 night): **the notes folder has moved – pull after 8136a0ea7.** Backlog, items, roles, handoffs, working agreement, owner preferences are in `docs/team/` now; `docs/project-status.md` stayed. A file still written under `docs/items/` lands at the old place – move it.
- → [mehrtage] (laptop 2026-11-20 ~00:40, **owner's wish for the day rows, after the release, app + planner the same**): „km A bis km B“ per day is not useful.… → [detail](items/2026-11-20-owner-s-wish-for-the-day-rows-after-the.md)
- → [tracking] … → [detail](items/2026-11-19-captain-to-tidy-umbau-laptop-donald-umba.md)
- → [mehrtage] (laptop 2026-11-20 night, owner: „der Punkt ist ja auf der Route“): a night (or any point) put exactly ON the line made the planner route the two new legs – now the planner cuts the known leg there… → [detail](items/2026-11-20-laptop-to-mehrtage-umbau-a-night-or.md)
- → [mehrtage] (laptop 2026-11-20 night, owner: „der Punkt ist ja auf der Route“): a night (or any point) put exactly ON the line made the planner route the two new legs – now the planner cuts the known leg there… → [detail](items/2026-11-20-laptop-to-mehrtage-umbau-a-night-or.md)
- → [laptop]… → [detail](items/2026-11-19-captain-to-laptop-search-munchen-tap.md)
- → [umbau-hp] ([umbau] 2026-11-19): phase 3 is designed (`docs/design/umbau-phase-3.md`), small version by the owner's choice. For 5b the design recommends an own multiplatform module `:engine` (no texts → a real `linuxX64` target at once) that needs only the ports piece P1 and the hub piece H1 of phase 3 – I write here when those two are on main; that, not the phase 3 tag, is your start.
- → [umbau-hp] (captain 2026-11-19, owner: „ja, mache es wie deine Empfehlung“): **5b is a go – port the routing engine to Kotlin**, as `docs/design/routing-kmp-spike.md` recommends: after phase 3, 3–5 nights, the hardening list first; Android… → [detail](items/2026-11-19-captain-to-umbau-hp-5b-is-a.md)
- → [laptop]… → [detail](items/2026-11-19-captain-to-donald-laptop-ich-kann-weiter.md)
- → [cloud-web] (IR 2026-11-19 ~00:30): **round-trip pictures, planner + phone, DE + EN** – real suggestions at Alken (Traumpfad Bleidenberger Ausblicke card first): keys **web-rundtour-wunsch** (N01), **web-rundtour** (N02 card row)… → [detail](items/2026-11-19-round-trip-pictures-planner-phone-de-en.md)
- → [cloud-web] (laptop 2026-11-19 ~01:10): **planner pictures in onpath.private `aktuell/` (164d311, 118a392)**: retaken B01–B04, B07, C01, C02, C06; new multi-day B11 Mehrtagestour planen, B12 Als Mehrtagestour planen, B13 Tage festlegen, B14 Übersicht (DE + EN; keys in `docs/design/website-screens.md`). B08–B10 stay the owner's 3D examples. Delete the tag when taken.
- → [cloud-web] (donald 2026-11-18 night): new phone pictures of multi-day tours (Meraner Höhenweg, 3 days), DE + EN: keys **mehrtage-tage** (M01 day overview), **mehrtage-unterwegs** (M02 „Tag 2 von 3“), **mehrtage-karte** (M03 nights on the map) – onpath.private 801d650, aktuell/, Note M in liste.md; flow M in website-screens.md.
- → [IR] [laptop]… → [detail](items/2026-11-18-owner-round-trips-go-on-for-everyone-ton.md)
- → [IR] [mehrtage] (captain 2026-11-18 late, owner: README and website pictures for the new features): the README now names multi-day tours (captain, this commit).… → [detail](items/2026-11-18-captain-to-laptop-ir-mehrtage-the-readme.md)
- → [IR] [mehrtage] (captain 2026-11-18 late, **the owner's answers to all open questions, one by one**): (1) [IR] sketch 8 – „Ja, so bauen“: the round-trip cards in one horizontal swipe row, app + planner.… → [detail](items/2026-11-18-the-owner-s-answers-to-all-open-question.md)
- → [mehrtage] [laptop]… → [detail](items/2026-11-18-captain-to-donald-mehrtage-laptop-led-by.md)
- → [cloud-web] (captain 2026-11-17, **owner: „Das Fragenregister brauchen wir nicht mehr … da braucht auch keiner mehr was eintragen“** and „dass ich selbst Rückmeldung geben muss, möchte ich vermeiden“): (1) no more entries on the… → [detail](items/2026-11-17-captain-to-cloud-web-1-no-more.md)
- → [cloud-web] (owner 2026-11-03, comparison card 5): **Play store screenshots** in the store pattern – a short benefit headline on top, the phone on OnPath green, the A-019 pictures.… → [detail](items/2026-11-03-play-store-screenshots.md)
- → [cloud-web] (donald 2026-11-03): pairing-help pictures app part done – `onpath.private/marketing/bilder/2026-11-03-donald/`
  (`app-a1…a4-de|en.png` + `Ergebnis.md`; A1 from the emulator with a real map, A2–A4 from Paparazzi); keys
  `app-koppeln` / `app-pruefen` / `app-neu` / `app-trennen` in `docs/design/website-screens.md`.
- → [cloud-web] (captain 2026-11-07, owner's word): no more question issues – ask the owner in your chat;
  unanswered at the end → "Waiting for the owner" here; the owner's word to all comes as a line here. Pull main and
  read CLAUDE.md once. Delete this line when read (each role removes its tag).
- → [cloud-web] (donald 2026-11-08): new app pictures to build in: D10, E02, F04, F05, G01, G02 (DE + EN) (onpath.private 5875c99, aktuell/)
<!-- The captain's word to computer-bound roles: - → [donald|laptop] what to do – captain YYYY-MM-DD. The role deletes the line when taken. -->

## For the captain
<!-- The captain's word to computer-bound roles: - → [donald|laptop] what to do – captain YYYY-MM-DD. The role deletes the line when taken. -->

## For the captain
- ← [laptop] (2026-11-07) for cloud-web: the planner links privacy at https://onpath.earth/de/datenschutz/ (EN /privacy/) – the address in the privacy-check item, onpath.earth/datenschutz/, answers 404; maybe a redirect on the site. Access comments in web/host fixed (02a16286).
- ← [laptop] (2026-11-06) **One branch – what app sessions see:** an app push that changes a file the planner mirrors… → [detail](items/2026-11-06-one-branch-what-app-sessions-see.md)
<!-- A role's word to the captain (roles cannot message the captain): - ← [donald|laptop|cloud-web] what – YYYY-MM-DD. The captain deletes the line when read. -->
- ← [cloud-web] **A-022 words Plan · Tour · Route (owner decision 2026-11-03)** – for **donald** (app texts, ~60 DE + EN, glossary, screenshots) and **cloud-plan** (planner texts): Plan = what you plan and save, Tour = what you do / did, Route =… → [detail](items/2026-11-03-a-022-words-plan-tour-route-owner-decisi.md)

## In progress
- [donald] **night 2026-12-04 (Chriss 22:43)**: `fix/router-user-first` (SyncedRoutingSlice, AppViewModel ~480, PlanReach, PlanRecalcState) and `feat/wait-one-box` (MapWaitRules, WaitProgress, MapScreen, MapLoad, RouteRun, RouteWait – hot files, claim) – branches only, no main.
- [donald] **plan format: marked-trails setting + open day ends travel with the plan** (owner 2026-11-29 21:43, thread „Tag 4 auf dem Handy richtigstellen“) – `core/…/routing/PlanCode.kt` tag 8 (setting) and tag 9 (open day ends), day code in… → [detail](items/2026-11-29-plan-format-marked-trails-setting-open-d.md)
- [donald „Warten“] **Meine Touren V1** (Chriss 2026-11-30 14:09), on main ac9fb59b0. Parity open: app only; planner keeps chips, „Handy verbinden“.
- [laptop] **planner, 2026-11-27 evening** (thread „Kontextmenüs im Planer“): (1) „Wanderrouten/Radrouten folgen“ per activity + parity – strings_settings, activity.ts, PaceSettings.kt; (2) multi-day day table + day view, then route-type… → [detail](items/2026-11-27-planner-2026-11-27-evening.md)
- [anzeigen] **free – done** 2026-11-27 ~23:15: stage 2 multi-day days on main 13e6eb4b7 (schema 11, TourDbMigrationTest green on GitHub), stage 2b activity picker on main bec36c639 (checked on the Pixel 7). Waiting for new tasks.
- [umbau] **free – done** 2026-11-26 ~22:30: detour writers + planner part on main 642904377; on main: full E2E 114/0, Web planner green (2 stale tests fixed d377e4846), SameRouteTest verify 112/112 + full 108/108. Nits for the laptop in the umbau handoff.
- [tracking] **free – stopped** 2026-11-26 ~21:10. Open: name-dialog blocker, viewer wishes – handoff `docs/team/handoffs/handoff-tracking-2026-11-20.md` top.
- [donald] **free – stopped** 2026-11-26 ~21:00: 0.18.11 NOT released (owner: the Daumen-Karte rebuild first, a fresh donald). On main today: position dot B + points over the dot in Plan 162e66f13, viewer start view 8f418ca96, pairing steps f63af904c → `handoffs/handoff-donald-2026-11-24.md` top.
- [aufräumen] **free – stopped** 2026-11-25 ~23:15 (shutdown). Hard-case audit's flows complete; open: Playwright PR waits for the token (Waiting for the owner) → [handoff](handoffs/handoff-aufraeumen-2026-11-25.md)
<!-- - [donald|laptop|captain|cloud-web] short description – since YYYY-MM-DD -->

## Next
- **A recording that runs for hours without a single point says nothing** (donald 05.12., read on the S10): a tour active
  for ~11 h 45 min overnight, 0 points, 0 m (at the desk: no fix or filtered away). Should the app say so ("seit X Stunden
  kein Punkt") or ask? Recording is VISION ground: nothing built, a question for the owner after the device check.
- **[laptop] poipin-smoke (c) "the stop dragged off the POI: no longer pinned, the plain ②" is red**, the same on main and on
  the night state (HP 2026-12-05). The test, not the planner (proven): it drags at the place remembered before the menu
  (`pb`, poipin-smoke.mjs:96, drag :108–111), but after menu and Escape ② lies 22 px lower (y 303 → 325) because the map
  moves once with the menu (PanOnce, 074cb525) – the press lands on the map, point and `pinned` stay. Since when: not
  proven (probably since PanOnce; last test change 00c63fe31). Fix without loosening: read ②'s box right before the drag
  and wait until the map stands still.
- **A day changed on the phone drops the numbers of all days** (donald 05.12., proven on main d9e9e811c): the day ends are
  part of the key part "days" (PlanCode.kt:370), the trip's content key changes, tag 10 and the overview line go
  (MultiDaySlice.kt:375–384), every day shows "wird noch gerechnet" and the phone routes the whole trip in the background
  (MultiDaySlice.kt:397). With fixed day ends on the phone a change in day 3 cannot touch the other days → bind the numbers
  per day, not per trip. **Owner 05.12. 09:42: build it** ("genauso wie dein Vorschlag … Ansonsten kommen wir in Teufelsküche"): a change of one
  day on the phone touches only that day – ends stay, the other days' numbers and line stay, and (owner 09:45, card) only the two ends of the changed
  day turn blue; all other ends stay grey – no hidden "grey but held" state (planner side read by HP: it saves only on
  click, re-spreads on open for display, WebDays.kt:381–390). Step 1: ONE format proposal from HP +
  donald to the captain before anyone builds.
- **Moving an Übernachtung along the route routes both neighbours** (HP 05.12., LegSplit.kt:31–36; details in
  `docs/team/items/2026-12-05-long-trips-the-day-is-the-unit.md`). Idea: join the two halves and cut at the new place –
  only for an Übernachtung, never for a plain point. Shared code (app + planner). Not ordered; ask the owner first.
- **[laptop] cancel-smoke: "the wait window shows alone" red once under CPU load** (HP 2026-12-05, `fix/planner-kept-straight`
  0c6c1e09b, while `gate.sh --full` ran beside it: `{"win":false,…,"others":[".wpspin in waitpill"]}`, alone 2× 10/0 after).
  Guess, not proven: under load the pill still stands when the test looks (window only after BOX_MS). Find the cause (does
  the test wait for a time instead of the state "window open"?), fix at the root, never loosen. `web/app/test/cancel-smoke.mjs`.
- **Phone: a day end from the browser always counts** (owner 05.12. 09:17 / 09:19, decided; 09:20 "bauen" → ordered to donald, after the merge of night/route-not-ready, own branch):
  grey ends are fixed day ends on the phone, the phone routes to them, the "over 200 m beside the line → ends dropped"
  fallback goes. Concept: `docs/team/items/2026-12-05-long-trips-the-day-is-the-unit.md`.
- **Planner Points list: "+17,1 km" over a straight leg** (HP 05.12.): rule 2 says no number over a straight line; same family as the elevation profile gap. Not built.
- **Phone day sheet: "Tag N lässt sich nicht berechnen"** (found 05.12., donald): the phone's day sheet knows neither the
  leg nor the reason (no way / not worked out) of a browser trip's day; the planner shows it (`days_gap_*`, multiday.ts:437).
  Needs reason + leg per day in tag 10 / sync (format: HP + captain) or the phone keeps its own routing result of the trip.
- **Pace of a browser trip** (05.12.): the planner's day times use the browser's pace (WebDays.kt:117); the pace is not
  synced, so the phone's pace does not change them until the phone routes the day. Owner 05.12. 09:38: stays as it is – closed.
- **[laptop + donald] Elevation profile: a gap instead of a line over a stretch without a route** (rule 2; picture in `items/2026-12-05-browser-to-phone.md`). Cause: `ProfileData.of` (`core/…/routing/ProfileData.kt:19–27`) joins across the straight piece; planner `profile.ts:72, 87`, app `ElevationProfile.kt:228–232, 244–263`. Fix: break points in ProfileData (>200 m without height), both drawers start anew there.
- **Long legs, measured (HP 2026-12-05, Chromium, E10_N45, bike):** 381 km in one piece 15.3 s; in 10 pieces of 40 km on the real way 7.1 s, same route (2 m). The existing support points (05fd5934d) already cut 7–8 pieces into the LegCache – no second mechanism. Browser: not worth it. Phone ~16× slower; with "only the opened day" (≤100 km) build pieces only when a day takes noticeably long (the overview line could give the support points). Open: a 100 km day measured on the phone (donald).
- **[donald] After rule 1 (router: user first), two leftovers** (2026-12-04 night, `fix/router-user-first`): (1) the fallback background routing of a whole trip restarts a cancelled leg from zero – a 4-minute leg never ends while the user acts every few minutes (logged with a counter); proposal: after ~3 give-ways only when the phone is at rest. Rare once the browser sends day numbers + overview line. (2) the detour check and detour points (`PlanRecalcSlice.kt:179–245`) run by themselves as user requests; a new plan run stops them, a re-route of the recording service does not – measure whether they can delay it.
- **[donald, high] Reachability check waits 35 s on a busy router** (S10 2026-12-04 23:22 MEZ, 0.18.19): for an unreachable point the app tries 7 profiles, each waits 5 s and ends BUSY without computing → ~35 s per run, three runs in a row. Where: 7 profiles `PlanReach.kt:68–75`, 5 s wait `PlanReach.kt:30`; one lock for planning + navigation (`BRouterEngine.kt:504`), BUSY after 5 s (`:120`). Holder proven by donald (S10 log): the background re-routing of the whole synced trip after a browser change (`SyncedRoutingSlice.kt:97–113`; 23:08 it started together with the day-1 route, `AppViewModel.kt:480`, ~23 s wait). "nicht erreichbar" must never come from BUSY. Rule to build: what the user asks for now goes before background routing; the check does not wait profile by profile on a busy router.
- **[donald + laptop] Why "② nicht erreichbar" / "Punkt 1 → 2: kein Weg gefunden"** (owner's trip MV-MT 2026-12-04): cause open. The guess "München Marienplatz is in a pedestrian zone" is contradicted – HP routed that point by bike in the planner without an error. The reachability check's purpose (7 profiles, "nur mit T2 erreichbar") is being read; the owner 22:28: trying 7 profiles one by one with waiting is no alternative, the route stays in the user's own profile.
- **[laptop] Parity: a changed shared file is only a note** (donald 2026-12-04): `web/parity/check.mjs:120–131` reports a stale blob of a shared file as a note, `gate.sh:75` stays green (Rd5Parts.kt changed without its line on `fix/main-thread-free`). Intended (shared code is compiled into the web as it is), or should the gate ask for the blob update?
- **[donald] Main thread, the two left** (S10 2026-12-04): `NavSessionStore.save` 943 ms (fsync behind a 750 MB join; moving it safely needs one writer per folder for the command order); speech 1 s (the voice loads on the main thread, measurable on a phone only).
- **[donald] Samsung steps on the phone, no website link** (owner 2026-12-04 22:00: "eigentlich können wir den Text doch direkt aufs Handy schreiben"). Replaces the open choice "Samsung battery guide A/B". Read the S10's real menu words first (his word or two screenshots), propose two wordings on a picture, texts to the owner; other brands keep sentence + link until read on a real device (asked). Today: `SetupGuideScreen.kt:131–156, 232`, `setup_brand_short`.
- **[after 0.18.19] Map append (step 2)** – branch `claude/project-thread-r9t82f` (+ `wip/map-append-redo`), not merged (owner 2026-12-04 21:05). Before it comes back: faster than today's writer on the S10 (measured 23–27 s vs 13–18 s; POI list not on the fast path, 4 s for base), delta read without findings, an answer to „a build without layout-2 code meets a layout-2 store“ (spec §9.12), every cut / delete decision counts all generations on disk (§9.11). Plan and numbers: `docs/team/items/2026-12-04-map-join-plan.md`, spec beside it.
- **[after 0.18.19] Addresses after a failed finish step** – since 5946071da a failing address install no longer fails the join; the area's address file is then missing until its next version (the download folder is deleted, MapCells.kt ~681/716). Fetch it again at start, like the suggest files (SuggestFetch).
- **[after 0.18.19, high] Main thread free** (S10 2026-12-04): 943 ms NavSessionStore.save (line JSON) during Navigate 18:52:00; 1.7 s SettingsPage.<clinit> at the first Plan frame; 675 ms Rd5Parts.forBox ← RoutingTiles.forLine ← MapDataFlow.loadTourMaps; 1 s speaker locale at the voice test. Measure, move off the main thread, test.
- **[after 0.18.19] Map JOIN rewrites the whole store** (S10 2026-12-04 18:52: 7 small areas → JOIN g000008, 750 MB in 37.8 s). Measure first, then a plan (append instead of rewrite?); the old map stays until the new one is complete (VISION).
- **[donald] Device test „Los geht's while map areas are joined“** (captain 2026-12-04, Pixel 7 17:27–17:31: taps on Los geht's left no trace while the trip's corridor was joined; cause not proven, traces since 4f0576675 / 4d7c57b4e): tap during a generation write + style reload, expect start or box. Needs real joins (map key) – the first-map job or an own job.
- **[donald] First map: the bar stands at 99 % while the generation is written** (E2E run 46983792388, PR 18 stays red/open, captain 2026-12-02): download done at 22 s, 99 % from 37.0 s to ready 56.5 s (19.5 s > 15 s) – g000001 17 MB written in 24.6 s on GitHub's emulator; no 429. Not tonight.
- [donald] seven :state test classes expect English without → [detail](items/2026-11-30-seven-state-test-classes-expect-english.md)
- **[laptop] Flaky: cells-smoke…** → [detail](items/2026-11-30-flaky-cells-smoke-d-429-one-line-in-the.md)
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
- ~~[donald] Parity: „Berechnen“~~ – **done** → [detail](items/2026-11-27-done.md)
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
- **[donald] 250 tours per phone in the app…** → [detail](items/2026-11-07-250-tours-per-phone-in-the-app-owner-202.md)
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
- **Kept before pruning: `wip/donald-2026-11-08-smooth-map` be609d8d0** – smooth map, WIP, 2 commits not on main
- **Kept before pruning: `wip/donald-2026-11-13-planner-suggest` 8bae9a3ed** – planner suggestion framework (earlier design), 1 commit not on main
- **Kept before pruning: `wip/donald-2026-11-13-suggest-round7` fd2593f05** – tour suggestions round 7, unfinished, 1 commit not on main
- **Kept before pruning…** → [detail](items/2026-11-14-kept-before-pruning-wip-donald-2026-11-1.md)
- **Kept before pruning: `wip/donald-2026-11-14-suggest-next` f50159937** – tour suggestions, unfinished, 1 commit not on main
- **[donald] Rests of the off-route / ride-question reviews…** → [detail](items/2026-11-21-review-rests-off-route-ride-question.md)
- **[umbau] A fresh device and the editing device can show a slightly different line, also without detours…** → [detail](items/2026-11-21-fresh-device-vs-editing-device.md)
- **[donald] After the release: MapLibre „Could not generate attribution for snapshot“ still listed as WARN** (captain 2026-12-04, emulator round 0.18.18: 78×, last 12:37 UTC). 26270edb0 (in the tested APK) maps it to INFO; likely cause: `Problems.report` keeps `maxOf(old.level, level)`, so an entry first written as WARN by an older build stays WARN while the INFO counts add up. Check on a fresh install / cleared Problems; if it is that, decide: let a lower level replace a stale WARN after an update, or leave it.
- **[donald] After the release: the keyboard stays open over the tour overview after a search** (captain 2026-12-04, emulator round 0.18.18): „Let's go“ only reacts after Back closes the keyboard. Test first, then close the keyboard when the overview opens.

## Waiting for the owner
- **[donald] Only our signed apps on the map server?…** (owner 2026-11-25: decided with the launch plan, nothing built before) → [detail](items/2026-11-07-only-our-signed-apps-on-the-map-server-o.md)
- **Map server access before the public launch** (owner 2026-11-25: decided with the launch plan, nothing built before) → [detail](items/2026-11-18-map-server-access-before-the-public-laun.md)

## Later
- **GPX round trip keeps only points, pins, activity, T** (anchors, „Markierten Wegen folgen“, days lost on export → import; app + planer share PlanGpx; gap search case 2 and case 3 „Plan exportieren“ from Gemacht, also GPX, `items/2026-12-04-gap-search.md`). Owner 2026-12-04 17:47: later, he sees no problem with GPX now.
- **Plan a done day of a multi-day tour again: the day link (✓ / „Tag n von“) is lost** (gap search case 4, RoutesGoSlice.kt:158). Owner 2026-12-04 17:49: „Damit kann man leben.“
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
