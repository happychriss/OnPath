# POI categories (build 2) – for the settings page

Source of truth for kinds: `tools/extract_pois.py` (property `kind` in `pois.geojson`).
Group colours: `poi/PoiKinds.kt` (`PoiGroup`) = `tools/make_sprite.py` (`GROUPS`).
Zoom tiers / priority: `tools/make_style.py` (`POI_TIERS`).

## Kinds

Every icon shows from z13 (train stations from z10, big lifts from z12) and every POI name from z17 ("Style layers" below). The tier and, within a tier, the order
in the table are the placement priority (collision is on, so higher rows win).
Signs that would cover each other where little stands around are moved side by side instead (`PoiSpread`, zoom 13–16: a
group of at most 4 signs with at most 3 others near it; the most important one stays on its place). In a town the order decides.
Named POIs win over unnamed ones of the same kind. Place and peak labels always win over POIs.

| Kind | Group | EN / DE | Tier | Default |
| --- | --- | --- | --- | --- |
| `hut` | hut | Mountain hut / Schutzhütte | 1 | on |
| `bivouac` | hut | Bivouac / Biwak | 1 | on |
| `lift` | transport | Cable car / lift station; by `lift_kind`: gondola, cable_car, funicular from z12, chair and unknown (older maps) from z13 (`lift_summer`, where OSM says it: chair 1 from z12, a big lift 0 from z13), drag, carpet, goods no sign (the search finds them); a station mapped as building and point, or twice under one name, is one | 1 | on |
| `ferry` | transport | Ferry landing / Fähranleger (amenity=ferry_terminal, a stop with ferry=yes) | 1 | on |
| `tram` | transport | Tram stop / Straßenbahnhaltestelle (railway=tram_stop; pairs merged like bus stops) | bus layers | on |
| `via_ferrata` | sight | Via ferrata / Klettersteig (highway=via_ferrata; the sign stands in the middle of the way) | 1 | on |
| `rescue` | facility | Rescue point / Rettungspunkt (highway=emergency_access_point, name = its number) and emergency phones (emergency=phone, not those of motorways) | last of all | on |
| `place` | – | An alp that is only a name on the map: found by the search, no sign | – | – |
| `shelter` | hut | Shelter / Unterstand | 1 | on |
| `restaurant` | food | Restaurant / Gasthaus | 1 | on |
| `cafe` | food | Café | 1 | on |
| `viewpoint` | sight | Viewpoint / Aussichtspunkt | 1 | on |
| `spring` | water | Spring / Quelle | 1 | on |
| `waterfall` | water | Waterfall / Wasserfall | 1 | on |
| `castle` | sight | Castle / Burg | 1 | on |
| `water` | water | Drinking water / Trinkwasser | 2 | on |
| `bar` | food | Bar / Kneipe | 2 | on |
| `fast_food` | food | Snack bar / Imbiss | 2 | on |
| `camping` | hut | Campsite / Campingplatz | 2 | on |
| `hotel` | hut | Hotel (OSM tourism=hotel, motel) | 2 | off |
| `guest_house` | hut | Guest house / Pension (tourism=guest_house) | 2 | off |
| `hostel` | hut | Hostel (tourism=hostel) | 2 | off |
| `church` | sight | Church / Kirche | 2 | on |
| `ruins` | sight | Ruins / Ruine | 2 | on |
| `cave` | sight | Cave / Höhle | 2 | on |
| `museum` | sight | Museum | 2 | on |
| `chapel` | sight | Chapel / Kapelle | 2 | on |
| `picnic` | facility | Picnic site / Rastplatz | 3 | off |
| `toilets` | facility | Toilets / Toiletten | 3 | off |
| `info` | facility | Tourist information | 3 | off |
| `bike_shop` | facility | Bike shop / repair | 3 | off |
| `charging` | facility | E-bike charging | 3 | off |
| `shop` | food | Food shop / Lebensmittel | 3 | off |
| `parking` | transport | Parking / Parkplatz | 3 | off |
| `train` | transport | Train station / Bahnhof | own layers | on |
| `bus` | transport | Bus stop / Bushaltestelle | own layers | on |

"Default" = shown without the user turning it on; the hidden set is `PoiKinds.defaultHidden` (the source of truth).

Counts in the test region (bbox 10.85,46.35,11.60,46.85; 11,390 POIs): parking 2471, bus 2128
(after merging), restaurant 1394, water 1143, church 537, viewpoint 481, shop 478, cafe 459, bar 371,
toilets 249, shelter 219, lift 210, picnic 196, ruins 164, castle 125, fast_food 114, chapel 108,
spring 86, waterfall 77, museum 68, bike_shop 61, info 60, train 47, hut 43, camping 35, charging 30,
bivouac 21, cave 15.

## Style layers (all symbol layers, source `pois`)
- `poi-tier3`, `poi-tier2`, `poi-tier1` (bottom to top, all from z13); `poi-lift` draws the big lifts at z12, a little smaller. There are no
  circle or glyph layers. **POI names: normally hidden, from z17 written out (owner 2026-11-17).** Each POI layer
  is one zoom band in two layers that never show at the same zoom: `poi-<x>` below z17 (icon only + an invisible key
  text) and `poi-<x>-named` from z17 (the icon WITH its name in one symbol: icon required, text optional – the icon
  stays when its name has no room, a name shows only beside its own placed icon). Same filter / sort key / icon.
  Same for `poi-station` / `poi-bus-detail`; `poi-bus` (merged stop pairs) ends at z16, so it has no names.
  Never a `-name` id: the tap lookup takes a `-name` layer for text only (`PoiHit.symbolLayer`).
  Why: until 2026-11-17 the names were separate `-name` layers after all icons – a name could not know whether its
  icon was placed (MapLibre checks only boxes placed before; Native 13.7 has no `*-overlap: cooperative`) and it
  collided with its own placed icon (radial offset 1.05 em), so nearly every name shown was a bare one (Hilden
  2026-11-15: a bus stop's name read like a street name). Render check 2026-11-17, main → now: below z17 the same
  icons everywhere, 0 names (main showed only bare ones); at z17+ names beside their icons (Hilden St.-Konrad-Allee
  z17.2: 4 names, 0 icons lost), and where it is crowded a name takes the room of a smaller icon – Soho z17 −8 of 52
  icons, Meran z17 −3 of 32, Soho z18 none (owner: accepted). Bare names: 0. Machine check: `PoiSymbolStyleTest`
  (every kind × zoom × style file: a name only in its icon's symbol, symbols first below z17, no names below z17,
  names from z17, symbol in the sprite, Settings filter hides the name too).
- Filters are expressions on `["get","kind"]`, so the app filter
  `["all", <original filter>, ["in", ["get","kind"], ["literal", [enabled kinds]]]]` works.
  Keep the original filter of each layer (read it with `layer.filter` before wrapping, or remember it once
  after the style loads), otherwise a kind may appear at the wrong zoom.
- The tap / hold lookup (`ShownPois`, read from all `poi-*` symbol layers while the map is idle) hits a POI only
  through its drawn symbol (icon ~21 dp + the 24 dp finger box); a name – beside its icon or bare – is never a target.

## Sprite
- Style: `"sprite": "asset://sprites/onpath"`. MapLibre Native appends `.json`/`.png` and, on screens with
  pixel ratio > 1, `@2x.json`/`@2x.png`. Files: `app/src/main/assets/sprites/onpath{,@2x}.{json,png}`.
  No app-side code is needed; `asset://` works like the glyph URL (`asset://fonts/...`).
- `StyleLoader` only replaces `{DATA_DIR}`; it must not rewrite `asset://` URLs. The fallback style (no data)
  does not need the sprite.
- Images: `poi-<kind>` (badge, 24×24 px at 1x incl. shadow) and `poi-<kind>-small` (12×12 dot), plus
  `poi-default`/`poi-default-small`. The app may reuse them, e.g. in the settings list, by reading the PNG
  regions from the JSON – or draw its own coloured circles with the `PoiGroup` colour.
- Regenerate: `pip install cairosvg pillow && python3 tools/make_sprite.py` (then `python3 tools/make_style.py`).
- Lists (search, favourites, place card, POI details; the planner's search and map content) draw the same pictograms from paths:
  `python3 tools/make_kind_signs.py` writes `core/…/poi/KindSigns.kt` from `KINDS` + `tools/icons/`; run it with the sprite (`KindSignsTest`).
- Icons: Maki + Temaki (CC0); see `assets/sprites/LICENSE-icons.txt`.

## Data change
`tools/extract_pois.py` now merges bus stops with the same name within 40 m (both directions of a road)
into one point at their midpoint (820 merged in the test region). Re-push `pois.geojson` to the phone.

## Places to stay – „Übernachten“ (owner 2026-11-26)

`PoiKinds.LODGING` (core) is the one definition: hut, bivouac, camping, hotel, guest_house, hostel (not shelter). It is the
search chip „Übernachten“ / „Lodging“ (`SearchKinds.Category.SLEEP`, app and planner – huts are in Essen too) and
`PoiKinds.isLodging` for the multi-day tour (a lodging place set as a night becomes its hotel). Hotels, guest houses and
hostels are off on the map by default (calm map; `DEFAULTS_VERSION` 3). Holiday flats / chalets stay out. A Gasthof
tagged amenity=restaurant stays a restaurant. Map areas built before 2026-11-27 have no hotels (rebuild needed).
