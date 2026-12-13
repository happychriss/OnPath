# Map colours and line shapes

## Idea
OnPath's map style is its own. The general kind of map hikers expect – black paths, dotted mountain trails, a coloured
band along marked routes – is an old topographic and Alpine-club convention that no app owns. The concrete colours,
opacities, widths and symbols were derived from the owner's field tests and a measurable contrast rule; no colour
values, images, icons or data were taken from any other app.

The map is read outdoors, in sunlight, at a glance. So:
- the route band must show on **every** ground, and the black path inside it must stay readable – a colour is judged by
  its weakest ground (usually forest in hill shadow), not the average. A dark green at low opacity does both;
- every way type gets its own **shape**, not only a colour, because colour differences fade in sunlight;
- the map is calm: no white casings, no edges on bands, no symbols on forest and meadow, nothing that marks a closed
  way louder than an open one.

The mountains and forests look right; towns and dense cycle networks are made quiet so the ways that matter stand out.
Zoomed out, the signed route network comes first. The map's "good way for this activity" marks come from the router's
own profiles: the router decides, the map shows it (`docs/map-style-notes.md` "Router classes").

The tuned values live in `tools/themes/classic.json` and `tools/make_style.py`; the contrast numbers can be reproduced
with `experiments/style_analysis/route_green.py`.

## Requirements
**Route band and ground**
1. A marked hiking route is a dark green, slightly transparent band without any edge, the same at every zoom; route
   pieces join into continuous lines, so the band does not darken where pieces meet.
2. The band stays clearly visible on every ground colour, including forest in hill shadow, and the black path on it
   stays readable.
3. Hill shadow is greenish, so a shaded meadow does not look grey.
4. No white casings or light underlays on paths; no ground symbols for forest and meadow; wetland, farmland, rock and
   sand get light symbols close in.
5. Built-up land is a light neutral grey without pattern.

**Way types by shape**
6. Street: two thin grey edges. Farm or forest track: brown, dotted close in and dashed further out, the dot spacing
   showing the surface (dense = firm, sparse = soft, solid = paved). Path: thin solid black. Mountain trail: black dots.
7. Paths and tracks close in come from OnPath's own exact path data, so no base-map line shows underneath.

**Quiet towns**
8. In towns every footway is walkable, so town footways are thin mid-grey lines that appear only close in; the hiking
   green line is not drawn on them. Open land, forests and graded mountain trails never get the town look.
9. Town streets have a white lane with edges that read clearly close in and stay quiet zoomed out; pedestrian streets
   have a warm lane with a clear edge; squares have no outline.
10. In towns the street is on top: a path that meets it ends at its edge. A path reaches the street visibly, even when
    the sidewalk or crossing piece between them is not drawn.
11. A passage through a building is faint; an underpass is a clear path line.
12. A closed way is never wider or stronger than a normal street at the same zoom; hikers get a clearer mark than
    cyclists, and no-entry signs are sparse.

**Bike view**
13. Bikes get the same two layers as hiking: a green line on ways good for the bike (including roads with a cycle lane
    or track, and bicycle streets) and a band for signed routes.
14. A local or regional cycle route is a light mint band that frames the street without hiding it, with the route's
    name beside it.
15. Tracks and loose surfaces are quiet for bikes (light lanes, thin edges); a closed way is muted, never the strongest
    line in the forest. The hiking look stays unchanged.
16. One-way arrows read on every way; green arrows say what the bike may do (both ways, or one way for bikes only).

**Zoomed out**
17. Long-distance routes (national, international) are one look in every activity: pink line zoomed out, green band
    with pink dashes close in. Only they are pink.
18. Routes appear by zoom: long-distance routes at every zoom, regional routes from a middle zoom, every signed route
    close in.
19. Zoomed out, the signed routes are thin solid lines on top; paths are hidden for bikes and faint for hiking; then
    everything fades into the close-up look.
20. The region view looks green where the land is green: forest and meadow read as green at every zoom, open land gets
    a light green veil, towns stay grey, main roads are calmer.
