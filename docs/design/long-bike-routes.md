# Routing a plan leg by leg

## Idea
A plan is routed leg by leg: every leg from one plan point to the next is its own small routing request, and every
finished leg is kept. An edit then routes only the legs it changed – moving a point routes its two legs, deleting one
routes one – so a 100 km bike plan stays quick to change on the phone, also during a tour.

The same points always give the same legs and so the same route: the kept legs only save time, they never change the
result. A fresh start, another device or the browser planner computes exactly the line the user sees.

Finished legs are kept on the phone (and in the browser) beyond the app run, so a saved route opens without routing
again – as long as nothing under it changed: the same two points, activity, trail level, routing rules and the same
routing data along the leg. Otherwise the stored line stands in until the new one is routed.

Hidden via points that make long legs cheap to edit: `detour-stitch.md`. Bike profiles: `bike-routing.md`.

## Requirements
**Leg by leg**
1. Every plan point is the end of a routing request, so a stop on a way is always visited.
2. Same points, activity and trail level = same legs = same route, on every device.
3. A short there-and-back where a point was snapped onto a side way is trimmed at the join (longer for bikes than on
   foot), never at a pinned point and never when the point lies on that way.
4. A leg that runs out of time leaves the remaining legs straight; the finished legs stay kept, and Plan offers to wait
   longer.
5. During a tour the follow line (position → points ahead) uses the same kept legs, routes only position → first point
   ahead, and a newer edit stops a follow line still running.
6. The wait card shows which leg of how many is being routed, and progress within a long leg, never going backwards.

**Kept legs and saved routes**
7. Every routed leg is kept on the phone with everything the plan shows (line, way attributes, cues, numbers) and read
   back exactly; the oldest go first when the store is full.
8. After points are moved onto the line, the legs stay findable under the moved points, so the saved plan finds the
   legs it shows.
9. A kept leg is reused only for exactly its two points, activity and trail level, the same routing rules, and the same
   version of every routing data part along it; a newer, new or missing part makes it stale.
10. Opening a saved route, a draft, a done tour's plan or a browser plan whose legs are all fresh shows the same line
    without routing. Otherwise the stored legs or the saved line stand in on the map at once, the stale legs are
    routed, and the plan sheet says so when the new line differs.
11. A saved line is never taken as the route itself; an old save is routed once and loads from the store after that.
12. Routing data arriving for other areas never re-routes a plan's untouched legs.
13. The browser planner keeps legs the same way, with the same key and rule, so reopening a plan there routes nothing
    either; a leg routed while a part under it failed to load is not kept.
