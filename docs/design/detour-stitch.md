# Detour stitch: hidden via points on long legs

## Idea
Adding a point near a long leg should not route the whole leg again. So the new point keeps **anchors**: points of the
old line some way before and after it, where its detour leaves and rejoins the line. The plan is routed through these
hidden via points, leg by leg (`long-bike-routes.md`): the device that made the edit cuts the unchanged parts out of the
old line and routes only the short detour.

Anchors are plain coordinates stored on the point, decided once on the editing device and carried with the plan
everywhere – plan code, sync, saved route, browser planner. Every other device only reads them and routes the same
expanded list of points, so **every device shows the same route for the same plan**. A device without the old line
routes the pieces itself; in the background the editing device routes its cut pieces once more, so all devices end on
exactly the same line.

Very long legs get **support points** the same way: hidden points along the line, so a device that did not route the
leg (the phone after a browser plan) routes short pieces instead of one leg of hundreds of kilometres.

Anchors are never visible and never a plan point. Losing them is always safe (the plan is routed in full); a wrong
anchor is not, so in doubt they are dropped.

## Requirements
**When anchors are made**
1. A point added close to a long leg's line gets an anchor on each side that is far enough from the leg's ends; a
   shorter leg or a point farther off is routed in full.
2. A leg whose line is very long gets support points along it.
3. Anchors and support points are always exact points of the line they were taken from.
4. Anchors belong to the activity (and for hiking the trail level) they were made for; under another profile they do
   not count and the plan is routed in full.
5. A plan holds at most 500 anchors.

**Edits**
6. Deleting a point deletes its anchors; the old leg comes back from the kept legs.
7. Undo and redo bring the anchors back with the points.
8. Moving a point drops its anchors; when it stays close to the line it is stitched again.
9. A new point between a point and its anchor takes over the anchors on its side; a point elsewhere leaves them alone.
10. Deleting, moving or replacing a neighbour drops the anchors facing it.
11. Reverse swaps and reverses the anchors.
12. A point is matched to its old anchors only when that is certain; otherwise it counts as new and loses them.
13. A plan menu row, shown while the plan has anchors or support points, clears them all in one
    undoable step and routes the visible points in full.

**Same route everywhere**
14. Plan code, sync, saved routes, done tours' plan copies, backups and drafts carry the anchors; an older app that
    does not know them opens the plan in full routing and never loses it.
15. Points with anchors keep their exact position through plan codes and links, so every device routes the same legs.
16. For a plan with anchors, every cut piece is routed for real once the router is idle, dropped on any edit; the line
    may still shift a little a few seconds after an edit, and then every device shows exactly the same line.
17. An anchor never makes a route worse: a piece without a route is routed once without its anchors, and reported.
18. A short trip with a long detour is never cut from an old line; every device routes it.
19. Error texts, the wait card, days, nights, navigation and GPX export count and show only the visible points; a GPX
    export holds the computed line and the visible points, never anchors.
20. On a tour, the first point ahead loses its anchors before it; the others keep theirs.
