# Long multi-day trips: the day is the unit (captain proposal 2026-12-05, not decided, nothing built)

Owner 05.12. 09:03 UTC: "Der Mehrtagesplaner muss ja wirklich mit größeren Längen, Kilometern auskommen, sonst ist das ja
sinnlos. Können wir da noch etwas verbessern, konzeptionell?" – and 09:02: "Wieso ist denn da wieder der Browser und das
Handy unterschiedlich?" A concept, no build. Not again: splitting a long leg along the straight line (owner said no).

## What is known (with source)
- The planner routes leg by leg (between two points of the user) and keeps finished legs (`LegCache`); an edit routes only
  its legs. A trip with few points has few, very long legs: 877 km with 6 stops.
- Browser, measured by HP: 381 km in one piece 15.3 s; up to 1261 km with about 2 GB. Phone: about 16 times slower
  (HP's estimate, not measured tonight; LegFiles.kt:20 names 67 s on the S10 for a 723 km plan).
- Since the night (branch `night/route-not-ready`): the browser sends day numbers (plan code tag 10) and one thinned
  overview line for the whole trip (max 12 kB, none beyond ~2 800 km, PlanOverview.kt:26–31); the phone routes the opened
  day only. Without them: the one fallback, the phone routes the whole trip in the background.
- The phone keeps every routed leg as a file with all a plan uses – line, way attributes, junction cues, numbers
  (LegFiles.kt) – valid only for exactly its two points, the same routing fingerprint and the same routing data.

## Where length still hurts
1. A leg is as long as the user's points are apart, not as long as a day. Moving one point in day 5 routes two legs that
   may be 300 km each. The whole trip is routed again where one day changed.
2. The phone's opened day is cut at day ends, the browser's legs at the user's points: the phone cannot use anything the
   browser worked out except the numbers, so it routes the day itself (not measured on the S10: a 100 km day).
3. One overview line for the whole trip has a fixed size, so it gets coarser with length and ends at ~2 800 km.
4. Two computations of the same day (browser and phone) can differ. Measured the same to 0.1 min tonight, but only with
   the same routing data on both sides.

## Proposal: three rules
1. **The whole trip is routed once, to find the day ends. From then on a day end is a fixed point of the route.** Routing,
   keeping, sending and showing happen per day. A change in day 5 routes day 5 (or the days whose ends move), never the
   trip. The day ends lie on the routed line, so the route through them is the same route.
2. **The phone gets each day as the browser worked it out and never routes a whole trip.** Step one (built): numbers and
   a coarse line. Step two (to measure first): the day's finished legs themselves, so the phone opens a day without
   routing and shows exactly the browser's route. The phone routes only what was changed on the phone or left on a tour.
3. **There is no limit for the length of a trip, only for one day.** Sizes are per day (overview line, numbers, legs),
   so 3 000 km is 30 times a day, not one big thing. The existing rule for one too-long leg stays as it is.

What this does not change: the user's points stay the plan (day ends are derived, they move when the plan changes);
the first routing of a new long trip takes as long as today, with estimate and Cancel (owner 2026-11-29).

## To prove before any decision (HP, measurements only)
- Does an edit in the planner today route beyond the edited day? (expected yes: legs = user points.) Time for moving one
  point in the middle of the 877 km trip, today vs with day ends as cut points (experiment, not shipped).
- Is the route through a day end really identical to the route without it (via corrections at joins, `Planner`)?
- Size of one day's finished legs (100 km, bike and hike) as sent data; what the sync item carries.
- Do browser and phone have the same routing fingerprint and routing data version, i.e. would a sent leg count as fresh
  on the phone (LegFiles "fresh")? If not: what the phone does then (rule: it routes the day, as today).
- S10: time to route a 100 km day (needs the owner's word for the device).

## Why browser and phone differed (answer to 09:02)
Colour of the notices: the planner used amber, the phone red – decided by the owner 05.12. 09:01: red on both.
Calculation: the phone worked the trip out a second time on its own. Rule 2 above removes the second calculation.
