# What I can do in the browser – and what arrives on the phone (for Chriss, 05.12.)

Written by HP (planner role) on the night of 04./05.12. from the code on `feat/day-numbers` (b5cfa0d62, phone reader
`feat/day-numbers-phone` 620b7ae02) and `fix/planner-kept-straight` (e0198c70a) – branches, not on main, not deployed. The frame: `2026-12-04-route-not-ready.md`
(night decision). Words in quotes are proposals unless they are on main today. **Built and tested tonight:** the format
(both new pieces, read and pass-on in shared code) and the browser writing them. The phone's side of
„What the phone shows“ is donald's (`feat/day-numbers-phone`); the captain's night branch `night/route-not-ready` puts it together.

**In one sentence:** the browser sends along what it has worked out – the points, the day ends, **the numbers of each day**
and **a thinned copy of its route** – and the phone works out only the day you open; where something is missing the phone
works it out itself, in the background, as today.

## What travels, and where

| Piece | What it is | Link / QR | Sync (Abgleich) | Who writes it |
| --- | --- | --- | --- | --- |
| Points, activity, T level, pins, names, title | the plan | yes | yes | browser and phone |
| Days, limits, nights, hotels, description | the trip | yes | yes | browser and phone |
| Open day ends (tag 9) | where each grey day ends | yes | yes | browser only; the phone passes them on |
| **Day numbers (tag 10, new)** | km, ↑, ↓, time of each day | yes | yes | browser only; the phone passes them on |
| **Overview line (field 12, new)** | the browser's route, thinned to within 30 m (877 km ≈ 8 kB) | no (too big) | yes | browser only; the phone passes it on |
| The exact route, turn by turn | the line you follow | no | no | the phone works out the opened day |

Both new pieces are **derived**: they never make a new version or a conflict copy by themselves, and they belong to
exactly the points, days, nights, ends, activity, level and marked-trails setting they were worked out for. Change any
of these – in the browser or on the phone – and they are dropped (the browser writes new ones at its next Save; the
phone then shows the day without numbers until it has worked it out). A rename keeps them.

## Every situation

| Situation in the browser | What the browser shows | What the phone gets | What the phone shows |
| --- | --- | --- | --- |
| **Routed** – every stretch has a way | the day table, totals, the line | points, days, ends, **numbers per day**, **overview line** | the days with the browser's numbers at once; maps for all days from the overview line; it works out the day you open |
| **Being worked out** – you save while the planner still routes | the wait box; no numbers yet | points, days (ends only if the line was ready) – no numbers, no line | as today: the phone works the trip out itself, in the background (rule 1: what you are waiting for goes first) |
| **No way found** for a stretch (the router ran and found nothing, e.g. a point on the Ortler summit by bike) | dotted straight line; instead of the day table: „⚠ Tag 1 lässt sich nicht berechnen. Von Punkt 1 zu Punkt 2 gibt es keinen Weg mit dem Fahrrad. Setze Punkt 1 an einen Weg oder füge dazwischen einen Punkt ein.“ (proposal, option 1); no totals | points, days; **numbers only for the days without that stretch**; the line with **a gap** there | those days with numbers, the day with the gap without; opening it: the phone tries itself and says what its router says |
| **Not worked out** – stopped by you, the browser crashed, too little memory, a damaged routing file | dotted line for the missing stretch; the planner tries again by itself once it is free (not after your own „Abbrechen“); after a second failure „Erneut versuchen“; never „kein Weg“ (fix on `fix/planner-kept-straight`) | like „no way“ for that stretch: no numbers there, a gap in the line | as above |
| **Changed on the phone** – a point moved, a night set, another activity | – | – | the phone drops the browser's numbers and line for the trip (they no longer fit), shows the days without numbers until it has worked the opened day out; on its next save the trip goes back without them; the browser works everything out again when it opens it |
| **Renamed on the phone** | – | – | numbers and line stay; they go back to the browser unchanged |
| **Old planner or old link** (before this change) | – | points, days, ends – no numbers, no line | as today (the one fallback: the phone works it out in the background) |
| **Old app** (before this change) gets a new trip | – | it skips what it does not know | as today |

## The wording to choose (option 1 – proposals, DE / EN; pictures from the planner on the branch)

The hint stands in place of the day table while a stretch has no route; the dotted line stays on the map; no totals.
One sign: the line under the sheet („⚠ Punkt 1 → 2: …“) is not shown beside it. The phone shows the same (donald).

| Situation | Title | Line | Button |
| --- | --- | --- | --- |
| A · no way found (the router said so) | ⚠ Tag 1 lässt sich nicht berechnen / ⚠ Day 1 cannot be worked out | Von Punkt 1 zu Punkt 2 gibt es keinen Weg für „Fahrrad“. Setze Punkt 1 an einen Weg oder füge dazwischen einen Punkt ein. / There is no way for “Bike” from point 1 to point 2. Move point 1 onto a way or add a point in between. | – |
| B · not worked out, first time (engine failure, unexpected error) | same | Von Punkt 1 zu Punkt 2 ist die Route noch nicht berechnet. Der Planer versucht es gleich noch einmal. / The route from point 1 to point 2 is not worked out yet. The planner tries again in a moment. | – (it re-plans once by itself) |
| C · not worked out again | same | Von Punkt 1 zu Punkt 2 ließ sich die Route zweimal nicht berechnen. / The route from point 1 to point 2 could not be worked out, tried twice. | Erneut versuchen / Try again |
| D · stopped by you („Abbrechen“) | same | Route nicht berechnet – Berechnung abgebrochen. / Route not calculated – calculation stopped. (text on main today) | Berechnen / Calculate (nothing restarts by itself after your own stop) |

The line under a plain (one-day) plan says the leg with its reason: „Punkt 1 → 2: kein Weg gefunden“ (A), „Punkt 1 → 2: nicht
berechnet – wird neu versucht“ (B/C, new, proposal), „Punkt 1 → 2: zu lang – setze einen Punkt dazwischen“ (memory limit).

A · no way
![A DE](img/2026-12-05-gap-a-de.png) ![A EN](img/2026-12-05-gap-a-en.png)

B · not worked out, tried again by itself
![B DE](img/2026-12-05-gap-b-de.png) ![B EN](img/2026-12-05-gap-b-en.png)

C · failed twice
![C DE](img/2026-12-05-gap-c-de.png) ![C EN](img/2026-12-05-gap-c-en.png)

D · after your own stop
![D DE](img/2026-12-05-gap-d-de.png) ![D EN](img/2026-12-05-gap-d-en.png)

(A is the planner as built; B–D are the same sheet with the other texts put in for the picture.)

### Planner | phone, the plain plan (the line under the sheet; colours as built tonight – a choice for Chriss)

Left the planner (the line's text for B/C put in for the picture), right the phone's screenshot test on
`night/route-not-ready` 0d5d7944c (`GermanScreenshotTest` planLegNoWay / planLegNotWorkedOut / planLegNotWorkedOutAsk).
Today the planner's line is amber for every case, the phone's red. Proposal (captain, ui-style.md:133–134): „kein Weg“ red
(what the user asked for cannot be done so), „nicht berechnet – wird neu versucht“ amber (attention, often goes by itself),
the same in app and planner; donald sees the other reading too (ui-style.md:9) – both on the list for Chriss.

A · kein Weg gefunden
![A planner | phone](img/2026-12-05-pair-a.png)

B · nicht berechnet – wird neu versucht (tried again by itself)
![B planner | phone](img/2026-12-05-pair-b.png)

C · the same, failed twice – „Erneut versuchen“
![C planner | phone](img/2026-12-05-pair-c.png)

Seen on the planner picture, still open: the Points list says „+17,1 km“ to point 2 along the straight leg – a distance
over a stretch without a route (rule 2); same family as the elevation profile (backlog).

Still open, seen on the pictures: the elevation profile draws the straight stretch from 0 m up to the next point – a line
that is no way; by rule 2 it should leave a gap there too (planner + app, not built tonight).

## What this does not change

- Recorded tours stay on the phone (owner).
- The phone still routes the day you follow itself – turn by turn needs its own exact line.
- Simple (one-day) routes: the phone routes them itself as today, in the background (rule 1).

## Open for you

- The wording above (A–D), and option 1 / 2 / 3 from the planner thread (1 = this page; 2 = no line at all for the stretch;
  3 = the day table stays with „kein Weg“ on that day).
- On the phone, how a day without numbers looks (donald's side, same rule: no invented numbers).
