# OnPath — Requirements Specification

Requirements with stable IDs; new IDs go to the end of a section. The section numbers stay as they are (other files name them).

## 1. Vision and guiding principles

The project vision is [`VISION.md`](../VISION.md). Where a requirement below differs from it, the vision wins and the requirement is out of date.

## 3. Functional requirements

Each requirement has an ID and a priority: **Must** (v1 is not shippable without it), **Should** (v1 if time allows), **Could** (later).

### 3.1 Map

| ID | Requirement | Priority |
| --- | --- | --- |
| F-MAP-01 | Show a topographic vector map with hillshading, contour lines, trails, paths, roads, water, forests, peaks, huts and place names. | Must |
| F-MAP-02 | Pan, pinch-zoom and rotate smoothly (60 fps target); double-tap to zoom; two-finger tilt optional. | Must |
| F-MAP-03 | Map tiles up to zoom 14 from offline data, overzoomed to 18 without blur (vector rendering). | Must |
| F-MAP-04 | Highlight trails by type: hiking paths, mountain paths by difficulty (SAC T1–T5), cycleways, MTB trails, marked route networks. | Must |
| F-MAP-05 | Scale bar and compass button (tap: north-up / heading-up). | Must |
| F-MAP-06 | Map style follows activity: hiking emphasises footpaths, biking emphasises cycleways and surface. | Should |
| F-MAP-07 | Dark / night style. **Not planned**. | Could |
| F-MAP-08 | Route network overlays, three overlays from OSM route relations: hiking, cycling and MTB. Cycling overlay serves all three bike profiles. Initial release: cycling and hiking overlays (Must), MTB overlay next (Should). Routes are drawn as a soft green translucent band along the path like in Komoot, with route name or number on tap. Works offline (part of the region package); one overlay at a time, auto-selected by activity, can be turned off. The layer button / switching off: **Not planned** – the band follows the activity. | Must |
| F-MAP-09 | Outdoor POIs from OpenStreetMap, offline: viewpoints, restaurants/cafés, huts, drinking water and springs, shelters, picnic sites, toilets, parking, bus/train stops, waterfalls, castles. Tap a POI: name, type, opening hours, phone, website (from OSM), plus "Open in Google Maps" (online link-out for photos, reviews, tips). Google content is not stored in the app (licence). | Must |
| F-MAP-10 | Map buttons: one column on the right – compass, locate, „show whole route“, the eye; the last two are always there, greyed when they cannot act. Undo / Redo stand in their own small pill, only while there is something to undo or redo. Navigate adds a group on top: sharing the location (while it is offered) and ⚙. Each button says its name on a long press. | Must |
| F-MAP-11 | „Show whole route“: in Plan it fits a shown track, else the plan, else the followed line, never the own position; a plan of one point (or without a route) is enough; in Navigate the followed line with the way to its start, and the own position too when it lies inside the route's frame or at most 2 km beside it. A tap stops following and shows the line and all route points north up and flat, not closer than zoom 16, clear of the cards, the message box, the sheet and the map buttons; following comes back only with locate. The same fit runs once by itself when a plan link opens, when the plan gets its first route and when a place is added from the place card or the found-place pin – never after a hold on the map or another edit, and not when the user moved the map meanwhile. | Must |
| F-MAP-12 | Compass: in Plan the needle turns with the map and a tap turns north up; Plan opens north up. In Navigate a tap switches between walking direction up and north up; Navigate always starts in the setting „Kartenausrichtung“ and follows the position. Back in Plan the map keeps the direction Navigate showed. A tap never changes the setting. | Must |
| F-MAP-13 | A place whose detailed map is not on the phone is shown from farther away (zoom 9: coast, place names, the own position) – at the start, for a found or shared place and with the locate button in Plan, which still always goes to the own position. Once its detailed map is there, the map goes to the normal zoom by itself, one time; not after the user moved or zoomed the map or the app showed something else. | Must |
| F-MAP-14 | The map moves to another place – a found place, the own position with locate, the whole route – in one calm arc: out, across, in. A short way stays short, a far one takes at most 3.5 s, on a phone whose map stutters at most 1.2 s; without animations in the system the map is there at once. A finger on the map ends the flight where it is. On a way of 150 km or more only the overview shows on the way; at the end the detailed map comes in softly (0.6 s), at once on a stuttering phone, one with little memory or after a finger; route, points and position always stay. | Should |
| F-MAP-15 | A detailed map that has just been loaded comes in softly (0.6 s) over the map shown so far, never through a blank map; at once on a stuttering phone or one with little memory, without animations in the system or after a finger. | Should |

### 3.2 Own position

| ID | Requirement | Priority |
| --- | --- | --- |
| F-POS-01 | Show position as a dot with heading arrow and accuracy circle. | Must |
| F-POS-02 | "Center on me" button; follow mode that turns off when the user pans the map. | Must |
| F-POS-03 | Clear state when there is no fix: grey dot with "last known position, 4 min ago" or "Searching GPS". | Must |
| F-POS-04 | Show current altitude (GPS corrected with barometer and elevation model when available). | Should |
| F-POS-05 | Long-press anywhere shows coordinates and elevation of that point; copy or share them. **Not planned** (a hold opens the point menu). | Should |
| F-POS-06 | „Position auf der Route“ (Settings → Navigation) stays switchable (owner 2026-11-28): two pieces of way lie close side by side (e.g. serpentines) and the snapping jumps to the wrong one; switched off, the map shows the raw position. Snapping is on by default and only moves the drawn dot – the recorded track stays raw. | Should |
| F-POS-07 | At the start in Plan the map centres once on the own position: at once with a fix not older than 60 s, otherwise after 4 s on the last known position, otherwise with the first fix. With a plan the map shows the plan instead. Once the user moved the map it never jumps; Plan does not follow the position. | Must |
| F-POS-08 | Locate in Navigate follows the position again at Navigate's zoom (hike 17, bike activities 16); when the map comes back to the position by itself, the user's zoom stays. Locate in Plan keeps the user's zoom (closer when far out) and always goes to the position, however far the plan is; while the position is off the map its distance stands under the icon. The GPS state is a dot on the locate button in Navigate only; Plan shows no GPS warning – an action that needs a position without a fix shows a neutral line for 4 s that goes as soon as a fix is there. | Must |

### 3.3 Route planning

| ID | Requirement | Priority |
| --- | --- | --- |
| F-PLAN-01 | Choose activity type first (see 3.4); it can be changed later and the route recalculates. | Must |
| F-PLAN-02 | Set start point by tap, by "my position" or by place search. | Must |
| F-PLAN-03 | Set end point the same way; option "round trip back to start". | Must |
| F-PLAN-04 | Add, move, reorder and delete via points. Move on the map: hold a point until it vibrates, then slide (from 16 dp); it stands above the finger, letting go puts it down – one Undo step, the route is computed again; held and let go it opens its menu. On a tour only points ahead move; a round trip's start and end move together. Dragging the route line: not planned. | Must |
| F-PLAN-05 | Route is calculated on the phone, offline, in under 2 seconds for 50 km and under 10 seconds for 300 km on a mid-range phone. | Must |
| F-PLAN-06 | Show summary: distance, ascent, descent, estimated time (moving time without breaks, same model as Navigate), highest point, surface mix (paved / unpaved / trail), difficulty. | Must |
| F-PLAN-07 | Interactive elevation profile; touching the profile moves a marker on the map and vice versa. | Must |
| F-PLAN-08 | Undo / redo for every planning step. | Must |
| F-PLAN-09 | Per segment option "straight line" for off-trail sections (e.g. across a meadow). **Not planned**. | Should |
| F-PLAN-10 | Save route with name; edit saved route later. | Must |
| F-PLAN-11 | Warn about route problems: very steep sections, pushing the bike, ferry, terrain above the chosen T level, private or closed paths. | Should |
| F-PLAN-12 | Smart place search with one search box, hybrid: (a) offline index in each region package, from OSM: towns, addresses, hotels and huts, bus stops, train stations, parking, peaks, passes, viewpoints; tolerant of typos and partial words, ranked by distance to the map view; (b) when online, also an online search provider (Photon; when Photon fails at once, its main request goes out once more by itself; when it does not answer, Nominatim is asked once by the search key, the row „Search online again“ or a pasted text, never while typing; no Google Places) for richer results like hotel names and addresses. Online results are cached on the phone; the search box always works offline, online only improves results. One order for all sources: a hit with every typed word (name, town, address, postcode, country – `Countries`) before one with a part of them, then as below; never by source or arrival. While typing no row moves; the search key, the row or a pasted text ranks the list afresh once. The row „Search online again“ leads the list when no hit has every word, else it stands under it. Places picked before and favourites are searched like the map's, also offline, by their other names and the text they were picked by too (kept on the device only, „Clear“ empties it); one place from two sources is one row. In the app a note with OK (`search_online_note`: the approximate location is sent, rounded to about 3 km) stands above the list once; before OK neither text nor position goes online, also not for a shared place. The world's towns from 5 000 people (GeoNames, names in the local language, German, English, Italian) are on the phone and in the planner; a place named like the text comes first, over a station, stop or shop of that name; of several, one within 30 km leads, farther away the larger one, and the nearest stays in the first three rows. Provider sits behind one interface, chosen in one place (`OnlineServices`), so it can be swapped. | Must |
| F-PLAN-14 | Kept places (owner 2026-11-15; F-PLAN-13 is used in the code for the smart insertion): a held place's menu offers „☆ Merken“ / „★ Gemerkt“ (one tap sets / removes) ; „⌂ Als Zuhause festlegen“ / „⌂ Zuhause entfernen“ (one home) only in the browser planner – the app's menu never shows it, a home kept on the phone before is a favourite. The empty search shows „⌂ Zuhause“ on top (absent while none is set), „★ Favoriten“ (five, then „Alle Favoriten ›“), then „Zuletzt gesucht“ (20, without the places shown above) – one-line rows of 48 dp, the grey part cut first. Favourites never fall out. On the phone only: in Android's backup (`onpath-places.xml`) and in the backup folder as `OnPath Orte.gpx` (waypoints for other apps, restored by OnPath and joined with the phone's places). Synced with the paired browser planner (`docs/design/web-sync.md`): keep / unkeep / Zuhause set and cleared go both ways, one Zuhause per pairing (a newer one replaces it; two set at once – the other stays a favourite), the same place kept on both sides is one place. No „Nach Hause“ button during a tour (owner). | Should |
| F-PLAN-15 | A hold on the empty map with 2+ points. While planning (owner 2026-11-17; `PlaceAddMenu.planningHold`): within ~24 dp of the line → inserted at once (F-PLAN-13); otherwise the detours are measured on the **real paths** of the offline router (straight lines can be about equal where on the paths inserting is twice as long as appending): appending = route(goal → spot), inserting = route(a → spot) + route(spot → b) − the leg, for the last leg and the 3 legs with the smallest straight-line detour (`PlaceAddMenu.pathDetours`, legs from and into the leg cache), off the main thread with the routing ring on the spot (`HoldPaths`); after ~1.5 s or on any failure (no routing data, engine error, a spot on an island) the straight-line numbers decide (logged); a new hold, Undo, a plan change or leaving Plan stops the measure and its result is never applied. Then, on these numbers: the shorter wins at once – appending → the new goal (appended), inserting → a stop (never behind the goal); only when the longer is at most 1.2 × the shorter (`SIMILAR`, within 20 %) a small menu „Einfügen“ / „Neues Ziel“, the cheaper first and tinted, no title, beside the spot with a ring on it – never over the spot, clear of the right control column when it fits. **A held place's menu** (POI on the map, the found pin) takes the same rule and measure (`PlaceAddMenu.planningRows`, `PlaceMenuMeasure`): a place on the line or inserting clearly shorter → only „Einfügen“, appending clearly shorter → only „Neues Ziel“, within 20 % → both, the cheaper first and tinted; the ring turns on the place while measured, the menu opens with its rows (nothing jumps); a tap (details) stays instant. On a tour or a round trip the zone decides (`asksOnHold`: STOP_FIRST / GOAL_FIRST ask; a held place's menu there keeps both rows, the likelier first). Back / a tap elsewhere adds nothing. | Must |
| F-PLAN-16 | MD-0 Multi-day tours, the split: the browser planner edits the whole trip (days, one day re-planned, back to the multi-day view, the nights); the phone guides through it – one day of the trip into the Plan sheet, changes only to that day, then go; never the whole plan on the phone. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-PLAN-17 | MD-1 A multi-day tour is planned in the browser planner. The phone does not plan one: no whole-trip view in the app's Plan sheet, no day count that follows activity / pace / route choice. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-PLAN-18 | MD-2 On the phone a multi-day tour lies in Meine Touren as one tour with the badge „N Tage“; a tap shows its days, a tap on a day puts that day into the Plan sheet to ride it; the phone's Plan shows „Tag N von M“ without a „‹ Alle Tage“ link – another day comes from Meine Touren → the trip → the day (the browser planner keeps its „‹ Alle Tage“, a deliberate parity exception); the days are single cards like the tour cards in Meine Touren. „Genau ein Tag, mehrere Tage am Stück gibt es nicht“. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-PLAN-19 | MD-3 A day in the phone's Plan sheet can be changed (add / move / delete a point); while its start and goal stay it stays part of the trip and saving writes the day into the trip. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-PLAN-20 | MD-4 A day whose start or goal was changed no longer fits the chain: the notice „Start und Ziel geändert – wird als eigene Tour gespeichert“ and a copy saved as a standalone tour; the trip's day stays as it was. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-PLAN-21 | MD-8 A day changed on the phone with the same start and goal (F-PLAN-19) goes back to the browser planner by sync like any saved route. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-PLAN-22 | MD-11 Opening a day of a multi-day trip on the phone loads the maps of all days of the trip automatically (a night in a hut must not leave the next day without maps) – no separate question; the window waits for the opened day only („Die übrigen Karten laden, während du weitermachst.“), the other days load in the background, the next day first; opening a day checks its maps; load order (owner 2026-12-09): the own position, the open plan / day, the trip's other days from the open one on (then those before it), other saved and browser tours – only the order, no day left out (design: docs/design/multi-day-tours.md) | Must |
| F-PLAN-23 | MD-12 In a day of a multi-day trip opened on the phone, a changed activity or difficulty (T level) is treated like a changed start or goal (MD-4): a notice says so („Aktivität geändert – wird als eigene Tour gespeichert“) and Save makes the day its own standalone tour; the trip stays unchanged in points, activity and T level – the phone never changes the whole trip's activity. (owner 2026-11-28; design: docs/design/multi-day-tours.md) | Must |
| F-PLAN-24 | Learning to hold: a short tap on the empty map of an empty plan – no place, no point under the finger, in Plan – shows the quiet pill „Länger drücken, um ein Ziel zu setzen.“ (EN „Long-press to set a goal.“; owner 2026-12-04) at the tapped spot, over everything on the map – never behind the compass or the other map buttons; it goes by itself after a few seconds and no longer comes once the user has held three times with something happening (kept across restarts). A tap on a place keeps showing its info; „Karte laden?“ unchanged; Navigate unchanged. `domain/HoldHint`, `ui/HoldPill`. | Must |
| F-PLAN-25 | The place info plans (owner 2026-11-28): in Plan, under the place's details, the hold menu's rows of that place (`PinMenuItems.of`) – empty plan with a position: Als Ziel · Als Start | Rundtouren vorschlagen | Merken · Google Maps ↗; without a position Als Start first and „Als Ziel“ greyed „GPS wird gesucht…“; with a plan: Als Stopp · Als Ziel | Merken · Google Maps ↗. The first row is always tinted; Google Maps is the last, calm row. Every row does exactly what it does in the hold menu (one builder, `ui/PlaceMenuFor`); the hold menu itself is unchanged. Navigate / a shown track: read-only, Google Maps alone. | Must |
| F-PLAN-26 | ☰ „Ganz neu berechnen“ (drop a stitched plan's detour points and route the visible points afresh): **Not planned, in the app and in the planner (owner 2026-11-28)**. The full recalculation stays an internal function for tests only. (F-PLAN-24 / 25 are taken by the hold-hint thread.) | Won't |
| F-PLAN-27 | Meine Touren: a set filter is seen at once (app and planner): the activity filter, when set, is a dark green chip with ×; × takes it out („Alle“), a tap on the chip itself opens the list to change it; no filter = a light chip „Aktivität ▾“ that opens the list. Favoriten the same (on = dark „★ Favoriten ×“, off = light). The sort („Neueste zuerst“ …) is no filter: it stays light with a sort sign, never the ✓. The heading „NUR WANDERN · 1 weitere“ and the preset from the activity stay. `ui/routes/SetFilterChip`. App (owner 2026-11-30): only what is set shows as a chip, under the search box; ☆ and the sliders sign (activity, sorting; a dot when something other than the usual is set) stand in the search box (`ui/routes/RoutesHead`). Planner: not yet, parity line in the backlog. | Must |
| F-PLAN-28 | Pairing with the browser has a window of its own, „Mit Browser verbinden“: only the browser part – not paired „Kamera öffnen“ first, then one short instruction, a scanned code its check digits + Verbinden / Abbrechen, paired with whom + Trennen. Every way to pair lands there (the row in Meine Touren → Geplant and the Settings card – no browser entry and no dot in ☰ –, a scanned / shared / pasted pairing link, a broken one), its one action on the first screen at every font size; back closes it to where the user was. „Sicherung“ is its own Settings topic (the old „Sicherung & Browser“ an alias of it). On top of the Settings list the browser has its own card with ONE line: „Nicht verbunden“ grey / „Verbunden“ green; a tap opens the window. In Meine Touren → Geplant (never Gemacht: import and sync only bring planned tours) the first row of the list, scrolling away with it: not connected the light green card „Am Computer planen · Browser verbinden“, connected a quiet row „Browser verbunden / abgeglichen vor 3 min“, a problem the same row in amber with its reason (full, refused, storage, ended in the browser, not synced for over 6 hours; offline is none). Started there and Meine Touren still open (owner 2026-11-30): after pairing or disconnecting back in Meine Touren → Geplant, no filter set (it could hide a new tour), said in the line of that page; the pull's spinner runs until the browser's first tours are here (a pass every 3 s, at most 30 s; none coming while the browser is there: after 4 passes), „Noch keine Pläne“ only after it. The list follows every pass by itself, also with the page open and later. From Settings and by a pairing link the Plan map, as since 2026-10-30. | Must |
| F-PLAN-29 | A round-trip suggestion card says when its text is cut (owner 2026-11-28): on a folded card where the title, the numbers line or the text line is cut, a blue „⌄ mehr“ (EN „⌄ more“) ends the text line – the counterpart of „⌃ weniger“, shown only then; on the card in front a tap anywhere on the text block (title, numbers, text line; at least 48 dp high) opens the card with its whole text, „⌃ weniger“ folds it back. A text that fits shows no „mehr“ and the text block is part of the card (a tap chooses it); the peeking card beside is chosen by a tap anywhere; „Im Plan öffnen“ answers only its own button; pills as before (`ui/suggest/CardTaps`). | Must |
| F-PLAN-30 | Undo ends where a route was opened (owner 2026-11-29; as in the planner): opening a route, a day of a multi-day trip or a plan link is no edit – Undo / Redo start afresh, the plan before is under Zuletzt. „Neu planen“ and a track made a plan stay undoable. During a tour „Rückgängig“ on the „Neuer Plan“ line still brings the plan from before back. Cancel of the opened route's calculation keeps its points. | Must |
| F-PLAN-31 | A changed plan that another one replaces (owner 2026-12-10): in the planner, Neu, a GPX (picked, dropped or „Als Plan“), a saved tour, a Zuletzt plan or a link opened, and a round trip taken ask first „Plan speichern?“ / „Save plan?“ – Abbrechen · Verwerfen · Speichern (Cancel · Discard · Save) when the plan is changed: never saved or changed since its save, two points or more. Abbrechen changes nothing (a dropped file is not imported); Speichern opens Save, then replaces – Save's Cancel replaces nothing; Verwerfen replaces, the plan waits in the recycle bin (30 days), Zuletzt stays as it is. A saved plan as it is is replaced without a question. No question on Umkehren, Rundtour, a multi-day tour, the language, pairing, another tab or closing the tab (the plan comes back). A link opened in a new tab while the last tab's plan was not saved puts that plan under Zuletzt. The app asks nothing (approved parity difference): a changed or never saved plan of two or more points goes under Zuletzt at once with its own activity and detour points; one plan under Zuletzt, the one before waits in the recycle bin (30 days). | Must |
| F-PLAN-32 | Waiting has three faces, one rule (`WaitForm`): under 0.4 s nothing, up to 5 s the loop – one white pill with a spinner in the middle of the visible Plan map, in the words of the box, never over a menu, beside a question or over the own position –, from 5 s the box (route, map, round trips; a failure at once, a pause after 1 s). Gone: the ring at the routed point, the plan sheet's running bar and spinners, the sign for background loads on the Plan map (a map the user sent to the background has one, F-PLAN-33). A pressed button keeps its own spinner; Navigate as before. A wait for a map has no pill: the box from 0.4 s (the first map at the start too), never over the setup. A map's box, with no route running, waits for the map server's first answer (3 s at most), so it comes once with its right title (owner 2026-12-11; `OneWait` rule 6, the planner's `loadoverlay.ts`). | Must |
| F-PLAN-33 | A map the user waits for can go to the background (in every map wait window, built or not): its button reads „Weitermachen“ (never „im Hintergrund“ to the user, owner 2026-12-25) – the window goes, nothing stops, the area is not dropped as stale; the route's window keeps „Abbrechen“, which stops the calculation. Then one sign top right in Plan, at the place of the route's offline state: green and turning while something loads, and it says what and how much (owner 2026-12-25) – „Route lädt · 8 von 23 MB“ while map or ways at the route itself are missing, „Umgebung lädt · 4 von 12 MB“ when only its margin is, „Karte lädt · 4 MB“ without a route (the whole size not known yet: what is here); a tap on it shows the same window with where it stands, „OK“ closes it; done: green for 10 s, then grey (owner 2026-11-30) – „Karte geladen“ without a route, until the map is touched; „Offline verfügbar“ with one. Orange only when nothing runs: waiting and failing – the sign says why, unless a pill or box says it already. Newer versions and the map ahead stay quiet. The sign never turns beside an open wait window (`WaitMotion`). The planner shows the same sign for a map in the background (shared words and colors), without an amount and without the route's margin: it keeps no maps. `MapBackground`, `MapBackgroundUi`, `SignAmount`, `OfflineReady.Loads`. | Must |
| F-PLAN-34 | Back is always exactly one step back in the round-trip suggestions (owner 2026-12-13; the planner's Esc alike): on the cards (or the „no suggestions“ line) Back = „Wunsch ändern“ – the wish window with the values searched for; Back in the wish window closes the suggestions; the search's wait takes no Back (its Abbrechen is the way out); ✕ closes at once. After „Übernehmen“ Back in the plan brings the same cards again, the taken one chosen, without a new search – only while that plan is unchanged (no point added, moved or removed, no Undo / Redo, the same activity and T level; the router snapping points onto their ways is no change); once it changed, Back is the plan's own as ever and the old cards are gone. No extra button for it (`ui/suggest/SuggestSlice` back / backToCards, planner `suggest.ts` back). | Must |
| F-PLAN-35 | The round-trip wish asks for a time **or** a length (owner 2026-12-13): time, length and ascent each one value with − / +, all „egal“ when the sheet opens; „egal“ is the bottom of each scale. The first + on the time gives 2 h, on the length what is usual for the activity (on foot 8 km, bikes 35 km, mountain bikes 25 km). Setting one of time and length makes the other „egal“. OK with both „egal“ keeps the sheet: both rows get a red edge and „Länge oder Zeit festlegen“ under them, until one is set (no toast, OK stays tappable). The search takes a quarter either way (at least ¼ h / 1 km / 50 m); a length is measured on the loop itself, never worked out from the time, and „egal“ ascent filters nothing (`core/…/suggest/SuggestAbout`, `Character.range`; app `SuggestSheet`, planner `suggest.ts`). | Must |
| F-PLAN-36 | A slow plan asks: when a calculation started in Plan reaches its time limit (15 s to 2 min, by distance and activity), one question says the route is long and asks whether to keep waiting. „Weiter warten“ runs it again for one more period and asks again at that limit; „Abbrechen“ undoes the change that started it. The question stays until answered. Calculations that do not ask (Navigate, plans from the browser, a plan from a track) fall back to straight lines that say so. | Must |
| F-PLAN-37 | The plan sheet's main button: „Los geht's · ‹Ziel›“ with a route (off while the points wait for their line), „Los geht's · ohne Route“ to record without one, „Weiter geht's · ‹Aktivität›“ while a tour runs – then it is the way back to Navigate. A tap on time and distance opens the time details. The empty sheet says how planning works: the hand sign, „Wohin soll's gehen?“ and the line about holding; there is no „from my position“ button, the first hold's menu offers it. | Must |
| F-PLAN-38 | ☰ in Plan, from the top: Help; „Handy einrichten“ in red while a step is missing; „Meine Touren“; „Plan speichern“ (with a plan); „Neu planen“; „Nur aufzeichnen“ (while nothing records); Settings. Rows that cannot act stay visible, greyed. | Must |
| F-PLAN-39 | My tours has two tabs: Planned (planned tours and imported GPX; „GPX importieren“ is here) and Done (recorded tours), newest first. A tap opens the large overview (Cancel · Los geht's · Plan). ⋮ per entry: Plan, Los geht's, a plan from the track, Rename, Save as copy and Share (planned tours), Export GPX, Delete (asks first, goes to the recycle bin; never for the tour being recorded). A track (a done tour, an imported GPX) opens beside the plan without a question. | Must |
| F-PLAN-40 | A menu of a held point or place sits beside its point, follows the map while it is moved and closes when the point leaves the map. It has no Cancel row: a tap elsewhere or Back closes it; a hold on another point or place opens that one's menu. Only the menu of a found or shared place ends with „Abbrechen“ (owner 2026-12-25): its pin goes, the plan and the map stay as they are – during a tour the map goes back to the own position; Back (the planner's Esc) does the same, a tap elsewhere closes only the menu. A route point wins over a place, a place over the route line and the map. | Must |

### 3.4 Smart routing by activity

Routing uses OSM tags (highway type, surface, smoothness, tracktype, sac\_scale, mtb:scale, bicycle/foot access, route relations) plus elevation. Each activity is a routing profile.

| Profile | Prefers | Avoids | Speed model | Priority |
| --- | --- | --- | --- | --- |
| Bike | Paved cycleways, quiet asphalt roads, cycle network routes | Unpaved tracks, steps, busy roads, very steep climbs | Power-based, about 20 km/h on flat | Must |
| Gravelbike | Mix of quiet roads, good gravel and forest tracks, cycle network routes | Rough trails, steps, busy roads, climbs over 12% | Power-based with luggage, about 16 km/h on flat | Must |
| E-bike | Same ways as Bike; accepts steeper climbs and longer days | Rough trails, steps, busy roads | Pedelec assist up to 25 km/h; climbs cost less time | Must |
| MTB | Tracks and singletrails up to MTB scale S2 (option S3+) | Main roads, steps, no-bike paths | Terrain-dependent | Should |
| E-MTB | Same trails as MTB; steep uphill tracks acceptable | Main roads, steps, no-bike paths | Terrain-dependent, assisted climbs | Should |
| Hike (T1–T5) | Footpaths, marked hiking routes, tracks; mountain paths up to the chosen Swiss SAC level (T1 easy hiking to T5 very demanding alpine; default T2, chosen in the activity picker, last choice remembered) | Main roads, long asphalt stretches, paths above the chosen T level, glaciers | 4 km/h on flat, plus 1 h per 300 m up and 1 h per 500 m down (DIN 33466 style) | Must |

The activities are exactly these six (names, profiles: `.claude/rules/routing.md`).

- F-ROUTE-01 (Must): routing respects legal access (bicycle=no, foot=no, private, closed).
- F-ROUTE-02 (Must): routing uses elevation; steep climbs cost time and effort, not only distance.
- F-ROUTE-03 (Should): one pace choice per hiking and cycling (five levels, Relaxed to Very fit) adjusts time
  estimates only, never the route; during a tour OnPath learns the pace on that tour only, nothing is carried to the
  next one; no other tuning. Model and learning: docs/design/time-estimate.md.
- F-ROUTE-04 (Could): advanced users can load their own profile file.

### 3.5 Navigation and recording

| ID | Requirement | Priority |
| --- | --- | --- |
| F-NAV-01 | "Start" on a route: map follows position, route shown, remaining distance, ascent and time shown (moving time, learned on the trip, calm) plus an arrival clock that adds a break allowance (docs/design/time-estimate.md). | Must |
| F-NAV-02 | Off-route detection (more than 40 m for 15 s while moving, configurable): vibration and sound, then – offline – a way back onto the route ahead is computed and offered as a question that stays until answered: "Take new route" / "Keep original" (also in the notification). Never re-routes silently; passed stops are skipped; the original stays visible as a grey line. No way found: arrow and distance to the route. | Must |
| F-NAV-03 | Record track at the same time as navigating; also record without a route ("free tour"). | Must |
| F-NAV-04 | Works with screen off and app in background; persistent notification shows distance and status; pause / resume / stop. | Must |
| F-NAV-05 | Voice hints at junctions with offline text-to-speech: Android's own speech output (Google or the phone's engine, offline voices only), one voice for every text incl. place / stop names; spoken only where the app vibrates. | Should (owner 2026-10-31) |
| F-NAV-06 | After the tour: summary (distance, time, moving time and breaks, planned vs. needed on the route, ascent), save, export GPX, delete. | Must |
| F-NAV-07 | A done tour's large overview looks back on it on one screen: distance, ascent, total time; the map picture with the height profile; moving and pauses; "12 % faster / slower than planned" when it followed a plan; highlights the points give (longest pause, highest point, fastest km); „Mehr ›“ with only what the overview does not show – clock times as a time bar with the pauses, descent, speed up / down, planned vs. needed (owner 2026-11-19); share → the recorded way as GPX and the followed plan as GPX. Only what the data gives is shown – never a placeholder. | Should |
| F-NAV-08 | MD-5 A day of a multi-day tour is done when it was navigated from its start to its goal (goal within 200 m); the recording stays tied to its day, also when the plan got a new point on the way. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-NAV-09 | MD-6 On the phone the plan and the ridden days of a multi-day tour belong together: Meine Touren shows which days are done (✓) and which are not; ridden days stay on the phone. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-NAV-10 | MD-7 Later: the ridden day's GPX goes back to the browser planner. Today it does not. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Could |
| F-NAV-11 | MD-9 A day stopped before its goal is not done; the recording stays tied to the day as „angefangen“. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Must |
| F-NAV-12 | MD-10 A day ridden twice keeps its ✓; the newest finished recording counts, older ones stay in Meine Touren. (owner 2026-11-28, design: docs/design/multi-day-tours.md) | Should |
| F-NAV-13 | ⚙ during a tour (owner 2026-11-28): without scrolling – the live sharing rows while it runs · „Handy einrichten“ on top only while something is missing · Akku sparen · Hinweise an Abzweigungen · the screen row of the current activity only · Warnung abseits der Route · Karte · Interessante Orte · Alle Einstellungen. No row merged, no text changed; everything else stays on the Navigation page / in its topic behind „Alle Einstellungen“. `ui/SettingsOnTheWay`. | Should |
| F-NAV-14 | Live sharing has one place (owner 2026-11-28): in Settings one row „Standort teilen“ with its state (Aktiv / Aktiv · wartet auf Netz / Nicht aktiv) – first on the way and in the whole list; behind it its own page with exactly Name auf der Seite · Standort teilen / Link nochmal teilen · Teilen beenden (only while sharing); without a tour one line says sharing goes during a tour. Every way in (the tour bubble's share button, the waiting pill, the ⚙ row) opens that page; back returns where it came from. A new name while sharing reaches the shared page with the next upload. `ui/LiveSharePage`. | Should |
| F-NAV-15 | Changing the activity during a tour: the activity icon on Navigate's status card opens a sheet that stays until a choice is made (Back = keep). It names the current activity and lists the others; a tap on one routes the rest of the followed route for that activity only – offline, in the background, at most 15 s – and shows „passt“ or what does not fit: a stretch the new route does not use (at least 150 m and 3 % of the rest) as „nicht geeignet“, steps (bikes), unpaved (Bike, E-bike), rough trail (Gravelbike), busy road (Hike), plus the extra distance and the new time. Choosing it shows that route as the dashed proposal with the usual question that stays (take the new route / keep the old one); taking it makes it the tour's line and stores the tour with the new activity, the recording goes on. A recording without a route switches at once. | Must |
| F-NAV-16 | Plan during a tour: the tab on top says „PLAN“ with the red dot and the running time; a tap on it asks whether to end the tour. The system's Back goes to Navigate. Opening a planned tour or a done tour from My tours makes the tour follow it at once – the recording goes on, the activity stays; Navigate shows „Neuer Plan – deine Aufnahme läuft weiter“ with „Rückgängig“ for 8 s. | Must |

### 3.6 GPX

| ID | Requirement | Priority |
| --- | --- | --- |
| F-GPX-01 | Import GPX 1.0 and 1.1: tracks, routes and waypoints, multiple segments, with or without elevation and time. | Must |
| F-GPX-02 | Import from file picker, "share to app" and "open with" (email, browser, messenger). | Must |
| F-GPX-03 | Tolerant parser: accepts broken or non-standard files (missing header, wrong namespaces, huge files up to 50 MB) and reports what was skipped instead of failing. | Must |
| F-GPX-04 | Imported GPX can be shown, followed (navigation) or converted to an editable planned route (snap to trails). | Must |
| F-GPX-05 | Missing elevation is filled from the offline elevation model. | Should |
| F-GPX-06 | Export planned routes and recorded tracks as valid GPX 1.1; share via the system share sheet. | Must |
| F-GPX-07 | Warn if an imported track lies outside downloaded map regions and offer to download them. | Should |
| F-GPX-08 | Read GPX files exported from Komoot (planned tours and recorded activities) correctly, keeping tour name and waypoints, so users can bring their Komoot tours over. | Should |

### 3.7 Offline regions

| ID | Requirement | Priority |
| --- | --- | --- |
| F-OFF-01 | Download a region (country or sub-region, e.g. "Bavaria", "Tyrol") containing map, hillshade, contours, routing data and search index as one package. | Must |
| F-OFF-02 | Always secure the area around every planned, opened or started route: the app automatically downloads a corridor of map, routing and elevation data when online (the area of a saved, imported or restored tour loads when the tour is opened; owner 2026-11-29) – 10 km either side for a hike, 20 km for every bike activity (activity not known → 20 km) – so the route works offline without the user thinking about it. Shows "Ready offline" or "Waiting for connection" on each route. | Must |
| F-OFF-03 | Show the size of every download – maps, routing data and region packages in one sum, an app update too: „23 MB“ before, „8 von 23 MB“ while it loads; the size not known yet (the server builds the area) „unter 60 MB“ (the largest measured), then „8 MB geladen, insgesamt unter 60 MB“ until the sum is known, on the sign „unter 60 MB“ (`LoadAmount`, owner 2026-12-25); downloads pause and resume over unstable connections; Wi-Fi only option. | Must |
| F-OFF-04 | Monthly map updates, optional; old data keeps working until the new package is fully verified. | Must |
| F-OFF-05 | List of regions with size, date and delete button; total storage used. | Must |
| F-OFF-06 | App updates from the phone, only in "OnPath Test" (the developer build; the Play app is updated by Google Play): each version is published as a GitHub Release (built automatically by GitHub Actions). Settings → "Check for updates" (plus a quiet daily check when online) shows release notes and installs the new APK in place with one tap; tours and data are kept. Never installs without asking; offline it stays silent. | Must |
| F-OFF-07 | A new version of a downloaded map area loads only the files that changed (owner 2026-11-17): what the installed version already has – same name and sha256 in the manifest – is taken from the phone after a check (a damaged file is downloaded); the area is still replaced as a whole, never half (`docs/design/map-cells.md`; `CellReuseTest`, `CellStoreReuseTest`). | Must |
| F-OFF-08 | The user's own new area goes first (owner 2026-12-25): it is on the map, faded in, as soon as it is downloaded, and the wait window closes with it; its neighbours and region packages are joined together once after it, behind the sign „Umgebung lädt“ with the same sum – unless they need no longer than that extra join (`CellLoadOrder.ownFirst`), then all come at once. Routing data waits for the own area while no route needs it. A route over routing data that still loads waits there (blue dashed, no numbers): never red first, never a way round first. | Must |

## 4. Robustness requirements

Robustness is the main reason this app exists, so each failure case has a defined behaviour and a test. The rule: **the user never loses data, and the app always says honestly what it knows.**

| ID | Situation | Required behaviour |
| --- | --- | --- |
| R-01 | No mobile network / airplane mode | Every feature works: map, position, planning, routing, search, navigation, recording, GPX import/export. No spinner, no error, no "you are offline" banner in normal use. |
| R-02 | Network drops during a map download | Download pauses and resumes automatically; partial files are never used; checksum verified before activation. |
| R-03 | GPS turned off by the user | Clear banner "Location is off" with one button to the system setting. Map, planning and GPX keep working. A running recording pauses and resumes automatically when GPS returns. |
| R-04 | GPS signal lost (forest, canyon, tunnel) | Show last known position greyed out with age. Recording marks a gap (new track segment) instead of drawing a straight jump. No false off-route alarms during signal loss. |
| R-05 | Bad GPS fixes (jumps, low accuracy) | Filter points with poor accuracy or impossible speed; smooth elevation; distance and ascent are not inflated by GPS noise. A wrong far position taken as a point costs seconds, not the tour: 5 dropped fixes in a row that agree with each other start a new track piece, no distance across (2026-12-12). |
| R-06 | Location permission denied or "only while using" | App explains why background location is needed for recording, works with reduced function, never crashes or loops on permission dialogs. |
| R-07 | App killed by the system, phone restarts, battery dies | Recording is written to the database every point (at least every 5 s); on next start the app offers "Continue tour" or "Save tour". Nothing recorded is lost. |
| R-08 | App crash | Same as R-07. Planned routes auto-save after every change. Crash reports are stored locally and only sent if the user agrees. |
| R-09 | Battery saver / aggressive OEM background limits (Samsung, Xiaomi, Huawei) | Recording runs as a foreground service; first-run guide helps the user exempt the app; app detects when it was throttled and tells the user. |
| R-10 | Battery on the way | No own %-warning (Android has one). „Akku sparen“ in ⚙ → group „Akku“ at the top (reachable during the tour); it **always holds for the current tour only** (bold under it: „Gilt nur für die aktuelle Tour“) – set during a tour for that tour, set before a start for the next tour, off after the tour's end, also when set by hand (owner 2026-11-28); a restart mid-tour keeps it (R-07); while it holds, Navigate shows the quiet pill „Akku sparen an“ under the tour card, a tap opens ⚙: GPS every 30 s on foot / 10 s by bike – but every second within reach of a junction of the followed route (from where its first cue / sentence is told + one slow interval, until 80 m / 150 m past it) and whenever off the route or not on it (never later than without saving; leaving between junctions is noticed at most one slow interval later: 30 s / 10 s); without a route the slow rate holds; the slow rate is no gap in the track, live sharing at its slow rate – **it stays on**; screen, guidance and recording unchanged. During a navigated tour the app estimates from the battery's 1 % steps (after ≥ 30 min and ≥ 3 % drop, not while charging) whether the goal is reached with ≥ 10 %; if not, it asks once per tour „Akku reicht wohl nicht bis zum Ziel“ [Nein danke] [Sparen] – [Sparen] opens ⚙ with the switch. No estimate → no question. `domain/tour/BatteryEstimate`, `BatterySave`, `recording/BatteryWatch`, `ui/BatteryQuestion`. |
| R-11 | Storage full | Check free space before downloads and imports; recording reserves space and warns early; never corrupt existing data. |
| R-12 | Route outside downloaded regions | Plan straight-line segments where no routing data exists, mark them clearly, offer download. |
| R-13 | No route found (blocked access, island, gap in data) | Explain why in plain words and suggest: move the point, change activity, or use a straight segment. |
| R-14 | Corrupt or huge GPX file | Import what is valid, report what was skipped, never freeze the UI (parsing runs in the background). |
| R-15 | Interruptions: phone call, other navigation app, screen rotation, split screen | Navigation and recording continue unchanged; UI state is restored exactly. |
| R-16 | Map update fails or is broken | Keep the previous working version; roll back automatically. |
| R-17 | Clock or time zone changes during a tour | Track timestamps use GPS/UTC time; statistics stay correct. |

**Data safety rules**

- All user data (routes, tracks, settings) lives in one local SQLite database with write-ahead logging and an automatic daily backup copy.
- "Export everything" creates one ZIP of GPX files, so users are never locked in.
- Deleting a tour moves it to a "recently deleted" list for 30 days.

## 5. Map data and map style

All map material comes from open, worldwide sources: OpenStreetMap for content and Copernicus elevation data for relief. Komoot itself is built on OpenStreetMap, so the same data quality is available; the difference is the cartography, which we design ourselves.

### 5.1 Data sources

| Layer | Source | Licence | Used for |
| --- | --- | --- | --- |
| Roads, paths, trails, land use, water, buildings, names | OpenStreetMap | ODbL (attribution, share-alike for the database) | Map, routing, search |
| Elevation model (about 30 m grid) | Copernicus DEM GLO-30 | Free use with attribution | Hillshade, contours, elevation profile, routing climbs |
| Fallback elevation in gaps | SRTM / other open DEMs | Public domain | Same |
| Hiking and cycling route networks | OSM route relations | ODbL | Marked routes overlay, routing preference |

### 5.2 Package format (prepared on our build server, used offline on the phone)

- **Vector tiles** in a single-file archive per region (PMTiles or MBTiles), up to zoom 14, overzoomed on the phone (F-MAP-03). Built from OSM with an open tile generator (e.g. Planetiler) using our own outdoor schema that keeps trail tags: sac\_scale, mtb:scale, surface, smoothness, tracktype, trail\_visibility, access.
- **Hillshade** as raster tiles (WebP) or terrain-RGB tiles from the DEM, so the phone can render shading at any angle.
- **Contour lines** as vector tiles (10 m / 20 m / 50 m / 100 m by zoom), generated from the DEM.
- **Routing data** for the routing engine, per region (see section 6).
- **Search index**: place names, streets, hotels, huts, bus stops, train stations, parking, peaks, passes, viewpoints.
- One manifest per region with version, date, size and checksums. Target size: a region of about 70,000 km² (e.g. Bavaria) below 1.5 GB in total, to be measured in milestone 1.

### 5.3 Komoot-like style requirements

We build our own MapLibre style, inspired by the Komoot look but not copied (their style is their design). Style goals:

- **Calm, light base**: soft pastel greens for forest and meadow, light beige for open land, clear blue water, white roads with thin grey casing. Low visual noise; buildings only at high zoom.
- **Strong but soft relief**: multi-directional hillshade blended under the base, plus contour lines that fade in from zoom 12. Mountains must "read" at a glance.
- **Trails are the hero**: footpaths and tracks drawn darker and more visible than in a normal street map; difficulty shown by dash pattern and colour (easy, mountain, alpine); unpaved vs. paved clearly different.
- **Labels**: peaks with elevation, huts, passes, viewpoints, water sources, shelters; clean sans-serif font; no clutter.
- **Planned route**: thick, high-contrast line with white outline, readable on every background; via points as numbered markers.
- **Activity emphasis**: hiking style highlights footpaths and hiking routes; bike style highlights cycleways, surface and cycle networks.
- **Quality bar**: side-by-side screenshots against Komoot at zoom 10, 13, 15 and 17 in five test areas (Alps, low mountain range, city, coast, flat farmland) are reviewed before release.

## 7. UX and screens

The app has one main screen, the map, with two modes over it: **Plan** (the home) and **Navigate**. Switching swaps
only the controls; the map stays. The app starts in Plan, unless a tour is still running or an unfinished recording is
stored (for example after a phone restart): then it starts in Navigate. There is no bar of bottom buttons.

| Where | Content | Reached |
| --- | --- | --- |
| Plan | search, the activity, ☰, with a plan the plan sheet (F-PLAN-37, F-PLAN-38) | the start; from Navigate with „Planen“ |
| Navigate | turn card, status card, the tour bar, the map buttons with ⚙ (`docs/design/ui-style.md`) | „Los geht's“ |
| My tours | planned and done tours, the recycle bin (F-PLAN-39) | ☰ |
| Settings | a list of topics; offline maps is one of them | ☰; in Navigate ⚙ opens the list „on the way“ (F-NAV-13) |
| Route details, time details | the plan's way types, surfaces and times | the plan sheet |
| Phone setup | the missing steps, one page each | the first start; ☰ while a step is missing |
| Pair with the browser | its own window (F-PLAN-28) | My tours, Settings |

Map loading needs no page: it runs in the background with a sign beside ☰ (F-PLAN-33).

**Interaction rules**

- Large touch targets (at least 48 dp) usable with gloves and in sunlight; high-contrast mode.
- Status always visible in one small indicator: GPS (good / weak / off) and recording (on / paused). No other badges.
- No pop-ups during navigation except off-route and critical battery.
- First start: no welcome page – the first missing step is the first page. It carries the welcome and one sentence, then the step in bold with its words (the location: „Für deine Position auf der Karte. Dein genauer Standort und deine Touren bleiben auf deinem Handy. Du entscheidest, was du teilst, zum Beispiel geplante Touren mit dem Browser, um am Computer weiterzuplanen.“). Nothing missing = no page. „Schritt 1 von N“ only with more than one step, and N never changes while its page stands (a missing voice, known after ~1 s, joins when the user goes on). The voice page leads to the end (owner 2026-12-12): „Stimme laden“ → back in the app the voice is checked again → there: OnPath says the sample sentence once by itself and asks „Hast du den Satz gehört?“; yes = done, no or not loaded = the hints, „Später“ goes on; a voice that is there shows no page (`FirstStartVoiceTest`). „Später“ and the end page as before; no window over the setup; the first map loads behind it as soon as the location is there. Right after the setup the phone's very first map loads behind a sheet from the bottom (owner 2026-12-25), over the plan's card, the map above free: bar, size, time, and one line that folds out why it loads or why it takes longer (the server builds it, the data comes slowly – never „your network“) and what is sent. „Weitermachen“ only closes it. „Abbrechen“ really stops the load, the routing data beside it too, and holds after a restart: no map for here by itself until the user asks for one – the pill „Detailkarte laden“ (then already at the far view), a point, a route, a search. The sheet never comes again (`FirstMapWhy`, `FirstMapSheet`, `FirstMapReason`, `NewcomerE2ETest`). No account. (`SetupGuide`, `PhoneSetupState.firstStart`, `PhoneCheckTest`, `FirstStartE2ETest`)
- Languages for v1: English and German; all text in resource files for community translation.

## 8. Non-functional requirements

Targets are measured on a reference mid-range phone (about 3 years old, 4 GB RAM) and a current flagship.

| Area | Requirement | Target |
| --- | --- | --- |
| Startup | Cold start to usable map | under 2 s |
| Map | Frame rate while panning and zooming | 60 fps flagship, 30 fps minimum mid-range |
| Routing | Route calculation, offline | 50 km under 2 s; 300 km bike route under 10 s |
| Battery | Recording with screen off, GPS every second | under 5% per hour (battery saver mode: under 3%) |
| Battery | Navigation with screen on | under 15% per hour |
| Memory | Peak RAM use | under 400 MB |
| Storage | App install size without maps | under 40 MB |
| Reliability | Crash-free sessions | above 99.8% |
| Reliability | Recorded tracks lost | zero (tested by killing the app, rebooting, draining battery) |
| Accuracy | Recorded distance vs. reference track | within 2% |
| Accuracy | Recorded ascent vs. elevation model | within 10% |
| Compatibility | Android versions | Android 8 and newer (minSdk 26) |
| Accessibility | Font scaling, screen reader labels, colour-blind safe route colours | Required |
| Privacy | No location data leaves the phone; no trackers; no account | Required |
| Licensing | App source code under Apache-2.0; all data attributions shown in the app | Required |
| Maintainability | Map packages rebuilt automatically every month; app builds reproducible | Required |

**Testing for robustness**: an automated test suite replays recorded GPS logs (including signal loss, jumps and tunnels), kills the app mid-tour, toggles airplane mode and GPS, fills storage, and imports a library of 200+ real-world broken GPX files. Field tests run in the Alps, a forest, a city and on long bike tours before each release.
