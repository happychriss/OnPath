# Turn cue where a paved footway simply bends (Chriss 2026-12-27)

**Seen:** on foot in a town, the footway along one street goes round the corner into the next one: a clear right turn of
about 65° within 6 m. No card, no vibration, no voice – at any speed, the demo was not the reason.

**Why:** the way is one footway without a junction in the bend. The crossings leave it 3 m before and 10 m after, where the
route goes nearly straight on. BRouter gives neither a turn nor a shape there, so CueRule, JogRule and the merging
(MERGE_M) never see the place. (Not the case of the wide street whose other lane is a oneway against us: there a hint
existed and our rule dropped it.)

**Rule** (`BendCue`, branches `fix/right-turn-cue`, `fix/right-turn-cue-streets`): on foot, on a paved footway only: a hint of its own where the heading over
15 m before and 15 m after (3 m left out on each side, both pieces nearly straight) differs by 60° to 135°, no other hint
within 50 m (as far as the vibration joins close cues) – **and only where streets meet within 25 m** (Chriss 2026-12-27: „a
lone street that turns right really needs no word“).

**Where the app knows it from:** the routing data on the phone (`NetReader.streetsMeet`): a node with three or more street
arms, whether a way there touches the footway or not; footways, paths, cycleways, tracks and service ways do not count.
Offline, 7 ms per bend on donald (phone not measured), asked for the few bends only (54 on 1400 routes). It is read when the
route is computed, and the hint is stored with the route. A walk stored earlier that has such a bend counts as outdated
(`LegFiles`): its line shows as before while it is routed again when it is opened, never while a tour runs or waits to be continued. The planner could do the same (shared code), but it has no
navigation: off there.

**„Any street beside it“ does not tell them apart:** at a lone bend the street that bends lies 5–10 m away, just as at a
corner. Streets that *meet* do:

| 45 bends in 13 towns, looked at one by one on the ways of the routing data | streets meet at | said |
| --- | --- | --- |
| 23 street corners | 5–21 m, one 29 m (a very wide crossing) | 22 |
| 22 others: a street that bends itself, courtyards, parks | one square 24 m, the rest from 27 m or none | 1 |

The distance was first set to 20 m on the 20 bends of seven towns, then checked on 25 new ones in eight other towns: it
missed one corner at 21 m, so it is 25 m.

**Counted with the built code** (real router; each route with such a bend walked at 1.25 m/s through `VoiceGuide` and `JunctionCues`):

| Routes on foot | km | bends on the way | said |
| --- | --- | --- | --- |
| 75 random, first town | 180 | 9 | 2 |
| 450 random, the six other towns of the first look | 1067 | 16 | 9 |
| 800 random, the eight towns of the check | 1912 | 28 | 14 |
| 100 random, mountains | 681 | 0 | 0 |

In the first town the reported corner stays. The seven that go: five times a street that bends itself (both sides of one
bend), once another such street (same name before and after), once a lone footway. Each cue is exactly one more vibration and
one more sentence; no cue of a junction is lost.

Without „paved footway only“ the mountains get 925 more (before the street condition): no. By bike the rule brings nothing.
