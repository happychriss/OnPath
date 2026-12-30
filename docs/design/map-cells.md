# Map areas built on demand

## Idea
The world is cut into fixed square areas (map tiles of one zoom level, about 25 km wide in the Alps). An area is built
from OpenStreetMap the first time anyone needs it, kept on the map server for everyone, and loaded onto the phone where
the user plans, searches or is. So OnPath has a detailed map for any place on earth without shipping one, and the
phone holds only the areas the user's own outings touch.

The map comes where the user plans, looks something up, asks for it or is – never from scrolling or zooming alone.
Routing data is part of "the map for my area": the user never sees it as a separate thing.

Every area owns exactly its own map tiles and its own points (a point on a border has exactly one owner), and each is
built from data reaching past its border. So neighbours join without gaps or duplicates, and adding an area on the
phone means copying tiles – no merging of features.

The phone never shows half an area: a new area or a new version is used only when it is complete and checked, and the
old map keeps working until then. The app ships a small world overview, so the map is never blank.

How the server builds and serves the areas: `map-hosting.md`. File formats and how routing data comes in parts:
`map-data-size.md`.

## Requirements
**Never blank**
1. The app carries a small world overview (coast, water, borders, place names, relief). Below the detailed zooms it is
   the map; at detailed zooms it lies underneath, so outside the loaded areas the map is never empty, and inside them it
   is hidden (no doubled lakes or relief).
2. Where a large part of the visible map in Plan has no detailed map, a light hint says so and that setting a point
   brings it.
3. Below the detailed zooms, a region view (main roads, towns, forests, rivers, relief, long-distance routes) comes in
   larger region packages, loaded quietly under every area the user has, and removed with the last area under them.
   Where no package is on the phone the world overview shows.

**When the map is loaded**
4. Setting a point (start, destination, a stop, a moved point) where no detailed map is on the phone loads that area
   and the neighbours close to the point.
5. A search result or a place shared from another app, where there is no detailed map, loads that area and close
   neighbours at once.
6. A short tap on the world map where there is no detailed map asks first, with the number of areas and the size; only
   "Load" loads. A tap where detail exists does nothing.
7. Opening the app in Plan at a place without a detailed map loads the user's own area, once per start, only with a
   usable position. The very first map on a phone loads without a question; „Abbrechen“ on its
   sheet stops it, and none loads by itself until the user asks for a map. Its areas are chosen so that all places
   asking for the same ones fill a box of at least about 5 × 5 km, on every latitude: the map server learns no more
   about the place (owner). An area that comes along only for that is not waited for.
8. A computed route loads every missing area within a margin on both sides of it (wider on the bike than on foot), so a
   change on the way – a hut, a detour – works offline. Areas the route crosses count as the user's wait; the margin
   loads quietly.
9. Before a route loads a large amount of missing map (the owner's limit: 300 MB), the app asks once; "later" loads
   nothing now – "Load" under the plan's offline line takes it back. The start of a tour keeps the open question. A multi-day trip is never asked.
10. Starting a tour asks again, quietly, for the route's areas and routing data that are still missing.
11. Before a tour starts, the app checks that map and routing data of the whole margin are on the phone; when something
    is missing, one box says so and the user can still go.
12. On a tour, when the position nears the edge of the loaded areas, the next area ahead loads quietly.
13. Scrolling, zooming, looking at a point of interest or opening a fully covered saved tour loads nothing.
14. An area already on the phone or already asked for is never asked for again.

**What the user sees while waiting**
15. When the user waits for the map of their own area (a point, a search, a tap, the first start, a route while the
    visible map has no detail), one window shows the number of areas and the size, one progress bar that never goes
    backwards, the time left, and Cancel. Cancel only hides the window; loading goes on and the plan sheet shows it.
16. The window closes by itself when every area it waits for is there; no "done" message.
17. Without internet the same window says so and the bar pauses; a failure shows a plain reason with "Try again".
18. When the server has reached a limit or builds are switched off, the window says so and when it goes on; finished
    maps keep loading.
19. Route margin, on-tour areas and newer versions load quietly: no sign over the map.
20. Where loading in the background is shown: `ui-style.md` 31.
21. On screen the areas are called regions; routing data is never named.
22. A passing step shows only when it lasts a moment, and what shows stays long enough to be read; a question or a
    failure shows at once. No flash of short messages.
23. Until the map and routing data under a route are there, the route is a marked straight line; when they arrive the
    route is computed again by itself.

**Newer maps**
24. After every route computed in Plan, the loaded areas along it are checked for a newer version (each at most hourly).
    Besides that, „Keep maps up to date on Wi-Fi“ (Settings, on by default; Chriss 2026-12-29) looks once a day at every
    area on the phone and loads what lies finished on the server and is newer (`NewerMaps`). It reads the area's
    `current.json` and never asks the doorman, so it never starts a build: an old area is built again only when somebody
    plans there. Only on Wi-Fi, not during a tour, not with the battery saver on or below 30 %; every other request goes
    first. It runs only while the app's process lives: no service and no alarm of its own.
    It loads only when the whole new map store fits beside the old one; else, or when the store cannot be written, its
    downloads are deleted, the areas on the phone stay as they are, and the next day looks again. An area whose answer
    from the server is unusable is left out that day; the others go on.
25. A newer version already built loads in the background; the map is veiled for those seconds, then switches. A
    version that must be built first shows a small hint with the time; planning goes on with the current map.
26. During a tour an area that was missing appears by itself, softly, as soon as it is loaded; following, voice and recording go
    on untouched (Chriss 2026-12-27). A newer version of an area that is there, and a removal, wait for the tour's end.
27. Routing data is checked after a route, at most twice a day; data older than about a month is fetched again when a
    newer one exists, also on mobile data. Then the plan is computed again, with a note only when the way changed. Not
    during a tour.
28. A new version downloads only the files that changed; the files kept from the installed version are checked against
    what the phone holds first, and a damaged one is downloaded.

**Loading safely**
29. Maps load on mobile data by default; "Maps only on Wi-Fi" in Settings turns it off.
30. A download resumes after a break and is never used half-done; every file is checked against its size and checksum
    before use; a damaged file is loaded again once, then reported.
31. Before a download and before the map store is written, the phone checks free space; when it is too low nothing is
    written and the user is told how much is needed. Removing areas needs room only for what stays.
32. Adding or removing an area writes a complete new map store beside the old one and switches in one step; a crash or
    a failed write leaves the old map working, and a new store the map cannot load is set aside for the previous one.
33. Reading the map never waits for a write in progress and never reports a store that is just being cleaned up.
34. Offline, server down, build failed, key refused: the card says it plainly, planning goes on with a straight line,
    and the app tries again by itself (no network → when online; server down → with growing pauses).
35. A build without a map server key loads nothing and says so once.

**Keeping and deleting**
36. Settings → Offline maps lists the areas by name with size (routing data included) and date, the total, Delete,
    "Update maps now" and "Delete unused maps" (what stays: `docs/core-features/C14-offline-maps-cleanup.md`).
37. Deleting an area also removes the routing data no other area needs; nothing is deleted during a tour.
38. Every map deleted: the next start loads the map as on a new phone.
