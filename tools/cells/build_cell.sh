#!/usr/bin/env bash
# Build one map cell (z10 tile) – docs/design/map-cells.md (format 1), §18 (format 2); usage in
# tools/cells/README.md.
#
#   tools/cells/build_cell.sh Z X Y            e.g. 10 543 361 (Meran)
#   tools/cells/build_cell.sh 7 X Y            a region package (z7-9 of a z7 tile): tools/cells/build_package.sh
#
# Env (defaults fit the Docker image, paths inside the container):
#   FORMAT=2                 cell format: 2 (default; docs/design/map-data-size.md) or 1 (GeoJSON overlays, PNG terrain)
#   SRC_PBF=/data/work/osm/trentino_alto_adige-latest.osm.pbf   regional extract(s) covering cell + buffer; several
#                            space-separated (a border cell: austria + italy/nord-est) are cut one by one and merged
#   CUT=raw                  raw: cut each source as it is, then renumber the small cut (any number of sources)
#                            renumbered: renumber the whole source first (one source only; low-memory machines)
#   DATA_ROOT=/data          store root: cells are written to $DATA_ROOT/cells/f$FORMAT/Z/X/Y/<osm_date>/
#   WORK=/data/work          caches (planetiler-sources, terrarium) and temp folder work/cells/Z-X-Y (deleted on success)
#   PLANETILER_JAR=/opt/planetiler.jar  PLANETILER_SOURCES=$WORK/planetiler-sources  JAVA_XMX=2g
#   TERRARIUM_CACHE=$WORK/terrarium   AWS Terrarium PNGs (format 2: terrain + contours read the same tiles)
#   TIPPECANOE=tippecanoe TILE_JOIN=tile-join   (format 2)
#   WAYCLASS_JAR=/opt/wayclass/wayclass.jar      (format 2) router classifier (tools/routing/wayclass/build.sh; the job
#                            image builds it); default: that path, else tools/routing/wayclass/build/wayclass.jar
#   BROUTER_PROFILES         lookups.dat + .brf the app routes with: app/src/main/assets/brouter in a checkout, else
#                            /opt/wayclass/brouter (job image)
#   BUFFER_KM=5              osmium cut buffer (complete features at the edge)
#   KEEP_WORK=1              keep the temp folder (raw unclipped files, for the seam check)
#   LAYERS="overlays pois"   partial rebuild (format 2, set by job_build.py – map-hosting.md): build only these
#                            layers (cells.py LAYER_SCHEMA: base overlays pois addresses terrain contours suggest); the
#   BASE_MANIFEST=<path>     cut runs only for base / overlays / pois / addresses / suggest. BASE_MANIFEST = the published version's
#                            manifest (same OSM date, else the build fails): the new manifest lists its other layers'
#                            files, and the version folder holds ONLY the rebuilt files – the job copies the rest
#                            from the published version in the store. Empty = the whole cell (default).
#   SUGGEST_FROM=<dir>       partial rebuild with the layer suggest: the published version's base.pmtiles,
#                            overlays.pmtiles, pois.geojson, terrain.pmtiles for those of them this run does not build
#                            (job_build.py fetches them; cells.py LAYER_INPUTS)
#   REBUILD=1                version number on the same OSM date + schema (set by job_build.py when that version is
#                            already published): N > 1 → version "<osm_date>.N-s<schema>" (cells.py version_name)
#
# Memory of the cut: osmium's smart strategy keeps bit sets over the whole id range – with today's OSM node ids
# (~13e9) that is ~4.0 GB for ANY raw source (measured: trentino 136 MB 8 s, alps 2.3 GB 62 s, both
# 3.9–4.1 GB peak; -s simple 2.2 GB but incomplete ways/relations), on dense ids (1..N) ~170 MB.
#   CUT=raw (default, cloud job, 8 GiB): each source is cut raw (~4 GB, reads the source sequentially – it can stay
#     on the bucket mount), several cuts are merged + reduced to the newest version of each object
#     (osmium time-filter), then the small cut is renumbered (~2 s, ~150 MB). Memory does not grow with the source.
#   CUT=renumbered (zo, OOM at 3 GB): renumber the whole source once (cached next to it until it changes; trentino
#     10 s / 290 MB, but alps 221 s / 2.5 GB + 4.3 GB of files), then cut from dense ids. One source only.
# POI ids are mapped back to OSM ids afterwards; the base map's feature ids are the renumbered ones (the app does
# not use them).
#
# Steps (each timed, peak RAM via /usr/bin/time; summary in <version>/build.json, not part of the manifest):
#   cut       osmium extract -b <cell + buffer> -s smart -S types=multipolygon,route,boundary (per source)
#   merge     several sources: osmium merge + time-filter (one version per object)
#   renumber  osmium renumber -i of the cut (CUT=raw) or of the whole source (CUT=renumbered, when it changed)
#   base      Planetiler z10-14, --bounds = cell; only the cell's own tiles are kept
#             format 2: --exclude_layers=housenumber,poi,aeroway,aerodrome_label --languages=de, then trim_base.sh
#   overlays  format 1: tools/extract_overlays.py on the buffered bbox (attributes from whole features), then clipped
#             format 2: extract_overlays.py --tiles --no-geojson --smooth --wayclass on the buffered bbox (router
#                       classes per way, barrier nodes, docs/map-style-notes.md "Router classes") -> build_overlays.sh
#                       (tippecanoe on the buffered data, --clip = buffered bbox) -> only the cell's own z>=10 tiles
#   pois      tools/extract_pois.py on the buffered bbox (bus-stop merge on the buffered set), then owner rule
#   addresses format 2: tools/extract_addresses.py --owner on the cut, bbox = cell -> addresses/10-X-Y.sqlite
#   terrain   format 1: build_terrain.py for cell + one z12 tile ring (z5-13 PNG), own z10-13 tiles kept
#             format 2: build_terrain.py --cell 10/X/Y --format 2 (WebP z10-13, own tiles only)
#   contours  format 1: build_contours.py from the ring terrain; format 2: build_contours.py aws (AWS z12/z13,
#             one tile ring read); own tiles kept; format 2 keeps contours.pmtiles separate (same file as the region)
#   suggest   format 2: tools/build_suggest.py – suggest.bin from the cell's own base / overlays / pois / terrain and the
#             cut (signed loops); the tour suggestions read it (docs/design/tour-suggestions.md)
#   clip      GeoJSON: lines cut exactly at the border, points by the half-open owner rule (tools/cells/cells.py)
#   manifest  manifest.json (sizes, sha256), then <version> folder renamed into place and current.json switched
# The steps call the same tools as tools/build_region.sh (which stays the region / zip build).
set -euo pipefail

[ $# -eq 3 ] || { sed -n '2,/^set -euo/p' "$0" | sed '$d; s/^# \{0,1\}//'; exit 2; }
Z=$1 X=$2 Y=$3
# a z7 id is a region package (map-cells.md): its own steps, same env, same output layout
[ "$Z" = 7 ] && exec bash "$(dirname "${BASH_SOURCE[0]}")/build_package.sh" "$@"
[ "$Z" = 10 ] || { echo "only z10 cells and z7 region packages are defined (map-cells.md)" >&2; exit 2; }
for v in "$X" "$Y"; do [[ "$v" =~ ^[0-9]+$ ]] || { echo "bad cell x/y" >&2; exit 2; }; done

CELLS=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
TOOLS=$(cd "$CELLS/.." && pwd)
REPO=$(cd "$TOOLS/.." && pwd)
FORMAT=${FORMAT:-2}
[[ "$FORMAT" =~ ^[12]$ ]] || { echo "FORMAT must be 1 or 2" >&2; exit 2; }
SRC_PBF=${SRC_PBF:-/data/work/osm/trentino_alto_adige-latest.osm.pbf}
DATA_ROOT=${DATA_ROOT:-/data}
WORK=${WORK:-/data/work}
PLANETILER_JAR=${PLANETILER_JAR:-/opt/planetiler.jar}
PLANETILER_SOURCES=${PLANETILER_SOURCES:-$WORK/planetiler-sources}
TERRARIUM_CACHE=${TERRARIUM_CACHE:-$WORK/terrarium}
JAVA_XMX=${JAVA_XMX:-2g}
BUFFER_KM=${BUFFER_KM:-5}
TIPPECANOE=${TIPPECANOE:-tippecanoe}; TILE_JOIN=${TILE_JOIN:-tile-join}; export TIPPECANOE TILE_JOIN
ID="$Z-$X-$Y"
TMP="$WORK/cells/f$FORMAT-$ID"
PY="python3 $CELLS/cells.py"

log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }
die() { log "ERROR: $*" >&2; exit 1; }
STEPS="$TMP/steps.tsv"
# run NAME CMD... : run one command, log wall time + peak RSS (KB) to steps.tsv; output to $TMP/logs/NAME.log
# Steps of the parallel lanes run at the same time: each times into its own file, then one line is appended; "<== NAME"
# when it ended (job_build.py moves the bar by the steps that ended – never back, map-hosting.md).
run() {
  local name=$1; shift
  local tf="$TMP/logs/$name.time"
  log "==> $name"
  if ! /usr/bin/time -f "$name	%e	%M" -o "$tf" "$@" > "$TMP/logs/$name.log" 2>&1; then
    # the first failed step only: a lane stopped because another failed fails too, it is not the cause
    ( set -C; echo "$name" > "$TMP/failed-step" ) 2>/dev/null || true  # expected: an earlier step failed first
    tail -20 "$TMP/logs/$name.log" >&2; die "step $name failed (log: $TMP/logs/$name.log)"
  fi
  tail -1 "$tf" >> "$STEPS"
  log "<== $name $(tail -1 "$tf" | awk -F'\t' '{printf "%s s, peak %.0f MB", $2, $3/1024}')"
}
trap 'rc=$?; [ $rc -ne 0 ] && log "FAILED: cell $ID (temp kept in $TMP)" >&2' EXIT

read -r -a SRCS <<<"$SRC_PBF"
[ ${#SRCS[@]} -ge 1 ] || die "SRC_PBF is empty"
for f in "${SRCS[@]}"; do [ -s "$f" ] || die "SRC_PBF $f not found"; done
CUT=${CUT:-raw}
case "$CUT" in raw) ;; renumbered) [ ${#SRCS[@]} = 1 ] || die "CUT=renumbered takes one source only" ;;
  *) die "CUT must be raw or renumbered" ;; esac
[ -s "$PLANETILER_JAR" ] || die "planetiler jar missing: $PLANETILER_JAR"
command -v osmium >/dev/null || die "osmium-tool missing"
if [ "$FORMAT" = 2 ]; then
  command -v "$TIPPECANOE" >/dev/null && command -v "$TILE_JOIN" >/dev/null \
    || die "format 2 needs tippecanoe + tile-join (in the image since tools/cells/Dockerfile builds them)"
  WAYCLASS_JAR=${WAYCLASS_JAR:-/opt/wayclass/wayclass.jar}
  [ -s "$WAYCLASS_JAR" ] || WAYCLASS_JAR="$TOOLS/routing/wayclass/build/wayclass.jar"
  [ -s "$WAYCLASS_JAR" ] || die "router classifier missing: build it with tools/routing/wayclass/build.sh (or set WAYCLASS_JAR)"
  if [ -z "${BROUTER_PROFILES:-}" ]; then
    BROUTER_PROFILES="$REPO/app/src/main/assets/brouter"
    [ -s "$BROUTER_PROFILES/lookups.dat" ] || BROUTER_PROFILES=/opt/wayclass/brouter
  fi
  [ -s "$BROUTER_PROFILES/lookups.dat" ] || die "BRouter profiles missing: $BROUTER_PROFILES (set BROUTER_PROFILES)"
fi
# partial rebuild (map-hosting.md): only these layers; empty = all
LAYERS=$(echo ${LAYERS:-})
if [ -n "$LAYERS" ]; then
  [ "$FORMAT" = 2 ] || die "LAYERS (partial rebuild) is for format 2 only"
  [ -s "${BASE_MANIFEST:-}" ] || die "LAYERS needs BASE_MANIFEST (the published version's manifest.json)"
  ALL_LAYERS=" $($PY layers) "
  for l in $LAYERS; do [[ "$ALL_LAYERS" == *" $l "* ]] || die "unknown layer '$l' (known:$ALL_LAYERS)"; done
fi
# has LAYER: is this layer built?
has() { [ -z "$LAYERS" ] || [[ " $LAYERS " == *" $1 "* ]]; }
NEED_OSM=0
for l in base overlays pois addresses suggest; do has $l && NEED_OSM=1; done

CELL_BBOX=$($PY bbox "$Z" "$X" "$Y")                              # exact (for --bounds and clipping)
INSET_BBOX=$($PY bbox "$Z" "$X" "$Y" --inset)                     # tile-range tools: no neighbour tiles
BUF_BBOX=$($PY bbox "$Z" "$X" "$Y" --buffer-km "$BUFFER_KM")
RING_BBOX=$($PY bbox "$Z" "$X" "$Y" --ring-z12 --inset)
# several sources: the oldest date (the cell is as new as its oldest part)
# (OSM_DATE given: job_build.py ONLY_LAYERS – the published version's date, its other layers stay)
OSM_DATE=${OSM_DATE:-$($PY osm-date "${SRCS[@]}")}
GIT_REV=$(git -C "$REPO" rev-parse --short HEAD 2>/dev/null || echo unknown)
[ -n "$(git -C "$REPO" status --porcelain -- tools 2>/dev/null)" ] && GIT_REV="$GIT_REV+dirty"
DEST="$DATA_ROOT/cells/f$FORMAT/$Z/$X/$Y"
# version folder = OSM date + content schema ("2026-10-20-s2", cells.py CELL_SCHEMA): a rebuild for a newer style is
# a new version, not an overwrite of an immutable folder the app and caches already have; REBUILD=N (job_build.py,
# that name is already published – a pipeline fix on the same OSM date) → "2026-10-20.N-s2"
VERSION=$($PY version-name "$OSM_DATE" --rebuild "${REBUILD:-1}")
VER="$DEST/$VERSION"

rm -rf "$TMP"; mkdir -p "$TMP/logs" "$TMP/raw" "$TMP/out" "$TMP/planetiler"
: > "$STEPS"
T0=$(date +%s)
log "cell $ID  format $FORMAT  bbox=$CELL_BBOX  buffer=${BUFFER_KM} km  osm=$(for f in "${SRCS[@]}"; do basename "$f"; done | paste -sd+) ($OSM_DATE) cut=$CUT  git=$GIT_REV"
[ -n "$LAYERS" ] && log "partial rebuild: $LAYERS (the other layers stay as in $(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["version"])' "$BASE_MANIFEST"))"

IFS=, read -r -a CELL_ARGS <<<"$CELL_BBOX"
IFS=, read -r -a BUF_ARGS <<<"$BUF_BBOX"
IFS=, read -r -a INSET_ARGS <<<"$INSET_BBOX"
IFS=, read -r -a RING_ARGS <<<"$RING_BBOX"

# boundary relations complete too: the address index needs whole municipality polygons
CUT_ARGS=(-b "$BUF_BBOX" -s smart -S types=multipolygon,route,boundary --overwrite)
if [ "$NEED_OSM" = 0 ]; then
  log "    no OSM layer to build: no cut"
elif [ "$CUT" = renumbered ]; then
  # renumbered source, shared by all cells of one source (rebuilt when the source is newer)
  RENUM="$WORK/osm/$(basename "${SRCS[0]}" .osm.pbf).renum"
  if [ ! -s "$RENUM/renum.osm.pbf" ] || [ "${SRCS[0]}" -nt "$RENUM/renum.osm.pbf" ]; then
    rm -rf "$RENUM.tmp"; mkdir -p "$RENUM.tmp/idx"
    run renumber osmium renumber -i "$RENUM.tmp/idx" -o "$RENUM.tmp/renum.osm.pbf" "${SRCS[0]}"
    rm -rf "$RENUM"; mv "$RENUM.tmp" "$RENUM"
  fi
  run cut osmium extract "${CUT_ARGS[@]}" -o "$TMP/cell.osm.pbf" "$RENUM/renum.osm.pbf"
  IDX="$RENUM/idx"
else
  CUTS=()
  for i in "${!SRCS[@]}"; do
    run cut osmium extract "${CUT_ARGS[@]}" -o "$TMP/cut-$i.osm.pbf" "${SRCS[$i]}"
    CUTS+=("$TMP/cut-$i.osm.pbf")
  done
  if [ ${#CUTS[@]} -gt 1 ]; then
    # the same object can come in two versions (extracts of different days): keep the newest of each
    run merge bash -c "osmium merge --overwrite -o '$TMP/merged.osm.pbf' ${CUTS[*]} \
      && osmium time-filter --overwrite -o '$TMP/raw-cut.osm.pbf' '$TMP/merged.osm.pbf'"
    rm -f "$TMP/merged.osm.pbf" "${CUTS[@]}"
  else
    mv "${CUTS[0]}" "$TMP/raw-cut.osm.pbf"
  fi
  IDX="$TMP/idx"; mkdir -p "$IDX"
  run renumber osmium renumber -i "$IDX" --overwrite -o "$TMP/cell.osm.pbf" "$TMP/raw-cut.osm.pbf"
  rm -f "$TMP/raw-cut.osm.pbf"
fi
[ "$NEED_OSM" = 1 ] && log "    cell.osm.pbf $(du -h "$TMP/cell.osm.pbf" | cut -f1)"

# ------------------------------------------------------------------------- the layers after the cut
# Four lanes that read only the cut (or nothing of OSM) and write their own files: base map · overlays · POIs +
# addresses · terrain + contours. Format 2 runs them at the same time (build steps measurement 2026-12-05: one after
# the other one core waited 43 % of the time; together: Dublin 340 → 298 s on 2 cores, 220 → 136 s on 8, map-hosting.md); format 1 and
# PARALLEL=0 one after the other, in the old order. The suggest file needs them all and comes after.
lane_base() {
  has base || return 0
  local PT_TRIM=""
  [ "$FORMAT" = 2 ] && PT_TRIM="--exclude_layers=housenumber,poi,aeroway,aerodrome_label --languages=de"
  # Planetiler: run inside TMP so its stray files stay there
  run base bash -c "cd '$TMP' && exec java -Xmx$JAVA_XMX -jar '$PLANETILER_JAR' --osm-path='$TMP/cell.osm.pbf' \
    --output='$TMP/raw/base.pmtiles' --download --download_dir='$PLANETILER_SOURCES' --tmpdir='$TMP/planetiler' \
    --bounds='$CELL_BBOX' --minzoom=10 --maxzoom=14 --force $PT_TRIM"
  rm -rf "$TMP/planetiler"
  if [ "$FORMAT" = 2 ]; then
    run base-own $PY tiles "$Z" "$X" "$Y" "$TMP/raw/base.pmtiles" "$TMP/raw/base-own.pmtiles"
    run base-trim "$TOOLS/trim_base.sh" "$TMP/raw/base-own.pmtiles" "$TMP/out/base.pmtiles"
  else
    run base-own $PY tiles "$Z" "$X" "$Y" "$TMP/raw/base.pmtiles" "$TMP/out/base.pmtiles"
  fi
}

lane_overlays() {
  if [ "$FORMAT" = 2 ]; then
    has overlays || return 0
    mkdir -p "$TMP/raw/otiles"
    run overlays python3 "$TOOLS/extract_overlays.py" "$TMP/cell.osm.pbf" "$TMP/raw/otiles" "${BUF_ARGS[@]}" \
      --tiles "$TMP/raw/otiles" --no-geojson --smooth --wayclass "$WAYCLASS_JAR" --profiles "$BROUTER_PROFILES"
    cp "$TMP/raw/otiles/wayclass.json" "$TMP/wayclass.json"
    run overlays-tiles "$TOOLS/build_overlays.sh" "$TMP/raw/otiles" "$TMP/raw/overlays.pmtiles" --clip "$BUF_BBOX"
    run overlays-own $PY tiles "$Z" "$X" "$Y" "$TMP/raw/overlays.pmtiles" "$TMP/out/overlays.pmtiles"
  else
    mkdir -p "$TMP/raw/overlays"
    run overlays python3 "$TOOLS/extract_overlays.py" "$TMP/cell.osm.pbf" "$TMP/raw/overlays" "${BUF_ARGS[@]}"
    run pois python3 "$TOOLS/extract_pois.py" "$TMP/cell.osm.pbf" "$TMP/raw/overlays" "${BUF_ARGS[@]}"
    run pois-ids $PY remap-ids "$IDX" "$TMP/raw/overlays/pois.geojson"
    run clip $PY clip "$Z" "$X" "$Y" "$TMP/raw/overlays" "$TMP/out"
  fi
}

lane_pois() {  # format 2 (format 1 makes its POIs in lane_overlays, into the overlay folder)
  if has pois; then
    mkdir -p "$TMP/raw/pois"
    run pois python3 "$TOOLS/extract_pois.py" "$TMP/cell.osm.pbf" "$TMP/raw/pois" "${BUF_ARGS[@]}"
    run pois-ids $PY remap-ids "$IDX" "$TMP/raw/pois/pois.geojson"
    run clip $PY clip "$Z" "$X" "$Y" "$TMP/raw/pois" "$TMP/out"
  fi
  if has addresses; then
    mkdir -p "$TMP/out/addresses"
    # streets / places by the owner rule (point inside the cell); municipalities from the whole boundaries of the cut
    run addresses python3 "$TOOLS/extract_addresses.py" "$TMP/cell.osm.pbf" "$TMP/out/addresses/$ID.sqlite" \
      "${CELL_ARGS[@]}" --owner
  fi
}

lane_terrain() {
  if [ "$FORMAT" = 2 ]; then
    # only the cell's own z10-13 tiles (WebP lossless, 0.25 m); the AWS PNGs stay in the cache for the contours
    if has terrain; then
      run terrain python3 "$TOOLS/build_terrain.py" "$TMP/out/terrain.pmtiles" --cell "$Z/$X/$Y" \
        --format 2 --cache "$TERRARIUM_CACHE"
      # the CPUs it found (quota, os count, pool size) into the build log, so a cloud run shows them too
      grep -m1 '^cpus:' "$TMP/logs/terrain.log" | sed 's/^/    terrain /' || true  # expected: no line (no re-encode)
    fi
    # 50 m lines at z12, 20 m at z13 from the original AWS tiles (+ one tile ring read, so lines meet the neighbour)
    if has contours; then
      run contours python3 "$TOOLS/build_contours.py" aws "$TMP/raw/contours.pmtiles" "${CELL_ARGS[@]}" \
        --cache "$TERRARIUM_CACHE"
    fi
  else
    run terrain python3 "$TOOLS/build_terrain.py" "$TMP/raw/terrain.pmtiles" "${RING_ARGS[@]}" 13
    run contours python3 "$TOOLS/build_contours.py" "$TMP/raw/terrain.pmtiles" "$TMP/raw/contours.pmtiles" "${INSET_ARGS[@]}"
    run terrain-own $PY tiles "$Z" "$X" "$Y" "$TMP/raw/terrain.pmtiles" "$TMP/out/terrain.pmtiles"
  fi
  if has contours; then
    run contours-own $PY tiles "$Z" "$X" "$Y" "$TMP/raw/contours.pmtiles" "$TMP/out/contours.pmtiles"
  fi
}

# kill_tree PID: a lane and everything it started (java, python, tippecanoe)
kill_tree() {
  local c
  for c in $(pgrep -P "$1" 2>/dev/null); do kill_tree "$c"; done
  kill "$1" 2>/dev/null || true  # expected: already ended
}

if [ "$FORMAT" = 2 ] && [ "${PARALLEL:-1}" != 0 ]; then
  log "    lanes at the same time: base · overlays · pois + addresses · terrain + contours"
  LANE_NAMES=(base overlays pois terrain)
  LANE_PIDS=()
  for l in "${LANE_NAMES[@]}"; do ( "lane_$l" ) & LANE_PIDS+=($!); done
  # the first lane that fails stops the others (as one after the other a failed step ended the build at once)
  FAILED_LANE=""
  left=${#LANE_PIDS[@]}
  while [ "$left" -gt 0 ]; do
    if wait -n -p DONE_PID; then rc=0; else rc=$?; fi
    left=$((left - 1))
    if [ "$rc" != 0 ] && [ -z "$FAILED_LANE" ]; then
      for i in "${!LANE_PIDS[@]}"; do [ "${LANE_PIDS[$i]}" = "$DONE_PID" ] && FAILED_LANE=${LANE_NAMES[$i]}; done
      for p in "${LANE_PIDS[@]}"; do [ "$p" != "$DONE_PID" ] && kill_tree "$p"; done
    fi
  done
  if [ -n "$FAILED_LANE" ]; then
    # the step's own words, as one after the other: "step NAME failed (log: …)" (job_build.py reads the step from it)
    step=$(cat "$TMP/failed-step" 2>/dev/null || echo "$FAILED_LANE")
    die "step $step failed (log: $TMP/logs/$step.log)"
  fi
else
  lane_base
  lane_overlays
  [ "$FORMAT" = 2 ] && lane_pois
  lane_terrain
fi
[ -f "$TMP/logs/clip.log" ] && sed 's/^/    /' "$TMP/logs/clip.log"

# ------------------------------------------------------------------------------------- suggest file
# from the cell's finished layers (this run's, else the published version's in SUGGEST_FROM) + the cut
if [ "$FORMAT" = 2 ] && has suggest; then
  SG_ARGS=()
  for f in base.pmtiles overlays.pmtiles pois.geojson terrain.pmtiles; do
    if [ -s "$TMP/out/$f" ]; then SG_ARGS+=("--${f%%.*}" "$TMP/out/$f")
    elif [ -n "${SUGGEST_FROM:-}" ] && [ -s "$SUGGEST_FROM/$f" ]; then SG_ARGS+=("--${f%%.*}" "$SUGGEST_FROM/$f")
    elif [ "$f" != pois.geojson ]; then die "suggest: $f is neither built in this run nor in SUGGEST_FROM"
    fi
  done
  run suggest python3 "$TOOLS/build_suggest.py" "$TMP/out/suggest.bin" --cell "$Z/$X/$Y" "${SG_ARGS[@]}" \
    --osm "$TMP/cell.osm.pbf" --ids "$IDX" --osm-date "$OSM_DATE"
  sed 's/^/    /' "$TMP/logs/suggest.log"
fi
for f in "$TMP"/logs/*-own.log; do [ -f "$f" ] && sed 's/^/    /' "$f"; done

if [ "$FORMAT" = 2 ]; then REQ="base.pmtiles terrain.pmtiles overlays.pmtiles"
else REQ="base.pmtiles terrain.pmtiles routes.geojson trails.geojson"; fi
for f in $REQ; do
  has "${f%%.*}" || continue  # partial rebuild: the published version has it
  [ -s "$TMP/out/$f" ] || die "required file $f missing or empty"
done
# the OSM extracts this cell was cut from (debugging aid in the manifest): id + url from the cloud job (SRC_META, JSON
# list in SRC_PBF order), else the file name; date from each file's header
python3 - "$TMP/sources.json" "${SRCS[@]}" <<'PY'
import json, os, sys, time, osmium
out, files = sys.argv[1], sys.argv[2:]
try:
    meta = json.loads(os.environ.get("SRC_META") or "[]")
except ValueError:
    meta = []
res = []
for i, p in enumerate(files):
    r = osmium.io.Reader(p, osmium.osm.osm_entity_bits.NOTHING)
    h = r.header()
    d = (h.get("osmosis_replication_timestamp") or h.get("timestamp") or "")[:10]
    r.close()
    m = meta[i] if i < len(meta) and isinstance(meta[i], dict) else {}
    res.append({"id": m.get("id") or os.path.basename(p).replace(".osm.pbf", ""),
                "date": d or time.strftime("%Y-%m-%d", time.gmtime(os.path.getmtime(p))),
                "url": m.get("url") or None})
json.dump(res, open(out, "w"))
PY
WC_ARGS=()
[ -s "$TMP/wayclass.json" ] && WC_ARGS=(--wayclass "$TMP/wayclass.json")
[ -n "$LAYERS" ] && WC_ARGS+=(--layers "$LAYERS" --base-manifest "$BASE_MANIFEST")
run manifest $PY manifest "$Z" "$X" "$Y" "$TMP/out" "$OSM_DATE" "$GIT_REV" "cells/f$FORMAT/$Z/$X/$Y/$VERSION" \
  --format "$FORMAT" --version "$VERSION" --sources "$TMP/sources.json" "${WC_ARGS[@]}"
[ -n "$LAYERS" ] && sed 's/^/    /' "$TMP/logs/manifest.log"

# build.json: timings + sizes (diagnostics only, not listed in the manifest)
python3 - "$STEPS" "$TMP/out" "$TMP/cell.osm.pbf" "$ID" "$(( $(date +%s) - T0 ))" "$FORMAT" "$LAYERS" \
  > "$TMP/build.json" <<'PY'
import json, os, sys
steps, out, cut, cid, total, fmt, layers = sys.argv[1:]
rows = [l.rstrip("\n").split("\t") for l in open(steps) if "\t" in l]
files = {}
for root, _, names in os.walk(out):
    for n in names:
        p = os.path.join(root, n)
        files[os.path.relpath(p, out)] = os.path.getsize(p)
print(json.dumps({"cell": cid, "format": int(fmt), "total_s": int(total),
                  "cut_pbf_bytes": os.path.getsize(cut) if os.path.exists(cut) else 0,
                  "layers": layers.split() or "all",
                  "steps": [{"step": n, "wall_s": float(t), "peak_rss_mb": round(int(m) / 1024)} for n, t, m in rows],
                  "files": dict(sorted(files.items()))}, indent=1))
PY

# publish: version folder complete first, then current.json (readers never see a half cell)
mkdir -p "$DEST"
rm -rf "$VER.tmp"; cp -r "$TMP/out" "$VER.tmp"; cp "$TMP/build.json" "$VER.tmp/build.json"
rm -rf "$VER"; mv "$VER.tmp" "$VER"
printf '{"version": "%s"}\n' "$VERSION" > "$DEST/current.json.tmp" && mv "$DEST/current.json.tmp" "$DEST/current.json"
[ "${KEEP_WORK:-0}" = 1 ] || rm -rf "$TMP"

log "OK: cell $ID (format $FORMAT) in $(( $(date +%s) - T0 ))s -> $VER ($(du -sh "$VER" | cut -f1))"
