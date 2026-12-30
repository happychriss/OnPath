# Pictures of OnPath: one list for every use

## Idea
Every picture of OnPath – website, help, Google Play, film and anything later – comes from one list. The pictures are
sorted into **flows**: short stories in one place (Meran), step by step, the way a person uses OnPath. Taken in order,
each flow is easy to reproduce and easy to understand, and the same picture serves every use. Steps no page uses yet
stay in the list on purpose: they are important moments of the app.

Each step knows which screen it shows, so after an app change only the pictures of the changed screens are taken
again. Only a new look of the map itself asks for every picture with a map.

## Requirements
**The list**
1. Every picture is a step of a flow; a file name says the flow, the step and what the picture shows, in German and
   English (`<flow><step>-<what you see>-de.png` / `-en.png`); a name is never reused for another content.
2. Each step names the website key it is used under, the screenshot tests that show its screen and, for a step
   without one, the source file whose change makes a new picture; the picture tools read these columns, so they stay
   in the table form below.
3. Google Play pictures and the film are made from the flow pictures, not from extra shots.
4. Texts the planner shows come from the app's shared strings, so a change there also means new planner pictures.

**Taking pictures**
5. Only the steps whose screens changed since the pictures on the site are taken again. A change of the map style asks
   for every step with a map; without a map are: A01 A02 A03 A05 A06 C04 C08 E07 F02 K02 L01 L03 L04 O02 O06.
6. All pictures use the same Meran scenario: the same hike, the same inn on the way, the same bike route and
   multi-day tour, plausible numbers, German then English, flight mode for everything on the way.
7. No test or demo marks, no simulator chip, never the owner's real position; secrets (pairing codes, share links)
   are blurred and never in git or a picture.
8. Each picture is checked by the words on its screen before it is taken, and looked at before it goes on the site.
9. A picture shows only what the app really shows; what a picture cannot show (spoken street names) the website says
   in words.
10. The website never presents the phone as the place to plan a multi-day tour; that is the browser planner's job
    (see `multi-day-tours.md`).
11. A change that adds, renames or removes a screen or its snapshot updates this list in the same branch;
    `tools/dev/pictures_affected.sh --check` finds no stale snapshot name.
12. New pictures go to the private picture folder with one line each (file, version, date); videos never go into a
    repository.

## Picture list
### A – First start and setup (app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| A01 | `A01-start-bildschirm` | start screen: paper, icon, wordmark | – | `splash` | start screen / theme |
| A02 | `A02-handy-einrichten` | Einstellungen → Handy einrichten: Standort, Vibration, Akku with what is missing | handy-einrichten · help akku-sicherung | `settingsPage` `settingsPageLower` | `ui/setup/SetupGuideScreen.kt` |
| A03 | `A03-sprachansagen-testen` | setup step voice: "Stimme testen" | – (voice help later) | `testStayedSilent` `onlineVoiceOnly` | `ui/setup/SetupGuideScreen.kt` |
| A04 | `A04-offline-karten` | Einstellungen → Offline-Karten: Meran area ready | – (help offline) | `settingsOfflineMaps` | `ui/SettingsScreen.kt` (Offline-Karten) |
| A05 | `A05-handy-erster-start-erster-schritt` | the first step after the welcome: „Dein Standort“, what it is for, Weiter · Später | erster-start · erste-schritte | – | `ui/setup/SetupGuideScreen.kt` |
| A06 | `A06-handy-startseite` | the welcome page of the very first start, „Los geht's“ | – | `welcomePage` | `ui/setup/SetupGuideScreen.kt` |

### B – At home: plan in the browser (planner)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Planner file |
| --- | --- | --- | --- | --- | --- |
| B01 | `B01-web-start-leer` | plan.onpath.earth opened, map of Meran, empty plan | – | – | `main.ts`, `style.css` |
| B02 | `B02-web-route-fertig` | the hike: route, length · ↑ · ↓, points, profile along the bottom | web-plan (help), web-wandern (home) · home, route-planen, film 1 | – | `main.ts`, `sheetstep.ts`, `profile.ts` |
| B03 | `B03-web-grosses-profil` | "⤢ Großes Profil": big profile, steepness colours, cursor linked to the map | web-profil · route-planen | – | `profile.ts`, `terrainview.ts` |
| B04 | `B04-web-3d-gelaende` | the route in 3D over the terrain, "▶ Abfliegen" beside it | web-3d · home, route-planen, store S6, film 1 | – | `terrainview.ts` |
| B05 | `B05-web-3d-abfliegen` | during the flyover: camera along the route, Pause / Stopp, 1× / 2× | – (film 1) | – | `flyover.ts` |
| B06 | `B06-web-teilen-qr` | "Teilen" with the plan's QR code | web-teilen (help), web-qr (home) · home, route-planen | – | `share.ts` |
| B07 | `B07-web-meine-touren` | Meine Touren with route pictures, "In Bearbeitung" (no large overview in the planner, owner 2026-11-13) | web-touren · route-planen | – | `plans.ts` |
| B08 | `B08-web-3d-route-ueber-meran` | 3D showcase: a hike route above Algund, Meran, Dorf Tirol and Schenna behind (owner's example) | – · home hero / store S6 candidate, film 1 | – | `terrainview.ts` |
| B09 | `B09-web-3d-partschins-grosses-profil` | 3D with the big profile and its steepness colours | – · route-planen candidate | – | `terrainview.ts`, `profile.ts` |
| B10 | `B10-web-3d-abfliegen-partschins` | during the flyover: Pause · Stopp · 1×, the dot on the route and in the profile | – · film 1 | – | `flyover.ts` |
| B11 | `B11-web-mehrtagestour-planen` | „Mehrtagestour planen“ (header): the guide – 1 · Route ✓ Meraner Höhenweg, „Noch etwas anhängen:“ GPX-Track laden / Gespeicherte Route öffnen, 2 · „Weiter: Tage festlegen“ | web-mehrtage · route-planen (mehrtägig) | – | `multiday.ts`, `main.ts` |
| B13 | `B13-web-tage-festlegen` | the days box: name, „Höchstens 8 h pro Tag“, 5 Tage with − / +, „≈ 18,8 km · ↑ 1084 m · 7 h 00 min pro Tag“ | web-mehrtage-tage · route-planen (mehrtägig) | – | `multiday.ts` (`daysBox`) |
| B14 | `B14-web-mehrtagestour-uebersicht` | the overview: Meraner Höhenweg · 5 Tage, one row per day; on the map blue moons (Unterstell, Pfelders), the green bed (Hotel: Eishof), a grey moon (night not decided); day borders in the profile | web-mehrtage-uebersicht · home, route-planen (mehrtägig) | – | `multiday.ts`, `main.ts`, `profile.ts` |
| B16 | `B16-web-aktivitaet-wanderrouten-folgen` | the activity menu, lower end: pace and „Wanderrouten folgen“ Weniger · Standard · Mehr | web-routen-folgen · route-planen | – | `main.ts`, `style.css` |
| B17 | `B17-web-gpx-abweichungen` | „GPX“: a walked track under the plan – the bar „Der geplante Weg folgt dem Track auf N %“, the deviation list (km · m abseits · bis m entfernt), the track's parts away from the plan red (the header button „Als Mehrtagestour planen“ leads to multi-day planning) | web-gpx-abweichungen · route-planen (GPX) | – | `gpximport.ts`, `trackcolours.ts` |

### C – Pair browser and phone (planner + app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | File |
| --- | --- | --- | --- | --- | --- |
| C01 | `C01-web-handy-fenster` | the Phone window, not paired, "Wie funktioniert das?" open | web-handy · route-planen (koppeln) | – | `plans.ts` (`phoneDialog`) |
| C02 | `C02-web-koppel-code` | "Handy verbinden": QR (blurred), the way in the app, check digits | web-koppeln · route-planen (koppeln) | – | `plans.ts` (`pairDialog`) |
| C03 | `C03-handy-menue-koppeln` | app ☰ open: "Mit Browser koppeln" | app-koppeln · route-planen (koppeln) | `planMenuStates` `plan` | `ui/PlanTopBar.kt` |
| C04 | `C04-handy-pruefziffern` | "Mit diesem Browser verbinden? Prüfe: …" · Verbinden | – | `settingsSyncAsk` | `ui/SyncSettings.kt` |
| C05 | `C05-handy-verbunden` | paired: what you save in the browser comes to the phone | app-verbunden · route-planen (koppeln) | `planPairedNoteAndUnpairedNote` `planUnpairedOfflineNote` | `ui/SyncSettings.kt`, plan note |
| C06 | `C06-web-aufs-handy-sichern` | browser paired: phone name + dot, "Aufs Handy sichern" → "✓ Auf dem Handy" | – | – | `main.ts` (header), `plans.ts` |
| C07 | `C07-handy-plan-aus-browser` | Meine Touren with the plan from the browser, "Neu" (top part) | app-routen · route-planen (koppeln) | `toursFromBrowser` | `ui/Screens.kt`, `ui/RouteTag.kt` |
| C08 | `C08-handy-trennen` | Einstellungen → Browser-Abgleich paired, "Trennen" (top part) | app-trennen · route-planen (koppeln) | `settingsSyncPaired` | `ui/SyncSettings.kt` |
| C09 | `C09-handy-meine-touren-browser-verbinden` | Meine Touren, on top „Am Computer planen · Browser verbinden“ | app-koppeln · route-planen (koppeln) | `tours` | `ui/Screens.kt` |

### D – Plan the hike on the phone (app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| D01 | `D01-handy-leerer-plan` | empty start sheet "Ziel finden › · Route anpassen · Los geht's", map of Meran | leer · erste-schritte | `planEmpty` | `ui/PlanPanel.kt`, `ui/MapScreen.kt` |
| D02 | `D02-handy-aktivitaet-waehlen` | activity button open: activities, T1–T5 under Wandern | aktivitaet · route-planen | `pickerHikeT2` | activity sheet, `ui/PlanPanel.kt` |
| D03 | `D03-handy-karte-halten-hierhin` | map held: „Als Ziel“ · „Als Start“ · „Rundtouren vorschlagen“ | halten · erste-schritte, home (step 1) | `planEmpty` `firstPointMenuAndNoGps` (menu rows) `pointMenuMiddlePoi` (menu on the map) | `ui/MapOverlays.kt` |
| D04 | `D04-handy-start-gesetzt` | start set, waiting for the goal | punkt1 · route-planen | `planOnePoint` | `ui/PlanPanel.kt`, `ui/MapHost.kt` |
| D05 | `D05-handy-route-fertig-los-gehts` | route ready: "PLANEN · Ohne Netz ✓", length · ↑ · ↓, profile, big green "Los geht's" | fertig · erste-schritte, home, store S1 | `plan` | `ui/PlanPanel.kt`, `ui/ElevationProfile.kt` |
| D06 | `D06-handy-plan-wandern-t2` | the whole hike on the map, steep parts marked (hero picture) | plan (help), plan-wandern (home) · home hero, route-planen, store S5 | `planWholeRoute` | `ui/PlanPanel.kt`, `domain/RouteWarnings.kt`, map style |
| D07 | `D07-handy-hinweise-steil` | the route notes open: where it gets steep | hinweise · route-planen | `routeSpotsList` `routeSpotsListHints` | `domain/RouteWarnings.kt` |
| D08 | `D08-handy-t-band-t3` | grey band with red "T3" beside the T2 route | t-band · route-planen | – | `map/ActivityLayers.kt`, map style |
| D09 | `D09-handy-ort-halten-als-zwischenstopp` | a place held near the route: „Als Stopp“ (+ Merken, Google Maps) – the menu shows only the matching row (owner 2026-11-15) | ziel · erste-schritte, route-planen | `poiMenuAndClearGoal` (menu rows) `pointMenuMiddlePoi` (menu on the map) | `ui/MapOverlays.kt` |
| D10 | `D10-handy-erreichbar-ab-t2` | a stop the route does not reach: "② erst ab T2 erreichbar" | erreichbar · route-planen | `planReachHike` | `ui/PlanPanel.kt` |
| D11 | `D11-handy-punkteliste` | plan sheet fully up: profile + all points | punkteliste · route-planen | `planPointsFull` | `ui/PlanPanel.kt`, `ui/PointsSection.kt` |
| D12 | `D12-handy-ohne-netz-erklaert` | a tap on "Ohne Netz ✓": what is on the phone | ohne-netz · offline | `planOfflineReady` | `ui/PlanTopBar.kt` |
| D13 | `D13-handy-rundtour-umkehren` | the light blue row: ✕ Neu planen · ⇅ Umkehren · ↻ Rundtour | – | `planRoundTripOn` | `ui/PlanPanel.kt` |

### E – On the way: navigate (app, flight mode)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| E01 | `E01-handy-navigation-gesperrt` | Navigate: turn card, status card, bar **Anhalten \| Planen** (locked, pale = hold) | navi · erste-schritte, home (step 3), navigation | `navigate` `navigateTurn` | `ui/NavigateScreen.kt`, `ui/TourActionBar.kt` |
| E02 | `E02-handy-gedrueckt-halten` | a button filling while held, "Gedrückt halten" | entsperren · navigation | `navigateLockedHint` | `ui/TourActionBar.kt`, `domain/tour/UnlockWindow.kt` |
| E03 | `E03-handy-abzweigung-ankunft` | next turn close up, time left, "Ankunft 13:55" with the goal | ankunft · home, navigation, store S3 | `navigateTurnOnto` `navigateArrival` | `ui/NavigateScreen.kt` |
| E04 | `E04-handy-statuskarte-offen` | status card opened: moving time, profile, next stop "an 14:20" | – | `navigateProfileStops` `navigateProfile` `navigateNextStop` | `ui/NavigateScreen.kt` |
| E05 | `E05-sperrbildschirm` | lock screen: "Links in 300 m · Ankunft 13:00" | – (help navigation) | – | notification (`recording/`) |
| E06 | `E06-handy-pause` | stopped (0.17.5+): card head "⏸ Angehalten seit 12:04", ▶ Weiter · ■ Tour beenden · ✎ Planen | pause · navigation | `navigatePausedLocked` `navigatePausedOpen` | `ui/TourActionBar.kt` |
| E07 | `E07-einstellungen-hinweise-stimme` | Einstellungen → Navigation, group „Hinweise entlang der Route“: "Hinweise an Abzweigungen" Aus · Vibration · Stimme, "Stimme testen", „Warnung abseits der Route“, „Abseits der Route automatisch neu planen“ (the auto-replan switch, default off – in this picture, no own step) | hinweise-stimme · navigation, store S3 | `settingsNavigation` | `ui/SettingsScreen.kt` (Navigation) |

### F – On the way: a new idea – stop at the inn (app, flight mode)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| F01 | `F01-handy-planen-waehrend-tour` | after holding Planen: plan with the light blue band, recording on | – | `planTourRunning` `planTourRolledUp` | `ui/PlanPanel.kt` (during a tour) |
| F02 | `F02-handy-suche-einkehr-offline` | search for the inn, ✈, results from the phone | suche · unterwegs-aendern, orte | `searchResults` `searchEmptyOffline` | `ui/search/SearchScreen.kt` |
| F03 | `F03-handy-pin-karte-einkehr` | the inn found during the tour: the place menu „Als Ziel“ (tinted) · „Als Stopp“ · Merken · Google Maps · Abbrechen | ort (help), ort-google-maps (home) · home, unterwegs-aendern, orte | `foundPlacePin` `placeCard` `candidateDe` `candidateEn` | `ui/MapOverlays.kt`, `map/CandidateMarker.kt` |
| F04 | `F04-handy-neue-route-mit-einkehr` | the new route with the inn as stop, ✈, recording on | neue-route · unterwegs-aendern, offline, store S2 | `planTourNewPlan` | `ui/PlanPanel.kt` |
| F05 | `F05-handy-weiter-gehts` | "Weiter geht's" – back in Navigate, new arrival | zurueck · unterwegs-aendern | `navigateNewPlan` | `ui/NavigateScreen.kt` |

### G – Off the route (app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| G01 | `G01-handy-abseits-der-route` | amber card "Abseits der Route – Rückweg wird gesucht…" | abseits · unterwegs-aendern | `navigateOffRouteSearching` | `ui/NavigateScreen.kt` |
| G02 | `G02-handy-neue-route-frage` | the question: "Neue Route" \| "Original behalten" | abseits-frage · unterwegs-aendern | `navigateRerouteQuestion` | `ui/NavigateScreen.kt` |
| G03 | `G03-handy-alte-route-grau` | after "Neue Route": the original as thin grey line – **not possible in 0.17.3:** no grey original line is drawn (owner: the route stays blue) – take it if that comes | – | – | `ui/MapScreen.kt` |
| G04 | `G04-handy-stopp-auslassen` | "Über ③" or "③ auslassen" – **not seen in 0.17.3:** with the inn as stop the question offered only "Original behalten \| Neue Route" – suspected bug, donald | – | `navigateRerouteSkipStop` `navigateRerouteSkipStopNamed` | `ui/NavigateScreen.kt` |

### H – Arrive, end and keep the tour (app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| H01 | `H01-handy-angekommen` | "Du bist angekommen." · Weiter aufzeichnen \| Tour beenden | angekommen · navigation, film 5 | `arrival` | `ui/TourBar.kt` |
| H02 | `H02-handy-tour-beenden` | "Tour beenden?": numbers, green "Tour speichern", Weiter \| Löschen | beenden · navigation | `endTourConfirm` | `ui/TourBar.kt` |
| H03 | `H03-handy-liftfahrt-erkannt` | the ride check after the cable car: what should count | fahrt · home, navigation | `endTourWithRides` `endTourLiftOnly` | `ui/RideSummary.kt` |
| H04 | `H04-handy-gemacht-gerade-gespeichert` | Meine Touren → Gemacht, today's tour "✓ Gerade gespeichert" | gemacht · gpx | `toursDone` `savedTourBox` | `ui/Screens.kt` |

### I – Meine Touren and GPX (app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| I01 | `I01-handy-meine-touren-geplant` | Geplant: Zuletzt / Gespeichert, route pictures, "In Bearbeitung" | meine-touren · gpx, store S4 | `tours` `toursRecent` | `ui/Screens.kt`, `domain/RoutesTab.kt`, `ui/RoutePreview.kt` |
| I02 | `I02-handy-uebersicht-los-gehts` | a route's large overview: map picture, "▶ Los geht's", Abbrechen \| Planen | uebersicht · gpx, film 2 | `routesOverview` | `ui/Screens.kt` |
| I03 | `I03-handy-touren-menue` | ⋮ on a row: Planen, Los geht's, Umbenennen, Als Kopie speichern, GPX exportieren, Plan teilen, Löschen | – | `routesActivityMenuAndItemMenuPlanned` (menu) `routesItemMenuPlanned` `tours` (list behind it) | `ui/Screens.kt` |
| I04 | `I04-handy-gpx-als-plan` | an imported GPX track opened: "Als Plan übernehmen" | gpx-plan · gpx | `track` | `ui/Panels.kt` |
| I05 | `I05-handy-papierkorb` | Papierkorb with a deleted tour (30 days) | – (help akku-sicherung) | `recycleBin` | `ui/Screens.kt` |
| I06 | `P18-meine-touren-entwurf` | Geplant: the draft on top (Planen · Speichern · Löschen), the saved tours, the credit of the map pictures | meine-routen · gpx | `toursRecent` | `ui/Screens.kt`, `ui/RoutePreview.kt` |

### J – A place from Google Maps (app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| J01 | `J01-google-maps-teilen-onpath` | Google Maps: the inn → Teilen → OnPath in the share sheet (no private contacts) | – | – | – (Android) |
| J02 | `J02-handy-ort-aus-google` | the shared place in OnPath | g-uebernommen · orte | `sharedPlaceMenu` | `map/CandidateMarker.kt`, `ui/MapOverlays.kt` |
| J03 | `J03-handy-route-zum-ort` | after "Hierhin": the route there | g-route · orte | – | `ui/PlanPanel.kt` |

### K – By bike (app, E-Bike)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| K01 | `K01-handy-plan-ebike` | the bike route by E-Bike: surface, push section | ebike (help), plan-ebike (home) · home, route-planen | `planSummaryBike` `planProfileBike` | `ui/PlanPanel.kt`, `domain/RouteWarnings.kt` |
| K02 | `K02-handy-ruheanzeige` | rest view on the handlebar: arrow, distance, arrival | ruhe (help), ruheanzeige (home) · home, navigation | `RestViewScreenshotGermanTest_turn` | `ui/RestView.kt`, `domain/tour/SmartScreen.kt` |
| K03 | `K03-handy-rad-abzweigung` | the map back shortly before the turn | – | – | `domain/tour/SmartScreen.kt` |

### L – Safe: restart and backup (app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| L01 | `L01-handy-neustart-hinweis` | after a restart: the recording is saved | neustart-hinweis · probleme | – | `ui/NavigateScreen.kt`, `ui/Screens.kt` |
| L02 | `L02-handy-unterbrochene-tour` | "Unterbrochene Tour": continue / delete / save | neustart · probleme | `unfinishedTour` | `ui/Screens.kt` |
| L03 | `L03-einstellungen-sicherung` | Einstellungen → Sicherung: the backup folder | sicherung · akku-sicherung | `settingsBackup` `SettingsScreenshotTest_backup` | `ui/SettingsScreen.kt` |
| L04 | `L04-einstellungen-datenschutz` | Einstellungen → Datenschutz: what leaves the phone | – | `settingsPrivacyFull` `SettingsScreenshotTest_privacy` | `ui/SettingsScreen.kt` |

### M – A multi-day tour (app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| M01 | `M01-handy-mehrtagestour-tagesuebersicht` | plan sheet fully up, day 2 picked: profile with the day borders, one row per day (bed / moon / goal), "Tag 2 starten" | mehrtage-tage · – (new) | `MultiDayGermanTest_dayFollowed` | `ui/MultiDaySheet.kt`, `ui/PlanPanel.kt`, `ui/ElevationProfile.kt` |
| M02 | `M02-handy-tag-2-von-3-unterwegs` | Navigate on day 2 (flight mode): status card "Tag 2 von 3", next turn, arrival at the day's end | mehrtage-unterwegs · – (new) | `MultiDayGermanTest_dayFollowed` | `ui/NavigateScreen.kt`, `ui/MultiDayFlow.kt` |
| M03 | `M03-handy-mehrtagestour-naechte-karte` | the plan on the map, day 2 picked: green bed at the hotel, blue moon at the Übernachtung | mehrtage-karte · – (new) | `MultiDayGermanTest_signs` | `ui/MapScreen.kt` (day ends on the map), `ui/plan/MultiDaySlice.kt` |
| M04 | `M04-handy-reise-in-meine-touren` | Meine Touren: the trip as one tour with „5 Tage“ on its picture | mehrtage-karte · route-planen (mehrtägig) | `DayPickGermanTest_cardWithBadge` | `ui/Screens.kt` |
| M05 | `M05-handy-reise-tage` | the trip opened: its map picture, „Welchen Tag möchtest du öffnen?“, one row per day | mehrtage-handy · route-planen (mehrtägig) | `DayPickGermanTest_daySheet` | `ui/routes/` |

### N – Round trip from here (planner + app)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| N01 | `N01-web-rundtour-wunsch` | planner: „Rundtouren vorschlagen“ – activity, time, length and ascent with − / +, Vorlieben chips, Abbrechen · OK | web-rundtour-wunsch · – (new) | – | `suggest.ts`, `suggest.css` |
| N02 | `N02-web-rundtour-kartenreihe` | planner: the card row along the map's bottom, the chosen card's loop alone on the map | web-rundtour · – (new) | – | `suggest.ts`, `suggest.css` |
| N03 | `N03-handy-rundtour-von-hier` | phone: a place's menu, „Rundtouren vorschlagen“ under „Als Ziel“ · „Als Start“ (empty plan only) | rundtour-menue · – (new) | – | `domain/PinMenuPlace.kt`, `ui/MapOverlays.kt` |
| N04 | `N04-handy-rundtour-kartenreihe` | phone: „5 Rundtouren“, one card in front, the next looking in, the chosen loop on the map | rundtour-karten · – (new) | `cards` | `ui/suggest/SuggestSheet.kt`, `ui/suggest/SuggestSlice.kt` |

### O – Standort teilen (app + viewer page; flight mode only for O05)

| Step | File | What you see | Key · used on | Snapshot (Paparazzi) | Change here → new picture |
| --- | --- | --- | --- | --- | --- |
| O01 | `O01-handy-tour-bubble-teilen` | Navigate during the tour: the tour bubble (person in a pin + ⚙) above the map bubble, not sharing | – (new) | `LiveSign*ScreenshotTest_freeTourOff` `_plannedLive` (button states) | `ui/LiveShareUi.kt`, `ui/MapFooter.kt` |
| O02 | `O02-handy-standort-teilen-link` | Android share sheet after "Standort teilen": "Verfolge meine Tour: …", the link text blurred, no contacts | – (new) | – | `ui/LiveShareUi.kt`, `ui/LiveShareWiring.kt` |
| O03 | `O03-handy-teilen-aktiv` | Navigate while sharing: the share button inverted (green filled) | – (new) | `plannedLive` | `ui/LiveShareUi.kt`, `ui/MapFooter.kt` |
| O04 | `O04-web-geteilter-standort` | the viewer page from the link, phone size (412 × 915 css px, ×2.625): "Unterwegs · gerade eben", the dot moved along the route, distance, time, battery, last place | – (new) | – | `web/app/src/live/` |
| O05 | `O05-handy-wartet-auf-netz` | flight mode: the grey share button + the pill "Standort · wartet auf Netz" under the status card (the sign turns grey 12 min after the last good upload) | – (new) | `plannedLive` | `ui/LiveShareUi.kt`, `ui/MapFooter.kt` |
| O06 | `O06-handy-teilen-beendet` | ⚙ Navigate settings right after "Teilen beenden": the sharing card back to "Standort teilen" + "Name auf der Seite". The grey line "Das Teilen wurde beendet. Der Link gilt nicht mehr." shows only when the SERVER ended the sharing, not after the user's own stop – so it is not in this picture | – (new) | `LiveShareGermanScreenshotTest_entry` | `ui/LiveShareUi.kt` |
