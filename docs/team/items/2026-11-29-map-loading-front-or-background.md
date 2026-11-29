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

Open, not shown yet: (1) does the first loading start as soon as the position is allowed, during the rest of the setup;
(2) indoors without GPS – is an approximate position enough for the first map; (3) app closed while it loads – does it
go on, and how does the user learn the map is there (no "map is ready" notification today); (4) how much a restored
backup loads at once. In front for 12 min (area must be built): the window has "Cancel" today (hides it, loading goes
on) – whether that is enough is the owner's choice at a picture. New words are proposals.
