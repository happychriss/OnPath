# OnPath UI style guide

The one place for how OnPath's screens look and talk. New UI follows it; a change to a rule is made here first
(owner decision), then in the code. Owner-approved 2026-10-31 (message system, mock style B).

**Standards (owner 2026-12-11):** OnPath follows today's usability and accessibility standards – Material 3 (app),
Apple HIG (planner and later iPhone), WCAG (current version, level AA) and the Nielsen Norman Group heuristics (waiting,
feedback, error texts, empty states). Standards change, so they are not copied here: at every UI check, look the
current version up and name the source. A number in this guide is OnPath's own decision; where a standard has moved
past it, that is a finding for the owner. Own controls only where they protect the tour or the plan (`VISION.md`).

## Principles
- **Light and calm:** white cards over the map, a light page background (`Paper`), dark green-grey text (`Ink`).
  No dark bars, no dark boxes – the two dark exceptions are the Navigate slide switch and the rest view while cycling.
- **Few colours, one meaning each:** green = act (primary button), blue edge = a question, amber = attention,
  red = something failed. Exception in Navigate (Daumen-Karte, owner 2026-11-26): every sign and box there is green – a
  question's edge too (`NavQuestionEdge`); Anhalten green (`NavPauseStrong`), Planen blue (`ActionEdit`) – owner 2026-11-26 evening. Map furniture (route blue, track purple, recording orange) never appears in messages.
- **Nothing disappears by itself** (owner rule for the whole app – rain, stress): a box stays until it is answered,
  a state shows until it no longer holds. Nothing may flash (`NoFlash`). Exception (owner 2026-11-26, `VISION.md`): a short
  info line **without a button** may go after a few seconds; a line or card with a button stays.
- **Big targets:** gloves, one hand, sunlight.

## Colours (`ui/Theme.kt` → `OnPathColors`)
Colours come only from `OnPathColors` (and the Material scheme built from it in `Theme.kt`); no hex values in screens.
Shadow (owner 2026-11-12 „leicht“): everything over the map floats on one light shadow, the ☰ menu's family –
`FloatShadow` in `Theme.kt` (3 dp warm `floatShadow` for pills, ☰, map column, activity chip, Navigate's card and bar
buttons; a 10 dp walnut `edgeShadow` under Plan's top band and above the sheet). Change the level there, nowhere else.

| Token | For |
| --- | --- |
| `Green` | primary buttons (filled, white text), text buttons, selected things; the brand colour of onpath.earth |
| `GreenLight` | light olive container `#E1EAD5`, `Ink` words: every selection (chips, segments, picker rows, the activity chip – since 2026-11-12, was walnut), "easy" badge |
| `Ink` | text on light surfaces; message titles |
| `InkMuted` | secondary text: detail lines, explanations (Material `onSurfaceVariant`) |
| `Paper`, `CardPaper` | the website's paper `#FAFAF6` (palette D "wie die Webseite", owner 2026-11-12): menus, dialogs, message boxes, cards (over the map and in lists, also inside a sage sheet) |
| `MapGround` | the light sage `#EEF0E8` of what floats over the map in Plan and Navigate (owner 2026-11-12): Plan's top band, search pill (+ a fine `Line` edge) and ☰, the map column + undo, the plan sheet in every step, the activity chip, Navigate's status card |
| `PaperDim` | the website's sage `#EEF0E8`: the page behind cards (My routes, Settings), boxes inside a paper surface – owner 2026-11-06: paper is the ground of every surface, white only for what floats over the map |
| `PaperDeep` | a deeper sage `#E4E8DD`: the plan sheet's pill row, filled fields, a lifted row |
| `Line` | fine lines `#D2DACD` (outlineVariant) |
| `CardWhite` | cards over the map (message boxes, sheets), text on `Green` |
| `InfoBlue` | the left edge of a **FRAGE** box (a question) – never a status or a failure |
| `Favourite` | the dark gold `#B07D00` of a favourite's ★ (owner 2026-11-13, My routes favourites C): the filled star of a starred route and the ★ in the "Favoriten" pill when on – a sign, never a word |
| `TagContainer`, `TagInk` | a **tag** (light blue pill, dark blue word): the state of an item – "New" / "Changed" in My routes; the same look for the background-download chip |
| `Grey` | the left edge of a plain **HINWEIS** box; grey icons |
| `Warn` (+ `WarnContainer`, `OnWarnContainer`) | **attention**: ⚠ + amber edge, route warning lines, the off-route card, a weak state |
| `Error` (+ `ErrorContainer`, `OnErrorContainer`) | **error**: ⚠ + red edge, red error lines, delete buttons |
| `Good` | "ready ✓", "up to date" |
| `Route`, `Gpx`, `Rec`, `Position`, `PositionUnsure`, `Weak` | map furniture only (planned line, GPX track, recording, own position, GPS dot) |
| `Route` pin (found place, owner 2026-11-02) | a place **found, not yet taken** (search result, shared place): a route-blue pin (teardrop, white outline + white dot, tip on the place) with its name as a white chip under it "Name ›" – a real button that opens the place's menu (add / start here / Google Maps / "Nadel entfernen"). A search pick or a shared place opens that menu by itself once the map is there (owner 2026-11-13, "A mit Ausweich B"): above the pin, the map moved down to make room – where it still does not fit (measured: large font, small map) the same rows as a card at the bottom with name + address (`PinMenuPlace`); the chip hides while the menu is open; a thin dashed route-blue preview line to where adding it would join the route (only with a route). Pin = not in the route, numbered circle = in the route, blue dot = you; never orange (= recording). The pin goes when the place is added, with a new search, "Neu planen" or "Nadel entfernen" – a tap elsewhere closes only the menu. Hidden in Navigate; the chip hidden while a track is shown. `map/CandidateMarker.kt`, `ui/MapOverlays.kt` (`PinChip`), `WaypointInsertion.joinPoint` |
| `RestBackground`, `RestInk`, `RestDim`, `OnDarkMuted` | the rest view while cycling and the dark slide switch only |
| `ActionGo`, `ActionEdit`, `ActionStop` | **actions by kind** (colour rule below): navigation green `#2E7A58`, edit blue `#2E6A9E`, stop red `#C62828` – white words on each ≥ 5:1 |

### Colour rule for actions (owner 2026-11-02)
One colour = one kind of action, so the hand finds it the second time by colour:
- **green = navigation** – start, continue, pause / resume the guidance (`ActionGo`; the primary buttons stay `Green`);
- **blue = edit** – change the route, you are editing (`ActionEdit`);
- **red = stop** – end the process you are in (end the recording, clear the plan to start anew) (`ActionStop`).

**Owner 2026-11-27, colour rule 1 („ein Grün für alles“):** the theme's primary is `Green` – every button without a
meaning of its own, switches, sliders, radio buttons, checkboxes, spinners, menu ticks. Blue only for plan, red only for
delete / errors. Values in settings rows are bold `Ink`. Walnut is left only for a few text accents (compass "N", the hold
hint pill, the wordmark). Before (2026-11-06, onpath.private#36 "Wir nehmen erstmal Walnuss"): the primary was walnut, Navigate green, Plan blue (`flow-map.md` "Colour rule audit"). No test pins it
since 2026-11-20 (owner: the pictures show it – `MessageCardGermanScreenshotTest_kinds.png` green (walnut until 2026-11-27), `GermanScreenshotTest_plan.png` blue,
`GermanScreenshotTest_navigateLockOff.png` green).

Today (owner 2026-11-07, "Anhalten" variant 5): Navigate's one bottom bar green "⏸ Anhalten" | blue "✎ Planen"; stopped green
"▶ Weiter" (the widest) · dark green #0D3A27 "■ Tour beenden" · blue "✎ Planen", icons and words together, 56 dp; the
stop is said in the status card ("⏸ Angehalten seit 14:32"), not in a band – no red at the stop (#27). The hold lock (owner
2026-11-08): **pale = hold, strong = tap**, one rule for every button – locked all pale (light green / light blue, dark
words), held the band fills in the strong colour; inside the 10 s window and with the lock off all strong, white words.
First user: the bar the Navigate slider unlocks (`ui/TourActionBar.kt`, onpath.private#17 = C compact) – green Pause /
Resume, blue Change route, red End, white words, the plain signs ⏸ (▶ paused) / ✎ / ■ (owner 2026-11-02: the
track-line icons did not please), ≈ 1.5× the slider; no ✕ – a tap on the map or Android's back closes it (owner 2026-11-02).
Second user, the same bar (`ActionTiles`): **Plan during a tour** ("Route ändern", owner 2026-11-02, refines
onpath.private#19) – at the sheet's bottom in every step: green ▲ "Navigation fortsetzen", blue 💾 "Route speichern"
(Save's dialog, you stay in the plan), red ✕ "Neu planen" (owner 2026-11-03: the plan is emptied, the recording goes
on; an unsaved plan asks first; Undo brings it back). A tile with nothing to do is greyed (faint white on the green bar). "✕ Neu planen" and
☰ → Save route are hidden during a tour.

**The Plan screen is blue** (owner 2026-11-03, design page §3 version 3 "deutlich" – Plan only; Navigate stays as it is:
the compass, the route and the blue dot say enough there): the plan sheet, the search pill, ☰ and the map buttons in a
very light blue (`PlanTint` `#EEF3F7`), their signs, the sheet's handle and a top edge in the edit blue (`PlanAccent` =
`ActionEdit`), no band at the top (owner 2026-11-03 – removed) and a soft blue edge round the
screen (`PlanEdge`, only drawn – no touches taken; `ui/PlanTopBar.PlanFrame`), a small label "PLANEN" on the search
pill ("ROUTE ÄNDERN" during a tour); the position stays the normal blue dot with its direction also while the route
is changed during a tour (owner 2026-11-26, variant B – the old activity badge covered point ①). Kept: the blue route line, red for stop /
errors. Since 2026-11-12 (owner, variant F + "one rule"): **in Plan every big go button is plan ink blue with white
words** (`OnPathColors.PlanGo` via `ActionButtons.planGo()`, 7.1:1) – "▶ Los geht's", "▲ Weiter geht's" back to
Navigate, "Tour nachfahren" under a shown tour, the route overview's "Los geht's" / "Folgen"; **in Navigate everything
stays green** (`ActionButtons.go()`, the bottom bar, the arrival and end sheets). `PlanColourTest` keeps the plan colours readable.

Add a token when a new meaning is needed (with a comment saying what it is for); `inverseSurface` and Snackbars stay
out (`NoticesTest.noDarkBarAnyMore`).

## Type scale (`OnPathType`)
Five steps, all `sp` (the phone's font size applies): **12 / 14 / 16 / 22 / 30**.

| Size | Style | For |
| --- | --- | --- |
| 12 | `labelSmall` | map furniture: scale bar, ©, profile axes / legend; tags (bold) |
| 14 | `bodySmall`, `bodyMedium`, `labelMedium` | detail lines, subtitles, settings explanations, chips |
| 16 | `bodyLarge`, `titleSmall`, `titleMedium`, `labelLarge` | message titles, dialog text, list titles, buttons |
| 22 | `titleLarge` | plan sheet time, screen titles, Navigate time · distance, "Off route" |
| 30 bold | `headlineMedium` | Navigate turn distance, arrival clock |

Nothing a hiker must read is below 14. No hand-set `fontSize =` in `ui/` (`FontSizeRuleTest`); weight may be set.

**Phone setup one step bigger** (owner 2026-11-08, "kann ruhig eine Nummer größer sein"): the guide's first page and its
steps (`ui/setup/SetupGuideScreen`) take `OnPathSetupType` – text 18 sp (`body`, instead of 16), step title 24 sp
(`title`, instead of 22); their note box reads at 16 instead of 14. Nowhere else (Settings → Phone setup keeps the scale).

## Buttons
- **48 dp minimum** height and touch target everywhere; **56 dp** for the buttons of a Navigate question (re-route,
  activity switch) – on the move, with gloves.
- **Verb labels:** "Take new route", "Load", "Install", "Try again" – not "Yes" / "No" (except where the question names
  the verb: "You're 120 m off the route" → New route).
- **One primary button** per box / sheet: filled `Green` with white text. The others are green text buttons.
- Label style `labelLarge` (16 sp); the primary one bold.
- **Icon row with labels** (the plan sheet's ✕ Close · ⇅ Reverse · ↻ Round trip, owner 2026-10-31): small icons
  (20 dp) with their short label beside each in `labelMedium` (14 sp) – never icon-only; each ≥ 48 dp, spread evenly; a
  word is never cut – with a large phone font the row wraps onto a second line. Greyed (38 %) when it cannot be used.
- **Dot on ☰**: a 12 dp dot with a white ring at the button's upper right – **green** (`Green`) while the plan has
  unsaved changes (Save route is the top item), **amber** (`Warn`, wins) when the browser sync needs a look.

## Dialogs
Only for decisions that can **lose something** (delete, replace an unsaved plan, end a tour, unpair). **The details of a
state are a bottom sheet, not a dialog** (e.g. tap on the sign beside → "Loading in the background": what loads, the
total, "Cancel all" as a red text button, Close; drag down closes it) – white, 28 dp top corners, drag handle. Verb buttons,
a title that asks, no body that repeats the buttons. A tap outside does nothing where it could lose work; Back =
the safe choice. Everything else is a message box or a line (below).

## The message system: exactly three kinds

| Kind | What | Look | Goes away |
| --- | --- | --- | --- |
| **FRAGE** (question / decision) | the user must choose | box, **blue** edge, title (+ one detail), **two verb buttons** (three only for "re-plan via the stop?" and "Load route …? during a tour") | when answered |
| **HINWEIS** (must know) | the user must see it once | box with **one** button: OK or the one way out ("Try again", "Allow location") | when the button is pressed (never by itself) |
| ↳ plain | | **grey** edge | |
| ↳ ⚠ attention (`HINWEIS_WARN`) | something needs care | **amber** edge + amber ⚠ | |
| ↳ ⚠ error (`HINWEIS_ERROR`) | something the user asked for failed | **red** edge + red ⚠; what failed + one way out | |
| **ANZEIGE** (state, nothing to do) | shows how things are | **no box**: a line or card in place | when the state no longer holds |

A map ANZEIGE is a **card** while the map itself is missing and cannot load (the first-map card offline); short
state infos (offline, waiting for GPS / Wi-Fi, an INFO for the map) are the **quiet pill** (`QuietPill`).

### The box: `MessageCard` (style B)
![MessageCard kinds](../../app/src/test/snapshots/images/com.onpath.app.ui_MessageCardScreenshotTest_kinds.png)

(German: `…MessageCardGermanScreenshotTest_kinds.png`, largest font: `…MessageCardLargeFontTest_kinds.png`.)

- White card (`CardWhite`), shadow elevation 6 dp, 16 dp corners, a **4 dp coloured left edge** (kind colour).
- ⚠ icon only for attention / error, in the edge colour. A question may carry a meaning icon (U-turn, activity).
- Title 16 sp bold `Ink`; at most one 14 sp detail (`InkMuted`). A one-sentence-plus text is split at the first ". "
  into title + detail (`Messages.split`).
- One button: beside the text (on its own row at a large font). Two or more: their own row, right-aligned, last =
  primary; they wrap when they do not fit.
- Code: `ui/MessageCard.kt` – `MessageKind` (FRAGE, HINWEIS, HINWEIS_WARN, HINWEIS_ERROR), `Message` (kind, title,
  detail, buttons, icon, tap), `MessageCard(message)`, `Messages.pick(candidates)`, `MessagePlacement`.

```kotlin
val m = errorMessage(Txt.s(Res.string.msg_shared_place_not_found)) { vm.errorCard = null } // split into title + detail
MessageSlot(Messages.pick(listOf(question, m)), MessagePlacement.topDp(MessageScreen.PLAN, 0))
```

### Which kind? (situation → kind → example)

| Situation | Kind | Example |
| --- | --- | --- |
| Mobile data needed for map areas | FRAGE | "Use mobile data? · 3 map areas, 25 MB" – Wi-Fi only / Load now |
| App opened where no detailed map is | FRAGE | "Detailed map for here? · 21 MB" – Not now / Load |
| Areas wait for Wi-Fi, Settings says Wi-Fi only | FRAGE | "3 map areas wait for Wi-Fi" – Not now / Load over mobile data |
| A new app version | FRAGE | "OnPath 0.4.1 is available" – Later / Install |
| Notifications off | – | no card on a tour (Chriss 2026-11-29): asked once in the setup before „Los geht’s“; „Später“ says one sentence there, once |
| Off route, a way back found | FRAGE (56 dp) | "Off route – new route found" – Keep original / Take new route |
| Activity switched during a tour | FRAGE (56 dp) | "New route for MTB" – Keep original / Take new route |
| A planned route tapped during a tour | FRAGE | "Load route “‹name›”? You are on the way." – Cancel / End tour and load / **Continue with this route** (owner 2026-11-03) |
| Paired / unpaired | HINWEIS | "Paired." + what it means – OK |
| No map downloads in this build | HINWEIS | OK |
| The map needs the location | HINWEIS | "Allow location" |
| Map areas could not be loaded | HINWEIS_WARN | "Map couldn't be loaded" – Try again |
| A shared place found only as a namesake elsewhere (no coordinate, not in the shared town) | HINWEIS_WARN | "Place not clear" + "No sure match – search for “Olive Hilden” in OnPath." – Search (opens the search, text typed in); no ring |
| An error without a screen of its own (background, link / share into the app) | HINWEIS_ERROR | "Couldn't find this place." – OK |
| Route state | ANZEIGE | plan sheet lines (red ERROR, amber WARNING, grey INFO), "Saved as …" (a plain line; the name is changed in Save's dialog), "New route · was 13:15" |
| Off route (step 1 of 2, owner 2026-11-07) | ANZEIGE | the amber off-route card with the arrow (Navigate) – for the whole off-route state, also while the question (step 2) is open below it; its small state line only where no box says it (no way, kept); gone when back on the route (`navigation/OffRouteSteps`) |
| Downloads in the background (form B, owner 2026-11-19) | ANZEIGE | the small sign "◔ 34 %" in the tag look (`TagContainer` / `TagInk` pill, a ring and ONE percent over the whole action – every load of it together, never back; no names, no words; ≥ 48 dp tap target), under ☰ / Navigate's status card / in Settings → Offline maps; tap → its details as a bottom sheet (the same bar and number, one line per load: "fertig" · "lädt" · "wird vorbereitet" · "fast fertig", Alle abbrechen · Schließen); the notification says the same number (`ui/progress/BesideSign`, `BackgroundAction`); offline / waiting for GPS → the quiet grey pill |
| The result of an action in My routes / Settings | ANZEIGE | `NoticeLine`: grey INFO / red ERROR line at the top, gone when the screen is left |
| A short recording went to the recycle bin at the end (owner 2026-11-12) | the saved box's sibling | `ShortRecordingDialog` like `SavedTourDialog` (onpath.private#35): "Kurze Aufzeichnung (12 m)" · the bin line · Rückgängig · OK, stays until answered (never a timed snackbar) |
| Work the user started | ANZEIGE | a spinner where it was started (`Busy`) |
| A short INFO for the map, e.g. the app switched Relief off on a slow phone (owner 2026-11-07, `map/ReliefAuto`) | ANZEIGE | `vm.say(…, INFO, MAP)` → `NoticeSurface.MAP_LINE`: the quiet pill ⓘ "Relief off – the map runs smoother" beside the activity button at the GPS note's height (Plan, no search / My routes / Settings over the map); goes by itself after 8 s (`MapNote.MS`) |
| The map for here after the setup (owner 2026-11-08; 2026-11-19 form A) | wait window | while it loads: the wait window (below), "Karte für deine Gegend"; offline: `FirstMapCardView`, a paper card on the map beside the activity button (`OverviewPillPlace`) – "Noch keine Karte · Lädt, sobald du online bist". Only for the map for here, after the setup, while the view has no detailed map; meanwhile the "Overview only" pill, the grey offline pill and the sign beside wait (`ui/FirstMapCard`). Goes by itself when the map is there |

### Common rules
- **One box at a time:** a FRAGE wins over a HINWEIS; the others wait in their state and come next
  (`Messages.pick`, unit-tested).
- **No dark message bar.** A result goes where the user acted: `vm.say(text, NoticeKind, NoticePlace)` →
  `NoticeRouting`: a grey / red line at the top of My routes or the open Settings page (gone when that screen is left);
  an ERROR without such a place → the HINWEIS_ERROR box (`vm.errorCard`); an INFO for the map while the Plan map shows → the quiet pill on the map (`MAP_LINE`, 8 s); an INFO without a place → problem log only
  (`NoticesTest`). A result visible anyway is not said (no "Track saved to My routes").
- **No double question:** while the app is on screen, the off-route / re-route question is not posted as a heads-up
  notification – it goes on the quiet navigation channel (lock screen keeps it); heads-up only when the app is not on
  screen (`TourChannels.forQuestion`, `AppVisibility`).
- Progress: a pressed button keeps its spinner; on the Plan map the three faces of `WaitForm` (F-PLAN-32): nothing, the loop, the box.
- **One progress design, two forms** (owner 2026-11-19: „A, aber nie mehr als 3 Häkchen; B: einfach nur Prozent, muss
  aber passen für die gesamte Aktion“). **In doubt A.** The same three texts everywhere: „wird vorbereitet“, „lädt 34 %“,
  „fast fertig“.
  - **A – "ich muss warten"** (`ui/progress/WaitWindow`): one window over the map, always the same frame – sign + title,
    ONE bar 0–100 over all steps with its number beside it, at most 3 step rows with ticks (✓ done, ● now, ○ later; a
    route's legs move along as a window of 3: the last done, the running one, the next; „prüfen“ last), "noch etwa N
    Sekunden / Minuten" once it can be estimated, Abbrechen. Missing routing data is part of the loading step („lädt
    Karte + Routendaten“, „lädt“ at a large font), never a 4th row. For: the first map of the area, the map of a new
    place while nothing is there, routing data, a route that takes a while (`MapLoad`, `progress/RouteWait`).
  - **B – "ich kann weitermachen"**: the sign beside (above, "Downloads in the background"). A turns into B by itself
    when waiting is no longer needed.
- **A percent never goes back and never stands** (owner 2026-11-18: „bleibt dann bei 98 % stehen – da denkt jeder, es
  hängt sich auf“): each step owns its share of the bar, learned on the phone (`StepShares`, start 30 / 50 / 20,
  `data/ProgressMemory`), and measures itself – the server's time left, the bytes, the pieces joined in
  (`MapCells.joining`), the routing file's bytes written; between two measurements the bar creeps on by time inside the
  step, and a step far over its share borrows slowly from the rest – never 100 before the end (`OneBar`,
  `core/…/domain/WaitProgress.kt`; `PercentStallTest`).

## Tags
A tag is the **state of an item** in one short word, in a light blue pill after the item's name: "New" / "Neu" (came
from the browser, not opened yet) and "Changed" / "Geändert" (changed in the browser since it was last opened) in
My routes (owner 2026-10-31).

![Route tags](../../app/src/test/snapshots/images/com.onpath.app.ui_ScreenshotTest_toursFromBrowser.png)

(German: `…GermanScreenshotTest_toursFromBrowser.png`, largest font: `…RouteTagLargeFontTest_toursFromBrowser.png`,
`…RouteTagLargeFontGermanTest_toursFromBrowser.png`.)

- **Look:** `TagContainer` pill (fully rounded), `TagInk` text, 12 sp bold (`labelSmall`), 8 dp side padding – one
  colour family for every tag (the info blue family; never amber / red / green: a tag is not a warning, not a failure
  and not a button). Code: `ui/RouteTag.kt` – `Tag(text)`, `TitleWithTag`, `RouteTitle(name, RouteTag)`.
- **My routes since 2026-12-06 (Fassung E, owner):** „Neu“ / „Geändert“ stand at the end of the activity line with the
  laptop sign (`Icons.Outlined.Computer`, 16 dp, `TagInk`, bold word, no pill – `SyncTagWord`), e.g. „Wandern · T3 · 💻 Geändert“;
  a browser tour's maps show as a corner sign at the bottom right of the 60 dp tile on a white circle (✓ `Good` 18 dp,
  ⟳ `Warn` 18 dp, ⚠ `Error` 22 dp) and, while missing, a tappable red line „⚠ Karten fehlen“ (48 dp) that opens the box
  „Karten für „Name“ fehlen“ · Abbrechen · Karten laden (`ui/routes/TourMapsUi.kt`, `TourMapsRow*Test`).
- **Place:** on the title row, 8 dp after the name. The name ellipsizes before the tag is cut; when the name would keep
  less than 55 % of the row (largest font) the tag goes under the name (`TagRow.sameRow`, unit-tested). Never cut.
- **One word**, at most one tag per item; no tap of its own (the row's tap opens the item).
- **Goes when the state no longer holds** (here: the route was opened – `SyncMarks`), never by a timer.
- **Use a tag** for a lasting state of one item in a list that the user should spot while scanning (new, changed).
  **Not** for: something to do (→ a FRAGE box or a button), something wrong (→ an amber / red line), a count or a
  number (→ the detail line), a kind of item (→ the icon in the circle), or the result of an action (→ `vm.say`).
  No bold titles or extra grey lines to mark a state – that is what the tag is for.

## Daumen-Karte (owner 2026-11-26)
Plan and Navigate put everything one presses into ONE floating card at the bottom (`OnPathShapes.Thumb`, 22 dp corners,
12 dp from the edges, `ThumbCard`), the map above stays free. Plan, empty: the search field "Wohin soll’s gehen?" + ☰ in
one row, under it the activity ("Wandern · T2") and "Meine Touren" as chips; with a plan the same row holds the activity,
time · km · ↑ + 🔍 + ☰ and the card is the plan sheet with its steps (profile, points). ☰ opens upward over the thumb. The
PLANEN tab sits in the card's handle strip. The download chip and "Nur Übersichtskarte" sit top left. Navigate: the
status card on top; Anhalten · Planen in the same floating card – no mode tab, no recording sign. Every colour of it is a
named token in `OnPathColors` (`ThumbCard`, `ThumbField`, `NavAccent`, `NavQuestionEdge`, `NavPause*`) so the owner can
turn the tones later. Picture page: https://claude.ai/artifact/7KYwpPhWZqMbJhfc5ctpsk

## Positions per screen
Boxes (FRAGE, HINWEIS) always sit **12 dp under the top element** (`MessagePlacement`, one rule, unit-tested),
12 dp from the sides:

| Screen | Top element | Box top (below the status bar) |
| --- | --- | --- |
| Plan | the status bar – no top band since the Daumen-Karte (owner 2026-11-26; `TOP_BAR_BOTTOM` 0 dp) | 12 dp; the plan card is drawn over it, so it never covers the primary button |
| Navigate | turn card / status card column (measured) | column height + 12 dp – the re-route and activity-switch questions too (moved from the bottom) |
| My routes | title row + Planned / Done tabs (112 dp) | 124 dp, over the list |
| Settings | title row (64 dp) | 76 dp, over the page |

While a box shows in Plan, the download chip and the quiet pill (both ANZEIGE) wait. Hints below the search bar
(shared place lookup) go below the box. "Nur Übersichtskarte · Detailkarte laden" (owner 2026-11-06) is a paper pill on
the activity button's row, right of it (`OverviewPillPlace`) – it covers nothing; the whole pill opens the load question
for the map centre.

## My routes: map pictures and swiping
- **Row pictures** (owner 2026-11-13, L1): `files/thumbs/<uuid>.webp` + `.key` (`map/RouteThumbs`, `ThumbMaker`), made in
  the background after a save, a tour's end, a sync, My routes opening; never while navigating or recording.
- **Overview pictures** (owner 2026-11-15: swiping „macht nur Sinn, wenn die Tourgrafiken als Grafik auf dem Handy
  gespeichert werden“): `files/overviews/<uuid>.webp` + `.key` (`map/OverviewPictures`, `OverviewMaker`). The key is the
  line, the followed plan under it, the picture's size and the map theme (`OverviewRules.key`) – any change makes it anew.
  Made when an overview opens (stored for the next time) and in the background for the newest 20 tours + every favourite
  (`OverviewRules.wanted`), at the size of the last opening; at most 40 kept, the oldest used out, a wanted one never
  (`OverviewRules.evict`); not in any backup. One snapshot at a time for all of them (`RouteSnapshot.make`).
- **Swiping**: the large overview is a pager over exactly the list My routes shows (Zuletzt's tour, then the list with
  its filter and order, each tour once – `ui/routes/OverviewPages`), from the tapped tour; a paper pill „3 von 27“ top
  right over the picture; the foot acts on the shown tour; the neighbours are composed too (at most three pictures).
- **A done tour's look back** (owner 2026-11-15, round 3 of the tour analysis, F-NAV-07 – the sketch
  https://claude.ai/artifact/4QQF66CN7f8L2pJ15xY5fm, the app's colours, no new one): `ui/DoneTourOverview` over
  `time/TourReview` (pure, from the stored points + TourTimes; a value the data does not give is left out). Title + share
  (GPX of the recorded way; the followed plan as `PlanGpx` when there is one), three big values (Strecke, Aufstieg,
  Gesamtzeit), the picture with the done-green profile in one card, In Bewegung | Pausen (n), the plan line, the
  highlights (Längste Pause, Höchster Punkt, Schnellster km – where as „km 6,1“: no offline place lookup by position
  exists), „Mehr ›“ (owner 2026-11-19, `ui/RouteMore` – only what the overview does not show, as calm graphics without a
  chart library: the time bar start–end clock with the pauses as light gaps, Abstieg, Bergauf / Bergab m/h as two bars on
  one scale, Geplant (plan blue) / Gebraucht (done green) on one scale with „30 min schneller · ohne Pausen“, a small line
  activity · place by length; each graphic read by TalkBack with its numbers; empty parts hidden, no row when nothing is
  left – a planned route's overview has the same row with Abstieg + activity). One screen at a
  normal font (the picture takes what is left, ≥ 220 dp); at a large font the values stand one per row and the page
  scrolls. A done tour's picture has its own stored size (`OverviewPictures.size(done = true)`).

## Search: kept places (Zuhause, Favoriten)
- Owner 2026-11-15 („Orte merken ist total nützlich“, F-PLAN-14; sketches https://claude.ai/artifact/B4a5St5QFxAi7dKfG6SLXN
  picture 2 and the compact https://claude.ai/artifact/LqFT7h7KhEmKRdGJUVtrG9). Rules in `search/SavedPlaces` (pure).
- **Empty search**: „⌂ Zuhause“ one row (name „Zuhause“, the place grey beside it, the plan blue house), a line; „★
  FAVORITEN“ (12 sp upper case like My routes' ZULETZT, the gold star of My routes' favourites), five rows, then „Alle
  Favoriten ›“; „ZULETZT GESUCHT“ + Löschen. Rows one line, 48 dp: name 16 medium, grey kind · height · distance 14 –
  the grey part is cut first. A place shown above is not repeated under Zuletzt. No hint while no Zuhause is set (the
  row is absent). A tap = a search pick (the place's menu opens on the map).
- **Held place's menu** (`PoiMenu`, `PinMenuItems` FAVOURITE / HOME): after the route rows and a thin line, „☆ Merken“
  (set: gold „★ Gemerkt“, a tap removes it) and „⌂ Als Zuhause festlegen“ (on the home place „⌂ Zuhause entfernen“);
  the menu stays open and shows the new state. No „Nach Hause“ button during a tour (owner).
- **Storage**: `SearchStore.saved()` in its own prefs `onpath-places` (Android's backup includes it); the backup folder
  gets `OnPath Orte.gpx` (`backup/PlacesBackup`: waypoints for other apps + the record `<onpath:places>`), written on each
  change, retried at the next start; a restore joins it with the phone's places (the phone's home wins). Synced with
  the paired browser planner (`docs/design/web-sync.md` §5.4, item kind 5); every writer goes through
  `SearchStore.update` (the menu, a restore, the sync's import).

## Rules for new UI
- A question or must-know message → `Message` + `MessageCard` through the screen's host (Plan:
  `PlanMessageHost` in `MapScreen.kt`; Navigate: `NavigateOverlay`; My routes / Settings: `ScreenMessageHost`) – never
  a new strip, chip or card look. Add the candidate in the host's list; `Messages.pick` does the rest.
- A result → `vm.say(…)`; a state → a line where it belongs (plan sheet, screen top), no box.
- Buttons: Material `Button` / `TextButton` in `Green`, ≥ 48 dp. Sheets / cards: white, 16 dp corners.
- Texts: every user text EN + DE in `strings/…/composeResources/values[-de]/strings_<area>.xml`, used via
  `str(Res.string.x)` in Compose / `Txt.s(…)` elsewhere (`docs/i18n.md`). Short: a title ≤ 6 words where possible,
  one detail line. Diagnostics, Developer tools and the problem log stay English.
- Check the look with Paparazzi (EN, DE, largest font 2.0): nothing cut, buttons fit.
