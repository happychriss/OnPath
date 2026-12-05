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
1. A leg is as long as the user's points are apart, not as long as a day. Moving one point off the route in day 5 routes
   two legs that may be 300 km each (that is right: the router may take another way – owner 09:16).
2. The phone's opened day is cut at day ends, the browser's legs at the user's points: the phone cannot use anything the
   browser worked out except the numbers, so it routes the day itself (not measured on the S10: a 100 km day).
3. One overview line for the whole trip has a fixed size, so it gets coarser with length and ends at ~2 800 km.
4. Two computations of the same day (browser and phone) can differ. Measured the same to 0.1 min tonight, but only with
   the same routing data on both sides.

## Proposal (corrected after the owner's objection 05.12. 09:16 UTC)

Owner: "ist aber schlecht, wenn ich … eine Route mir ausrechnen lasse und möchte dann ganz anders fahren. Also … nicht
über Straßburg, sondern über einen anderen Ort. Dann wird das ja nicht gehen, weil ich immer nur innerhalb der fliegenden
Punkte rechnen kann." He is right: **a grey day end never holds the route.** The first form of rule 1 ("a day end is a
fixed point of the route, a change in day 5 routes day 5") is withdrawn.

1. **A change that does not change the route does not route.** Setting or moving an Übernachtung on the route, changing
   the number of days: the finished leg is cut at that place instead of routed again. **Correction 05.12. 09:27 (captain's
   error, found through HP):** this is built since 2026-11-19 – `LegSplit` (LegSplit.kt:6–19, app and planner) cuts a leg
   at a point put in on its line, nothing is routed. Moving an existing Übernachtung along the route does route (HP
   05.12.: `seed` cuts only when a→c is known, LegSplit.kt:31–36; after the first cut only the halves are; run Meran →
   Bozen 33.5 km: same page 2–3 ms from the cache, fresh page ~280–305 ms per move, both sides routed, same km). HP's
   idea: join a→p + p→c to a→c when p lies on the common line, then cut at p′. Captain: only for an Übernachtung (it
   "does not change the route"); a plain point moved along the line must stay free for the router. Not ordered.
2. **A change that changes the route routes freely between the user's own points**, as today, with estimate and Cancel.
   Grey ends in between dissolve and spread again.
3. **The phone gets each day as the browser worked it out and never routes a whole trip.** Step one (built): numbers and
   a coarse line. Step two (to measure first): the day's finished route itself.
4. **Limits are per day, not per trip** (overview line, numbers), so 3 000 km is 30 times a day.

The gain is on the phone and in the small edits in the browser, not in re-planning a long stretch; that stays as fast as
the router is. Making the router faster for long legs is a separate question without a proven proposal.

## Owner's word 05.12. 09:17 UTC – decided
"Blaue Punkte und Hotels, die fest sind, bleiben natürlich fest. Fliegende Punkte werden einfach umgerechnet auf dem
Browser. Wichtig ist, dass die fliegenden Punkte, wenn sie aufs Handy kommen, auch feste Punkte sind. Weil im Prinzip
habe ich da ja dann meine Übernachtung."

- Browser: unchanged – blue and green stay, grey ends are worked out again with every change.
- Phone: a grey end that arrives is a fixed day end there – the place of the night. The phone never moves it and never
  works out day ends of its own; a day on the phone runs from fixed end to fixed end.
- Owner 05.12. 09:38 (card): fixed on the phone does not turn them blue in the browser – the phone passes them on
  unchanged (as today, tag 9), so they keep floating when the trip is edited in the browser again.
- Today (multi-day-tours.md, "Open day ends travel"): the phone already keeps the ends as places, but drops them when
  the count differs or an end lies over 200 m beside its own line. With the day as the phone's unit that fallback has
  to be looked at again: the end is the fact, the phone's line follows it.

**Owner 05.12. 09:19 UTC, decided:** "Genau, der Ort der Übernachtung gilt immer. Das Handy routet dann dahin." – the
place of a day end that arrives on the phone always counts; the phone routes to it and never drops it for lying beside
its own line (the 200 m rule above goes when this is built). Not yet ordered as a build.

## A day changed on the phone (owner 05.12. 09:42–09:45 UTC, decided)
- 09:42: "a change of one day on the phone touches only that day" is to be built ("sonst kommen wir in Teufelsküche").
- 09:44: scenario 1 – day 1 opened, a stop added or the route changed, saved, start and goal the same: written back into
  the trip and synced to the browser (built, MD-3 / MD-8). Scenario 2 – the day's ends are grey: "dann machen wir da
  einfach blaue raus oder denkt das nochmal durch".
- 09:45 (card): **only the two ends of the changed day turn blue** (an Übernachtung, a real point of the plan). All other
  ends stay grey and float in the browser as ever. No hidden state "grey but held"; a trip not changed on the phone keeps
  its grey ends in the browser (09:38).
- Follows: the other days' numbers and line stay valid on the phone (bind per day, not per trip). Format proposal from
  HP + donald to the captain first; nothing built yet.

## Format decided (captain 05.12. 10:12 UTC, on the proposals of donald and HP) – build released on `feat/day-keys`
1. Plan code **tag 11** + sync item **field 13** (not "format 2": the deployed planner and the S10 build would warn on every
   read; new numbers are skipped silently, also by 0.18.19). Tag 10 / field 12 are neither written nor read from then on.
2. One shared `PlanCode.dayKeys(code)` from the code's bytes: the day's two places (night marks and tag 9 ends), the points
   between with anchors, activity, level, trails. Hangs on the place, not on grey / blue or an index.
3. The phone never writes numbers; it passes on the entries whose key still exists (per day).
4. No flag "beside the line" in the key – the key knows places only.
5. Write-back on the phone: only the changed day's two ends turn blue (owner 09:45); tag 9 minus two; N stays.
6. Field 13 over 12 kB: whole days drop from the end; the one fallback holds for them.
Order (read before write, one writer at a time): donald – dayKeys, readers, passing on, write-back; then HP – the planner
writes 11 / 13 and stops 10 / 12. Known and wanted: the browser spreads the remaining grey ends itself; saved there (a
click), they arrive anew on the phone.

## To prove before any decision (HP, measurements only)
- Moving an existing Übernachtung along the route in the middle of the 877 km trip: is anything routed? (setting a new
  one is cut by `LegSplit`, nothing routed.)
- Is a finished leg cut at a point on its line really identical to routing its two halves (via corrections at joins,
  `Planner`)?
- Size of one day's finished legs (100 km, bike and hike) as sent data; what the sync item carries.
- Do browser and phone have the same routing fingerprint and routing data version, i.e. would a sent leg count as fresh
  on the phone (LegFiles "fresh")? If not: what the phone does then (rule: it routes the day, as today).
- S10: time to route a 100 km day (needs the owner's word for the device).

## Why browser and phone differed (answer to 09:02)
Colour of the notices: the planner used amber, the phone red – decided by the owner 05.12. 09:01: red on both.
Calculation: the phone worked the trip out a second time on its own. Rule 2 above removes the second calculation.
