# One answer for "the route is not ready" (captain 2026-12-04, owner: "look at the whole thing – not too many rules")

From the owner's 0.18.19 test on the Samsung S10 with a multi-day trip from the browser (München–Hilden). Five findings
looked like five bugs; they are one gap seen from five sides: **the app and the planner have no single, honest state for
"this stretch has no route (yet)", and one router serves the user and the background without an order.**

## What happened (read from the S10's log and the code, nothing guessed unless marked)

| Seen | Cause | Where |
| --- | --- | --- |
| "Die Tage dieser Tour lassen sich nicht berechnen" | the trip came without routing data, its stored line = its 6 stops; day ends fell on stops, a day had no length; four silent null exits | `SyncedRoutingSlice.kt:119–124`, `PlanDays.evenCuts`, `MultiDaySlice.prepareDay` |
| Planner: days 1–3 with ↑0 m, nights on a straight line, 824 km | "kein Weg gefunden" puts in a straight line without height and the day table counts it like a way | `Planner.kt:231–232, 507`, `WebDays.kt:112–117`, `terrainview.ts:73, 234` |
| Route took 63.6 s; "② nicht erreichbar" after ~35 s, three times | one router lock for everything; the background re-routing of the whole synced trip held it; the reach probe tried 7 profiles, each waited 5 s and ended BUSY | `BRouterEngine.kt:117–120, 504`, `PlanReach.kt:30, 68–75`, `SyncedRoutingSlice.kt:97–113`, `AppViewModel.kt:480` |
| Windows change hectically, two signs at once | map box, route box and chip each decide for themselves; a new run hides the route box for 5 s; the map box closes at "downloaded" and reopens | `MapScreen.kt:545–552`, `RouteWait.kt:44`, `RouteRun.kt:223`, `MapLoad.kt:81`, `MapDataFlow.kt:188, 309–313` |
| Planner: dotted leg, "Gespeichert", nothing asks | cancel / crash show "Berechnen" only in the sheet; "no way" has no button; saved compares stops only | `main.ts:2307–2357` |

Why the planner said "kein Weg" (HP, 22:46 UTC, replayed with the trip's points read from the S10): the failed leg "Punkt 1 → 2"
is ~20 km (not the 280 km leg, a counting mistake of the captain); on HP's machine everything routes (424 km in 13 s, the
280 km leg alone in 15 s). So the cause sat in the owner's browser (a routing data part, a memory limit, an older state –
not proven), and the planner named it wrongly: `Planner.legError` (`Planner.kt:535–545`) knows only timedOut / TOO_COMPLEX /
NO_DATA; everything else, also UNEXPECTED (`BRouterEngine.kt:147–149`, e.g. a broken file), becomes "kein Weg gefunden"
(`:542`), is set to noRoute (`:232`) and never asked again (`:607`). Shared code, so the app has it too. Fix in
`fix/planner-kept-straight`: "no way" + lock only for `RoutingException.isNoRoute`; the rest is "not worked out" and is
tried again. One real no-way remains on both sides: point 47.9399/11.4967 is not reached by bike.

## Three rules, for the app and the planner alike

1. **The user goes first at the router.** One router, two kinds of work. What the user is waiting for (the open plan,
   re-routing during a tour) takes the router at once; background work (routing trips that came from the browser, the
   reach probe) runs only while nobody waits, gives way when the user asks and starts again afterwards. Background work
   never waits on the lock and never reports its own waiting as a result.
2. **A stretch is routed, being worked out, or has no way – and only a routed stretch has numbers.** A stretch without a
   route is drawn dotted and counts in no distance, ascent, time, day or night. "Being worked out" ends by itself (when
   the data or the router is there) – no button; only a run that failed twice offers "Erneut versuchen". "Kein Weg" /
   "nicht erreichbar" is said only when the router ran and said so, never from BUSY or missing data. A trip's day ends
   that came from the browser are facts and stay; day ends are never invented on a straight line.
3. **One waiting sign.** One place decides what is shown while the user waits for a plan or a day: one box with its steps
   (maps → route), open until all of it is done; the chip is silent meanwhile. (The existing wait rule – nothing under
   0.4 s, pill up to 5 s, then the box, never two signs – with one owner instead of three.)

## A multi-day trip on the phone: only the day (owner 2026-12-04 22:32 / 22:34)

"warum hat das handy überhaupt die ganze route berechnet, das waren doch tagesrouten" – "der browser sollte die
tageskilometer mitschicken … dann ist das handy nur noch für einen tag zuständig". Decided:

- The phone never routes a whole multi-day trip (today `SyncedRoutingSlice.routeSyncedPlans` routes every planned route
  from the browser in full, 877 km for this trip – that held the router).
- The browser sends, per day, what it knows: distance, ascent, time and where the day ends (the ends travel already as
  open ends; the numbers are new in the sync item – no line, as before). The phone's day sheet shows these numbers.
- The phone routes only the day the user opens.
- To check before building (HP + donald): the item format and its version (old app with new item, new app with old
  item: days without numbers, rule 2), who owns the numbers when the trip is edited on the phone (a day changed on the
  phone is the day's plan, the trip changes only by Save), parity line.

Format (HP's proposal, captain agreed 22:40 UTC): tag 10 "day numbers" in the plan code (per day: known flag, km, ↑, ↓,
seconds; ~10 bytes a day), written with tag 9; version stays 1, old readers skip it (`PlanCode.kt:440`); a day with a
straight leg = unknown. The numbers are derived data, not content: `sameContent` (`SyncItem.kt:88–90`) does not compare
them, they lapse with any change of points / days / activity, the phone passes them on unchanged and never writes numbers
for a day it did not route. First both sides read tag 10, then the planner writes it. Branch `feat/day-numbers`.

### Open before the phone part is built: two lean ways (captain, to the owner on 05.12.)

donald's read of "only the day" showed what the phone takes from the whole trip's line today: offline maps of all days
(MD-11) and the map clean-up (`MapDataFlow.kt:661–668` could delete needed areas without the line), preview, sort columns,
GPX. Rebuilding that from the browser needs keys per day, an owner mark, map areas per day – too many rules.

- **Way X:** the phone never routes the whole trip; the browser also sends what the line gave (at least the map areas per
  day or a simplified line).
- **Way Y:** the phone still routes the whole trip, but under rule 1 only: in the background, giving way at once, the
  opened day first. Line, preview, corridor and clean-up stay as they are; the day sheet has its numbers at once from tag 10.

Measured on the S10 (donald, log read): the 877 km took about 8 minutes in two runs, one ~280 km leg alone 4 minutes;
routing data for the whole trip ≈170 MB (three files), for a day roughly 1–2 parts of 7–32 MB; finished legs survive a
cancel (LegCache, `Planner.kt:51–52, 152–167`), only the running leg is lost; the background run never cancels today
(`SyncedRoutingSlice.kt:110–113`). Tag 10 is useful in both ways.

### Night decision (captain 04.12. 22:50 UTC, on the owner's word 22:43: "gründlich, alle varianten durchdenken, welche möglichkeiten habe ich im browser, was kommt beim handy an, auch die änderung bauen, mit browser info fürs handy")

One sentence: **what the browser already knows it sends along; the phone works out only what it needs itself – the opened
day; where the information is missing the phone does what it does today, in the background (rule 1).**

What a multi-day trip needs on the phone, and where it comes from:

| Need | Today | From now on |
| --- | --- | --- |
| where each day ends | open ends (plan code tag 9) | unchanged |
| km / ↑ / ↓ / time per day | whole-trip routing on the phone | **day numbers**, plan code tag 10 (travels in sync, link, QR) |
| which maps and routing parts all days need (offline, MD-11), map clean-up, preview | the whole trip's routed line | **overview line**: the browser's routed line thinned out, in the sync item only (too big for a link / QR) |
| the day's exact route, turn by turn | cut out of the whole line | the phone routes the opened day (as it already does when a day is opened as the plan) |

Why this and not way X bare or way Y: bare X loses offline maps for the later days (robust and offline come first); Y keeps
8 minutes of routing and 170 MB of routing data for something the browser has already worked out. The overview line gives
the corridor, the clean-up guard and the preview with one thing and needs no key per day and no owner mark.

Rules for the two new pieces (the same for both): derived data, not content (`sameContent` ignores them); they belong to
the points – any change of points, days, activity or level drops them; the phone passes them on unchanged and never
writes them. A day with a stretch that has no route has no numbers, and the overview line has a gap there (rule 2).

Fallback, one path only: a trip without day numbers or overview line (old planner, link, QR, numbers dropped after an edit
on the phone) is routed by the phone as today – in the background, giving way (rule 1), the opened day first. No third way.

Read before write: the app and the planner first learn to read tag 10 and the overview line, then the planner writes them.

Choices taken for the night on branches (the owner sees pictures on 05.12., his cards stay open): no-way legs = option 1
(hint instead of the day table, dotted line, re-run by itself); wait box = A (one box with steps); wordings are proposals.

## Order of work

1. Rule 1 (donald): the smallest change with the biggest effect – background routing and the reach probe give way.
   Test first: a user route asked while a background route runs starts within 1 s; the probe on a busy router does not
   wait and runs once later; "not reachable" never from BUSY.
2. Rule 2: `fix/day-write-back` (donald, days from the browser's ends, no numbers from the stand-in line) and
   `fix/planner-kept-straight` (HP, same state same answer). Wording: the owner's choice in HP's thread.
3. Rule 3 (donald, hot files, claim first): the picture goes to the owner before anything is built.

Out of scope: the map append, new texts beyond the ones the owner chooses, any change to recording or FixRules.
