# Time estimate – planning and remaining time while navigating

## Idea
One honest number for the same route everywhere: the plan sheet, My routes, the planner and Navigate's "to go" all
come from one model, so the time never jumps when navigation starts. Up and down count where they happen: the model
times the line piece by piece with the route's own elevation, so a climb first and a descent later is not one average.

Hiking follows the alpine signpost rule (DIN 33466: 4 km/h on the flat, 300 m up and 500 m down per hour), worked out
per piece so that gentle descents are faster than the flat and steep ones slow again. Bikes are physics: rider power,
rolling resistance and a speed cap by surface, an e-bike's assist up to 25 km/h, pushing as the floor. The way itself
counts too: a T4 path or a rough track takes longer than its slope alone says.

No formula fits an unknown person well, so the person's own pace matters most. It comes from two places: one simple
setting, and what the current tour shows. Learning stays within the tour: every plan and every tour starts from the
setting, and nothing is carried over to the next one. During the tour the estimate stays calm – it never jumps with
GPS noise, and it says plainly when it cannot follow.

## Requirements
**One time model**
1. Every time shown comes from one model: the plan sheet, My routes, the planner, Navigate's "to go", the re-route
   question, the activity check, straight legs and the "longer than a day?" question. The router's own time is never
   shown. Planned routes and imported tracks without timestamps are timed again when they are loaded, so a new pace
   setting moves them too; recorded tours keep their recorded time.
2. A time is moving time without breaks. The arrival clock is now + time to go + a fixed break allowance of 10 %;
   there is no setting for the allowance.
3. The model works on pieces of 50 m along the line. The gradient comes from the route's own DEM elevation, smoothed
   over about 150 m, never from GPS altitude; a point without elevation takes its neighbours' (flat).
4. Hiking ("Average" pace), minutes per horizontal km by gradient, linear in between, growing linearly beyond ±50 %:

   | Gradient | −50 % | −40 | −30 | −20 | −10 | −5 | 0 | +5 | +10 | +15 | +20 | +30 | +40 | +50 % |
   | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
   | min/km | 62 | 46 | 32 | 22 | 13.5 | 13.5 | 15 | 18.5 | 24 | 30 | 37 | 54 | 70 | 88 |

5. Hiking on a way with attributes takes a factor on top of the slope: SAC T1, T2 or untagged × 1.0, T3 × 1.15,
   T4 × 1.35, T5 × 1.6, T6 × 1.67; rock or scree underfoot and steps at least × 1.15; a faint trail (visibility bad /
   horrible / none) × 1.1 / 1.2 / 1.25 more; never more than × 1.8 in all.
6. Bikes use a power model per activity on its usual surface: Bike 100 W on asphalt, Gravelbike 100 W on paved,
   MTB 110 W on unpaved; E-bike (paved) and E-MTB (unpaved) 100 W plus 200 W of assist up to 25 km/h. Each surface has
   its rolling resistance and top speed:

   | Surface | asphalt | paved | gravel | unpaved | ground | natural trail | alpine |
   | --- | --- | --- | --- | --- | --- | --- | --- |
   | rolling resistance | 0.006 | 0.008 | 0.012 | 0.020 | 0.020 | 0.030 | 0.040 |
   | top speed (km/h) | 40 | 35 | 30 | 25 | 22 | 15 | 10 |

   A bike is never slower than pushing it: walking speed (requirement 4) × 0.85.
7. Bikes on a way with attributes ride on its real surface. Smoothness caps the speed: intermediate 25 km/h; bad
   15 km/h (MTB 20); very bad 10 km/h (MTB 15); horrible and worse the bike is pushed (MTB 10 km/h). The MTB scale (or,
   on a footpath without it, the SAC grade: T2 ≈ S1, T3 ≈ S2, T4 and up ≈ S4) caps MTB and E-MTB at S1 15, S2 10,
   S3 6 km/h and pushes from S4; other bikes S1 12 km/h, pushed from S2. Steps are carried: half the pushing speed.
8. A piece without way attributes (straight legs, imported tracks) is timed on the activity's usual way. A saved
   route keeps its times per group with it, so My routes shows the plan sheet's time.
9. An imported track with timestamps shows its moving time from the file: per segment, without stops (within 25 m for
   at least 2 min), never across the gap between segments. Without timestamps the model times each segment; the gap
   between segments is not counted.
10. Times are rounded: under 20 min to the minute, else to 5 minutes; the arrival clock the same,
    always up, never earlier than the time really left (owner 2026-12-30), also on the live page. No range is
    shown. Tapping the plan's time opens Time details: the route's pieces by slope and by way type, the pace level,
    moving time and the time with breaks.

**Pace setting**
11. Settings → "Your pace" holds one level for hiking and one for cycling; the planner offers the same in its activity
    menu. Five levels, each a speed against Average: Relaxed × 0.75, Easy × 0.875, Average × 1 (the default), Fit
    × 1.15, Very fit × 1.3; the time is divided by it. The level changes times only, never the route.
12. Each level says what it means for the activity: hiking "about 4 km/h · 300 m up per hour" from the signpost rule;
    bikes the flat speed and the height gained per hour on a steady 6 % climb, on the activity's usual surface.
13. E-bikes and E-MTBs: the motor stops at 25 km/h, so the flat speed stays at most 25 km/h at every level; a fitter
    level is faster only uphill and downhill.
14. A stored level from the older three-level setting becomes Relaxed (Relaxed), Average (Normal) or Very fit (Fit).

**Learning during the tour**
15. Every plan and every tour starts from the setting. Nothing learned is kept for the next tour; a pace learned across
    tours stored by an older install is deleted at app start.
16. Learning happens only while a route is followed and the user is on it, moving forwards: every ~50 m of progress
    compares the predicted with the real moving time, in three groups by gradient – down (below −5 %), flat, up
    (above +5 %). Breaks, pauses, off-route stretches, jumps of more than 400 m and pieces more than 3 × faster or
    slower than predicted are not learned.
17. Warm-up: the setting alone until 15 min of moving time and 1 km of progress were compared; then the learned
    factors are blended in over the next 15 min of compared moving time, so the estimate does not jump.
18. The learned factors lean towards the setting, as if 20 min of walking at the set pace were already done (15 min per
    group); a group not walked yet takes half of the tour's overall deviation; every factor stays within 0.5 … 2.
19. A new pace setting during a tour becomes the new starting point; what was measured stays. In the warm-up the new
    setting shows at once.
20. Navigate's open card says the learned pace in plain words ("Faster than planned uphill · slower on the flat") once
    20 min were compared and the warm-up is over, and only for groups at least 15 % off; otherwise it says nothing.

**Breaks**
21. A break starts when every position of the last 2 min lies within 15 m of the current one and, on a followed route,
    the progress in that time was under 10 m; it lasts while the user stays within 25 m and ends at the first position
    further away. A GPS gap of at least 2 min with hardly any movement (indoors, a hut) is a break too. A pause is never
    a break; shorter stops (a photo, a map check, a gate) stay moving time.

**Calm display**
22. A new estimate is shown every 100 m of progress, not more often than every 10 s. Each update moves the arrival clock
    by at most 1 min + 2 % of the time to go. Walking back along the route makes the time to go grow at once.
23. Between updates (checked every 30 s) "to go" follows the progress at the shown pace and stays while standing; the
    arrival clock moves later only once the clock eats into it (a break, slower than shown). It never creeps later
    while the user walks as shown.
24. A real change shows the new estimate at once: a new pace setting, being on the route again after "not on the
    route", a jump of more than 300 m along the line, the phone's clock set back.
25. A new line (start, re-route, plan edited during the tour): the arrival moves at once by what the new line changes;
    what the calm display still held back is blended out over 10 min. When the arrival moves by more than 5 min this
    way, a line under the status says "New route · was 13:15" until the next line change or the last 5 min; the same
    line sent again keeps it, going back to the line it compared with (Undo) removes it.
26. The calm display and a new line's offset never hold the arrival further from the estimate than 1 min or half the
    time to go, whichever is more – near the goal the estimate wins.

**Following the line**
27. The time always counts along the line the tour follows. A plan edited during a tour is followed at once, without a
    question; the same route again (every point within 10 m, length within 1 % + 5 m) keeps the session.
28. Walking backwards: the target stays and the time to go grows. 200 m back from the furthest point brings the usual
    off-route question; walking forwards 30 m on the route again ends it.
29. A line used twice (out and back, a shared stretch): the walking direction decides which part the user is on; a part
    running the user's way for 40 m wins, also far ahead. A tour started in the middle of a route is matched along the
    whole line.
30. Off the route Navigate shows "Not on the route" instead of a time. When the estimate cannot follow for 2 min while
    the user moves, the last values are greyed with "estimate paused · no GPS" (no position for 2 min, not in a break)
    or "· no progress" (moved at least 60 m in 2 min while the progress along the route changed by less than 20 m);
    standing still or after arriving this never shows.

**What the user sees**
31. Navigate's card: time to go and distance, the arrival clock on the right with the last stop's name under it, the
    next stops ahead (up to three) with their arrival clock, and the recording line "moving 1:12 · breaks 0:11"
    (breaks from 1 min on).
32. A finished tour shows its moving time and breaks; when the walked parts of the route were planned at 10 min or more,
    also "On the route: planned 3:10 – you took 2:52". The look back at a done tour uses the same rule.
