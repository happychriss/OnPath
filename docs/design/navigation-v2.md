# Following a route – points, round trips, off route, quiet

## Idea
Navigation follows the user's plan in its order and never decides on its own that a point no longer matters. A point
counts as reached only when the user was really there; a point left out is not skipped silently – the user skips it by
deleting it (see `tour-edit-position.md`).

When the user leaves the route, the app first says where the route lies and only then offers a new way; a new route
always shows at once where to go, also when that means turning round. Parallel ways and loops are the hard cases: a
path a few metres beside a street, or a round trip whose end lies at its start, must never make the guidance jump
ahead.

Plan is quiet. While the user works in Plan, or after they stopped the navigation, the phone says and vibrates nothing
about the route – the user is thinking, not walking a route.

Noticing that the user left the route, the new route and a far start are in `reroute.md`; what is said, and when, is
in `voice-guidance.md`; vibration and screen in `navigation-cues.md`.

## Requirements
**Points**
1. A point is reached only when the user came within a small radius of it (smaller on foot than on the bike), from a
   good GPS fix; being further along the line alone never reaches it.
2. The guidance leads to the next open point. Caught again on the route behind an open point, the guidance leads back
   to that point.
3. On the map (Plan and Navigate) points are numbered, start, stops and goal in their own colours; reached points are
   marked as such. The route stays blue, never grey.

**Round trips and arrival**
4. At a round trip's start the guidance never jumps to the loop's closing part, although that part lies at the same
   place.
5. The destination is reached only when every point is reached and the user is at the end of the line – never by
   being near the goal coordinate alone. At the end = within 15 m, the line's last turn done; also once gone past the
   goal, or after 60 s within 50 m of it (a door the line does not reach, GPS gone in the hut). The same for the question
   and the voice, on foot and by bike.

**Parallel ways**
6. While the user is well on the line being followed, the guidance never switches to another line nearby (such as the
   original after a new route) – only when the user is clearly on that other line for a while, and never past an
   open point.

**Off route and new route**
7. Off the route, the app tells on which side the route lies – ahead, right, left or behind, from the walking
   direction – and how far, only when it is sure; in doubt it asks the user to look at the phone.
8. Back on the route by themselves, the user is told so.
9. A new route that starts behind the user says to turn round, shows the U-turn sign on the map and on the turn card.
   A new route prefers to rejoin the old one forward, towards the next open point.
10. A setting lets a found way back be taken without the question (off by default); a stop in question and no way
    found still ask.

**Quiet**
11. While the app is in Plan during a tour – also with the screen off – nothing about the route is said or vibrates:
    no turns, no off-route warning, no arrival, no stop reached, no "no GPS". What would have been said counts as said,
    so returning to Navigate brings nothing late. The recording still tells about itself (cannot be saved, moving
    while paused).
12. Stopping the navigation makes the phone quiet the same way; only resuming the navigation ends it – walking on never
    brings the guidance back by itself.
13. "No GPS" is said once; it is said again only after GPS was good for a while and the user moved on.
14. Standing still on foot freezes the position: no track points, no jumping dot, no warnings or voice, the time counts
    as a break; walking again brings GPS back as usual (not built yet).
