# Turn cue where a paved footway simply bends (Chriss 2026-12-27; after the release)

**Seen:** on foot in a town, the footway along one street goes round the corner into the next one: a clear right turn of
about 65° within 6 m. No card, no vibration, no voice – at any speed, the demo was not the reason.

**Why:** the way is one footway without a junction in the bend. The crossings leave it 3 m before and 10 m after, where the
route goes nearly straight on. BRouter gives neither a turn nor a shape there, so CueRule, JogRule and the merging
(MERGE_M) never see the place. (Not the case of the wide street whose other lane is a oneway against us: there a hint
existed and our rule dropped it.)

**Proposed rule:** on foot, on a paved footway only: an own cue where the heading over 15 m before and 15 m after (3 m left
out on each side, both pieces nearly straight) differs by at least 60° and no other cue is within 30 m.

**Extra cues** (rebuilt rule, real router, before near cues are merged; Chriss does not want many cues in town):

| Routes on foot | km | cues today | extra |
| --- | --- | --- | --- |
| 75 random, one town | 179 | 859 | 11 |
| 5 fixed, same town | 21 | 92 | 3 |
| 100 random, the region | 440 | 1555 | 6 |
| 100 random, mountains | 655 | 1232 | 1 |

Without „paved footway only“ the mountains get 925 extra: no. By bike the rule brings nothing.

**Open:** look at the 11 one by one (does each make sense?); the code is shared with the planner (parity line).
