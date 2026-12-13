# Multi-day tours

## Idea
A multi-day tour is **one normal plan** plus a number of days and its overnight stops. The days are parts of that
plan, not routes of their own; the route leads to the hotel and the detour counts. Editing, saving and undo work as
for every plan.

**The browser plans the trip, the phone guides one day.** In the browser planner the user makes the whole trip: from
a downloaded GPX track (trimmed, several glued together) or a saved route, sets the number of days once, and then only
adds or removes overnight stops. On the phone the trip lies in My routes as one tour; the user always picks the day
himself – no guessing from the position, so a break, a day by train or a skipped day need no rule – and that one day
becomes a normal plan to change and ride. The phone never plans or changes the whole trip.

Each day end has one of three states, told by colour and shape: a very light grey moon = night not decided (the app's
proposal, worked out every time, never stored, only orientation); a blue moon = **Übernachtung** (I sleep here; it does
not change the route); a green bed = **Hotel** (booked, name and address kept, the route goes exactly there). Grey moves
when anything changes; blue and green are the user's and never move by themselves.

A night in a hut must never leave the next day without maps: opening one day loads the maps of the whole trip.

## Requirements
**The days (planner)**
1. The number of days is set once, in a small box with the trip's name and optional limits per day (time, ascent);
   the limits propose the number of days, the user may change it. The app never adds a day by itself, except as in 4.
2. The grey proposals are spread so no day is above a limit where that is possible, otherwise evenly by time, between
   start, overnight stops and finish. A day above a limit shows its row in orange with the value that is too high;
   nothing moves by itself.
3. Every change below is one undo step; a change of days or nights counts as unsaved like a change of points.
4. Adding an Übernachtung keeps the number of days and takes one grey proposal away; with no grey left it adds a day
   and says so in one line. Removing one brings a grey proposal back.
5. Adding a hotel to an Übernachtung moves the point to the hotel and the route leads there; removing the hotel keeps
   the night as an Übernachtung where the route turns off to the hotel.
6. − / + on the number of days only adds or removes grey proposals; − with no grey left is not possible and says to
   remove an Übernachtung first.
7. A route change spreads the grey proposals again; Übernachtungen and hotels stay with their points.
8. Dragging a grey proposal makes it an Übernachtung where it is dropped.
9. Deleting a point that is an Übernachtung removes the night; with a hotel it asks first. No night on the start or
   the last point.
10. A hotel can be searched, or set from a pasted map link, booking link or address; a found place can also be made
    the hotel of a night (the nearest day end is offered).

**The way in (planner)**
11. "Plan a multi-day tour" opens a short guide: 1 · Route – load a GPX track or open a saved route, and once there is
    a route "append something more" with the same two ways; 2 · Days. Any plan on the map can also become a
    multi-day tour.
12. A loaded GPX track can be trimmed at start and end on the line and in the profile; only the part between becomes
    the route, the file stays unchanged.
13. Appending glues a trimmed track behind the last point, turned round when its end is nearer; the joint is a normal
    point, not a day end.
14. The overview shows the name, totals, the number of days, the limits, the profile with the day borders and one row
    per day (distance, ascent, time, the night at its end).
15. Words: GPX track, Übernachtung, Hotel.

**On the phone**
16. The trip arrives by sync and lies in My routes as one tour with its number of days; a tap shows its days; a tap
    on a day puts that day into Plan as a normal plan. There is no whole-trip view and no "all days" link in Plan:
    another day comes from My routes. Exactly one day at a time, never several in a row.
17. The day list shows per day distance, ascent and time and a total row, but no running sum; done days have a tick
    with the date.
18. The day can be changed as any plan, also during its tour. While its start, goal, activity, difficulty and the
    marked-trails choice stay, saving writes the day into the trip and the sync takes it to the browser; only that
    day's grey ends become Übernachtungen, every other day stays as the browser made it.
19. A changed start or goal, activity, difficulty or marked-trails choice shows one line saying why, and saving makes
    the day a standalone tour; the trip stays unchanged.
20. The phone never changes the number of days or the whole trip's activity.
21. A day is done only when it was navigated from its start to its goal; the recording stays tied to its day, also
    after edits on the way. A day stopped early is not done, its recording counts as started. A day ridden twice
    keeps its tick; the newest finished recording counts.
22. Opening a day loads the maps of all days along a narrow corridor, without a question: the loading window waits
    only for the opened day, says the rest loads in the background, and the other days follow, the next day first,
    also during a tour and after a restart.
23. A trip whose maps are missing says so on its row in My routes; picking a day always checks that day's maps before
    the start.
24. The open day ends the browser showed travel with the trip, so the phone shows the same days as the browser.
25. An older app sees a normal long route; hotels are named points.

**Not in this version**
26. Rest days or several nights at one place, day trips from one base, the ridden day's track going back to the
    browser, and sharing a hotel to the phone into a trip (not built yet).
