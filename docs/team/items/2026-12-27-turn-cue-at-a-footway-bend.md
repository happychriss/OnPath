# Turn cue where a paved footway simply bends (Chriss 2026-12-27)

**Seen:** on foot in a town, the footway along one street goes round the corner into the next one: a clear right turn of
about 65° within 6 m. No card, no vibration, no voice – at any speed, the demo was not the reason.

**Why:** the way is one footway without a junction in the bend. The crossings leave it 3 m before and 10 m after, where the
route goes nearly straight on. BRouter gives neither a turn nor a shape there, so CueRule, JogRule and the merging
(MERGE_M) never see the place. (Not the case of the wide street whose other lane is a oneway against us: there a hint
existed and our rule dropped it.)

**Rule** (`BendCue`, called at the end of `JogRule.approach`, so card, vibration and voice agree; branch `fix/right-turn-cue`,
one commit, can be left out alone): on foot, on a paved footway only: a hint of its own where the heading over 15 m before
and 15 m after (3 m left out on each side, both pieces nearly straight) differs by 60° to 135°, no other hint within 50 m.
50 m is how far the vibration joins close cues: with 30 m three of the new cues took the vibration of a junction close by.

**Counted with the built code** (real router, each route walked at 1.25 m/s through `VoiceGuide` and `JunctionCues`, with and
without the rule):

| Routes on foot | km | cues before | new |
| --- | --- | --- | --- |
| 75 random, one town | 180 | 873 | 9 (6 corners) |
| 5 fixed, same town | 21 | 92 | 3 (2 corners) |
| 100 random, the region | 442 | 1570 | 0 |
| 100 random, mountains | 681 | 1207 | 0 |

Each new cue is exactly one more vibration and one more „Now turn right / left“; no cue of a junction is lost or changed.
The seven corners, looked at one by one on the map: three are street corners where the pavement turns into another street
(the reported one among them) – helpful. One crosses a square – fair. Two are the inner and outer pavement of a street that
bends itself, one is a lone footway with a corner – correct, but not needed (7 of the 12 cues). The router's data does not tell a
street's bend from a street corner.

Without „paved footway only“ the mountains get 925 more: no. By bike the rule brings nothing, so it is on foot only.
