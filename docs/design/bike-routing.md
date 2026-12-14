# Bike routing

## Idea
Bike routing matters most for normal touring and trekking bikes: OnPath must not miss good bike ways. So the bike
activities use OnPath's own copies of BRouter's profiles, tuned on the owner's field rides and recorded tours, not a
road-bike profile. Each OnPath rule is marked in the profile files; a profile change is checked against fixed guard
rails (safety in the mountains, one-ways, ferries, busy-road share on random routes, other regions) before it ships.

Activities and profiles:
- **Bike** and **E-bike**: a normal touring bike – paved cycleways and quiet roads, no rough gravel surprises.
- **Gravel bike**: the same rider, gravel tracks welcome.
- **MTB** and **E-MTB**: the mountain-bike profile.

The Bike profile is the gravel profile with a higher penalty on unpaved ways and one rule against rough ground on cycle
routes; the two must stay that close.

What the plan tells the rider about the route (pushing, footways, ferries, fords …) is shown as hints, because the law
and the ground are not the router's to hide: a cheaper footway must be visible, not silent.

How a plan is routed point by point: `long-bike-routes.md`.

## Requirements
**Profiles**
1. Bike and E-bike route like a normal touring bike; E-bike differs only in power, speed and weight.
2. Busy roads cost extra; quiet roads cost nothing extra – in the Bike and Gravel bike profiles.
3. A busy road is not "perfect" just because a cycle route runs on it.
4. For Bike, rough ground on a cycle route (bad tracks, bad smoothness, dirt, sand, grass, mud, rock) is not "perfect".
5. A footway on a signed cycle route is ridden. Another firm footway without a bicycle tag costs only a little more; the
   plan marks it as "footway – maybe push". Footways signed no-bikes or dismount, unpaved footways and pedestrian zones
   stay pushing.
6. A compacted surface counts as firm, like fine gravel.
7. A short ferry costs little; a ferry that does not take bikes is never used (where it is the only way across, there
   is no route). Long timetabled ferries are used only with a point on them.
8. Signed cycle routes are slightly preferred, never so much that a route takes harder mountain paths.
9. Never against a one-way.
10. Bike's time estimate is a touring pace, the same rider as Gravel bike.

**Planning**
11. A short trip between two consecutive points that the router sends on a long detour is tried once more through the
    middle of the straight line; the shorter result is taken only when it is clearly shorter, and the plan's points do
    not change.
12. A point in a building or on a way that connects to nothing is moved to the nearest connected way, so every
    activity gets a route.

**Hints on the route** (every activity unless named)
13. A ferry, a ford, a way under construction and a stile or turnstile are shown as hints to check.
14. Pushing and steep parts are shown for bikes, not for MTB and E-MTB; for them, ways signed no-bikes or dismount are
    shown as legal information.
15. Common obstacles that say little (bollards, gates, kerbs, cycle barriers) are not shown.

**The map follows the router**
16. The map's "good way for this activity" marks come from the same profiles; a profile change reaches the map with the
    next rebuild of the areas.
