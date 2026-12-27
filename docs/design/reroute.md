# Off the route – noticing it, a new route, a far start

## Idea
Leaving the route is normal: a missed turn, a shortcut, a hut visit, a closed path. The app notices it reliably – no
alarm from GPS noise, a jump or a break – and then **asks**; it never changes the followed route by itself (unless the
user switched that on, `navigation-v2.md` 10). The new route is computed offline on the phone. The user's plan never
changes: re-routing changes only the line being followed, and the original stays visible.

A tour always starts at its first point. Before the user has reached the route, being away from it is not "off the
route" but a calm question how to get there.

Not here, but in their own pages: where the route lies, turning round, points reached and quiet in Plan
(`navigation-v2.md`); vibration and notification (`navigation-cues.md`); what is said (`voice-guidance.md`); where the
card and question sit (`ui-style.md`); the routing time limits (`../architecture-contract.md`, "Re-routing while
navigating"); the tests that guard all this (`../core-features/C5-navigate.md`).

## Requirements
**Noticing it**
1. Off the route means: farther from the line than the off-route distance plus the GPS accuracy (at most 20 m extra),
   for 15 s, and moved at least 25 m (plus that margin) since leaving it. A break with drifting GPS never counts.
2. The off-route distance is a setting: 25, 40 (default) or 75 m; on foot it is at most 25 m.
3. Back on the route means: within half the off-route distance for three fixes in a row.
4. On the bike, riding at least 9 km/h, at least 20 m from the line and clearly moving away from it counts as leaving
   at once: no turns of the old route are told any more, and it is confirmed after 4 s and 25 m. Back on the route
   then only within 15 m.
5. Walking backwards along the route for 200 m counts as off the route; 30 m forwards again is back on it.
6. Where the line uses the same way twice (out-and-back, a round trip), the walking direction decides which part the
   user is on; a round trip ridden a second time counts from its start. A rejoin far ahead (a shortcut) counts up to
   5 km ahead.
7. GPS lost: no timer runs and nothing is confirmed; an off-route state already confirmed stays.
8. With the off-route warning switched off in Settings, nothing is asked.

**The question**
9. Once off the route is confirmed, the new route is computed in the background, then one question: **New route** or
   **Keep original**, with how much longer or shorter it is and where it rejoins; the proposal shows dashed on the map
   – only the pieces that really differ. The map shows all of them, old and new way, one zoom step further out (Chriss
   2026-12-27); my position only when that hardly widens the view. It returns to the position after the answer, or riding on
   before the next turn (the question stays); moved by hand it stays. The question
   stays until answered or until the user is back on the route.
10. With a question open, its numbers follow the user. After 150 m (at most every 30 s) the route is computed again;
    only the first renewal in one off-route episode reminds again.
11. "New route" tapped after walking on 10 m and 10 m beside the shown line: the route is computed again from here and
    taken.
12. No way found (no map data here, nothing found, too slow): an arrow and the distance to the route. Tried again after
    200 m or 2 min, at most three times.
13. "Keep original": an arrow to the route; asked again only after 200 m and 2, then 4, then 8 min.
14. Off the route while in Plan: no question there; one already open stays, and back in Navigate it is asked.
15. "Continue navigation" never changes the plan's points. An edited plan becomes the new followed route, otherwise the
    running one (with a new route already taken) stays. The next fix is checked at once; away from the line the same
    question comes, without vibration.

**The new route**
16. A plan with stops: a fresh route from the position via the stops not yet reached to the destination. A followed
    track, or no fresh route found: the best way back onto the line ahead, the rest of the line exactly as before.
17. The way back tries at most four places to rejoin: the next stop if at most 5 km ahead, and the line 0.5, 1.5 and
    3 km ahead (not beyond the next stop). It counts from where the user left the line, or from a later part when the
    user is beside it within 1 km. The lowest time of way back plus rest of the line wins (the plan sheet's time model);
    nearly equal, the nearer one.
18. A way back shorter than 80 % of the route part it replaces (plus 100 m) is no rejoin but a skip – the end of a
    round trip next to you, the way back of an out-and-back – and is never offered.
19. A new route that starts back over the metres just walked is asked again through a point ahead in the walking
    direction (on foot 40 and 80 m, by bike 80 and 160 m) and that way on is taken when it really goes on and costs at
    most 25 % more (at least 30 s, at most 3 min).
20. Never a straight line as a new route; a way back beyond what the phone can route is not searched (no way found).
21. After "New route" the original stays as a thin grey line. Back on the original – 30 m into its untouched rest, or
    three fixes on it near where it was left – the original is followed again and the grey line goes, without
    vibration.
22. The original and the new route survive a restart of the app or the phone.

**Stops on the way**
23. Stops already passed – visited, or behind where the user left the line – are never sent back to, also a pinned POI.
24. The next stop is judged by the time to the stop after it: via it, straight past it, and as planned. Within 90 s or
    20 % of the larger of straight and planned, the new route goes via it and nothing is said.
25. Otherwise the question offers both: the new route via the stop, or **Skip** it (named by its name or
    number). A stop is never left out without the user choosing it.
26. Never in question: the destination, and a stop whose skip would cut more than half the plan up to the stop after it
    (the rest of a round trip) – that one is visited.
27. A stop left out stays out: a later new route never sends back to it.

**Before the route is reached**
28. Until the user was once within the off-route distance of the route, nothing is off the route: no question, no
    vibration, the progress stays at the start.
29. Away from the route, a calm question shows the distance and direction to the start: **Guide me** (a route from here
    to the start and through all points) or **Go on without a route** (quiet until the route is reached). Farther than
    30 km on foot or 80 km by bike, only the second is offered; on the first rough position before GPS this shows only
    when the start is too far even at the edge of its accuracy.
30. "Guide me" first takes the short way to the start plus the planned line, then replaces it with the whole tour
    routed from here when that comes and nothing changed meanwhile. None found: a red note, the tour goes on.
31. Only the plan's own line counts as reached, never the way to it. A plan edited before the route is reached is led to
    again at once. "Reached" survives a restart.
32. A round trip begun beside its end counts from its start: near the start (500 m) its second half does not count as
    reached.
33. Reached first more than 150 m along the line: "You are in the middle of the route" – **Join here** or **Guide me to
    ①**; nothing is guided until answered. Asked once per plan; walking back closer than 100 m ends it.
