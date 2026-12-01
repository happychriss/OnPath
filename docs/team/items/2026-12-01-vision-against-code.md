# VISION.md against the code (Chriss 2026-11-30 22:30; main 1c86b8359)

Read only: texts (German file, English compared by key and, where named, by words), defaults, questions, what goes out, the
code behind them. Nothing was started or tried; what is known from a device run is said. „clear“ = the sentence and the code
disagree; „view“ = it rubs, a matter of judgement. Not complete: navigation, recording and the planner's own layout were only
sampled. No key is missing in English or German, app and planner.

## Contradictions and friction

| # | VISION | Where | Why | |
| --- | --- | --- | --- | --- |
| 1 | „A new route comes only after asking.“ | `AppViewModel.refreshRd5` → `recalc()`; `PlanRecalcState` `msg_route_updated_newer_data` | routing data older than 35 days is fetched by itself and the open plan is routed again; the line may change, the grey „Plan mit neueren Kartendaten neu berechnet – bitte prüfe“ comes after it. Never during a tour. | clear |
| 2 | „What Plan shows is exactly what Navigate follows“ / „No surprises“ | `MultiDaySlice.leaveReason`, `overwriteWhole` | another „Markierten Wegen folgen“ level on an opened day: saving splices that line into the trip, which keeps its own level (item 2026-11-30-level-like-t-level) | clear |
| 3 | „No surprises“ | `PlanDocument.unsaved` (points, detour points) | a changed activity, T level or trails level of a saved plan still says „Gespeichert“; „Los geht's“ saves nothing then | clear |
| 4 | „Every text exists in German and English, with the same meaning.“ | `settings_sum_pace` | DE „lernt bei jeder Tour“ reads as learning across tours, EN „learns during each tour“; the code keeps nothing across tours (`TripPace`) | clear |
| 5 | „Google content is never stored or drawn“ | `settings_privacy_google`, `SharedPlaceResolve` | name and address of a place shared from Google Maps are kept on the marker; the privacy page says so (owner rule in the code) – the VISION sentence has no exception | clear |
| 6 | „Texts state facts, not guesses.“ | `setup_loc_why` „Standort und Touren bleiben auf deinem Handy“ | true until the user pairs (plans go encrypted), shares the location, or a map is loaded (the area goes out); the privacy page says it right, the setup sentence is absolute | clear |
| 7 | „Texts state facts“ | `TourInterruptedReceiver`, class comment | says the recording goes on with „Allow all the time“; the code never does (notification, „Weiter“). Not user text, but the code contradicts itself | clear (comment) |
| 8 | „a recording ends only on purpose“ | `TourInterruptedReceiver`, `nav_interrupted_boot` | after a reboot or an update the recording stands still until the user opens the app; nothing recorded is lost, the stretch until then is. Android does not let it start (owner decision in the code) | view |
| 9 | „change the plan on the way“ | `PlanLinkFlow` `msg_plan_link_after_tour`; `daypick_touring` | a plan link, or another day of the trip, cannot be opened while a tour runs | view |
| 10 | „No surprises“ | `RoutesGoSlice.openSharedTrip` | opening a plan link with days saves it in Meine Touren at once and sends it to the paired browser („sent 1“, seen on the Pixel 7 2026-11-30); a link without days is only shown | view |
| 11 | „No surprises“ | `SaveState.updateSavedAtStart` (`PlanAutoSave.SAVE_OVERWRITE`) | „Los geht's“ overwrites a changed saved route without a word; the version before stays under Zuletzt, where only one entry is kept (`Drafts.MAX = 1`) | view |
| 12 | „nothing that waits for your answer disappears by itself“ | the backup offer, backlog line „OnPath-Sicherung gefunden“ | field report 0.18.13: it came and went unanswered; today it is a row in the empty Meine Touren with ×, the report is not marked closed | view |
| 13 | „Texts state facts, not guesses“ | `suggest_pill_*`, `suggest_why_strong` („ruhig“, „schöne Wege“, „stark bei Natur“) | judgements shown like facts | view |
| 14 | „Texts state facts, not guesses“ | `msg_import_failed_damaged`, `msg_export_failed`, `plan_from_track_failed`, `sync_storage` („vielleicht“) | the cause is guessed for the user | view |
| 15 | „Texts state facts, not guesses“ | `maps_state_building` „%d %“, `wait_left_minutes`, `maps_card_preparing_min` | a percent and minutes for a map being built are estimates; elsewhere the code refuses a made-up percent („VISION 2026-11-27“); the owner called the time unreliable (29.11.) | view |
| 16 | „never technical“ | „Routing-Daten“ (about 10 texts), `sync_refused` „Sync-Server … (HTTP 4xx)“, `maps_err_bad_list` „Dateiliste“, `plan_err_profile_folder` | engine words in front of hikers; the owner parked the plain-words round (26.11., backlog „Later“) | view |
| 17 | „never technical“ | `MissingDataScreen`: `routes_missing_adb`, `routes_data_import` | a screen with USB debugging and a ZIP, only when map downloads are not available in the build (`blockingMissing`) | view |
| 18 | „the platform standard … the threshold to use it stays low“ | `msg_update_tour_text` | tells the user to tap „Fortsetzen“; the interrupted-tour notice says „Weiter“. No other German text in the files says „Fortsetzen“ | clear |
| 19 | „clear and friendly“, consistent | `multiday_maps_rest` „… lade ich im Hintergrund“ | the only text found where the app says „ich“ | view |
| 20 | „on foot or by bike“ | `daypick_question` „Welchen Tag möchtest du fahren?“, `nav_notif_paused_in_plan` „Weiterfahren“ | hikers are asked what to ride | clear |
| 21 | „clear and calm“; „no surprises“ | `SettingsSlice.mapGestureMeasured`, `maps_relief_auto_off` | the relief switches itself off when the map stutters and says so; the setting changes without asking | view |
| 22 | „Everything you need to set off … works on the phone“ | `nav_phone_too_long_text` | a route too long for the phone points to the browser (or to stops); fits the planning-ahead split, but is said in the moment of setting off | view |
| 23 | „nobody has to manage regions“ | `CellTriggers.ASK_BYTES` (300 MB), Settings → Offline-Karten (Aufräumen, Löschen, WLAN) | a question and a page to manage; the question is the owner's own (29.11. 22:28) | view |
| 24 | „no Google Play Services“ (spirit) | `setup_voice_install_google`, `setup_voice_google` | the app names Google's speech services as the easiest way when the phone has no voice; they are not Play Services and optional | view |
| 25 | „where app and planner serve the same situation, their main controls behave the same“ | backlog „Parity, open“ lines; day times | an old plan without a level, the saved mark, and day times (phone 30 min, planner 35 min for the same day, seen 2026-11-30) differ | clear (known) |

## Five places that meet it especially well

1. **Never lose a tour** – deleting goes to a 30-day bin; a recording under the minimum goes there too, with Rückgängig that stays until answered (`ShortRecordingDialog`).
2. **The app asks when arriving is at stake** – `nav_battery_*`: states time left, what the battery gives, what saving changes, „Nein danke“ beside it.
3. **No surprises on the way** – leaving the route: `takeNewRoute` / `keepOriginalRoute` are the user's choice (`TourSession`); the service behind it was not read.
4. **Open, free, no account** – the privacy page names each service, what goes and when; no analytics, ads or crash service was found in app or planner (searched for the usual names).
5. **Plain waiting** – „Für diese Gegend gibt es noch keine OnPath-Karte. Das Erstellen dauert ein paar Minuten.“, and the rule against made-up percents in `WaitWindow` / `BackgroundDownloads`.
