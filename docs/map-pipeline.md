# OnPath map data pipeline

How OSM data becomes the map files on the phone and in the planner. There are two products:

- **Map areas (cells)**, format 2: z10 tiles plus z7 region packages, built on request by the map server
  (`docs/design/map-cells.md`, `docs/design/map-hosting.md`) or ahead of time on donald (section 7). This is what
  phones and the planner use.
- **Region package**: one zip for a whole bbox, `tools/build_region.sh`, format 1 by default. For development and
  tests (zip import, `adb push`); the app still reads it (`data/DataFiles.kt` `formatOf`).

Both run the same tools (sections 4 and 5). Everything runs offline on one Linux machine; only the inputs are
downloaded.

```
tools/build_region.sh south-tyrol                       # test region, built-in bbox + OSM URL
tools/build_region.sh dolomites 11.5,46.2,12.3,46.8 \
    https://download.openstreetmap.fr/extracts/europe/italy/trentino_alto_adige-latest.osm.pbf
tools/build_region.sh --format 2 south-tyrol            # the cells' file set (section 5b)
tools/build_region.sh --help                            # all options / env overrides
```

`build_region.sh` runs every step in order, skips steps whose output is up to date, and writes the zip, a
`manifest.json` and `SHA256SUMS`.

**Format 1 and 2.** Format 1: overlays as six GeoJSON files, terrain as PNG to z13. Format 2 (`--format 2`, design
`docs/design/map-data-size.md`; map cells are format 2 only): overlays as one `overlays.pmtiles`, a trimmed base map,
terrain as WebP lossless with heights rounded to 0.25 m. Contours are built from the original AWS z12/z13 tiles
(cached in `$WORK/terrarium`), so they are identical in both formats. The app picks the style by the files present.

## 1. Overview

```
region (name, bbox, OSM URL)
  │
  ├─ OSM extract (.osm.pbf) ──┬─ Planetiler ───────────────► base.pmtiles        (required)
  │                           ├─ extract_overlays.py ──────► routes.geojson      (required)
  │                           │                            ├► trails.geojson      (required)
  │                           │                            ├► ways.geojson        (optional)
  │                           │                            ├► lowways.geojson     (optional)
  │                           │                            ├► paths.geojson       (optional)
  │                           │                            └► trailnames.geojson  (optional)
  │                           ├─ extract_pois.py ──────────► pois.geojson        (optional)
  │                           └─ extract_addresses.py ─────► addresses.sqlite    (optional, offline address search)
  ├─ AWS Terrarium tiles ──── build_terrain.py ────────────► terrain.pmtiles     (required)
  │                           └─ build_contours.py ────────► contours.pmtiles    (optional)
  ├─ brouter.de segments4 ─── download ────────────────────► segments/E10_N45.rd5 (required; phone can download)
  └─ tools/themes/*.json ──── make_style.py --all ─────────► styles/onpath*.json (optional override;
                                                               the same styles are bundled in the APK)
  → onpath-data/ + onpath-data-<region>.zip + manifest.json + SHA256SUMS
```

In format 2 the six overlay GeoJSON files become ONE vector tile file `overlays.pmtiles` (`extract_overlays.py --tiles
--smooth` → `tools/build_overlays.sh`, tippecanoe), and the base map is trimmed
(`--exclude_layers=housenumber,poi,aeroway,aerodrome_label --languages=de`, then `tools/trim_base.sh` drops path / track
and small-street lines at z13–14). Details: section 5b.

"Required" = the app's missing-data screen (`data/DataFiles.kt`) asks for it. Optional files may be
missing: `map/OptionalSources.kt` removes every style source whose local file is absent, together with
its layers, so the app never breaks on a partial package (robustness rule R-02).

## 2. Tools and versions

| Tool | Version used | Used for | Install (Ubuntu 24.04 / Debian 12) |
| --- | --- | --- | --- |
| Java | OpenJDK 21 | Planetiler | `apt install openjdk-21-jre-headless` |
| Planetiler | 0.10.2 (`planetiler-dist`) | base tiles, OpenMapTiles schema | `https://github.com/onthegomap/planetiler/releases/download/v0.10.2/planetiler.jar` (the script downloads it) |
| Python | 3.11+ (3.13 used) | all `tools/*.py` | `apt install python3 python3-venv` |
| osmium (pyosmium) | 4.3.1 | overlays, POIs | `pip install osmium` |
| shapely | 2.2.0 | overlays, POIs, contours | `pip install shapely` |
| pmtiles | 3.8.1 | terrain + contour PMTiles writer | `pip install pmtiles` |
| numpy | 2.5 | contours | `pip install numpy` |
| pillow | 12.3 | contours (PNG decode), sprite | `pip install pillow` |
| contourpy | 1.4.0 | contours | `pip install contourpy` |
| mapbox-vector-tile | 2.2.0 | contours (MVT encode) | `pip install mapbox-vector-tile` |
| cairosvg | 2.9.1 (+ `libcairo2`) | sprite only (`make_sprite.py`) | `apt install libcairo2 && pip install cairosvg` |
| curl, unzip, sha256sum | any | downloads, checksums | `apt install curl unzip coreutils` |
| tippecanoe + tile-join | 2.79.0 (≥ 2.17 for `.pmtiles`) | **format 2 only**: `overlays.pmtiles`, base trim | `apt install build-essential libsqlite3-dev zlib1g-dev && git clone https://github.com/felt/tippecanoe && make -j` (~1 min; or env `TIPPECANOE` / `TILE_JOIN`) |
| Node 22 + maplibre-gl JS | – | **preview only** (headless style rendering) | not needed for the pipeline |

One-line Python setup: `pip install osmium shapely pmtiles numpy pillow contourpy mapbox-vector-tile cairosvg`.
Map cells are built in the builder image `tools/cells/Dockerfile`, which pins the same versions.

## 3. Inputs, data sources and licences

| Input | Source | Licence / attribution |
| --- | --- | --- |
| OSM extract (`.osm.pbf`) | `https://download.openstreetmap.fr/extracts/…` (e.g. `europe/italy/trentino_alto_adige-latest.osm.pbf`, updated daily) | ODbL – "© OpenStreetMap contributors" |
| Planetiler side data (downloaded by Planetiler `--download`, ~1.4 GB, cached): water polygons (osmdata.openstreetmap.de), Natural Earth (naciscdn.org), lake centerlines (GitHub) | as listed | OSM data ODbL; Natural Earth public domain |
| Vector tile schema | OpenMapTiles (Planetiler's built-in profile) | "© OpenMapTiles" (CC-BY 4.0 schema) |
| Terrain | AWS Open Data Terrain Tiles, Terrarium PNG: `https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png` | "Terrain: Mapzen / AWS Open Data (SRTM, Copernicus, others)" – see the dataset's attribution list |
| Routing tiles | `https://brouter.de/brouter/segments4/<E10_N45>.rd5` (5°×5° tiles, ~weekly) | derived from OSM (ODbL); BRouter MIT |
| POI pictograms | Maki (Mapbox), Temaki (Rapid) – copied in `tools/icons/` | CC0; `assets/sprites/LICENSE-icons.txt` |
| Fonts | Noto Sans glyph PBFs in `app/src/main/assets/fonts/` | OFL |

The app shows "© OpenStreetMap · OpenMapTiles" on the map (`ui/MapFooter.kt` `MAP_CREDIT`; two lines on a narrow
phone, it grows with the font up to 1.3×); a tap opens Settings → About with the full list – "© OpenStreetMap
contributors", "© OpenMapTiles", the terrain line (Terrarium: Mapzen / AWS Terrain Tiles; SRTM, Copernicus and others)
and the rest. Google content is never fetched, stored or drawn (link-out to Google Maps only).

**Blocked hosts:** cloud sessions cannot reach `download.geofabrik.de`, `overpass-api.de` or `brouter.de` – use
`download.openstreetmap.fr` there, and build anything with routing tiles on donald or HP. Elsewhere Geofabrik works too
(`https://download.geofabrik.de/europe/italy/nord-est-latest.osm.pbf` etc.).

## 4. The steps (what `build_region.sh` runs)

Shown for the test region (bbox `10.70,46.30,11.60,46.85`, Bozen / Meran / Algund / Ultental). `$D` = output
folder `out/<region>/onpath-data`. Times and sizes are rough, for a 4-core / 16 GB machine.

| # | Step | Command (simplified) | Output | Time | Size |
| --- | --- | --- | --- | --- | --- |
| 1 | OSM extract | `curl -fL -C - -o region.osm.pbf $OSM_URL` | `work/osm/*.osm.pbf` | ~1 min | 130 MB |
| 2 | Planetiler jar | `curl -fL -o planetiler.jar …/v0.10.2/planetiler.jar` | `work/planetiler-0.10.2.jar` | <1 min | 93 MB |
| 3 | Base map | `java -Xmx6g -jar planetiler.jar --osm-path=region.osm.pbf --output=base.pmtiles --download --download_dir=work/planetiler-sources --bounds=$BBOX --maxzoom=14 --force` | `$D/base.pmtiles` | 9–14 min | 23 MB |
| 4 | Terrain | `python3 tools/build_terrain.py terrain.pmtiles 10.70 46.30 11.60 46.85 13` (format 2: `… --format 2 --cache $WORK/terrarium`) | `$D/terrain.pmtiles` | 25 s | 55 MB (format 2: 6.6 MB) |
| 5 | Overlays | `python3 tools/extract_overlays.py region.osm.pbf $D 10.70 46.30 11.60 46.85` | `$D/routes.geojson`, `trails.geojson`, `ways.geojson`, `lowways.geojson`, `trailnames.geojson`, `paths.geojson` | 2 min | ~53 MB (format 2: ~16 MB `overlays.pmtiles`) |
| 6 | POIs | `python3 tools/extract_pois.py region.osm.pbf $D 10.70 46.30 11.60 46.85` | `$D/pois.geojson` | 3 min | 1.8 MB |
| 6b | Addresses | `python3 tools/extract_addresses.py region.osm.pbf $D/addresses.sqlite 10.70 46.30 11.60 46.85` | `$D/addresses.sqlite` (SQLite: town, street, house, word; schema in the script) | 1 min | 2.5 MB |
| 7 | Contours | `python3 tools/build_contours.py terrain.pmtiles contours.pmtiles 10.70 46.30 11.60 46.85` (format 2: `aws` instead of `terrain.pmtiles`, plus `--cache $WORK/terrarium`) | `$D/contours.pmtiles` | 70 s | 3.2 MB |
| 8 | Styles (+ sprite) | `python3 tools/make_style.py --all` (sprite: `python3 tools/make_sprite.py`) | `out/<region>/styles/onpath*.json` | <1 s | ~64 KB each |
| 9 | Routing tiles | `curl -fL -C - -o segments/E10_N45.rd5 https://brouter.de/brouter/segments4/E10_N45.rd5` | `$D/segments/*.rd5` | ~10 s | 199 MB |
| 10 | Package | zip (`.pmtiles`/`.rd5` stored, GeoJSON deflated) + manifest + checksums | `onpath-data-<region>.zip` | 45 s | ~280 MB |

Whole run from cached inputs: about 20 min, most of it Planetiler; a re-run with nothing changed takes ~25 s (only the
zip is rebuilt). Zip without routing tiles (`--no-segments`): ~85 MB.
Peak memory: the Planetiler heap (`JAVA_XMX`, default 6g); temp disk a few GB plus the 1.4 GB Planetiler sources cache
(`work/planetiler-sources`).

Notes per step:
- **3 Planetiler** writes temporary files (`--tmpdir`) and caches the side data (`--download_dir`);
  the script runs it inside `work/tmp/` so nothing lands in the current folder. The OpenMapTiles
  profile keeps `name:de`, which the style prefers (`name:de` → `name_de` → `name`).
- **4 Terrain** downloads every tile z5–13 of the bbox (16 threads, 6 tries with back-off). It does not depend on
  the OSM data, so the script only rebuilds it when the bbox, the script or the format changes. Tile ranges treat
  the bbox's east/south edge as exclusive (a bbox ending exactly on a tile edge – a z10 cell – takes no extra
  column/row). Other modes: `--format 2` (= `--webp --round 0.25 --maxzoom 13`), `--cell 10/543/361` (only the
  cell's own tiles z10–max), `--cache DIR` (keep the AWS PNGs; contours read the same folder). WebP needs Pillow
  with WebP support (the normal wheels have it).
- **5 Overlays** do two passes over the PBF (relations, then ways with node locations, in memory –
  fine for regional extracts; for a whole country give the machine ≥ 16 GB).
- **7 Contours** read `terrain.pmtiles` (format 1, no extra download) or, with source `aws`, the original AWS
  z12/z13 PNGs (format 2: the shipped terrain stops at z12 but the 20 m lines need z13). Both give byte-identical
  tiles for the same bbox. One extra tile ring is read so lines run through to the neighbour.
- **8 Styles**: the script builds them from a copy of `tools/` in `work/tmp/stylebuild`, so a data build
  never changes the repo's bundled `app/src/main/assets/style/*.json`.

## 5. Where each map refinement lives

| Refinement | Data (pipeline) | Style (`tools/make_style.py` + modules) | App |
| --- | --- | --- | --- |
| **Trail names + route numbers** | `extract_overlays.py` → `trailnames.geojson`: `t="n"` trail name lines (German name: `name:de` or the German half of "DE - IT"; unnamed member ways get the hiking relation's name; same-name ways merged, simplified + Chaikin-smoothed; `tier` 1 = Waalweg/Höhenweg/≥2.5 km, 2 = normal, 3 = short or not a "…weg"; `len` m). `t="r"`: AVS route numbers of the way's hiking relations ("25", "24 · 25") | `tools/style_trail_names.py`: layers `trail-ref` (z14+, upright red numbers), `trail-name-t3/t2/t1` (z15/z14/z13, longer first) | optional, stripped by `OptionalSources` when missing |
| **Trail difficulty** | `trails.geojson`: `sac` 0–6 from `sac_scale`, `mtb` "0"–"6" from `mtb:scale`, `vis` 0–5 from `trail_visibility` (see "Way quality fields") | `trails-*` layers: rhythm by SAC (solid / dots / dot-dash), faint trails sparser + lighter, no underlay; `trails-sac-label` (T, hiking), `trails-mtb-label` (S, MTB) | required |
| **Paths and tracks** | `paths.geojson`: every path / footway / bridleway / track (+ ways with sac_scale), exact geometry; `k` t/p, `sac`, `vis`, `st` (steps), `tt` (tracktype), `pv` (paved track) | `paths-own` (black line), `track-own-single` (< z14.5 brown dashed), `track-own-compact/medium/loose/soft` (two dotted brown edges, spacing by `tt`), `track-own-paved` (like a street) | optional; without it the base map's lines are drawn (`path-base`, `track-base` carry metadata `onpath:fallback-for: paths`, kept by `OptionalSources` only then) |
| **Way quality** | `ways.geojson`: `k`, `tt`, `surf`, `smooth` (see "Way quality fields") | `surface-loose-*` (bike activities) | optional, stripped by `OptionalSources` when missing; toggled per activity (`MapController.setOverlay`) |
| **Route bands** | `routes.geojson`: route relations `hiking/foot` → `hike`, `bicycle` → `bike`, `mtb` → `mtb`, **merged per kind into continuous lines** (the band is transparent); major routes (net ≥ 2) again as original pieces with `majoronly`, `ref`, `name`, `net` | `route_bands()`: transparent band #168403 at 40 % **below** roads/paths/trails (excludes `majoronly`); pink highlight + name from the `majoronly` pieces; ids `routes-hike/-bike/-mtb` | toggled per activity (`MapController`) |
| **POIs + tiers** | `extract_pois.py`: kinds from `classify()`, ways/areas → representative point; **bus de-dup**: same-name stops within 40 m merged to their midpoint (`MERGE_KINDS`) | `POI_TIERS` in `make_style.py` (zoom per tier); sort key = kind rank, named first, then the fixed per-POI priority `pr` (`extract_pois.priority()`: tag importance + position tie-break – the same POI wins at every zoom and in every tile; cell schema 4); see `docs/poi-categories.md` | Settings filter wraps every `poi-*` layer filter; tap lookup |
| **Railways + stations** | rails from base tiles (`transportation` class `rail`); stations = POI kind `train` (railway station/halt, no subway/funicular/tourist) | `rail-casing`, `rail` (from z8), `rail-hatch` (z12); `poi-station` top POI layer, icon z10, name z11 (`station.*` tokens) | station follows the POI filter (`train`) |
| **Sprite (POI icons)** | `tools/make_sprite.py` + `tools/icons/*.svg` → `app/src/main/assets/sprites/onpath{,@2x}.{json,png}` | `"sprite": "asset://sprites/onpath"`, images `poi-<kind>`, `poi-<kind>-small` | **APK asset** – a new kind/icon needs a new app build |
| **Design tokens** | `tools/themes/classic.json` (the one style; rationale `docs/design/map-colour-analysis.md`), read by `tools/style_theme.py` | `make_style.py` → `onpath.json` | bundled in APK; `styles/` override in the data folder wins (`StyleLoader`); extra themes only as overrides |
| **Ground symbols** | `tools/make_sprite.py` `PATTERNS` (wetland, farmland, rock, sand tiles in the sprite) | `landcover-<cls>-pattern` (fill-pattern, z14+) | bundled sprite |
| **Contours** | `build_contours.py`: 50 m lines at z12, 20 m at z13 (MVT layer `contour`, props `ele`, `idx`=1 every 100 m) | `contour-*` layers | optional, toggle in Settings |
| **Hillshade / 3-D relief** | `terrain.pmtiles` (Terrarium) | `hillshade.*` tokens | required |
| **Base map** | Planetiler OpenMapTiles z0–14 | land cover, water, roads, paths, labels (German) | required |

### Way quality fields (stable names – other code may read them)
`trails.geojson` and `ways.geojson` keep a near-exact geometry (0.5 m simplification, 5 decimals, source
`maxzoom` 16 / `tolerance` 0.25) because they are drawn right over the base map's own path / track lines; a coarser
simplification shows as a second line beside the path at z17+.

| File | Key | Values | From OSM |
| --- | --- | --- | --- |
| trails | `sac` | 0 none, 1 hiking … 6 difficult_alpine_hiking (always present) | `sac_scale` |
| trails | `mtb` | "0" … "6" (first character, so "2+" → "2") | `mtb:scale` |
| trails | `vis` | 0 excellent, 1 good, 2 intermediate, 3 bad, 4 horrible, 5 no (only if tagged) | `trail_visibility` |
| ways | `k` | "t" track, "p" path / footway / bridleway, "c" cycleway | `highway` |
| ways | `tt` | 1–5 (tracks only) | `tracktype=gradeN` |
| ways | `surf` | 1 paved (asphalt, concrete, paving_stones, sett, …), 2 compact (compacted, fine_gravel), 3 gravel / stony (gravel, pebblestone, rock, stone, scree), 4 natural soft (dirt, ground, earth, mud, grass, sand, woodchips, grass_paver) – only if tagged; generic `unpaved` is left out | `surface` |
| ways | `smooth` | 0 excellent, 1 good, 2 intermediate, 3 bad, 4 very_bad, 5 horrible, 6 very_horrible, 7 impassable (only if tagged) | `smoothness` |

`trails.geojson` holds ways with `sac`, `mtb` or `vis` ≥ 3. `ways.geojson` holds track / path / footway /
cycleway / bridleway ways (no sidewalks / crossings) with a tracktype, `surf` ≥ 3 or `smooth` ≥ 3 – ways the map
draws differently; it does not list every surface.

## 5b. Overlays as vector tiles (format 2)

`tools/build_region.sh --format 2` and the cell builder (`tools/cells/build_cell.sh`) run:

```
python3 tools/extract_overlays.py region.osm.pbf OUT bbox… --no-geojson --tiles TILES --smooth \
  --wayclass tools/routing/wayclass/build/wayclass.jar --profiles app/src/main/assets/brouter   # *.ndjson per layer
tools/build_overlays.sh TILES overlays.pmtiles [--clip minlon,minlat,maxlon,maxlat] [--extra contours.pmtiles]
java -jar planetiler.jar … --exclude_layers=housenumber,poi,aeroway,aerodrome_label --languages=de
tools/trim_base.sh base-raw.pmtiles base.pmtiles      # tile-join -j: no class path/track/minor/service lines at z>=13
                                                      # (names stay), no park name points
```

`build_overlays.sh` runs tippecanoe once per layer (`-r1 --no-feature-limit --no-tile-size-limit
--simplify-only-low-zooms --buffer=8`, extent 4096 = 0.4 m grid at z14) and joins them with `tile-join`. A cell build
passes its buffered bbox as `--clip` and keeps only its own z ≥ 10 tiles (`tools/cells/cells.py tiles`).
Empty is fine (coast / sea cells): a layer without features is left out, no feature at all gives an archive without
tiles (`cells.py empty-overlays`), and a cell that owns none of the tiles (all data in its buffer) gets a valid empty
file from `cells.py tiles` – never a failed cell (`test_extract_overlays.EmptyOverlays`).
Contours stay in `contours.pmtiles`; `--extra contours.pmtiles` joins them as layer `contour` once the style reads them
from `overlays`.

**Schema of `overlays.pmtiles`** (one source-layer per former GeoJSON file; props as in section 5 unless listed;
"schema N" = the cell schema that added a field – older cells lack it):

| Layer | Zooms | Content |
| --- | --- | --- |
| `paths` | 11–12 | former `lowways.geojson`: every path / track coarse (~8 m), only `k` "t" / "p" and the town flag `u` (schema 6) |
| `paths` | 13–14 | every way of `paths.geojson` with its props (`k` t/p, `sac`, `vis`, `st`, `tt`, `pv`) **plus** ways the style used to read from the base map, `k` = "x" (never drawn as a path line): cycleways, steps, pedestrian streets / areas, sidewalks / crossings, via ferratas, roads with cycle lanes or `oneway:bicycle`. Extra props (only when set): `sub` OSM highway unless path / track (footway, bridleway, cycleway, steps, pedestrian, via_ferrata, or a road class), `tn` tunnel – from schema 7 `t` a real underpass (any tunnel value but building_passage, or `layer` < 0 on a way that is no bridge; by the tag alone, no check of a road / railway above) or `p` a building passage (tunnel=building_passage, or covered=yes / indoor=yes without a tunnel tag or negative layer – a tunnel tag wins: the Hilden station underpass is tunnel=yes + indoor=yes); before schema 7 `tn` 1 for any tunnel. `ac` 1 access=no/private, `foot` / `bicycle` (OSM values), `uv` 1 unpaved cycleway (OpenMapTiles' unpaved list), `ow` 1 / −1 oneway, `owb` oneway:bicycle (0 no, 1 yes, −1), `cwl` / `cwr` cycle infrastructure left / right (`l` lane, `t` track, `s` shared lane, `b` bus lane, `o` opposite), `vf` via ferrata (via_ferrata_scale 1–6, 0 = not graded), `mtb` 1–6 mtb:scale (number), `ar` 1 area=yes (pedestrian square outline; schema 6), `br` 1 bridge (OSM `bridge` other than no; schema 7: a town footbridge stays above the streets), `fw` on hidden footways (schema 7): `s` sidewalk, `c` crossing, `t` traffic island (footway=traffic_island is hidden like a sidewalk). **Towns (schema 6):** `u` 1 built-up land / 2 town green (park, cemetery, allotments …) on footways, paths, bridleways, cycleways, steps and pedestrian ways – never on tracks or graded trails (T2+, faint); `k` = "l" link pieces: the hidden sidewalk / crossing chain (≤ 30 m) from a loose path end to the nearest drawn way, with the path's `u` (`extract_overlays.py` `TownIndex`, `link_pieces`; `docs/design/map-colour-analysis.md` "Quiet towns") |
| `streets` | 13–14 | small streets, smoothed: OpenMapTiles classes `minor` (highway residential, living_street, unclassified, road) and `service` – the trimmed base map has none at z13–14; tertiary and bigger stay in the base map. OpenMapTiles attribute names so the style keeps its filters: `class`, `brunnel` bridge / tunnel, `service` (OSM value), `access` "no" (access no / private), `oneway` 1 / −1, `foot` / `bicycle`. Driveways / parking aisles / drive-throughs only at z14. `u` 1 = a town street (built-up land, schema 6). `bs` 1 = bicycle street (`bicycle_road=yes` or `cyclestreet=yes`, schema 7: the bike map draws it as a bike way). Street names stay in the base map's `transportation_name`. Optional (a cell without streets has no such layer) |
| `paths`, `streets` | 13–14 | **router classes** (with `extract_overlays.py --wayclass`, cell schema 3+, with the tuned bike profiles from schema 5; `docs/map-style-notes.md` "Router classes"): `ch` hike, `ct` Gravelbike (trekking.brf), `cf` Bike + E-bike (touring.brf), `cm` MTB + E-MTB, each 0 good / 1 possible / 2 forbidden; `cr` 1 / −1 bikes may ride only along / against the line |
| `areas` | 14 | **street areas** (schema 7; the style draws them from z16, over-zoomed): polygons simplified ~0.5 m, pieces under 2 m² left out; `a` = `foot` (area:highway footway / pedestrian / path / sidewalk / steps / cycleway; highway footway / path / cycleway + area=yes), `square` (highway=pedestrian + area=yes, place=square), `island` (area:highway=traffic_island, traffic_calming=island), `platform` (area:highway / highway=platform, public_transport=platform + area=yes), `bridge` (man_made=bridge). Optional (no file when the cell has none) |
| `barriers` | 14 | barrier nodes that block at least one activity (`--wayclass`): `b` mask 1 hike, 2 trekking, 4 touring, 8 MTB. Optional |
| `trails` | 13–14 | as `trails.geojson` |
| `ways` | 13–14 | as `ways.geojson` |
| `routes` | 9–14 | as `routes.geojson` (empty `ref` / `name` dropped); hiking pieces split by SAC grade: `sac` 1–6 where graded, `hx` 1 where the hiking profile forbids the way (`--wayclass`) – the app greys the band above the user's T level. **Bike (schema 7):** cycle routes only of the networks `lcn` / `rcn` / `ncn` / `icn` (relations with `network=bcn`, `bicycle` or none are left out; the router's route pseudo-tags are unchanged); label lines `lb` 1 (+ `majoronly` 1, `name`, `ref`, no `net`): for every way whose best-ranked *named* cycle route is not already named by its `majoronly` piece (a local route such as "Radweg Rund um Hilden", or a named route under an unnamed regional one), merged per name; names of whole networks ("Radverkehrsnetz …", "… Restnetz") left out. The highlight (`net`) still comes from the highest-ranked route |
| `trailnames` | 13–14 | as `trailnames.geojson` (the app's search reads them from here when the GeoJSON is missing) |
| `routelines` | 10–14 | **schema 8, every cell** (`extract_overlays.py` writes it by default, `--no-all-routes` only for comparisons / tests): every signed route relation whole, one line per relation – `kind`, `name`, `ref`, `net`, `rid` (relation id). `routes` keeps one route per way and kind (band + highlight), so a local route on the ways of a bigger one (a Traumpfad on the Moselsteig) has no named piece there. Not drawn by the style (no local route names on the map); read by `tools/suggest-poc` (`named.py`) |
| (`contour`) | 12–13 | only with `--extra contours.pmtiles` (see above) |

**Smoothing (`--smooth`, default for format 2):** every bend ≥ 15°
(`--smooth-angle`) of a path / track / cycleway / steps / pedestrian way (or any way with `sac_scale`) and, in
format 2, of every small street (layer `streets`) becomes a short quadratic curve that stays within 3 m
(`--smooth-dev`) of the OSM line (cut ≤ 45 % of each leg, ≤ 20 m). Way ends and junction nodes (shared with
any other highway – also where a small street meets a base-map road) stay exact, so the network stays connected and
small streets still meet the unsmoothed tertiary+ roads; a way is smoothed whole before any clipping, so neighbouring
cells compute the same line. Tertiary and bigger roads are not smoothed (the base map draws them). Route bands use the
same 0.5 m / smoothed geometry as the way below them, so the band stays on the path. Smoothed lines keep 6 decimals.

**Towns and path links (schema 6).** `extract_overlays.py` reads the extract once more with osmium's area
assembly (landuse / leisure / natural / amenity areas only) and the centre of every building way, before the way pass.
Built-up = residential / commercial / retail / industrial / garages / railway / education landuse or a school /
university / college / hospital / kindergarten area, grown by 25 m, or ≥ 8 buildings in the 3 × 3 squares of 40 m
around a point; forests, meadows, farmland, orchards, vineyards, scrub, heath, grassland, wetland and golf courses win
(no `u`); parks, gardens, playgrounds, pitches, stadiums, cemeteries, allotments, recreation grounds give `u` 2. A way
is judged at the middle of its line. Links: Dijkstra over the sidewalk / crossing graph from every path end that touches
no other drawn way, up to 30 m, to the first node of another drawn way; skipped when the chain is longer than 1.6 × the
straight gap, when the path piece is shorter than 20 m, or when the end node is another loose path end. Cost: about
70 s and 1.5 GB peak for the overlay step of two town cells.

**Sidewalk fragments (schema 7).** A town footway / path (`u` 1) shorter than 25 m, without
a name, that touches no other drawn way at either end (a stub of the sidewalk network across a traffic island or a
corner, untagged as sidewalk) is written as `k` "x" like a sidewalk and gets no link pieces; footway=traffic_island
ways are hidden like sidewalks / crossings. Not hidden: a short piece on which another drawn path ends, also in its
middle – hidden, it would leave that path hanging as a stub without a link.

**Suggest file (cell layer `suggest`, schema 9).** Not a source-layer: a file `suggest.bin` per format-2 cell for
the tour suggestions (`tools/build_suggest.py`, reader `tools/suggest_file.py`, design
`docs/design/tour-suggestions.md`) – land grid, heights, place names, signed routes, lakes, sights from the cell's
own `base` / `overlays` / `pois` / `terrain`, and the signed loops in walking order from the cell's cut. Step `suggest`
in `build_cell.sh` after terrain; rebuilt with any of those layers (`cells.py LAYER_INPUTS`). Median ~0.2 MB; 13 s,
~300 MB in the builder image. Not used by `build_region.sh` (cells only); no style or released app reads it.

Token reference and the "why" of the look: `docs/map-style-notes.md`. POI kinds: `docs/poi-categories.md`,
`docs/poi-integration.md`.

## 6. Output layout and the phone

```
out/<region>/
  onpath-data/                  ← exactly the phone's data folder
    base.pmtiles  terrain.pmtiles  contours.pmtiles
    routes.geojson  trails.geojson  ways.geojson  trailnames.geojson  pois.geojson
    (format 2: overlays.pmtiles instead of the overlay .geojson files; package.json / manifest "format": 2)
    segments/E10_N45.rd5        (not with --no-segments)
    styles/onpath*.json         (only with --with-styles)
  onpath-data-<region>.zip      ← the same, under "onpath-data/" in the zip
  manifest.json                 ← region, bbox, build date, OSM date, tool versions, per-file bytes + sha256
  SHA256SUMS                    ← `sha256sum -c SHA256SUMS` (run inside out/<region>/)
  styles/onpath*.json           ← always built, for pushing a new look without new data
```

Defaults are `./out/<region>` and `./work` relative to the current folder – run the script from outside
the repo (or pass `--out` / `--work`), so map data never ends up next to tracked files.

`manifest.json` is deliberately not inside the zip: the importer only accepts known file types and
would list it as "skipped".

How a region package reaches the phone (data folder `/sdcard/Android/data/com.onpath.app/files/onpath/`):
1. **Zip import on the phone** (no computer): copy the zip to the phone (download, chat app, USB), then
   *missing-data screen → "Import map data (.zip) from this phone"* or *Settings → Import*.
   `data/DataImporter.kt` maps entries by name only: `*.rd5` → `segments/`, `*.pmtiles` / `*.geojson`
   → top level, `styles/*.json` or `onpath*.json` → `styles/`; everything else is skipped. Each file is
   written to a temp file and renamed when complete, free space is checked first. Single files
   (e.g. just a new `pois.geojson` or a style override `onpath-<name>.json`) can be imported the same way.
2. **adb push**: `adb push out/<region>/onpath-data/. /sdcard/Android/data/com.onpath.app/files/onpath/`
3. **Routing tiles from brouter.de on the phone**: missing-data screen → "Download routing data
   (≈ 200 MB, Wi-Fi)" (`data/SegmentDownloader.kt`, resumable). That is why `--no-segments` packages
   are fine and much smaller.

## 7. Add a new map area (production)

New areas are built on donald and uploaded straight into the production bucket; they never go through the test
server. Map areas a user asks for are still built on demand by the map server (`docs/design/map-hosting.md`).

1. **Area folder** under `~/onpath-cells-work/<area>/`: `cells.txt` (z10 ids) and `packages.txt` (z7 region packages),
   from `python3 -I tools/dev/area_cells.py <natural_earth_vector.sqlite> <ISO3> --packages` (see the script header).
2. **Build without upload:**
   `systemd-run --user --unit onpath-map-builder tools/dev/map_builder.py --local <DIR> ~/onpath-cells-work/<area>`.
   Same builder image, pipeline pin and checks as the server; it paces itself by free memory, load and disk.
   Status in `<state dir>/status.txt`; options and signals in the script header.
3. **Upload** (owner's production key, `~/.config/onpath/r2-production.env`):
   `python3 -I tools/dev/upload_maps_to_production.py <DIR> --env-file <F>` lists what would go up (dry run);
   add `--write --i-am-chriss-copying-to-production` to upload. Only new areas: one that production already has is
   left as it is. Every file is checked against its manifest and `current.json` goes up last, so a broken upload never
   shows half an area.

A region package for a new bbox (development only): pick a bbox (`minlon,minlat,maxlon,maxlat`) and an extract that
covers it, run `tools/build_region.sh <name> <bbox> <osm-url>`, check the log and `out/<name>/manifest.json`. Keep it
regional: Planetiler, overlays and terrain scale with the area. Routing tiles follow automatically (all 5° tiles the
bbox touches).

## 8. Change the look

1. Edit tokens in `tools/themes/classic.json` (or add `tools/themes/<new>.json` with
   `"extends": "classic"` and a few overrides). Layer structure/order is in `tools/make_style.py`,
   trail-name labels in `tools/style_trail_names.py`.
2. `python3 tools/make_style.py --all` → `app/src/main/assets/style/onpath*.json` (bundled in the next
   APK). Check with the headless MapLibre harness (`docs/map-style-notes.md` "Checking the style without a phone").
3. To update phones **without a new APK**: push the style files into the data folder's `styles/`
   (`adb push app/src/main/assets/style/onpath.json /sdcard/Android/data/com.onpath.app/files/onpath/styles/`)
   or import the `.json` file on the phone (Settings → Import). The override wins over the bundled
   style – delete it again to go back to the APK's style. `build_region.sh` also writes
   `out/<region>/styles/` and, with `--with-styles`, puts them into the zip.
4. New POI kinds or icons: also `tools/make_sprite.py` (`--sprite` in the script) – the sprite is an APK
   asset, so this needs an app build; add the kind to `poi/PoiKinds.kt` too.

## 9. Region builds on a server

For whole-region zips (`build_region.sh`) on a Linux server; map areas for users come from section 7 and the map
server.

**Machine:** for regional packages 4 vCPU, 8–16 GB RAM and 80+ GB disk (test region ≈ 20 min). For whole countries:
8+ cores, 32–64 GB RAM, NVMe 250 GB+, `JAVA_XMX=24g`; the Python overlay/POI passes keep node locations in memory,
so RAM matters more than cores.

**Setup (Ubuntu 24.04):**
```bash
apt update && apt install -y openjdk-21-jre-headless python3 python3-venv curl unzip git libcairo2
useradd -m onpath && su - onpath
git clone https://github.com/happychriss/onpath.git
python3 -m venv ~/venv && ~/venv/bin/pip install osmium shapely pmtiles numpy pillow contourpy mapbox-vector-tile cairosvg
echo 'export PATH=$HOME/venv/bin:$PATH' >> ~/.profile
mkdir -p ~/work /srv/onpath
```

**Run (one region):**
```bash
cd ~/onpath && git pull --ff-only
WORK=~/work tools/build_region.sh south-tyrol --out /srv/onpath/south-tyrol
```

**Monthly cron** (`crontab -e` as user `onpath`; first Sunday 03:17, one region after another):
```cron
17 3 1-7 * 0  cd $HOME/onpath && git pull -q --ff-only && . $HOME/.profile && \
  for r in "south-tyrol" ; do WORK=$HOME/work tools/build_region.sh "$r" --out /srv/onpath/$r || echo "FAILED $r"; done \
  >> $HOME/work/cron.log 2>&1
```
The OSM extract is re-downloaded only when older than `OSM_MAX_AGE_DAYS` (6) and changed on the server; rd5 tiles
after `SEGMENTS_MAX_AGE_DAYS` (30); Planetiler's 1.4 GB side data is kept in `work/planetiler-sources`. The zip is
replaced atomically (written as `.tmp`, then renamed). Verify with `cd /srv/onpath/<region> && sha256sum -c SHA256SUMS`.
The app's importer does not check the checksums.

## 9b. Overview map (in the APK, optional)

The app ships one small **world overview** so a place without downloaded data is never blank at low zoom
(`docs/design/map-cells.md`). `tools/build_overview.sh [OUT_DIR]` builds two files into `OUT_DIR/overview/` (plus
`OUT_DIR/SHA256SUMS`), without any OSM download:

| File | What | Built by |
| --- | --- | --- |
| `base.pmtiles` | World z0–5, OpenMapTiles schema (like the cells, one style): coast, oceans, big lakes and rivers, ice, urban areas, borders, country and city names (Natural Earth 1:10 m); ~2.8 MB | Planetiler OpenMapTiles on an **empty** OSM file (`--bounds=world --maxzoom=5 --languages=de`: only Natural Earth + water polygons from its sources), then `tools/overview_merge.py` |
| `hillshade.pmtiles` | Pre-rendered hill shade of the world z0–7 (raster, WebP lossy q60, opaque: shade composited onto the style background; sea / flat tiles left out); ~11.5 MB | `tools/build_hillshade.py OUT --maxzoom 7 --quality 60 --cache $WORK/terrarium` (`--workers 4`, niced; BLAS threads 1) |

Together ~14 MB (budget for the APK: ≤ ~15 MB). Build time: Planetiler ~1 min, `overview_merge.py` ~10 s, hill shade
~4 min (~14 000 AWS tiles, cached in `WORK/terrarium`).

`tools/overview_merge.py` fills what the empty-OSM run leaves out: the `place` layer (Natural Earth countries and
populated places with OpenMapTiles' attributes `class` country / city, `rank` = NE scalerank + 1 resp. labelrank,
`capital` 2 / 4, `name`, `name:de`, `iso_a2`; a place goes into tiles from its NE `min_zoom` − 2 on, so the z5 tiles
carry what the over-zoomed views up to z9 need) and, because OpenMapTiles takes borders from OSM from z5 and lakes /
rivers / land use from z6, copies the last Natural Earth level of those layers into the deeper tiles (z5 borders from
z4; with `BASE_MAXZOOM=6` also z6 water, rivers, land use from z5).

**Why pre-rendered relief:** MapLibre draws an over-zoomed raster-dem with seams at tile edges, blurry magnified DEM
and tone blocks between parent and child tiles. `build_hillshade.py` shades with MapLibre's own hillshade formula and
the style's two hillshade layers, from a DEM block with a border from the 8 neighbours, blurred 1.5 px, one
exaggeration for all zooms and a per-level gain (parent / child within 1 grey level), and edge-aligned texels (first /
last texel = shade exactly on the tile edge, as in the neighbour – MapLibre clamps raster textures at tile edges).
Known: WebP lossy moves the edge texels by ~3–4 grey levels at q60, so a very faint line can remain at tile edges when
magnified 4× and more. The app draws it as one `raster` layer right above the background at every zoom
(map/Overview.kt), calmer from z10 outside downloaded areas; Natural Earth land cover above it is 60 % opaque, urban
areas are not drawn. Real detail at z6–9 (roads, OSM lakes, towns) would need an OpenMapTiles planet run, far too big
for the APK; region packages and cells bring that detail where the user plans.

What the user sees: z0–5 a normal small-scale map (countries, capitals and big cities from z4, coast, lakes, relief);
z6–9 the same data over-zoomed (generalised coast and borders, city names, no roads), relief up to z7 then magnified;
from z10 the downloaded cells, and outside them the overview goes on underneath (relief, water, borders – no labels),
covered where cells are.

Place labels zoomed out (style, `tools/make_style.py`): countries z2–6 (not micro-states), capitals and big cities
z4–5 (`rank` ≤ 3, or capital with `rank` ≤ 6), every city from z6, towns from z8; `symbol-sort-key` = rank, so the
bigger place wins a collision.

App side (`map/Overview.kt`, called by `StyleLoader`): the APK includes the files only when built with
`-Ponpath.overviewAssets=OUT_DIR` (or env `ONPATH_OVERVIEW_ASSETS`) – map data is not committed; without it the
style is unchanged. With it, every `base` / `terrain` layer that starts below z10 gets a copy `<id>~overview` on
source `overview` / `overview-terrain` (`pmtiles://asset://overview/…`, zoom range from the file headers, so MapLibre
over-zooms the last level) drawn below z10, and the original starts at z10. MapLibre cannot draw a layer only where
another source has no data, so the split is by zoom: no doubled hill shade, lines or labels, and cells (z ≥ 10 only)
fit exactly. From z10 the overview's fills, lines and relief go on underneath (`<id>~under`, no labels), and an opaque
fill in the background colour (`detail-cover`, GeoJSON of the installed cells' / region package's boxes) hides them
where the detailed map is – so outside the downloaded areas the map is never empty beige.
`hillshade.pmtiles` (when bundled) replaces the DEM copies by one `raster` layer `hillshade~overview` right above the
background. PMTiles assets are stored uncompressed (`noCompress`): MapLibre's `AssetManagerFileSource`
reads byte ranges with `AAsset_seek64`, which would otherwise inflate from the start for every tile.

**Release builds** (`.github/workflows/release.yml`, step "Overview map"): the files live in a versioned folder in R2
(`overview/<date>/`: `base.pmtiles`, `hillshade.pmtiles`, `SHA256SUMS`, uploaded by hand); the repository variable
`ONPATH_OVERVIEW_URL` (folder URL ending in `/`) points at it. The workflow downloads the three files, checks the
hashes and sets `ONPATH_OVERVIEW_ASSETS`; without the variable the APK has no overview (warning in the run). A new
overview = a new folder + a new variable value; old APKs are unaffected.

**Region packages (z7–9, `docs/design/map-cells.md`):** where the user has map cells, a package per z7 tile
(`tools/cells/build_package.sh`, ~3 MB: OpenMapTiles z7–9 without farmland, long-distance routes, the same
pre-rendered relief for z7–9) gives the region view the overview cannot; the overview stays for z0–6 and everywhere
else. `map_builder.py` builds them from the area's `packages.txt` (section 7).

## 10. Troubleshooting

- *Step skipped although data changed*: run with `--force` (or delete the output file). Outputs are
  rebuilt automatically when the OSM file, the tool script or the bbox changes.
- *Download interrupted*: just re-run – downloads resume (`.part` file); a partial file of an older
  server version is discarded.
- *Planetiler fails*: see `work/logs/<region>/planetiler.log`; usually RAM (`JAVA_XMX`) or disk.
- *No network for the inputs*: `--skip-download` uses only the cache (`work/`), plus `OSM_FILE=…`,
  `PLANETILER_JAR=…`, `PLANETILER_SOURCES=…` to point at existing files.
- *Phone shows the old look*: an old `styles/` override in the data folder wins over the APK style.
