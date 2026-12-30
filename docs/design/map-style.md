# Map style

## Idea
OnPath draws its own map style. Every map element has one rule: what it looks like, from which zoom, and for which
activity. Why the map looks this way – the hierarchy route > ways > roads > towns > land > relief, a quiet ground,
shapes instead of colours, quiet towns, the contrast rule for the route band – is `docs/design/map-colour-analysis.md`;
this page is the rule set the style generator turns into the map. POI kinds, icons and their layers are
`docs/poi-categories.md`; the map data the style reads (overlay layers and their fields) is `docs/map-pipeline.md`.

The look lives in design tokens (`tools/themes/classic.json`), the layer structure and order in
`tools/make_style.py`. A value changes in the theme, a layer or a rule in the generator; the style files in the app are
always generated, never edited by hand.

The style serves every activity at once. Layers that only one activity needs are hidden by default and switched by the
app: hiking sees the hiking look, the bike activities see a quieter bike look of the same ways, and green ways, closed
ways and route bands follow the router profile of the activity. Activity → profile group: Hike = hiking-mountain,
Gravelbike = trekking, Bike and E-bike = touring, MTB and E-MTB = mtb.

## Requirements
**Making the style**
1. `python3 tools/make_style.py` writes, per theme, one style per map package format: format 1 (GeoJSON overlays) to
   `app/src/main/assets/style/onpath.json`, format 2 (one `overlays.pmtiles`) to `.../style/f2/onpath.json`; a theme
   `X` other than `classic` gets `onpath-X.json`. Layer ids are the same in both formats, so the app switches them by
   id. The app takes the format 2 style when the data folder has `overlays.pmtiles`.
2. Every colour, width, opacity, dash, font and hill-shading value is a theme token. `<feature>.width.z<N>` (also
   `.opacity`, `.exaggeration`, colours) are zoom stops of one curve, `.base` its exponent (default 1.2, 1 = linear);
   a plain value is a constant. A theme may `"extends": "classic"` and override a few tokens. Lines starting with
   `"//"` are comments. Other style modules read tokens through `style_theme`.
3. Hill-shading shadow and highlight colours are never zoom expressions (MapLibre Native cannot interpolate them and
   draws opaque black / white): a colour with zoom stops becomes one hillshade layer per whole zoom, z11 to z15, with
   the colour at the middle of its band (guard `StyleFormatTest.hillshadeColoursAreConstantsNativeAccepts`).
4. A zoom inside a filter is avoided (overzoomed tiles evaluate it at the tile zoom); town / country differences sit
   in a `case` inside each zoom stop of one curve.
5. Activity switching is by id: `-bikeview` layers only for bike activities, `-hikeview` only for hiking, a layer with
   a `-bikeview` twin is replaced by the twin for bikes; `-foot`, `-bike` (Gravelbike), `-touring` (Bike, E-bike) and
   `-mtb` (MTB, E-MTB) layers follow the profile group; `-town`, `-tint`, `-low` and `-regional` copies go with their
   layer. The style ships the hiking look, so an app that does not know a layer shows hiking.

**Layer order**
6. Bottom to top: background, land cover, hill shade, contours, water, buildings, street space, tunnels, all casings and edges
   (roads, streets, track edges), the bike route band and the town paths, all lanes and road fills, the hiking route
   band tint, railways, paths, green ways, trails, loose surface, closed ways, via ferratas, too-hard ways, bike map,
   barriers, bridges, boundaries, trail names, POIs, labels, cycle route names last (placed first).
7. Casings before fills across every way class: at a junction the bigger way's lane is drawn later and wins (track <
   paved track < service < minor < tertiary < … < motorway), so a side street or track stops at the bigger road's edge.
   Bridges sort above the way below them.

**Ground and relief**
8. Land, farmland, meadow, forest, wetland, rock, ice and sand are plain fills; forest and meadow are deeper green
   zoomed out (z8) and light from z13. Built-up land is a light neutral grey, lighter from z14 to z16; industrial,
   sports and cemeteries from z11.
9. Ground symbols only close in, from z16 (the app's maximum zoom is 18): rings on orchards, stakes on vineyards, sand
   dots. Rock and scree symbols from z14. Marsh tufts on wetland from z14 too, paler until z16; further out wetland is a
   pale grey-green area, unlike meadow, forest and the mint route band. Forest, meadow, plain farmland and towns get no
   symbol.
10. Zoomed out a light green veil (`land.tint.*`) lies over open land, farmland and the region relief, 60 % at z9,
    25 % at z12, gone at z13; meadows, forest, towns and water lie above it (guard
    `StyleFormatTest.landTintZoomedOut`).
11. Relief comes from two lights, a main one from 315° and a weak fill light from 260°, with greenish shadows that
    lighten with zoom; hill shade ends at z17. Region packages bring their own pre-rendered relief for z7–10
    (`region-relief`).
12. Contour lines from z12: at z12–13 only the 50 m lines, from z14 all; height labels on the major lines from z14.
    Protected areas have a dashed green outline from z9.

**Water, buildings, rail, borders**
13. Rivers from z8, streams from z11 (intermittent ones dashed), water outlines from z12; nothing in a tunnel.
14. Buildings are neutral grey from z14, with an outline from z15.
15. Railways from z8, with a light casing from z11 and a white hatch from z12; aerialways from z12; road bridges get a
    casing from z14.
16. Country borders are dashed at every zoom, region borders from z7.

**Roads and streets**
17. Main roads have a casing and a fill on a yellow-to-orange scale by class: tertiary from z10, secondary from z8,
    primary from z7, motorway and trunk from z6. Below z10 they have no casing and a calmer colour of their own
    (`<class>.low`) and are a little thinner. Tunnels of roads, streets and railways are dashed and clear to see from
    z12 (a road: a pale lane between dashed edges; a railway: one dashed line in the rail colour), below everything on
    the ground: ways, routes and names (guard `StyleFormatTest.format2TownWaysEndAtTheStreet`).
18. Main roads keep a thin edge in their casing colour above the bike route band (`road-<class>-edge`), so a road on a
    route does not blur into the band.
19. Small streets (residential, unclassified, living street, road, service) are two grey edges with a light warm lane,
    never white lines: minor streets from z11, service roads from z13. In format 2 they come from the smoothed overlay
    `streets` from z13 and from the base map below (`-low`); minor streets there have a slightly wider lane and lighter edges.
    Paved tracks look like a small street.
20. Private driveways and parking aisles are not drawn below z17.

**Towns** (overlay `u` = built-up; data without it keeps the plain look)
21. Town streets have a white lane, a little wider, with edges that are light at z13 and mid-grey close in.
22. Town footways and cycleways are thin mid-grey lines that fade in from z13 to z14; they lie below the street lanes,
    so a path ends at the street's edge; footbridges (`br`) stay on top. Zoomed out (z11–12) no town paths are drawn
    (guard `StyleFormatTest.format2TownWaysEndAtTheStreet`).
23. Pedestrian streets in town are a warm lane with a mid-grey edge from z14; squares (`ar`) get no outline line.
24. Street space from z15.5, full at z16, every activity: pedestrian areas, squares, traffic islands and platforms as
    light beige areas with a thin outline, the hidden sidewalk / crossing / island ways as thin grey lines.
25. A passage through a building is a faint dashed line from z16 (full at z17); a real underpass under a railway or
    road is a clear path line with thin dashed tunnel edges from z15 (guard
    `StyleFormatTest.arrowsForbiddenStreetSpaceUnderpass`).

**Tracks**
26. Hiking: a track (`highway=track`) is one dashed brown line from z13 to z14.5, then two dotted brown edges with a
    light earth-tone lane between them. The dot spacing shows the tracktype: dense = grade 1 (compact), medium = grade
    2 or unknown, sparse = grade 3, very sparse = grade 4–5.
27. The edge dots are square dashes with flat ends and mitred bends (round caps and joins turn bends and way ends
    solid); the lane's round cap closes each end, and the lane drawn above all edges merges crossings into one road.
28. Bikes: a track is a light lane with thin grey-beige edges from z13; the grade shows in the lane colour, lightest for
    compact, darkest for soft.

**Paths and trails**
29. Paths, footways and cycleways are a thin near-black line, at least 1.35 px at z14 and 2.2 px at z16, without white
    casing. Unpaved cycleways are dashed; steps are short dashes from z14.
30. Difficulty is shown by rhythm, never by colour: no grade or T1 = solid, T2–T3 = round dots, T4–T6 = dot-dash.
    With `trail_visibility` bad or worse the same rhythm is sparser and lighter; a faint T1 or ungraded path gets the
    T2 dots.
31. The grade is written along the way from z14: "T1" … "T6" for every activity but MTB; MTB and E-MTB see one label
    with both scales ("T3 S2").
32. Paths and tracks from z13 come from OnPath's own exact path data, so no base-map line shows underneath; the hidden
    sidewalk or crossing piece between a path end and the nearest way is drawn like the path it continues.
33. Trail names from the overlay: long named trails from z13, other named trails from z14, short ones from z15;
    hiking route numbers from z14.
34. A via ferrata is a dark red dashed line with short cross ticks from z13, above the trail dots, for every activity.
35. Bike activities only: a loose surface (gravel, stony, dirt, ground, grass, sand …) or smoothness bad or worse gets a
    thin dotted warm-brown edge on both sides from z15; compacted and fine gravel do not count.

**Green ways** (green = good for the current activity; everything else is the normal black line, water stays blue)
36. A thin green line on ways good for the activity: hiking from z13, faint until z13.5; bikes a little wider, from z12.5
    (60 %, full from z13.5). Never on tracks or streets,
    never on squares, for hiking never in town, never on a way the activity may not use (foot / bicycle = no or private, access = no without an
    explicit yes); for bikes never on bicycle = dismount or use_sidepath.
37. With router classes (format 2): green = class 0 of the activity's profile. Hiking: only on ways built for walking
    (footway, pedestrian, cycleway, path with foot = designated). Bikes: on any path-like way the
    profile rates good; in town the line fades in from z13 to z14.
38. Without classes the tags decide: hiking = footways, pedestrian zones and cycleways unless foot = no, plus paths with
    foot = designated; bikes = every cycleway plus footways, pedestrian zones and paths with bicycle = yes or
    designated, Gravelbike / Bike / E-bike only up to T1 and mtb:scale 1, MTB up to T2 and mtb:scale 3.
39. Pedestrian zones outside towns are also drawn as a plain path line for every activity.

**Router classes** ("the router decides, the map shows it")
40. The pipeline (`extract_overlays.py --wayclass`) evaluates every way with OnPath's own BRouter profiles and writes
    one class per profile group on `paths` and `streets`: 0 good, 1 possible, 2 forbidden, 3 too hard. The costfactor
    of the better direction decides: good up to 1.40 (hiking), 1.20 (trekking, touring), 7.0 (MTB); forbidden above
    9998. Hiking is evaluated without sac_scale and mtb:scale; the app applies the user's T level.
41. Class 3 = forbidden only because of difficulty (sac_scale, mtb:scale, trail_visibility, a via ferrata, steps): the
    way is drawn as a plain grey line from z13, no red, no sign. Routing is unchanged.
42. Bikes' one-way (`cr`): 1 along / −1 against the line where one direction is forbidden or costs at least 50 more.
    Barrier nodes that block a profile (`barriers`, bit mask 1 hike, 2 trekking, 4 touring, 8 MTB) get the no-entry
    sign from z15.
43. Tertiary and bigger roads come from the base map and have no class. Every filter falls back to the tag rules where
    a way has no class, so older cells keep working.
44. The app computes the profile hash of the profiles it ships and compares it with each installed cell's; a different
    hash gives one warning in Settings → Diagnostics and a quiet refresh request. A profile change needs a cell schema
    bump so the cells are rebuilt. `tools/routing/wayclass/consistency.py` checks that routes never run over a way the
    map shows as forbidden.

**Closed ways** (never louder than a usable way or a street at the same zoom; guard
`StyleFormatTest.forbiddenNeverLouderThanAStreet`)
45. A way the activity may not use (class 2, or the access tags without classes) is a red dash: paths, tracks and via
    ferratas from z13 (town paths fade in to z15), minor streets and service roads (not driveways) a thinner muted dash
    from z14. No tint band.
46. Bikes get a softer red and lower opacity than hiking. Without router classes steps count as closed for bikes,
    unless bicycle = yes or designated.
47. The no-entry sign is small and see-through, about once per way: on paths and tracks from z16, on service roads and
    minor streets from z17.

**Bike map** (bike activities only)
48. Cycle lanes and tracks beside a street are thin green lines just inside the road's edge from z14, shared and bus
    lanes dashed; bicycle streets get the green bike line along the street.
49. One-way arrows from z15, with a white outline and always shown: a dark arrow = one way for everyone, bikes too; a
    green two-headed arrow = one way for cars, bikes both ways; a green single arrow = one way only for bikes, or a
    one-way cycleway. With router classes the bikes' one-way decides.

**Route bands**
50. A signed hiking route is a mint band without edges, the mint of the cycle band (`route.band.*`). The band is drawn
    opaque (`route.opacity` below 1 pre-blends its colour over the land colour), below every road casing, plus a see-through copy of the same colour and width
    (`-tint`, 50 %) on the streets: the band never darkens where pieces overlap, and a street inside it reads
    green-tinted (guard `StyleFormatTest.routeBandsNeverDarken`).
51. Hiking route pieces above the user's T level (Settings, the style ships T3) or forbidden for hiking at any level
    (`hx`) are a plain grey band instead, labelled from z14.5 with their grade ("T4") or "×".
52. Signed cycle routes are a mint band below the lanes and above the casings, so a street on the route gets a mint
    border and a cycleway's line runs inside it; 20 / 18 / 22 px wide at z15 / 16 / 18. MTB and
    E-MTB see the cycle band; there is no MTB band (guard `StyleFormatTest.bikeRoutesAsBands`).
53. Long-distance routes (network national or international, net ≥ 3) look the same in every activity: close in the
    mint band with pink dashes from z13.5, zoomed out a pink-violet line with a thin white halo from z7 (region
    packages bring the map for z7–9). Only they are pink (guard `StyleFormatTest.pinkOnlyForLongDistance`).
54. Route names from z12: hiking for regional and long-distance routes (long distance in pink-red, regional in
    the regional colour), bikes for every named piece; the cycle route names are placed before street and POI labels.

**Zoomed out** (routes `route.band.from` 12.5 – `route.band.to` 13.5, paths `lowzoom.from` 13.5 – `lowzoom.to` 14.5; guard `StyleFormatTest.overviewZoomedOut`)
55. Up to z12.5 routes are thin solid blue-green lines (2 px at z12) with a thin light edge, without band; from z12.5 to
    z13.5 the band grows out of them. A loop of a route smaller than the band (about 30 m) fills up there: the style
    cannot tell it from a long line, only the map data can leave it out. For bikes the mint band comes first, then the thin line on the street goes. Paths,
    tracks, stairs and closed ways fade into the close-up look later, from z13.5 to z14.5.
56. In the overview paths, tracks, trails and closed-way dashes are faint for hiking (35 %) and hidden for bikes; hiking's
    green ways are faint too (35 %; bikes: rule 36). From z11 to z13 every path and track is a thin solid dark line from the overlay, town
    paths left out.
57. Routes by zoom, hiking and bikes alike: below z10 only long-distance routes, from z10 also regional ones
    (net 2; 2.2 px, `route.regional.width`; the planner never narrower; in full
    from z10, while the rest of the detailed map comes in over half a zoom level), from z12 every signed route
    (guard `StyleFormatTest.routeTiersByZoom`).

**Labels**
58. Labels are dark with a 1.5 px white halo. Countries z2–6, big cities z4–5, cities z6–14, towns from z8,
    villages and peaks from z10, suburbs z11–15, hamlets and passes from z12; road shields z10–13, road names from
    z14, water names from z10.
59. POI icons and names: `docs/poi-categories.md`. POIs sit above the trail names, so a repeated route number gives way
    to a POI.

**Checking a change**
60. `tools/dev/push_style.sh` puts a generated style on the test phone in about a minute, without a release (usage in
    its header). The app reads `<data dir>/dev/style.json` only while its developer tools are shown; Settings →
    Diagnostics → Developer tools shows the test style with Remove and Reload map style. A file written for format 1
    or rejected by MapLibre is skipped with a warning and the normal style loads.
61. Map decisions are checked with headless renders (MapLibre GL JS, PMTiles, Playwright): the page serves the map
    package folder with HTTP Range support, rewrites `{DATA_DIR}` and `asset://` URLs like the app, and drops the
    layers marked `onpath:fallback-for` a present source, as the app does. Renders of decisions lie in
    `docs/design/img/` (smoothing: `format2-smoothing-*.jpg`).
62. Format 1 lacks what needs overlay data: smoothed streets, town look, street space, underpasses, via ferratas,
    router classes, too-hard ways, bike map and barriers. It draws paths and tracks from the base map where the own
    path file is missing.
