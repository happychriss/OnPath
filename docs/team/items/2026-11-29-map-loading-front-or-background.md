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

**donald's findings 22:16 (nothing built, picture in his thread):** `OfflineReady` READY counts the whole margin for
the ways (`RoutingTiles.forLine`, 10 / 20 km) but for the map only regions within 1 km of the line (`ROUTE_M`) – „Offline
verfügbar … rund um diese Route“ promises more than is checked; the check and the word top right must take the corridor.
30 regions (random positions at 49° N, not real tours): on foot never up to ~250 km; bike never up to 150 km, straight
200 km 7 %, 250 km 93 %; every recalculation and start asks for the next 30 missing, so the box would come at the first
starts, not for ever. Multi-day: the opened day asks for its full corridor, the other days 10 km also by bike – proposal:
check the opened day only. "Follow a tour" (recording / GPX) starts no corridor at the start (`TourSession.kt:324`). The
straight-parts question („Trotzdem navigieren“) can come before – two boxes in a row. No text for "only the margin is
missing"; "5 of 9" is new. "A tour is never refused" holds: one tap more, a running tour never asks. Owner 22:16:
yellow with a warning sign, not red. „Detailkarte für hier?“ exists so that opening the app at a foreign place does not
start a server build and download unasked (`MapDataFlow.cellsForFix`); the first start is not excepted.
Waiting for the owner: cap a (falls, ask once with MB like a multi-day trip) or b (stays, the check names the km); first
start without the question.

**Owner 22:18: a.** The 30-region cap for one route falls; above a certain size the app asks once with the MB, as for a
multi-day trip – one rule for both. The size from which it asks is a proposal by donald, the owner chooses. Still
waiting: the first start without the question „Detailkarte für hier?“.

**Owner 22:23–22:25 (donald's thread):** the box's sentence is „Es sind noch nicht alle Karten für die Route geladen.“,
no second line, no "5 of 9"; the yellow button reads „Los geht's“ ("Trotzdem" is not a nice word). The three small points
(far-start box with Wi-Fi position, „Gleich zweimal leicht links.“, first map with the approximate position) may go to
main – after their device tests. Still open with the owner: a1 (a normal route asks once from a size) or a2 (loads
all without asking), the size, the first start without „Detailkarte für hier?“. A hidden second cap: 200 regions in
`CellId.alongLine` – may stay, but never silently "all there".

**Owner 22:28 – all decided:** a1 with 300 MB (a normal route asks once with the size from 300 MB of missing maps, then
loads all; the 30-region cap falls; MD-11 stays without a question). The very first place always builds and loads the
detailed map without „Detailkarte für hier?“, with the loading window in front ("mit overlay"); at every later foreign
place the question stays. Button word „Los geht's“.

**Owner 2026-11-30 20:50–21:12 UTC – changed after the release 0.18.15 ("im realen Leben ist es nicht zumutbar, jemand
15 Minuten vor dem Abbrechen-Screen sitzen zu lassen"):** the wait windows stay as they are, for an area that is built and
for one that must be built; only the way out changes. The button „Abbrechen“ becomes „Im Hintergrund laden“ (with a time
when the server names one; the sentence „… Das Erstellen dauert ein paar Minuten.“ stays). After it Plan's top right shows
a sign: orange while a map loads, grey when it is there; a tap on the orange sign opens the existing progress window again,
with the button „OK“. This turns two earlier words round on purpose: "what loads in the background needs no notice"
(owner 2026-11-29 22:10) and "the offline state top right does not turn" (`OneMotionRuleTest`). Found in the code for
0.18.15: the state top right belongs to a route (`OfflineReady`), so a place without a route showed nothing after
„Abbrechen“. The eight cases where the window stands in front and may take long: first start; first map with the position
refused; app opened at a foreign place; point or search result without a map; saved / imported / synced tour opened; a
trip's opened day; route changed or Undo / Redo with maps missing along it; a large route after the 300 MB question.
The route comes by itself when map and ways are there (`RoutingLoads.recalcOnArrival`). To be shown at the picture: the
words without a route, how long the grey sign stays, the sign when loading waits or fails, the very first start, English.
Branch `feat/map-build-window` (donald), next release.
