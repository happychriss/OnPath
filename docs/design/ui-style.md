# OnPath UI style

## Idea
OnPath is used outside: in rain, with gloves, one hand, in sunlight, under stress. So the screens are light and calm,
use few colours that each mean one thing, big targets, and words that say what a button does. The user never has to
read a dark bar, chase a message that went away, or guess whether a button starts, edits or ends something.

Everything the app says to the user is one of three kinds: a **FRAGE** (the user must decide), a **HINWEIS** (the user
must see it once) or an **ANZEIGE** (a state, nothing to do). The kind decides the look, the place and when it goes, so
the same kind of message always looks and behaves the same in every screen.

This page is the rule set for new UI. A rule changes here first (owner decision), then in the code.

**Standards:** OnPath follows today's usability and accessibility standards – Material 3 (app), Apple HIG (planner and
later iPhone), WCAG (current version, level AA) and the Nielsen Norman Group heuristics (waiting, feedback, error texts,
empty states). Standards change, so they are not copied here: at every UI check, look the current version up and name
the source. A number in this guide is OnPath's own decision; where a standard has moved past it, that is a finding for
the owner. Own controls only where they protect the tour or the plan (`VISION.md`).

## Requirements
**Look**
1. Light and calm: paper-coloured cards, pills and buttons float over the map on one soft shadow, the page behind lists is a light
   sage, text is a dark green-grey. No dark bars or dark boxes – only the Navigate slide switch and the rest view while
   cycling are dark.
2. Colours come only from the app's named colour set; a new meaning gets a new named colour, never a colour written in
   a screen.
3. Nothing disappears by itself: a box stays until it is answered, a state shows while it holds, nothing flashes. Only
   a short info line without a button may go after a few seconds.
4. Targets are big for gloves and one hand: every button and touch target at least the Material minimum, the buttons
   of a question in Navigate one step bigger.

**Colours have one meaning each**
5. Green = act / go (primary buttons, switches, sliders, ticks and every control without a meaning of its own);
   amber = attention; red = something failed, delete, or stop; blue = edit the plan.
6. Actions by kind, so the hand finds them by colour: green = navigation (start, continue, pause, resume), blue = edit
   the route, red = end the process you are in.
7. In Plan every big go button is plan blue; in Navigate every sign and go button is green – there a question's
   icon is green too, and Planen stays blue.
8. Ending a tour is never green and never a red band: it is a white button with a neutral edge next to the green
   continue button; the stopped state is said in the status card.
9. Map colours (route blue, track, recording orange, own position) never appear in messages.
10. A held button is pale, a tapped button is strong: a locked tour button is pale and fills in its strong colour while
    held; unlocked it is strong.
11. A place found but not taken is a route-blue pin with its name as a button under it that opens the place's menu;
    a numbered circle is a point in the route, the blue dot is the user. A search pick or a shared place opens its menu
    by itself: the pin flies there alone, the menu grows out of it (at once with animations off) and the name shows when
    the menu is closed or could not open; the pin goes when the place is added, with a new search, a new plan or
    „Abbrechen“ (or Back) in its menu; the map stays there, during a tour it goes back to the user.

**Text**
12. A small fixed type scale in `sp`, so the phone's font size applies; nothing a hiker must read is below the second
    step; screens never set their own font size.
13. The phone setup guide is one type step bigger than the rest of the app.
14. Every user text exists in English and German; a title is short (about six words), with at most one detail line.
    Diagnostics, developer tools and the problem log stay English.
15. Every screen is checked in English, German and the largest font: nothing is cut, buttons fit.

**Buttons**
16. Buttons say the verb ("Take new route", "Load", "Try again"), not "Yes" / "No".
17. One primary (filled) button per box or sheet; the way out beside it is a grey button, smaller
    actions elsewhere are text buttons.
18. An icon row always shows a short label beside each icon, never icons only; a label is never cut – the row wraps at
    a large font. A button that cannot be used is greyed.
19. A dot on ☰: green while the plan has unsaved changes, amber (wins) when the browser sync needs a look.

**Dialogs and sheets**
20. A dialog only for a decision that can lose something (delete, replace an unsaved plan, end a tour, unpair): a
    title that asks, verb buttons, Back and a tap outside take the safe choice.
    Where it stands (Chriss 2026-12-26, as Apple and Google do it): on a phone a choice, a question or a field to type into
    is the floating card (rule 31) from below, a field above the keyboard, a light veil behind it; only what cannot be
    brought back stands in the middle, with a red button. On a computer everything stands in the middle of the browser window.
    In the middle on a phone, only: delete a tour for good, clear all maps, unpair; in the app also „Unterwegs / Am Ende bist
    du gefahren“ (Chriss 2026-12-27: „ist ja schon was besonders“); in the planner also My tours and the two windows with a QR code, Share and pairing (Chriss 2026-12-27: „wie vorher“). The building blocks: app
    `FloatDialog` / `FloatSheet` (`ui/common/FloatDialog.kt`), planner `floatDialog` (class `mid` = the middle). One row of
    buttons everywhere, the message box too: the way out grey on the left, the main one coloured on the right, 43 : 57; one alone
    takes the full width, words that do not fit stand under each other with the main one on top; three only for a real three-way question.
21. The details of a state are a bottom sheet (drag down closes it), not a dialog.

**The three message kinds**
22. FRAGE: a title, at most one detail and two verb buttons (three only where a third way really exists); it goes when
    answered. In Plan it is the floating card in the plan card's place, which is only covered (app `PlanQuestion`; Chriss
    2026-12-27); in Navigate a box at the top. No box has a coloured edge any more (Chriss 2026-12-27).
23. HINWEIS: a box with one button – OK or the one way out; an amber ⚠ for attention, a red
    ⚠ when something the user asked for failed (what failed + one way out); it goes only when the button is
    pressed.
24. ANZEIGE: no box – a line or card in place (plan sheet lines, a spinner where work was started, the quiet pill on
    the map for short states like offline or waiting for GPS); it goes when the state no longer holds.
25. A map ANZEIGE is a card only while the map itself is missing and cannot load.
26. One box at a time: a FRAGE wins over a HINWEIS; the others wait and come next.
27. Boxes (not floating cards, rule 31) sit a fixed small gap under the top element of the screen and never cover the primary button; while a box or
    a question shows in Plan, the download sign and the quiet pill wait.
28. A result is said where the user acted: a grey or red line at the top of My routes or the open Settings page (gone
    when the screen is left); an error with no such place becomes a red HINWEIS; a map info becomes the quiet pill. A
    result the user sees anyway is not said.
29. While the app is on screen, a tour question is not also posted as a heads-up notification; heads-up only when the
    app is not on screen.
30. Off route is shown as a card with an arrow for the whole off-route state; the question for a new route comes below
    it and says only what is new („Rückweg wird gesucht…“, „Neue Route gefunden“), never the card's words again (Chriss 2026-12-27).

**Waiting and progress**
31. One progress design in two forms, in doubt the first: **A – must wait**: one sheet from the bottom, the same frame
    always, the floating card (`FloatCard`, planner `floatcard.ts`; the box before the start is one too) – a title that
    says what loads (a sign only when offline or failed) with the time beside it (under a long title: at the end of the status line), one bar over the whole action, one
    status line (MB or the step that runs), Cancel. While the server builds a map the time still says something („Etwa
    12 Min.“, „Ein paar Minuten“, „Dauert noch etwas“). It covers the plan's card completely, comes from its height in
    250 ms and goes the same way back; on a computer the planner's stands in the middle of the whole browser window. **B – can go on**, in two places (the one description of the loading
    signs; other files point here): a map whose window the user left with „OK“ has one sign
    top right in Plan under the scale, at the place of the route's offline state – green and turning while it loads, green
    with ✓ for 10 s when it is done, then grey; orange only when nothing runs; a tap opens the same window again
    (F-PLAN-33). It says what loads and how much: „Route lädt · 8 von 23 MB“ (map or ways at the route itself), „Umgebung
    lädt · 4 von 12 MB“ (only its margin), „Karte lädt · 4 MB“. Loads nobody waits for – the map ahead on a tour, newer
    versions – have no sign over the Plan map: Settings → Offline maps shows them,
    once they run longer than 10 s, as one small sign over the whole action; a tap opens its details as a bottom sheet
    with one line per load and „Alle abbrechen“, and the notification says the same.
    A wait's „OK“ is the green button on the right (43 : 57; a longer main label may take what „Abbrechen“ does not need), „Abbrechen“ grey on the left – every new map has both (Chriss 2026-12-27); no text says „im Hintergrund“; why it takes longer folds
    out. Where a second tap could hit a button by mistake (the box before the start), they take none in the first half second.
32. The same three words everywhere: preparing, loading N %, almost done.
33. A bar never goes back and is full only at the end. Maps: one bar over building, loading and joining, each step its share
    by the known times (the server's estimate, the bytes at the measured rate, this phone's join speed); inside a step that
    reports nothing it goes on by that time and stops before the step's end (Chriss 2026-12-27). The line under it says the
    megabytes, not the bar. A round-trip search: the calm running bar, no percent. Maps and a route in one window: a piece each.
    A route's bar shows only what the router measured and is full only with the route; nothing measured (also „prüfen“): the
    calm running bar, with animations off a stripe in the middle – never something that looks like „done“ (Chriss 2026-12-26).
34. The notification shows the same number as the sign in the app.

**Tags**
35. A tag says the lasting state of one item in a list in one word (new, changed), in a light blue pill after the name;
    at most one per item, no tap of its own, never cut (it goes under the name when the name would get too short).
36. A tag goes when the state no longer holds, never by a timer. Not a tag: something to do, something wrong, a count,
    a kind of item, or the result of an action.
37. In My routes a browser tour's new / changed state stands at the end of the activity line with a laptop sign; its
    maps show as a small sign on the picture, and missing maps as a red line that opens the question to load them.

**The thumb card**
38. Plan and Navigate put everything one presses into one floating card at the bottom; the map above stays free. Plan
    empty: search field + ☰, then activity and My routes. With a plan: the plan sheet. Navigate: the status card on top,
    Anhalten · Planen in the card. A tap on the status card opens and closes the elevation profile; its activity
    icon opens the activity change (F-NAV-15).
39. Where the view has no detailed map, a small floating box stands top centre: "Load map here?", the amount quieter beside
    it ("under 60 MB", the exact size once known, nothing while unknown), under it "Not now" (outline) and "Load" (green),
    equally wide. "Load" loads the map for the map centre – where that is there already, the nearest area in view
    without one. "Not now" puts it away for this area until the app starts again; a tap on the map there, or a point, still
    offers the map. It shows only while the user has something to do: never while an
    area in view loads, a route is calculated or the app asks the server for the map here (`OverviewHintRule.coming`).

**My routes pictures**
40. Every route in My routes has a map picture, made in the background, never while navigating or recording.
41. The large overview can be swiped through exactly the list My routes shows, from the tapped route, with "3 of 27";
    its pictures are stored on the phone so swiping is instant, and are made anew when the route or map theme changes.
42. A done tour's overview shows distance, climb, total time, the picture with its profile, moving time and pauses,
    and a few highlights; "More" shows only what the overview does not, as calm graphics read out by TalkBack. Values
    the data does not give are left out.

**Kept places**
43. The empty search shows Home, up to five favourites with "All favourites", then the recent searches; a place shown
    above is not repeated below.
44. A place's menu can mark it as a favourite or as Home and shows the new state at once.
45. Kept places survive a reinstall (backup) and are synced with the paired browser planner (see `web-sync.md`).
