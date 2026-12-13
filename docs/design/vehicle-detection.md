# Bus, car or lift during a recording

## Idea
A hike ends, the user forgets to end the recording and takes a bus or a car, or loads the bike into a car, or rides a
gondola. That ride must not count as part of the tour. It shows as an unusually high, sustained speed – or, for a
lift, a steady, steep climb or descent on a nearly straight line.

Nothing happens during the ride: the recording goes on exactly as always, with no question and no notification. Only
when the user ends the tour does the app show what it found and let the user choose. The recorded points are never
changed or lost – the choice only decides what counts.

## Requirements
**Detection**
1. A ride is a sustained speed well above what the activity can do (lower on foot than on the bike), held for a while
   and a distance; GPS gaps count by distance over time (a bus without GPS, a tunnel).
2. A lift is a steady vertical speed on a nearly straight, steep line.
3. Single outliers never count: a GPS jump, a fast mountain-bike descent, a fast e-bike, running.
4. A ride starts where the user last moved on foot or by bike; the waiting at the stop is cut off.
5. Detection runs over the stored points when the tour ends.

**During the ride**
6. The recording, the off-route warning and the junction cues go on unchanged; nothing asks or mutes.

**At the end of the tour**
7. When rides were found, ending the tour shows a summary – walked, ridden and lift parts with time, distance, ascent
   and speed, and a small map – with one choice:
   save only until the ride; save all with the rides not counted; split into separate tours before and after the
   ride; or save as recorded.
8. The choice is preselected: "save only until" when the ride is at the end, "not counted" when the tour goes on after
   it and for lifts.
9. When the recording ends without the user's choice, rides are only marked and the tour is saved as recorded.
10. Every recorded point is always kept; split makes new tours from copies, and the summary can be opened again later
    from the tour (without split).
11. A ride not counted is not in the tour's distance, time or pace, and shows differently on the map.
12. The backup file keeps the rides and every dropped point, so a restore brings everything back.
