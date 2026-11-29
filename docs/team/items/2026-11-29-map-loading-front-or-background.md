# Map loading: in front or in the background (owner 2026-11-29, thinking – nothing built)

Owner 22:06: "Es gilt, die Situationen herauszufiltern, wo der Benutzer wirklich ohne die Karte nichts machen kann
und nicht versteht, was passiert. Da muss das Warten kommen, wie bei der Neuinstallation. Alles andere geht im
Hintergrund." Known times (owner): an area that is built ≈ up to 3 min, one that must be built first ≈ up to 12 min.
No time measuring needed. The server's answer per region says whether it is ready or must be built
(`docs/design/map-cells.md` §9, `POST /v1/cells/request`), so the app knows which of the two it is before it waits.

**The test (captain's reading, to be confirmed by the owner):** in front only when both hold – the map in view has no
detailed map, and the user just did something that needs it there. Everything else in the background, state in the
map-information block (offline state, credit, scale).

| Situation (trigger in map-cells.md §9) | Without the map | Where |
| --- | --- | --- |
| First start, no detailed map on the phone (T3) | nothing works | front |
| First map by search / point / tap when the position was refused | nothing works | front |
| App opened at a new place, no detail where you are (T3) | cannot plan from here | front |
| Point set or search result where no detail is (T1, T2) | cannot go on planning there | front |
| Saved, imported or synced tour opened, its area missing (T4, detail not in view) | cannot see or start it | front |
| Multi-day trip: the opened day | as above | front |
| Short tap on the world map, "Load" (T2b) | the rest works | background (owner 21:51) |
| Corridor margin, neighbours (T4 margin) | route already shows | background |
| Multi-day trip: the other days | the opened day works | background |
| Tour starts, parts still missing (T4b); position near the edge (T5) | recording and the line go on | background, never a window over the map |
| Newer version of an area (T6), monthly update | old map works | background |
| Place data rebuilt after an app update | old map works | background |
| Backup restored on a new phone: all saved tours | each tour as "opened" above when opened | background |

**Owner 22:10:** an area that must be built first shows the window with its own text (exists: „Für diese Gegend gibt
es noch keine OnPath-Karte. Das Erstellen dauert ein paar Minuten.“, „… wird vorbereitet – etwa N min“). "Abbrechen"
hides the window, loading goes on in the background; the same window may come again at another place – fine. As soon as
the app has the position it may load the map in the background; indoors the approximate position is enough, no GPS
needed. What loads in the background needs no notice ("man macht das Handy auf und die Karte ist da").

Open, questions to donald (no building): (1) does the first loading start as soon as the position is allowed, during the
rest of the setup – and is the approximate position used today; (2) what does a restored backup load today – all saved
tours at once (40 tours ≈ 2 GB) or a tour's area when it is opened; the owner chooses a / b after the answer. New words
are proposals.

**Owner 22:12:** option b – after a restored backup a tour's area loads when the tour is opened, and the plan shows
clearly that maps are missing. And: before Plan → Navigate a box must come when not all maps are loaded. Today (main):
only the small state top right in Plan („Offline: unvollständig“, explained on a tap); at the tour start the missing
regions are asked again quietly (`CellTriggers.tourStarted`), no box. Not ordered yet. Captain's notes for an order:
only when map or ways are missing on the route itself, not the margin; with network a FRAGE (load first / start
anyway), without network a HINWEIS; never holds up recording; app only (the planner has no start); words are proposals.

**Owner 22:14 – ordered, picture first (donald):** the check before Plan → Navigate counts the whole margin
(`OfflineCorridor`, 10 km hike / 20 km bike each side), not only the route: "Wenn ich loslaufe, muss ich sicher sein."
Missing → a box with two buttons: „Abbrechen“ (stay in Plan) and „Dennoch loslaufen“ (striking, perhaps red with an
exclamation mark). No "wait" button, loading goes on by itself. To be shown at the picture: long tours and
`CORRIDOR_MAX_CELLS` = 30 (the box would come at every start), red against `ui-style.md` (red = error only), loading
finishes while the box is open (the tour never starts by itself), no network.

**donald's findings 22:13:** the first map loads during the setup when the area is built; an area that must be built
asks „Detailkarte für hier?“ only after the setup (owner asked: drop the question for the own position?); the
approximate position (±2 km) does not count today (`T3_MAX_ACCURACY_M` = 500 m) – ordered: test first, then accept it
for the first map only; a restored backup loads nothing, a tour's area loads when opened = option b, F-OFF-02's text
to be adjusted.
