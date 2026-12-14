# Tour suggestions (round trips from here)

## Idea
Say where you are, how long, how much climbing and what you would like to reach, and get a few round trips a person
who knows the place would walk or ride – not loops other users uploaded. Everything runs on the phone (and the same
way in the browser planner) from the map data the app already has.

The method thinks in **three levels, as a person would**:
1. **What a way is** – facts, the same everywhere: ground, traffic, built-up, green, how deep inside nature, water,
   signed route, rail trail, an edge with a view, sights. Nothing is tuned to a region.
2. **What the place offers** – measured from the ways in reach of the start: its own yardstick (what is poor here,
   what is as good as it gets here), what stands out here (nature areas and lines such as known routes, shores, rail
   trails, brooks), and the unavoidable way out of town, which is the same for all loops and not held against them.
   In flat farmland a quiet field way is top; in the mountains the bar is higher by itself.
3. **What this person wants** – one character scale from relaxed to wild, given by the activity and its level, plus
   the two ranges for time and ascent and an optional aim. Nature, quiet and good paths are always built in, as on a
   premium trail.

Every suggestion explains itself in five values – **nature, quiet, path, highlights, form** – each judged against the
place, so a loop's points do not change when another loop is built, and 100 means "as good as a loop gets here". The
facts (through houses, at a road) stay visible, so a good score in a poor place does not hide what the place is.

Few hard rules, few settings, no hundreds of thresholds: a loop must stay explainable ("why did this one win?"). Where
the comparison with official signed loops and a personal taste rule pull apart, the official loops win.

## Requirements
**The wish**
1. "Round trip from here" appears only when setting the very first point of an empty plan – in the first-tap menu and
   in a place's or map symbol's menu, right after "start here".
2. The wish holds the activity (with its level), about how long (time or length) and about how much climbing – one
   value each with − / +, the search using a shared span around each value – and optionally one or more aims: summit,
   water, view, food stop, culture. No aim = the finest in reach. No other taste controls.
3. Time, length and climbing all open as "any". The first + on time or length gives the activity's usual value; setting
   one of the two makes the other "any". OK with neither asks for a length or a time and keeps the sheet open.
4. A wish has one measure: a time, turned into distance by the activity's normal pace, or a length measured on the loop
   itself, however long it takes. Climbing "any" sets no limit on the climbing. The ways the activity may not use are
   never used.

**Building loops**
5. Loops start and end at the wished point, follow the most pleasant ways of the place, keep the way home apart from
   the way out (nothing walked twice, at most one meeting with its own way, no figure eights); a short way out and
   back from the start is fine.
6. Turning points come from every direction at the right distance, from climbs when ascent is wished, from the
   stand-out areas (gone through, not touched), from lines worth following, from signed loops walked round, and from
   aims (a named summit, a lake gone round or along, a viewpoint, a hut or inn, a castle or chapel, a waterfall).
7. Walking along a road with cars outside a town is out on foot; a loop is rebuilt to avoid such stretches. On wheels
   the road rule beats the bonus of a signed loop.
8. Through houses is avoided where green is around; known signed routes are preferred by rank; rail trails are
   first-class by bike; a brook with green around is always good.
9. More ascent than wished or clearly longer than wished is not offered; when nothing stays under a low ascent wish,
   the flattest loops are shown with a hint how much more they climb.
10. Official signed loops in reach are candidates too, as a ride from the wished start (there, round, back), judged
   with the same yardstick.

**Choosing and showing**
11. At most five suggestions, clearly different from each other (two that share most of their way are one); between
    an own loop and an official one that are alike, the official one wins unless clearly worse; each chosen aim and
    what stands out get their best loop when it is close to the best. Fewer than three is fine when the rest is poor.
12. The suggestions are cards in a horizontal swipe row; only the chosen card's loop is on the map, in one line style
    for all – the card, not the line, shows whether a loop is signed.
13. A card shows a title from what the loop leads to and really uses, distance · time · ascent, how much of it is on
    a signed loop, one generated line on what the loop passes, and at most two green strength and two yellow weakness
    pills (hints like "longer than planned", "at the road" are yellow pills too). No pill where the list is alike.
14. Texts are always our own generated words – never OpenStreetMap or operator descriptions; a signed loop is badged
    "signposted · name".
15. A folded card shows each part in one line; where something is cut, "more" opens the card in place and "less"
    folds it; a swipe folds it too.
16. "Open in plan" turns the chosen loop into a normal round-trip plan.

**Data and robustness**
17. The data the method needs beyond the routing data (land cover grid, heights, protected areas, place names, signed
    routes and loops in order, lakes, sights, aims) comes as a small suggest file per map cell, built by the map
    pipeline as a normal layer; phone and planner only read it.
18. A cell in reach without a current suggest file: the app fetches just that file; where the server has none yet,
    the suggestions say the map is being updated here. Missing routing data is loaded first, with the wait window.
19. Only one search runs at a time; a newer wish cancels the running one. No data, or any failure, gives a calm "no
    suggestions here" and is reported – never a crash.
20. Round trips are on for everyone; the developer tools hold an off-switch.
21. Method settings are one shared file used by the app, the planner and the proof of concept, which stays the lab:
    a change is tried there, accepted by the owner, then ported to the shared core.
