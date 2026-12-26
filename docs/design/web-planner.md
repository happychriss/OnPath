# Web planner (plan.onpath.earth)

## Idea
The browser planner lets people plan at a desk with a big screen and bring the plan to the phone. Routing runs in the
browser itself: the app's own Kotlin code and routing engine are compiled to WebAssembly, so there is no routing
server – nothing to pay per route, nothing to abuse, and the same privacy story as the app: the plan stays on the
user's device. The server only sees which map areas are needed.

Routes and plans are always identical in browser and app, because they come from the same code, the same profiles and
the same data (`routing-fingerprint.md` makes any difference visible). The app leads: where the app has a rule, a word
or a behaviour, the planner uses it, and a change in the app reaches the planner with the same commit. Where the
planner cannot compile an app file it keeps a mirror, and every mirror is tracked so it cannot drift silently. Only the
layout differs – a desktop side panel is not a phone sheet.

The planner is a planner, not a second app: navigation, recording and offline maps stay on the phone (a browser has
weak GPS and stops in the background). The way to the phone is a plan link or QR code, or a paired phone that syncs
by itself (`web-sync.md`). The planner is public and needs no account; it points to the app once, quietly.

## Requirements
**Same as the app**
1. The planner runs the app's shared code for routing, plan building, plan edits, undo / redo, the hold rule and its
   menus, warnings, difficulty, plan time and pace, search, plan link, GPX, long-route question, POI kinds and
   filters, kept places and sync; what it cannot compile is mirrored, and a check fails when a mirrored app file
   changes until the planner follows.
2. A copy of app logic that no list knows of fails the check; logic in the shared core is asked from the engine, never
   copied.
3. Parity tests plan the same cases with the app's path and the browser's engine and require the same line, points,
   distance, time, climb, gaps, warnings, difficulty and profile.
4. The planner uses the app's words for the same thing; a new app word changes the planner's text, never the other
   way round.
5. Planner and app go online from one commit: the planner is deployed with an app release or on purpose.

**Deliberate differences from the phone**
6. A click is the phone's hold (right-click and long press too); markers can also be dragged.
7. No heading-up compass: north up or turned by hand only.
8. New plan is the plan bar's one way to start over; the plan sheet has no "start new" button.
9. No navigation, recording, offline maps, re-routing or settings beyond pace and map content.

**Plan link and QR code**
10. A plan link holds the whole plan after "#" (points, activity, T level, pinned points, names, title), so it never
    reaches a server; the address always holds the current plan, so reload and bookmarks keep it.
11. The link format is shared with the app and frozen; newer links still open in older apps; at most 500 points.
12. Share shows the link as a QR code to scan with the app, Copy link, the system share where there is one, and GPX
    export of the shown plan.
13. A broken link says so in plain words; a plan link or pairing link opens the app on a phone that has it.

**Map**
14. The map is the app's style on the same map files, read in place from the map store; below the detailed zoom the
    app's world overview and region relief show, so the map is never blank.
15. Where no detailed map exists, the planner asks for the area to be built when the user sets a point, searches,
    locates, plans there or rests the map there; the request carries no position, only area ids.
16. A map file that fails is tried again with growing pauses, then left out with a red line until reload; the overview
    shows meanwhile.
17. Without WebGL2 the page shows one calm full-page message instead of a blank map.
18. Map content lets the user choose POI kinds, contour lines and relief; a POI is hit only through its symbol, never
    through a bare name.
19. Dense city POIs are thinned below the closest zooms as in the app.

**Waiting**
20. Every wait is said: the app's one wait window over the map, with one bar for the whole action, at most three steps,
    the time left only when it is measured, and Cancel. Short waits show nothing.
21. Only one wait shows at a time.
22. Routing data fetched ahead for the view, and map areas along a route while the view has its map, load silently.
23. A plan the user dropped (new edit, New, Cancel) never holds the planner: it is stopped, and the next call runs at
    once with the history kept.

**Plan bar and sheet**
24. The plan bar holds everything done with the open plan: New, My routes, Save (with Save as and GPX export) and the
    phone; at phone width it folds into one Plan menu. No header ever overflows.
25. On a wide screen the side panel shows the facts first (length, climb, time, difficulty), then the points with
    their handles and "add destination", the warnings and the way types; the profile lies along the map's bottom edge
    and can be hidden.
26. On a phone the plan sheet has a small and an open step; a shared link opens small so the route is seen first.
27. A changed plan that another replaces asks to save, discard or cancel; discarding puts it in the recycle bin.

**Profile and 3D**
28. Profile and map are linked: the pointer on the profile shows the spot on the map and the other way round; a marked
    stretch shows its distance, time and climb, from the plan's own time model.
29. Steepness has one set of colours everywhere, never the route's blue.
30. 3D shows the real terrain from the same map files, view only: a click plans nothing, and a line says so.
31. In 3D a calm flyover follows the route, with pause, stop and speed; any camera move by the user pauses it.

**My routes**
32. My routes follows the app's list: search, favourites with the star, an activity filter, a map picture or the
    drawn line per row, length and climb – the list never routes anything to show a row.
33. Zuletzt holds exactly one plan, the one worked on last; taking its place sends the others to the recycle bin.
34. A recycle bin keeps deleted drafts and, without a paired phone, deleted saved tours for 30 days with Restore; a
    restored tour whose name is taken gets the app's copy name. Paired, deletes made here go to the phone's recycle bin,
    deletes made on the phone into this one.
35. Plans without a phone live only in this browser; the page says so.

**GPX import**
36. A GPX file is one way into a plan: dropped on the map or chosen from the menu, it becomes a plan along the track at
    once, with the app's activity choice from the file; the track stays under the plan and shows where the plan
    leaves it.
37. The track is kept with the saved plan in this browser only, never synced; an OnPath plan GPX becomes its plan
    exactly.

**Long routes**
38. A very long plan is asked first, as in the app; Cancel takes back only the change that made it long and moves the
    map back.
39. A single new point far from the route asks: start a new route there, add it anyway, or cancel.

**Places and search**
40. Search is the app's search with its offline index of the map in view and the online search; a pick opens the
    place's menu at once, placed as in the app.
41. Zuhause, favourite places and recent searches are kept in this browser and, paired, synced with the phone.

**Public site**
42. German and English, with the app's texts; the language comes from the address, then the user's switch, then the
    browser; map labels stay as in OpenStreetMap.
43. Links to the website's privacy notice and imprint; one quiet line about the app (in the share dialog, and once when
    a shared link is opened), never a store link, never full screen, nothing counted.
44. The host limits requests per address and new map areas per browser, per address and for everyone per day; over a
    limit a plain sentence says so and names the app as the way on.
45. Search engines are kept out until the launch; one switch lets them in.
46. No cookies, analytics, tracking, ads or third-party scripts; fonts and libraries come from the planner's host.
47. The place search sends the typed text and a rounded map centre to the online search; nothing else leaves the
    browser for planning. The position is asked only on Locate or "Go here" and stays in the browser.
48. Production and test are separate planners with separate sync data; production is deployed only by hand.

**Diagnostics**
49. Every recovered failure, uncaught error and long main-thread block goes once to the page's problem log, which the
    user can copy; it holds no plan.
