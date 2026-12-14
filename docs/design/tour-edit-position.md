# Editing the plan during a tour

## Idea
During a tour the user's own position is a virtual point in the plan. It splits the plan into the points **behind**
(passed) and the points **ahead**, and the tour always follows position → points ahead. So an edit on the way does
what the user means: delete the next stop and the tour goes to the one after it; delete a stop already behind and
nothing ahead changes. The user is never left with a route that lies behind them and no word about it.

In doubt a point counts as ahead: a wrong "ahead" shows as a line leading back to it, visible and fixed by deleting
it; a wrong "passed" would hide a point silently.

The split belongs to the app's tour only. It decides *which part* of the plan is followed, never *how* a plan is
computed or edited – that stays the same as in the browser planner.

## Requirements
**Passed and ahead**
1. A point is passed when the user came within the visit radius (smaller on foot than on the bike), or when a later
   point is passed and the track went near this one too. Nothing else makes a point passed.
2. Passed points stay passed for the whole tour, also after every plan edit.
3. A round trip's goal (its start again) is never passed.
4. Without a tour the position plays no part.

**Edits during a tour**
5. Delete, move or add a point ahead: the tour follows position → the points ahead at once, without a question.
6. Delete a passed point: nothing ahead changes, no new route, no message.
7. A new point goes only among the points ahead (or after the last), never behind the user.
8. Deleting the destination makes the last point ahead the destination.
9. Before the first point is reached, the user is the start: deleting point 1 leads to point 2.
10. A round trip stays a round trip: deleting a loop point keeps the loop closed; a point set on the way to the loop is
    a stop on the way before it; nothing goes behind the loop's closing point.
11. Nothing ahead any more: one question – back to the start, or go on without a route. The recording goes on either
    way, and Undo brings the point and the route back.
12. All points deleted, or "Neu planen": the guidance ends, the recording goes on, Undo brings plan and guidance back.
13. No route to the points ahead: a red note; the route followed so far stays and the tour goes on.
14. Undo / Redo restore the point and the followed route exactly.
15. Saving during a tour saves the real plan points only, never the position.

**On the map**
16. In Plan during a tour the plan is never invisible; the plan and the followed route are blue, as without a tour.
17. Passed points are grey and keep their numbers, so "stop 3" still means the same point.
18. The time and distance to go count from the position, as in Navigate.
19. What the map already shows is not said again in a message.

**Shared with the planner**
20. The split lives only in app code; the code the browser planner shares never knows about it, and the planner
    behaves exactly as without it.

**What an edit does not touch**
21. An edit that gives the same line again (for example Undo back to it) keeps the running guidance. A followed GPX
    track and a recording without a route are not changed by plan edits; a plan with fewer than two points changes
    nothing.
