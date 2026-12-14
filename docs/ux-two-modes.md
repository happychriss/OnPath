# UX concept: two modes – Plan and Navigate (owner decision)

Search mockups: `docs/ux-search-proposals.md` (proposal C's "Add to route" card is reused inside Plan mode).

## The two modes
| | **Plan** | **Navigate** |
| --- | --- | --- |
| Purpose | Build / change the route, look around, manage tours and settings | Walk or ride: map follows you, nothing changes by accident |
| Map taps | **Hold only** (0.3 s): map → add point (first one: "Start here / Go here (from my location)"), POI → "Add to route / Open in Google Maps", route point → point menu. A held route point can slide with the finger. Quick taps change nothing (see "Plan gestures") | **Nothing is added or moved.** POI tap shows info only. Pan/zoom allowed; "centre on me" (locate) re-follows **at the standard Navigate zoom** (Hike 17, every bike 16 – owner 2026-10-31, `AppMode.locateZoom`); the map coming back by itself (free look, back in the app) keeps the user's zoom |
| Shown | Plan sheet: activity, stats, profile, undo/redo, the action row ✕ Close · ⇅ Reverse · ↻ Round trip; top ☰: Save route, My routes, start recording, Pair with browser, Settings (see "Menus") | Full map, route (line only – no numbered plan points, owner), position, top strip "to go: km · ↑m · time", GPS dot on the locate button |
| Switch | **"Start navigation"** – normal big button (safe direction). With a tour running: **"Continue navigation"** | **Slide-to-plan switch** at the bottom: "Stop" / „Stopp“ with a small second line "Pause · End · Change route" / „Pause · Beenden · Route ändern“ (owner 2026-11-01; sliding ends nothing – Plan opens with the tour row ■ Stop · Continue; was "Tour menu" / „Tour-Menü“, "Plan" / „Planen“, "Edit route"). The small line only when it fits (large font: main line only, never cut); without a recording only "Change route" / „Route ändern“ (`ui/SlideToUnlock.kt`, `SlideLabel`) – the only way out of Navigate (protects against pocket/glove touches) |

## Rules
0. **Plan is silent** (owner 2026-11-03: "Das Handy verhält sich dann still, Plan only"): in Plan during a tour – also with
   the screen off – no voice, no navigation vibration and no message that comes from movement or navigation (off-route
   box / notification, re-route proposal, "Stopp N erreicht", arrival, "Kein GPS"). The recording goes on. Back in
   Navigate the state is checked afresh – nothing from the time in Plan is said or shown late (`recording/ModeQuiet`).
1. **Recording never stops when switching.** Starting navigation starts (or continues) the recording; going back to
   Plan keeps recording. **Plan during a tour (owner 2026-10-31):** the sheet opens at its first step, ONE row –
   "● Tour running · 1.7 km · 0:14:38" on the left, a compact green **[Continue]** (≥ 48 dp; also resumes a paused
   tour) on the right – so about two thirds of the map are free for holds. One drag up (or a tap on the handle) shows
   **[Pause] / [End tour]** and under them the plan summary as always (activity chip, time / km, warnings, profile);
   End tour is never deeper than one drag + one tap. Large font: Continue moves under the status, Pause / End stack
   (never cut). Back in Plan from Navigate the sheet starts at that row again; after the tour it shows the profile
   step (`PlanSize.backInPlan` / `afterTour`, `TourStatusRow`, `TourPauseEnd`).
   **Anhalten** (owner 2026-11-07): in Navigate the tour stops with "⏸ Anhalten" (never "Pause" – the word says both,
   stop for now and end); stopped, the status card's head says "⏸ Angehalten seit 14:32" (no calm line under it, owner
   2026-11-18), the bottom offers ▶ Weiter · ■ Tour beenden (asks first) · ✎ Planen (`ui/TourActionBar.kt`, `StoppedHead`).
2. **Continue = smart re-route:** the route is recalculated from the current position to the remaining stops
   (stops already passed are dropped; a new point was placed by `WaypointInsertion`).
   **Plan edited during a tour (owner):** round trip, Undo, points added / removed, reverse – the tour
   follows the new plan **at once, without a question** (followed line, target and arrival change as soon as the
   route is computed; also while still in Plan). "Continue navigation" is just the way back to Navigate. A line that
   is the same route again (e.g. Undo to it) keeps the running session. A followed GPX track and a free recording are
   not changed by plan edits; a plan with fewer than two points changes nothing. A saved route cannot be loaded during
   the tour (owner 2026-10-31, see "My routes").
3. **Ending a tour:** (a) on arrival (within ~50 m of the destination) the app asks "You have arrived." (Keep recording /
   End tour, owner 2026-11-07), or (b) via "End tour" (with confirmation). Never by a stray touch. After the end the
   app is back at the start as after "✕ Neu planen" (empty plan, the guide; the plan stays in My routes, Undo brings it).
4. **Navigate without a route** = free recording (position + track only).
5. **App start:** opens in Plan; if a tour is still running (e.g. after a phone restart) it opens in Navigate.
   In Plan the map centres once on the position (`domain/StartCamera.kt`): a fresh fix at once, else after 4 s the last
   known position, else the saved camera stays (a fix within 60 s still centres). Once the user moved the map it
   never jumps. No following – the map stays where the user pans it.
6. Off-route warning only in Navigate (settings).
7. **After End tour:** "Tour saved" (Done / GPX / Delete); Delete asks "Delete “Name”?" first (stays until answered,
   Cancel goes back to "Tour saved").

## Menus (owner spec, rules in `domain/RouteRules.kt`)
Disabled items stay visible, greyed – nothing appears or vanishes by surprise. "Navigating" = Navigate mode or a
tour recording (also while looking at Plan during a tour).

**☰ (round button right of the search pill)** – library and app (see "Layout rule" below):

Order (owner 2026-10-31; "Start recording" gone 2026-11-02, onpath.private#15 – the green start button records): **Save route** · My routes · Pair with browser · Settings (red "Phone setup"
first while a tour needs it). A small **green dot** on ☰ while the plan has unsaved changes (`RouteRules.saveAtHand`; an
amber sync dot wins).

| Item | Enabled when | Does |
| --- | --- | --- |
| Save route | shown whenever there is a plan (two points, `RouteRules.saveInMenu`); enabled with a route line | Save's name dialog (below) – the one Save of the plan |
| My routes | always | The routes list (below): tap = open / load |
| Settings, Check for updates | always (updates: only when the build supports them) | |

**Save** (☰ → "Save route", "Replace current plan?" → Save first; the sheet has no Save button since 0.13.5) **always
opens a small name dialog** (owner 2026-10-31, replaces "save at once"; `SaveNameDialog`, rule `RouteRules.saveMode`):
the name field prefilled and fully selected (typing replaces it), **Cancel** · **Save** (Enter = Save; Back / a tap
outside = Cancel, nothing saved). A plan loaded from / last saved as a route that still exists → the field holds that
route's name and Save **overwrites** it – renamed when the name was changed, still **one** route. Otherwise a **new
route** under the field's name, proposed by `RouteRules.newRouteName`: a plan link's title while its points are
unchanged, else the place proposal "Vellau → Leiteralm" (search/RouteNamer; it replaces the date name in the field
when it arrives, until the user types), else "Route 31 Oct, 10:12"; a name a planned route already has gets " (2)".
A blank name keeps the proposal / old name. My routes → ⋮ → **Save as copy** (planned routes) opens the same dialog
titled "Save as copy" with "<name> (2)" (`RouteRules.copyName`) and saves a copy of the stored route (the plan stays). The name is changed
only there or in My routes → ⋮ → Rename – the sheet's "Saved as …" line is not editable. Tour end / arrival saving
does not use this dialog.

**Plan sheet:** the primary button exists from two points: "Start navigation · Hike" with a route line (also a
straight-line fallback; disabled while the points wait for their line), "Continue navigation" while a tour runs. With
no point or one, the green start button records ("Aufnahme starten · Hike"). One rule for the words and what Start does (`PlanStart`,
owner 2026-10-30): nothing to follow = **"Start recording · Hike"** with the record dot – also in the track panel for a
track without a line (an empty recorded tour, a GPX with one point; during a tour its button is off). **No ⋯ menu**
(owner 2026-10-31): from one point on, the summary step ends with a row of three small icons, each with its short label
under it (never icon-only, ≥ 48 dp): **✕ Close plan** (the plan leaves the screen, a saved route stays in My routes,
Undo brings it back; with unsaved changes ONE question first, "Discard changes?" Cancel · Discard), **⇅ Reverse**,
**↻ Round trip** (greyed when it already is one). A tap on time + distance opens Time details. Save is ☰ → Save route;
Save as copy, Export GPX and Share route are in My routes → ⋮. A real delete is only in My routes (recycle bin). The sheet shows the save state as text, not as a message: "Saved as “Name”" or
"“Name” · changed, not saved" (a plain line, not tappable).
- **A slow plan asks** (owner 2026-11-03, onpath.private#13 / #21 B, `routing/SlowPlan`): when a plan run in Plan
  reaches its time limit (`RouteTimeLimit`, 15 s – 2 min by distance and profile) the one message box asks "Die Route
  ist lang, die Berechnung dauert. Weiter warten?" – **Weiter warten** runs it again with one more time-limit period
  (BRouter cannot resume; routed pieces come from its cache) and asks again at that limit; **Abbrechen** = Cancel while
  calculating (the change that started it is undone). It stays until answered. The points stay, no straight lines.
  Runs that do not ask (Navigate, browser plans, plan from a track) keep the straight "took too long" lines.

**My routes** (`RoutesScreen`): one list of planned routes, recorded tours and imported GPX (type icon, name,
type + date, distance · ascent · time), newest first. Import GPX at the top (the imported track is then shown on the
map). Per item: tap = open (planned route with via points → into the plan; tracks → shown on the map), Export
and ⋮ with **Rename** (name dialog, the sheet's "Saved as" follows), **Save as copy** + **Share plan** (planned
routes), Export (GPX share), Delete (asks "Delete “Name”?";
the dialog stays until Cancel / Delete, a tap outside does nothing).
**During a tour a tap on a planned route or a done tour follows it at once** (owner 2026-11-06 22:05 – the question
"Route „‹Name›“ laden? Du bist gerade unterwegs." with Abbrechen · Tour beenden und laden · Mit dieser Route weiter was
"super verwirrend"; `RouteRules.openAsk` → `FOLLOW_PLAN_DURING_TOUR` / `FOLLOW_DURING_TOUR`): the recording goes on, the
tour follows it (a plan from its point ①, as at a tour start), keeps its activity, back to Navigate. Navigate says
**„Neuer Plan – deine Aufnahme läuft weiter“** for 8 s above the bottom bar (`NewPlanLine`); **Rückgängig** there brings
the plan from before back (one Undo step; it is also under My routes → Zuletzt). Ending the tour stays in the pause.
While the plan belongs to a saved route, the followed route carries its name ("Back to …", tour log).

**Loading over an unsaved plan:** "Replace current plan?" – **Save first** (Save's name dialog as above, then
loads; Cancel there loads nothing) · **Replace**
(tap outside / Back = cancel). The plan counts as unsaved when it has two or more points and they differ (lat/lon)
from what was last saved or loaded (persisted, follows the snapping of points onto the way). Replacing is also one
undo step. Tracks open next to the plan without asking.

## Screen basics
- Plan is the home; My routes + Settings via the top bar in Plan (no separate Plan / Record / My tours bar).
- GPS status as a dot on the locate button (no GPS chip).
- Map controls (one group on the right): **compass always** (Plan: needle turned with the map, tap = north up;
  Navigate: walking direction / north up toggle – Navigate always starts in the setting „Kartenausrichtung“ (default
  walking direction) and follows; Plan opens north up and, after Navigate, stays as Navigate's map looked; a tap always
  shows something and never changes the setting), eye (only with a route / track), **Show whole route** ⛶ under the eye
  (owner 2026-10-31, same icon as the browser planner: only when there is a line – Plan: a shown track, else the plan,
  else the followed line; Navigate: the followed line incl. the lead-in to the start; hidden in the Points step), locate.
  A tap stops following, then fits the line + all route points north up and flat (not closer than z16, as the browser),
  clear of the top cards / message box and the sheet / slider (`FitPaddingRule`, the same padding as opening a route;
  Plan: the sheet at its current height, the route beside the map buttons or above them over the whole width –
  whichever shows it bigger; a marker's radius of air, no more);
  Navigate also includes where you are when that is inside the route's frame or at most 2 km beside it (`RouteFit.nearRoute`,
  Chriss 2026-12-13); farther away only the route is shown.
  Following comes back only with locate. No box, no dialog (`ui/WholeRoute.kt`). The same fit runs by itself once
  when a plan link opens, when the plan gets its first route (first destination, "Go here") and when a place is added
  from the place card or the found-place pin's menu (a tap on its name chip or a hold on the pin) ("Add as new destination", "Add as stop 2", "Set as destination";
  `WholeRoute.fitAfterPlace`, A-019 add-on) – never after map holds and other edits, not when the map was touched
  meanwhile (`WholeRoute.firstRoute`, field A-019). A search result is centred in
  the same free room. MapLibre's own compass is off.
- Own position in both modes: small blue dot with accuracy circle and a small direction triangle at its edge
  (MapLibre COMPASS render mode; direction = compass standing, GPS bearing moving – `map/HeadingEngine`); grey when stale.
- One primary action per mode: Plan → "Los geht’s · ‹Ziel›" (owner 2026-11-02; "Aufnahme starten" without a route), Navigate → slide "Stop" (back to Plan).

## Plan gestures (owner spec, `domain/MapGestures.kt`)
**Hold only.** A hold is ≥ 0.3 s (`HOLD_MS`) with a ring filling under the finger; the vibration comes the moment
the ring is full (not on release). A longer press is the same as a hold. Quick taps never change anything.
A held route point that then slides (from 16 dp) moves with the finger (`domain/PointDrag.kt`, F-PLAN-04); held and let go
it opens its menu. The route line is not dragged.

| Hold on… | Vibration | Result |
| --- | --- | --- |
| Empty map, plan still empty (also after Clear) | 1× | Menu **Start here** · **Go here (from my location)** (start = GPS position, this spot = destination; disabled with "Location off" / "No location permission" / "Searching GPS…" without a fresh fix) |
| Empty map or the route line | 1× | New point (smart insertion). No message |
| POI that is not a route point | 1× | Menu **Add to route** · **Open in Google Maps** |
| Route point (marker; a POI that already is a stop counts as a marker) | 2× (double pulse) | Point menu, only sensible options: **Make starting point** (not on the start), **End route here** (middle points only), **Open in Google Maps** (named place / POI only), **Delete** (always; Undo brings it back) |

- Marker beats POI beats route line / map. Markers are hit in screen space (48 dp, nearest wins when they overlap).
- Menus are anchored next to their point, follow the map while panning (between the top controls and the sheet),
  close when their point leaves the map. **No Cancel button:** a tap anywhere else or Back closes a menu. A hold on
  another marker / POI switches to its menu; a hold on the empty map while a menu is open only closes it.
- Navigate (and a shown track): nothing is added or moved; a POI tap opens read-only details. Search results keep
  the place card. The empty plan sheet says how it works (owner 2026-11-02): ✋ "**Where to?** Hold your destination on the map – or
  find it in the search bar above." (DE "**Wohin soll’s gehen?** Halte dein Ziel auf der Karte gedrückt – oder such es
  oben in der Suchleiste."; `PlanPanel.FirstPointHint`; the hand = the one sign for "hold the map") (no "Start from my location" button – the first-hold menu does it).
- **No message disappears by itself** (owner rule for the whole app – rain, stress): no "point added" notices, no
  "hold to add" hint, no timed bubbles; a message box stays until it is answered / OK is tapped (no dark message bar).

## Messages (owner 2026-10-31, `docs/design/ui-style.md`)
Three kinds: **FRAGE** (a question box, blue edge, two verb buttons), **HINWEIS** (a box with one button – OK or the
one way out; grey, amber ⚠ or red ⚠ edge), **ANZEIGE** (no box: plan sheet lines, the off-route card, the download
chip, the grey pill, lines in My routes / Settings). All boxes are one look (`MessageCard`: white card, coloured left
edge), **one at a time** (a question first, the others wait) and sit **12 dp under the top element**:
- **Plan:** under the search pill + ☰ row – pairing step, mobile data?, map for here?, new version (Later / Install),
  "Paired." / "Unpaired.", a map failure (Try again), an error. The plan sheet is drawn over the box; while a box shows,
  the download chip and the grey pill wait.
- **Navigate:** under the turn card / status card – the re-route question and the activity-switch question (moved here
  from the bottom, 56 dp buttons; drawn over the map controls), "Notifications off" (OK; a tap = the setup step), an
  error. While the app is on screen the question is not a heads-up notification too (quiet channel, lock screen keeps it).
- **My routes / Settings:** under the tabs / title, over the list – "Load route …? You are on the way." (during a tour), an error.

## Layout rule (owner)
Everything about **this route** lives in the route sheet; the **library and app** live at the top.
| Where | What |
| --- | --- |
| Search pill | only search |
| ☰ (round button right of the search pill) | Save route (with a plan; dot while unsaved), My routes (open = load, import, rename, copy, export, share, delete), Pair with browser, Settings |
| Sheet, first line | activity button (icon ▾) · time + distance (tap = Time details) (during a tour the activity button opens the check-and-switch sheet, owner) |
| Map buttons (right) | compass · eye · Show whole route ⛶ · Undo · Redo (Redo only when there is something to redo, owner) · locate |
| Sheet action row | ✕ Close (also during a tour: ends the route guidance, Undo brings it back; "Discard changes?" first when unsaved) · ⇅ Reverse · ↻ Round trip – icon and word side by side |
| Sheet steps (owner 2026-10-31) | rolled up: ONE row `🚲 4 h 40 min · 94.2 km ⚠2 [▶ Start]` (tap / drag up → summary) · summary: first line, route lines, action row, Start (48 dp) – where a plan opens · profile · points. Rolled up by the user it stays rolled up through route updates. During a tour there is no rolled-up step (the one-row tour status is the smallest). |

## Activity while navigating (owner: "a wrong activity is a disaster")
- **Visible:** the Navigate status card starts with the activity icon (48 dp button):
  `[🥾]  7.4 km to go · 2 h 54 min` / `↑ 512 m ↓ 310 m` / `● Recording · …`. The plan sheet's primary button names it:
  **"Start navigation · Hike"**, **"Continue navigation · Gravelbike"**. Only the icon, "Resume" and the profile
  chevron (48 dp, right) are buttons – the rest of the card is not clickable (gloves).
- **Tap the icon → check-and-switch sheet** (`ui/ActivitySwitchSheet.kt`), stays until a choice is made (Back = Keep):
  "You are navigating as: Hike (T3)", then every other activity with how the **rest of the followed route** fits it –
  "✓ fits" or the problems ("⚠ 1.4 km not suited for Gravelbike, steps 40 m · +900 m") and the new time;
  a spinner per row while checking; "Keep Hike (T3)".
- **How it is checked (offline):** the rest of the tour is routed with BRouter for each activity in the background
  (position → remaining stops, like "Continue navigation"; a followed GPX track keeps its shape through vias every 2 km;
  15 s per activity, one after the other). The followed line has no per-way tags, so the fit is read from that route
  (`navigation/ActivityCheck`): parts of the followed rest it does not use (≥ 150 m and ≥ 3 %) = "not suited for
  <activity>" (no access, too hard, above the SAC limit – the profile avoids them); plus from its way types / surfaces:
  steps (bikes), unpaved (Bike / E-bike), rough trail (Gravelbike), busy road (Hike). Chosen because the same route is
  then the proposal – choosing needs no second wait.
- **Choosing an activity** shows that route as the dashed proposal with the usual persistent question (the box under the status card)
  ("New route for MTB – Rest of the tour 8.6 km (+1.2 km) · 38 min" · Take new route / Keep original, also in the
  notification, silent). It stays until answered, also while on the route. **Take** = the new line becomes the tour's
  line for the new activity (no grey line of the old one), the tour is stored with the new activity, the app switches
  (`selectActivity`), recording continues. **Keep** = nothing changes (off route → the normal way-back question).
  Free recording (no route): choosing switches at once. Works in every direction (Bike → Hike too).
