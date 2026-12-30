#!/usr/bin/env bash
# Build the world overview map shipped in the APK (docs/design/map-cells.md, docs/map-pipeline.md §9b):
#   overview/base.pmtiles     world z0-$BASE_MAXZOOM, OpenMapTiles schema (like the cells, one style): coast, oceans,
#                             big lakes and rivers, ice, borders, country and city names – Natural Earth + water
#                             polygons only (Planetiler on an EMPTY OSM file), places added by overview_merge.py
#   overview/hillshade.pmtiles  pre-rendered hill shade of the world z0-$HILLSHADE_MAXZOOM (raster, WebP lossy, the style's
#                             two hillshade layers composited onto its background; tools/build_hillshade.py) – not a
#                             raster-dem: MapLibre draws over-zoomed DEM tiles with seams at tile edges and blurry relief
# The app draws them below zoom 10 (map/Overview.kt), over-zoomed past their last level; cells draw from zoom 10.
# No OSM download: a world OSM run (planet, ~80 GB) is far beyond the APK budget anyway (§9b).
#
#   tools/build_overview.sh [OUT_DIR]          default ./overview-assets  ->  OUT_DIR/overview/*.pmtiles
#   then build the app with  ./gradlew assembleDebug -Ponpath.overviewAssets=OUT_DIR
#   release builds: upload OUT_DIR/overview/{base,hillshade}.pmtiles + OUT_DIR/{SHA256SUMS,SOURCES.txt} to a new R2 folder overview/<date>/
#   and point the repository variable ONPATH_OVERVIEW_URL at it (.github/workflows/release.yml downloads them)
#
# Needs Java 21 and python3 with mapbox-vector-tile, shapely, pmtiles, osmium, numpy, pillow (the pipeline venv).
# Env:
#   WORK=./work                      caches: planetiler jar + sources (Natural Earth, water polygons ~1 GB), AWS tiles
#   PLANETILER_JAR, PLANETILER_SOURCES, PLANETILER_VERSION=0.10.2, JAVA_XMX=4g
#   BASE_MAXZOOM=5  HILLSHADE_MAXZOOM=7  HILLSHADE_QUALITY=60   (sizes and the choice: docs/map-pipeline.md §9b)
set -euo pipefail

TOOLS=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
OUT=$(mkdir -p "${1:-./overview-assets}/overview" && cd "${1:-./overview-assets}" && pwd)
WORK=$(mkdir -p "${WORK:-./work}" && cd "${WORK:-./work}" && pwd)
PLANETILER_VERSION=${PLANETILER_VERSION:-0.10.2}
PLANETILER_JAR=${PLANETILER_JAR:-$WORK/planetiler-$PLANETILER_VERSION.jar}
PLANETILER_SOURCES=${PLANETILER_SOURCES:-$WORK/planetiler-sources}
JAVA_XMX=${JAVA_XMX:-4g}
BASE_MAXZOOM=${BASE_MAXZOOM:-5}
HILLSHADE_MAXZOOM=${HILLSHADE_MAXZOOM:-7}
HILLSHADE_QUALITY=${HILLSHADE_QUALITY:-60}
log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }
mkdir -p "$WORK/tmp" "$PLANETILER_SOURCES"

if [ ! -s "$PLANETILER_JAR" ]; then
  curl -fL -o "$PLANETILER_JAR.part" \
    "https://github.com/onthegomap/planetiler/releases/download/v$PLANETILER_VERSION/planetiler.jar"
  mv -f "$PLANETILER_JAR.part" "$PLANETILER_JAR"
fi

log "base z0-$BASE_MAXZOOM (Planetiler on an empty OSM file: Natural Earth + water polygons)"
rm -f "$WORK/tmp/empty.osm.pbf"  # osmium does not overwrite
python3 -c 'import osmium, sys; osmium.SimpleWriter(sys.argv[1]).close()' "$WORK/tmp/empty.osm.pbf"
# layers the style never reads are left out (docs/design/map-data-size.md); the names come from overview_merge.py
( cd "$WORK/tmp" && java -Xmx"$JAVA_XMX" -jar "$PLANETILER_JAR" --osm-path="$WORK/tmp/empty.osm.pbf" \
    --output="$WORK/tmp/overview-raw.pmtiles" --download --download_dir="$PLANETILER_SOURCES" \
    --tmpdir="$WORK/tmp/planetiler-overview" --bounds=world --maxzoom="$BASE_MAXZOOM" \
    --exclude_layers=housenumber,poi,aeroway,aerodrome_label,building --languages=de --force )
rm -rf "$WORK/tmp/planetiler-overview"
NE="$WORK/tmp/natural_earth_vector.sqlite"
[ -s "$NE" ] || unzip -o -j -q "$PLANETILER_SOURCES/natural_earth_vector.sqlite.zip" '*natural_earth_vector.sqlite' -d "$WORK/tmp"
log "base: places (+ z6+ borders / lakes / rivers when BASE_MAXZOOM > 5)"
for f in cities500.zip alternateNamesV2.zip countryInfo.txt; do  # the towns' local names (overview_names.py); -R: GeoNames' own date
  [ -s "$PLANETILER_SOURCES/geonames/$f" ] || curl -fR --create-dirs -o "$PLANETILER_SOURCES/geonames/$f" "https://download.geonames.org/export/dump/$f"
done
python3 "$TOOLS/overview_merge.py" "$WORK/tmp/overview-raw.pmtiles" "$NE" "$OUT/overview/base.pmtiles" --geonames "$PLANETILER_SOURCES/geonames"

log "hill shade z0-$HILLSHADE_MAXZOOM (pre-rendered, WebP lossy q$HILLSHADE_QUALITY)"
rm -f "$OUT/overview/terrain.pmtiles"  # the raster-dem of older overviews: no longer shipped
python3 "$TOOLS/build_hillshade.py" "$OUT/overview/hillshade.pmtiles" --maxzoom "$HILLSHADE_MAXZOOM" \
  --quality "$HILLSHADE_QUALITY" --cache "$WORK/terrarium"

# what the map was built from: the coast is OpenStreetMap data (ODbL), so its date is kept beside the files
python3 "$TOOLS/overview_sources.py" "$PLANETILER_SOURCES" "$PLANETILER_VERSION" "$OUT/SOURCES.txt"
( cd "$OUT/overview" && sha256sum base.pmtiles hillshade.pmtiles > ../SHA256SUMS )  # outside overview/: not an APK asset
du -h "$OUT"/overview/*.pmtiles
log "OK – build the app with -Ponpath.overviewAssets=$OUT"
