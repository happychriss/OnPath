#!/usr/bin/env python3
"""Generate the OnPath MapLibre styles from design-token themes.

  python3 tools/make_style.py                  classic theme -> app/src/main/assets/style/onpath.json (format 1)
                                               and .../style/f2/onpath.json (format 2)
  python3 tools/make_style.py --theme NAME     tools/themes/NAME.json -> .../style/onpath-NAME.json (+ f2/)
  python3 tools/make_style.py --all            every theme in tools/themes/
  python3 tools/make_style.py --format 1|2     only one map package format (default: both)
  python3 tools/make_style.py --theme T --format 2 --out FILE   one style to FILE (tools/dev/push_style.sh); T may
                                               also be a path to a theme .json (e.g. {"extends": "classic", ...})

Two map package formats (docs/design/map-data-size.md, docs/map-pipeline.md):
  format 1  overlays as GeoJSON files (routes, trails, ways, lowways, paths, trailnames .geojson)
  format 2  overlays as ONE vector tile file overlays.pmtiles (source "overlays", one source-layer per former GeoJSON
            file, lowways -> paths at z11-12); the base map has no path / track lines at z13-14, so every layer that
            read them reads overlays "paths" instead. Layer ids are the same in both (the app switches them by id).
The app picks format 2 when overlays.pmtiles exists (StyleLoader); metadata "onpath:format" says which one a file is.

All colours, widths / zoom stops, opacities, fonts and hillshade settings live in tools/themes/*.json
(token names: docs/map-style-notes.md). This file only holds the layer structure and order.
Schema: OpenMapTiles (Planetiler) in source "base"; overlays routes/trails GeoJSON; contours PMTiles.
Only MapLibre Native features are used (no JS-only properties).
"""
import argparse
import copy
import json
import os
import sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import style_theme  # noqa: E402
from style_theme import token, zoom  # noqa: E402,F401  (make_style.token is part of the module API)
import style_trail_names  # noqa: E402

STYLE_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "assets", "style")
DEFAULT_THEME = "classic"

T, Z = token, zoom
# Labels of the base map (owner 2026-12-26): the LOCAL name, as on the signs; at towns and peaks the name in the app's
# language small below it, when it is another one. The same rule in Kotlin: core search/PlaceNames.kt. {LANG} is replaced when
# the style is loaded ("de" / "en"). The tiles fill name_de / name_en up with the local name where there is no own one;
# name:nonlatin stands only at names in another script; the world overview has no local names and no name:latin.
LOCAL = ["get", "name"]
OWN = ["coalesce", ["get", "name_{LANG}"], LOCAL]
# OWN is the whole local name or one whole language of it ("Meran" of "Merano - Meran", not "Rom" of "Roma")
ON_SIGN = ["any", *(["in", ["concat", s, OWN, s], ["concat", s, LOCAL, s]] for s in (" - ", " – ", " / ", "/", ";"))]
SIGN = ["case", ["any", ["!", ["has", "name:latin"]], ON_SIGN], OWN, LOCAL]
OTHER_SCRIPT = ["has", "name:nonlatin"]
# the second line with its line break; "" = none
LATIN_LINE = ["case", ["!", OTHER_SCRIPT], "", ["concat", "\n", ["case", ["==", OWN, LOCAL], ["get", "name:latin"], OWN]]]
SECOND_LINE = ["case", OTHER_SCRIPT, LATIN_LINE, ["any", ["!", ["has", "name:latin"]], ON_SIGN], "", ["concat", "\n", OWN]]
SECOND_LOOK = {"font-scale": 0.75}
ONE_NAME = ["format", SIGN, {}, LATIN_LINE, SECOND_LOOK]    # villages, waters, passes: a second line only for another script
TWO_NAMES = ["format", SIGN, {}, SECOND_LINE, SECOND_LOOK]  # towns, cities (and peaks)
# along a line there is no second line
LINE_NAME = ["case", OTHER_SCRIPT, ["concat", SIGN, " · ", ["get", "name:latin"]], SIGN]
# The names of our own layers (POIs, trails: tools/local_names.py), the same rule: name_de / name_en stand there only when they are
# another text, name:latin only at another script, so no name of one's own = the local name.
OUR_SIGN = ["case", ON_SIGN, OWN, LOCAL]
# along a line there is room for one name: the app language's where there is one, else the local one (captain 2026-12-29)
OUR_LINE_NAME = ["case", ["all", OTHER_SCRIPT, ["==", OWN, LOCAL]], ["concat", LOCAL, " · ", ["get", "name:latin"]], OWN]
OUR_SECOND_LINE = ["case", OTHER_SCRIPT, LATIN_LINE, ON_SIGN, "", ["concat", "\n", OWN]]
# country labels left out when zoomed out (their names would cover their neighbours): ISO 3166 codes
MICRO_STATES = ["AD", "LI", "MC", "SM", "VA", "MT", "JE", "GG", "IM", "FO", "AX", "GI"]

L = []
FMT = 1  # map package format the style is built for (build())
# format 1 GeoJSON source -> format 2 source-layer of "overlays"
OVERLAY_LAYERS = {"routes": "routes", "trails": "trails", "ways": "ways", "paths": "paths", "lowways": "paths",
                  "trailnames": "trailnames", "barriers": "barriers"}

# Router classes (format 2 packages built with extract_overlays.py --wayclass; docs/map-style-notes.md "Router
# classes", owner decisions): per activity group 0 good (green) / 1 possible (black) / 2 forbidden (red,
# dashed + sign: access bans, one-way) / 3 too hard (excluded only by sac_scale / mtb:scale / trail_visibility or
# as a via ferrata / steps: a plain grey line – owner after the renders: "it's not forbidden there"). A feature with the class key uses ONLY the class; features without it (older map cells) keep the
# tag rules. Activity groups = the app's BRouter profiles (BRouterEngine.profileFile), one style mode each, switched
# by MapController.setOverlay: foot = Hike, bike = Bike trekking + E-bike, touring = Bike touring, mtb = MTB + MTB e-bike.
CLASS_KEY = {"foot": "ch", "bike": "ct", "touring": "cf", "mtb": "cm"}
BARRIER_BIT = {"foot": 1, "bike": 2, "touring": 4, "mtb": 8}  # overlays "barriers" b = blocked-profile mask
# Hiking route band above the user's T level: grey, dashed (owner decision (3)). The app sets the real
# level at runtime (MapController.setSacLimit rewrites both filters); the style ships with the app default T3.
DEFAULT_SAC_LIMIT = 3


def has_class(mode):
    return ["has", CLASS_KEY[mode]]


def class_is(mode, value):
    return ["==", ["get", CLASS_KEY[mode]], value]


def out_path(theme, fmt=1):
    name = "onpath.json" if theme == DEFAULT_THEME else f"onpath-{theme}.json"
    return os.path.join(STYLE_DIR, name) if fmt == 1 else os.path.join(STYLE_DIR, f"f{fmt}", name)


def own_paths():
    """Format 2: the overlay's "paths" source-layer (every path, track, cycleway, steps, pedestrian way …)."""
    return {"source": "overlays", "source-layer": "paths"}


# format 2 "paths" attributes (extract_overlays.py tile_attrs): k t/p/x, sub = OSM highway unless path / track,
# tn tunnel, ac access=no, foot / bicycle, uv unpaved cycleway, vf via ferrata. OpenMapTiles' class "path" =
# highway path, footway, cycleway, bridleway, steps, pedestrian (subclass = highway).
SUB = ["coalesce", ["get", "sub"], ""]
NOT_TUNNEL_OWN = ["!", ["has", "tn"]]
OWN_PATH = ["all", ["!", ["has", "sub"]], ["!=", ["get", "k"], "t"]]  # highway=path
OWN_PATH_CLASS = ["any", OWN_PATH, ["in", SUB, ["literal", ["footway", "cycleway", "bridleway", "steps", "pedestrian"]]]]


def interp(*stops, base=1.2):
    return ["interpolate", ["exponential", base], ["zoom"], *stops]


def layer(**kw):
    lyr = {"id": kw.pop("id_"), **kw}
    L.append({k: lyr[k] for k in ("id", "type", "source", "source-layer") if k in lyr} | lyr)  # readable key order


def halo():
    return {"text-halo-color": T("label.halo.color"), "text-halo-width": T("label.halo.width"),
            "text-halo-blur": T("label.halo.blur")}


def bg():
    layer(id_="background", type="background", paint={"background-color": T("land.color")})


def landcover():
    for cls, minz in (("farmland", 0), ("grass", 0), ("wood", 0), ("wetland", 9), ("rock", 0), ("ice", 0),
                      ("sand", 9)):
        layer(id_=f"landcover-{cls}", type="fill", source="base", **{"source-layer": "landcover"},
              minzoom=minz, filter=["==", ["get", "class"], cls],
              paint={"fill-color": Z(f"{cls}.color"), "fill-antialias": False})
    if T("land.tint.color", None):
        # Region view (owner: "the landscape doesn't look green at all zoomed out"): a light green veil over
        # the open land up to about z13 – over the background, the region packages' relief (z7-9, opaque tiles) and
        # farmland; below meadows, forests, towns and water. A background layer (no source): map/Overview.kt keeps it in
        # place, above its cover (the cover takes the first background layer's colour).
        at = next(i for i, x in enumerate(L) if x["id"] == "landcover-farmland") + 1
        L.insert(at, {"id": "land-tint", "type": "background", "maxzoom": T("land.tint.maxzoom", 13),
                      "paint": {"background-color": Z("land.tint.color"), "background-opacity": Z("land.tint.opacity")}})
    # Ground symbols (sprite "pattern-*", tools/make_sprite.py) only close in (GROUND_SYMBOLS_ZOOM, the last two zoom
    # steps before the app's max zoom 18 – owner: below that plain landcover colour), light. Marsh tufts from
    # WETLAND_SYMBOLS_ZOOM, paler at first (Chriss 2026-12-29: on foot one wants to know the ground is wet). Rock / scree from
    # ROCK_SYMBOLS_ZOOM (owner 2026-10-30: mountain terrain, no towns – the stones help reading the slope from z14).
    # None for forest and meadow, none for settlements (owner: too busy when cycling through a town).
    # OpenMapTiles classes / subclasses (Planetiler): grass = meadow, grassland, grass, scrub, heath, park … → plain colour;
    # wetland = natural=wetland (subclasses wetland, marsh, wet_meadow, swamp, bog, reedbed, …) → marsh tufts;
    # farmland: only subclasses orchard / vineyard get a symbol, plain farmland / farm none (see make_sprite.py).
    for pid, cls, sub, minz in (("wetland", "wetland", None, WETLAND_SYMBOLS_ZOOM),
                                ("orchard", "farmland", "orchard", GROUND_SYMBOLS_ZOOM),
                                ("vineyard", "farmland", "vineyard", GROUND_SYMBOLS_ZOOM),
                                ("rock", "rock", None, ROCK_SYMBOLS_ZOOM), ("sand", "sand", None, GROUND_SYMBOLS_ZOOM)):
        flt = ["==", ["get", "class"], cls]
        if sub:
            flt = ["all", flt, ["==", ["get", "subclass"], sub]]
        layer(id_=f"landcover-{pid}-pattern", type="fill", source="base", **{"source-layer": "landcover"},
              minzoom=minz, filter=flt, paint={"fill-pattern": f"pattern-{pid}"} | (
                  {"fill-opacity": Z("wetland.symbols.opacity")} if pid == "wetland" else {}))
    layer(id_="landcover-ice-outline", type="line", source="base", **{"source-layer": "landcover"}, minzoom=10,
          filter=["==", ["get", "class"], "ice"],
          paint={"line-color": T("ice.outline.color"), "line-width": Z("ice.outline.width"),
                 "line-dasharray": [3, 2]})
    layer(id_="landuse-residential", type="fill", source="base", **{"source-layer": "landuse"},
          filter=["in", ["get", "class"], ["literal", ["residential", "suburb", "neighbourhood", "commercial", "retail"]]],
          paint={"fill-color": Z("residential.color"), "fill-opacity": Z("residential.opacity")})
    layer(id_="landuse-industrial", type="fill", source="base", **{"source-layer": "landuse"}, minzoom=11,
          filter=["in", ["get", "class"], ["literal", ["industrial", "garages", "railway", "quarry"]]],
          paint={"fill-color": T("industrial.color")})
    layer(id_="landuse-green", type="fill", source="base", **{"source-layer": "landuse"}, minzoom=11,
          filter=["in", ["get", "class"], ["literal", ["cemetery", "pitch", "stadium", "playground"]]],
          paint={"fill-color": T("leisure.color")})
    # The OpenMapTiles park layer also carries name points (format 1; trim_base.sh drops them in format 2) –
    # a point in a line layer makes MapLibre Native log "Invalid geometry in line layer".
    layer(id_="park-protected", type="line", source="base", **{"source-layer": "park"}, minzoom=9,
          filter=["!=", ["geometry-type"], "Point"],
          paint={"line-color": T("park.outline.color"), "line-width": Z("park.outline.width"),
                 "line-dasharray": [6, 3]})


def _rgba(c):
    """'rgba(r,g,b,a)' / 'rgb(r,g,b)' / '#rrggbb[aa]' -> [r, g, b, a]."""
    c = c.strip()
    if c.startswith("#"):
        h = c[1:]
        return [int(h[i:i + 2], 16) for i in (0, 2, 4)] + [int(h[6:8], 16) / 255 if len(h) == 8 else 1.0]
    v = [float(x) for x in c[c.index("(") + 1:c.rindex(")")].split(",")]
    return v + [1.0] if len(v) == 3 else v


def _color_at(key, z):
    """Theme colour '<key>' at zoom z: linear between its .z<N> stops (clamped), or the scalar token."""
    st = style_theme.stops(key)
    if not st:
        return T(key)
    if z <= st[0][0]:
        return st[0][1]
    if z >= st[-1][0]:
        return st[-1][1]
    for (z0, c0), (z1, c1) in zip(st, st[1:]):
        if z0 <= z <= z1:
            a, b, t = _rgba(c0), _rgba(c1), (z - z0) / (z1 - z0)
            r, g, bl, al = (a[i] + (b[i] - a[i]) * t for i in range(4))
            return f"rgba({round(r)},{round(g)},{round(bl)},{al:.2f})"
    return st[-1][1]


def _num_at(key, z):
    """Theme number '<key>' at zoom z, interpolated like Z() (exponential with the token's .base, clamped)."""
    st = style_theme.stops(key)
    if not st:
        return T(key)
    if isinstance(st[0][1], str):
        return _color_at(key, z)
    if z <= st[0][0]:
        return st[0][1]
    if z >= st[-1][0]:
        return st[-1][1]
    base = T(key + ".base", 1.2)
    for (z0, v0), (z1, v1) in zip(st, st[1:]):
        if z0 <= z <= z1:
            t = (z - z0) / (z1 - z0) if base == 1 else (base ** (z - z0) - 1) / (base ** (z1 - z0) - 1)
            return round(v0 + (v1 - v0) * t, 3)
    return st[-1][1]


# Towns (format 2, extract_overlays.py TownIndex, owner "quiet towns"): overlay attribute u = 1 built-up,
# 2 town green (park, cemetery …). Older cells have no u: every expression below then gives today's look.
TOWN = ["==", ["coalesce", ["get", "u"], 0], 1]
NOT_TOWN = ["!", TOWN]
# pedestrian street in town drawn as a lane with edges (squares, area=yes "ar", are no street)
PEDESTRIAN_TOWN = ["all", ["==", SUB, "pedestrian"], NOT_TUNNEL_OWN, TOWN, ["!", ["has", "ar"]]]


def town_or(town_key, other_key):
    """One zoom curve: the town token on ways with u = 1, the other token elsewhere (a "case" inside every stop – MapLibre
    allows ["zoom"] only as the input of the top-level curve)."""
    zs = sorted({z for z, _ in style_theme.stops(town_key)} | {z for z, _ in style_theme.stops(other_key)})
    if not zs:
        return ["case", TOWN, T(town_key), T(other_key)]
    expr = ["interpolate", ["linear"], ["zoom"]]
    for z in zs:
        expr += [z, ["case", TOWN, _num_at(town_key, z), _num_at(other_key, z)]]
    return expr


def town_fade(from_zoom, opacity=1):
    """Opacity: town ways (u = 1) fade in from from_zoom - 1 to from_zoom, other ways stay at `opacity` (a number or an
    expression without zoom)."""
    return ["interpolate", ["linear"], ["zoom"], from_zoom - 1, ["case", TOWN, 0, opacity], from_zoom, opacity]


# Zoomed-out overview (owner, one rule for every activity): up to LOW_FROM the map shows the signed routes as
# thin dark lines and no path / track lines; from LOW_FROM to LOW_TO everything fades / widens into the close-up look
# (route bands, green good-way lines, paths, tracks). One helper set for hiking and bikes (theme "lowzoom.*").
def low_from():
    return T("lowzoom.from", 13.5)


def low_to():
    return T("lowzoom.to", 14.5)


# The signed routes' bands and the bikes' green good-way lines come earlier than the close-up look of paths, tracks and
# forbidden ways (Chriss 2026-12-28): from route.band.from to route.band.to, not lowzoom.
def band_from():
    return T("route.band.from", 12.5)


def band_to():
    return T("route.band.to", 13.5)


def band_mid():
    """Bikes: the mint band is there at half way, only then the thin line on the street goes – never both pale."""
    return (band_from() + band_to()) / 2


def _at(expr, z):
    """Value of a zoom expression at zoom z: numbers, "interpolate" on ["zoom"] (linear / exponential) whose stop outputs
    are numbers or ["case", cond, a, b] with numbers (branch-wise) – what this file writes for opacities."""
    if not (isinstance(expr, list) and expr and expr[0] == "interpolate" and expr[2] == ["zoom"]):
        return expr
    base = expr[1][1] if expr[1][0] == "exponential" else 1
    stops = list(zip(expr[3::2], expr[4::2]))
    if z <= stops[0][0]:
        return stops[0][1]
    if z >= stops[-1][0]:
        return stops[-1][1]
    for (z0, v0), (z1, v1) in zip(stops, stops[1:]):
        if z0 <= z <= z1:
            t = (z - z0) / (z1 - z0) if base == 1 else (base ** (z - z0) - 1) / (base ** (z1 - z0) - 1)

            def mix(a, b):
                if isinstance(a, (int, float)) and isinstance(b, (int, float)):
                    return round(a + (b - a) * t, 3)
                if isinstance(a, list) and isinstance(b, list) and a[0] == b[0] == "case" and a[1] == b[1]:
                    return ["case", a[1], mix(a[2], b[2]), mix(a[3], b[3])]
                if isinstance(a, list) and a[0] == "case" and isinstance(b, (int, float)):
                    return ["case", a[1], mix(a[2], b), mix(a[3], b)]
                if isinstance(b, list) and b[0] == "case" and isinstance(a, (int, float)):
                    return ["case", b[1], mix(a, b[2]), mix(a, b[3])]
                raise ValueError(f"cannot mix {a} / {b}")
            return mix(v0, v1)
    return stops[-1][1]


def low_fade(expr, low, lo_z=None, hi_z=None):
    """Opacity: `low` up to LOW_FROM, the layer's own opacity `expr` (number or zoom expression) from LOW_TO on
    (`lo_z` / `hi_z`: another range, band_from() / band_to())."""
    expr = 1 if expr is None else expr
    lo_z, hi_z = lo_z or low_from(), hi_z or low_to()
    out = ["interpolate", ["linear"], ["zoom"], lo_z, low, hi_z, _at(expr, hi_z)]
    if isinstance(expr, list) and expr and expr[0] == "interpolate" and expr[2] == ["zoom"]:
        for z, v in zip(expr[3::2], expr[4::2]):
            if z > hi_z:
                out += [z, v]
    return out


def low_to_close(low_key, close):
    """Numbers / colours that change from a thin overview value (theme `low_key`, zoom stops up to band_from()) into the close-up
    expression `close` (zoom stops, used from band_to() on). Linear interpolation, so colours blend too."""
    lo = style_theme.stops(low_key) or [(band_from(), T(low_key))]
    out = ["interpolate", ["linear"], ["zoom"]]
    for z, v in lo:
        if z < band_from():
            out += [z, v]
    # colours (one stop) stay as they are, a width is read off its own curve
    out += [band_from(), _at(Z(low_key), band_from()) if len(lo) > 1 else lo[-1][1]]
    if isinstance(close, list) and close and close[0] == "interpolate":
        out += [band_to(), _at(close, band_to())]
        out += [x for z, v in zip(close[3::2], close[4::2]) if z > band_to() for x in (z, v)]
    else:
        out += [band_to(), close]
    return out


def case_and(flt, cond):
    """Add `cond` to a filter; a router-class filter ["case", has_class, A, B] keeps "case" on top (both branches)."""
    if flt[0] == "case":
        return ["case", flt[1], ["all", cond, flt[2]], ["all", cond, flt[3]]]
    return ["all", cond, flt]


HILLSHADE_MAXZOOM = 17


def hillshade():
    # Two light sources: a broad one (default NW) and a weaker fill light (default W) for multi-directional modelling.
    # MapLibre Native (android-sdk 13.x) types hillshade-shadow-color / -highlight-color as array<color> (multi-light
    # hillshade) and can neither interpolate nor step that type: a zoom expression there is dropped ("Expected
    # array<color> but found string instead") and the layer falls back to opaque black / white. So shadow / highlight
    # are constants per layer; colours with zoom stops (balanced (c), owner) become zoom bands: one layer per
    # whole zoom between the first and last stop, coloured at the band's middle (the bands share the DEM textures,
    # only one draws at a time). The first band keeps the plain id (hillshade-nw), the others are hillshade-nw-z<N>.
    for lid, key in (("hillshade-nw", "main"), ("hillshade-w", "fill")):
        k = f"hillshade.{key}"
        zs = sorted({z for c in ("shadow", "highlight") for z, _ in style_theme.stops(f"{k}.{c}")})
        cuts = list(range(int(zs[0]), int(zs[-1]) + 1)) if zs else []
        bands = ([(None, cuts[0])] + list(zip(cuts, cuts[1:])) + [(cuts[-1], None)]) if cuts else [(None, None)]
        for lo, hi in bands:
            mid = 0 if lo is None and hi is None else lo if hi is None else hi if lo is None else (lo + hi) / 2
            zoom_range = ({"minzoom": lo} if lo is not None else {}) | {"maxzoom": HILLSHADE_MAXZOOM if hi is None else hi}
            layer(id_=lid if lo is None else f"{lid}-z{lo}", type="hillshade", source="terrain", **zoom_range,
                  paint={"hillshade-illumination-direction": T(k + ".direction"),
                         "hillshade-illumination-anchor": "map",
                         "hillshade-exaggeration": Z(k + ".exaggeration"),
                         "hillshade-shadow-color": _color_at(k + ".shadow", mid),
                         "hillshade-highlight-color": _color_at(k + ".highlight", mid),
                         "hillshade-accent-color": Z(k + ".accent")})


def contours():
    major = ["==", ["get", "idx"], 1]
    # owner: contour lines always from z12 (z12 tiles carry the 50 m lines, z13+ the 20 m lines)
    layer(id_="contour-minor", type="line", source="contours", **{"source-layer": "contour"}, minzoom=12,
          filter=["all", ["!", major], ["any", [">=", ["zoom"], 14], ["==", ["%", ["get", "ele"], 50], 0]]],
          paint={"line-color": T("contour.minor.color"), "line-opacity": Z("contour.minor.opacity"),
                 "line-width": Z("contour.minor.width")})
    layer(id_="contour-major", type="line", source="contours", **{"source-layer": "contour"}, minzoom=12,
          filter=major,
          paint={"line-color": T("contour.major.color"), "line-opacity": Z("contour.major.opacity"),
                 "line-width": Z("contour.major.width")})
    layer(id_="contour-label", type="symbol", source="contours", **{"source-layer": "contour"}, minzoom=14,
          filter=major,
          layout={"symbol-placement": "line", "text-field": ["to-string", ["get", "ele"]],
                  "text-font": T("font.regular"), "text-size": Z("contour.label.size"),
                  "symbol-spacing": 350, "text-padding": 10},
          paint={"text-color": T("contour.label.color"), "text-halo-color": T("contour.label.halo"),
                 "text-halo-width": 1.2})


def water():
    for wid, inter, dash in (("waterway-stream", 0, False), ("waterway-stream-intermittent", 1, True)):
        paint = {"line-color": T("waterline.color"), "line-width": Z("stream.width")}
        if dash:
            paint["line-dasharray"] = T("stream.dash")
        layer(id_=wid, type="line", source="base", **{"source-layer": "waterway"}, minzoom=11,
              filter=["all", ["!=", ["get", "class"], "river"], ["!=", ["get", "brunnel"], "tunnel"],
                      ["==", ["coalesce", ["get", "intermittent"], 0], inter]],
              paint=paint)
    layer(id_="waterway-river", type="line", source="base", **{"source-layer": "waterway"}, minzoom=8,
          filter=["all", ["==", ["get", "class"], "river"], ["!=", ["get", "brunnel"], "tunnel"]],
          layout={"line-cap": "round"},
          paint={"line-color": T("waterline.color"), "line-width": Z("river.width")})
    layer(id_="water", type="fill", source="base", **{"source-layer": "water"},
          filter=["!=", ["get", "brunnel"], "tunnel"],
          paint={"fill-color": T("water.color")})
    layer(id_="water-outline", type="line", source="base", **{"source-layer": "water"}, minzoom=12,
          paint={"line-color": T("water.outline.color"), "line-width": Z("water.outline.width")})


def buildings():
    # Neutral grey blocks; a separate outline line from z15 (fill-outline-color is only 1 device px, too faint).
    layer(id_="building", type="fill", source="base", **{"source-layer": "building"}, minzoom=14,
          paint={"fill-color": T("building.fill"), "fill-opacity": Z("building.opacity")})
    layer(id_="building-outline", type="line", source="base", **{"source-layer": "building"}, minzoom=15,
          paint={"line-color": T("building.outline"), "line-width": Z("building.outline.width"),
                 "line-opacity": interp(15, 0.6, 16, 1, base=1)})


def street_space():
    """Format 2, every activity, from z16 (owner, Hagelkreuz in Hilden): the street space reads like a plan –
    pedestrian areas, squares, traffic islands and platforms (overlay "areas", a = foot / square / island / platform /
    bridge, schema 7) as light beige areas with a thin outline, and the hidden sidewalk / crossing / traffic-island ways
    (overlay paths k = "x" with fw = s / c / t) as thin grey lines. Above landuse and buildings, below every road casing,
    so streets and paths are drawn on top. Cells without these attributes look as before."""
    if FMT != 2:
        return
    src = {"source": "overlays", "source-layer": "areas"}
    fade = interp(15.5, 0, 16, 1, base=1)
    walk = ["in", ["get", "a"], ["literal", ["foot", "square", "island", "platform"]]]
    layer(id_="street-area", type="fill", **src, minzoom=15.5, filter=walk,
          paint={"fill-color": T("street.area.color"), "fill-opacity": fade})
    layer(id_="street-area-bridge", type="fill", **src, minzoom=15.5, filter=["==", ["get", "a"], "bridge"],
          paint={"fill-color": T("street.area.bridge.color"), "fill-opacity": fade})
    layer(id_="street-area-outline", type="line", **src, minzoom=15.5, filter=["!=", ["geometry-type"], "Point"],
          paint={"line-color": T("street.area.outline.color"), "line-width": Z("street.area.outline.width"),
                 "line-opacity": fade})
    layer(id_="street-space-lines", type="line", **own_paths(), minzoom=15.5,
          filter=["all", ["==", ["get", "k"], "x"], ["in", ["coalesce", ["get", "fw"], ""], ["literal", ["s", "c", "t"]]]],
          layout={"line-join": "round", "line-cap": "round"},
          paint={"line-color": T("street.space.line.color"), "line-width": Z("street.space.line.width"),
                 "line-opacity": fade})


ROAD_GROUPS = [
    # id, classes, minzoom, colour token prefix
    ("service", ["service"], 13, "road"),
    ("minor", ["minor"], 11, "road"),
    # busier roads stand out by a yellow-to-orange scale by road class (OSM has no traffic counts)
    ("tertiary", ["tertiary"], 10, "tertiary"),
    ("secondary", ["secondary"], 8, "secondary"),
    ("primary", ["primary"], 7, "primary"),
    ("motorway", ["motorway", "trunk"], 6, "motorway"),
]
ON_BRIDGE = ["case", ["==", ["get", "brunnel"], "bridge"], 1, 0]  # bridges over the way below at crossings
STREETS = ("service", "minor")  # small streets: two grey edges with a light lane (owner: no white lines)
# Format 2: from z13 the small streets come from overlays "streets" (smoothed, OpenMapTiles attribute names, so the
# filters stay the same); tools/trim_base.sh drops them from the base map there (owner).
STREETS_ZOOM = 13
OWN_STREETS = {"source": "overlays", "source-layer": "streets"}


def street_layer(id_, minzoom, low_paint=None, own_paint=None, **kw):
    """A layer of small streets (STREETS classes): format 1 from the base map; format 2 from the base map below
    STREETS_ZOOM (id + "-low") and from overlays "streets" above (same id, so ids stay the same in both formats).
    Format 2 only: low_paint / own_paint replace the paint of the "-low" / overlay layer (towns, owner)."""
    if FMT != 2:
        layer(id_=id_, source="base", **{"source-layer": "transportation"}, minzoom=minzoom, **kw)
        return
    if minzoom < STREETS_ZOOM:
        layer(id_=f"{id_}-low", source="base", **{"source-layer": "transportation"}, minzoom=minzoom,
              maxzoom=STREETS_ZOOM, **(kw | ({"paint": low_paint} if low_paint else {})))
    layer(id_=id_, **OWN_STREETS, minzoom=max(minzoom, STREETS_ZOOM), **(kw | ({"paint": own_paint} if own_paint else {})))


def joining_service(id_, low_paint, **kw):
    """Format 2, z12: the service roads that join two roads (extract_overlays.py connecting_services), drawn like the other small
    streets there, so a road does not end in the middle of a slope (Chriss 2026-12-29, Vellau). Older cells have none."""
    if FMT == 2:
        layer(id_=f"{id_}-low", **OWN_STREETS, minzoom=12, maxzoom=STREETS_ZOOM, **(kw | {"paint": low_paint}))


# Private driveways / parking aisles (overlay "streets", access no / private): not drawn below PRIVATE_SERVICE_ZOOM –
# nobody may use them, and close to a town they outnumbered the streets (owner)
PRIVATE_SERVICE_ZOOM = 17
PRIVATE_SERVICE = ["all", ["==", ["get", "access"], "no"],
                   ["in", ["coalesce", ["get", "service"], ""], ["literal", ["driveway", "parking_aisle"]]]]


def street_opacity(opacity):
    """Opacity of a small street (overlay "streets"): 0 for a private driveway / parking aisle below
    PRIVATE_SERVICE_ZOOM."""
    return ["step", ["zoom"], ["case", PRIVATE_SERVICE, 0, opacity], PRIVATE_SERVICE_ZOOM, opacity]


def town_street_paint(gid, lane):
    """Format 2 overlay streets from z13: in town (u = 1) a white lane, a little wider, with light grey edges – the
    grid reads at a glance; outside towns a warm light lane, two grey edges). lane: the lane, else the
    two edges (casing)."""
    gap = town_or(f"street.town.{gid}.gap", f"street.{gid}.gap")
    if lane:
        return {"line-color": ["case", TOWN, T("street.town.lane.color"), T("street.lane.color")],
                "line-opacity": street_opacity(["case", TOWN, 1, T("street.lane.opacity")]), "line-width": gap}
    return {"line-color": town_or("street.town.edge.color", "street.edge.color"), "line-gap-width": gap,
            "line-width": town_or("street.town.edge.width", "street.edge.width"), "line-opacity": street_opacity(1)}


def by_class(gids, key, zooms):
    """The width "<key % gid>" of several ROAD_GROUPS in one expression: a stop at each of `zooms`, matched by class
    (one layer instead of one per class)."""
    classes = {gid: c for gid, c, _, _ in ROAD_GROUPS}

    def at(gid, z):
        st = style_theme.stops(key % gid)
        if z <= st[0][0]:
            return st[0][1]
        (z0, v0), (z1, v1) = next(p for p in zip(st, st[1:]) if p[0][0] <= z <= p[1][0])
        return round(v0 + (v1 - v0) * (1.2 ** (z - z0) - 1) / (1.2 ** (z1 - z0) - 1), 2)   # zoom()'s curve
    out = []
    for z in zooms:
        out += [z, ["match", ["get", "class"], *[x for g in gids[1:] for x in (classes[g], at(g, z))], at(gids[0], z)]]
    return interp(*out)


def tunnels():
    """Road and railway tunnels from z12, below every casing, lane, route and name: what is above the ground crosses
    over them. A road: a pale see-through lane in its class colour between two dashed edges; a railway: a dashed line in
    the rail colour (Chriss 2026-12-29: a road or railway must not seem to end at the portal). One layer for the big
    roads, one for the small streets (each: lane, edges), not one per class. The ids start with "tunnel-", never "road-":
    the route bands go below the first "road-" layer (BAND_SLOT_BEFORE)."""
    cls = ["get", "class"]
    tunnel = ["==", ["get", "brunnel"], "tunnel"]
    layer(id_="tunnel-rail", type="line", source="base", **{"source-layer": "transportation"}, minzoom=12,
          filter=["all", ["==", cls, "rail"], tunnel], layout={"line-join": "round"},
          paint={"line-color": T("rail.color"), "line-width": Z("tunnel.rail.width"),
                 "line-opacity": T("tunnel.rail.opacity"), "line-dasharray": T("tunnel.rail.dash")})
    big = [g for g in ROAD_GROUPS if g[0] not in STREETS]

    def colour(token):
        return ["match", cls, *[x for _, c, _, col in big[1:] for x in (c, T(f"{col}.{token}"))], T(f"{big[0][3]}.{token}")]
    edge = {"line-width": Z("tunnel.edge.width"), "line-dasharray": T("tunnel.edge.dash")}
    fill = {"line-opacity": T("tunnel.fill.opacity")}
    kw = dict(type="line", filter=["all", ["in", cls, ["literal", [c for g in big for c in g[1]]]], tunnel],
              layout={"line-join": "round"})
    width = by_class([g[0] for g in big], "road.%s.width", (12, 14, 16, 18))
    for id_, paint in (("tunnel-road-fill", {"line-color": colour("tunnel"), "line-width": width, **fill}),
                       ("tunnel-road", {"line-color": colour("casing"), "line-gap-width": width, **edge})):
        layer(id_=id_, source="base", **{"source-layer": "transportation"}, minzoom=12, **kw, paint=paint)
    kw["filter"] = ["all", ["in", cls, ["literal", list(STREETS)]], tunnel]
    gap, low = by_class(STREETS, "street.%s.gap", (13, 14, 16, 18)), Z("street.low.minor.gap")
    for id_, paint, wide in (("tunnel-street-fill", {"line-color": T("street.lane.color"), **fill}, "line-width"),
                             ("tunnel-street", {"line-color": T("street.edge.color"), **edge}, "line-gap-width")):
        # from z13 a private driveway shows as late as above the ground (street_opacity)
        street_layer(id_, 12, low_paint={**paint, wide: low},
                     own_paint={**paint, wide: gap, "line-opacity": street_opacity(paint.get("line-opacity", 1))},
                     **kw, paint={**paint, wide: gap})


def roads():
    cls = ["get", "class"]
    not_tunnel = ["!=", ["get", "brunnel"], "tunnel"]
    for gid, classes, minz, col in ROAD_GROUPS:
        f = ["all", ["in", cls, ["literal", classes]], not_tunnel]
        paint = ({"line-color": T("street.edge.color"), "line-gap-width": Z(f"street.{gid}.gap"),
                  "line-width": Z("street.edge.width")} if gid in STREETS else
                 {"line-color": T(f"{col}.casing"), "line-gap-width": Z(f"road.{gid}.width"),
                  "line-width": Z("road.casing.width")})
        kw = dict(type="line", filter=f, layout={"line-join": "round", "line-cap": "round", "line-sort-key": ON_BRIDGE},
                  paint=paint)
        if gid in STREETS:
            low = {"line-color": T("street.low.edge.color"), "line-gap-width": Z("street.low.minor.gap"),
                   "line-width": Z("street.low.edge.width")}
            street_layer(f"road-{gid}-casing", max(minz, 10), low_paint=low, own_paint=town_street_paint(gid, False), **kw)
            if gid == "service":
                joining_service(f"road-{gid}-casing", low, **kw)
        else:
            layer(id_=f"road-{gid}-casing", source="base", **{"source-layer": "transportation"}, minzoom=max(minz, 10), **kw)
            # a thin edge of the same colour, moved above the bike route band (road_edges_on_top()): a main road on a
            # route keeps its edge instead of blurring into the mint band (owner, Benrather Straße)
            layer(id_=f"road-{gid}-edge", source="base", **{"source-layer": "transportation"}, minzoom=max(minz, 10),
                  **(kw | {"paint": {**paint, "line-width": Z("road.edge.width")}}))
    if FMT == 2:
        # pedestrian streets in town: a mid-grey edge like a street's, so the pale lane (lanes()) reads on built-up land
        # (owner, Hilden old town: "the roads are very low contrast")
        layer(id_="pedestrian-town-casing", type="line", **own_paths(), minzoom=14, filter=PEDESTRIAN_TOWN,
              layout={"line-join": "round", "line-cap": "round"},
              paint={"line-color": Z("pedestrian.town.edge.color"), "line-gap-width": Z("pedestrian.town.width"),
                     "line-width": Z("pedestrian.town.edge.width")})

def track_edges():
    """Edges of two-edge tracks (and the single dashed track below TRACK_DOTS_ZOOM). Drawn with the road casings,
    below every lane / road fill (lanes()), so a track meeting a street or road stops at that road's edge."""
    own = {"source": "paths", "minzoom": LOW_ZOOM_SOLID}
    k = ["get", "k"]
    track = ["all", ["==", k, "t"], ["!", ["has", "pv"]]]
    tt = ["coalesce", ["get", "tt"], 0]
    layer(id_="track-own-paved", type="line", **own, filter=["all", ["==", k, "t"], ["has", "pv"]],
          layout={"line-join": "round"},
          paint={"line-color": T("street.edge.color"), "line-width": Z("street.edge.width"), "line-gap-width": Z("street.minor.gap")})
    # Bike view (owner, "the brown ways look very dominant"): a track is a light lane with thin grey-beige
    # edges at every zoom; its grade shows in the lane colour (lanes()). The hiking look (dashed / dotted brown edges)
    # is the "-hikeview" set. MapController.setOverlay shows "-bikeview" layers for bike activities, "-hikeview" ones
    # for hiking (an older app shows the hiking look).
    layer(id_=f"track-bike-edges{BIKEVIEW}", type="line", source="paths", minzoom=LOW_ZOOM_SOLID, filter=track,
          layout={"line-join": "round", "line-cap": "round", "visibility": "none"},
          paint={"line-color": T("track.bike.edge.color"), "line-width": Z("track.bike.edge.width"),
                 "line-gap-width": Z("track.bike.gap")})
    layer(id_=f"track-own-single{HIKEVIEW}", type="line", **own, maxzoom=TRACK_DOTS_ZOOM, filter=track, layout={"line-join": "round"},
          paint={"line-color": T("track.color"), "line-width": Z("track.single.width"), "line-dasharray": T("track.dash.single")})
    # Dotted edges: butt caps + miter joins, dots = short dashes (theme track.dash.*, square). MapLibre gives every
    # vertex of a round join fan and of a round cap the same distance along the line, so with round caps / joins
    # the whole join arc (outer side of every bend) and the half ring at each way end took one dash value – nearly
    # always "on" with dots that close together – and drew solid brown (owner). Butt caps end the edges
    # flat under the lane's round cap; miter joins add no fan (sharp hairpins fall back to a small bevel).
    # Kept on purpose though every other way has round joins: smoothed tracks (extract_overlays --smooth)
    # turn by at most ~15° per vertex, where miter and round look the same; a round join would bring the solid arcs
    # back at the corners that stay sharp (junction nodes).
    for sid, f in (("compact", ["==", tt, 1]), ("medium", ["any", ["==", tt, 2], ["==", tt, 0]]),
                   ("loose", ["==", tt, 3]), ("soft", [">=", tt, 4])):
        layer(id_=f"track-own-{sid}{HIKEVIEW}", type="line", source="paths", minzoom=TRACK_DOTS_ZOOM, filter=["all", track, f],
              layout={"line-cap": "butt", "line-join": "miter"},
              paint={"line-color": T("track.color"), "line-width": Z("track.dot.width"), "line-gap-width": Z("track.gap"),
                     "line-dasharray": T(f"track.dash.{sid}")})


def lanes():
    """All lane fills, after ALL edges / casings (track_edges(), roads()) – classic casing-then-fill order across every
    way class (owner: crossings looked messy, side-street edges ran across the main street). A two-edge way
    without a fill let the edges of one way run straight across the other way's lane, and the round caps closed every
    way piece with a ring / "c"-hook at each junction. With the lanes on top, junctions merge into one road and end caps
    disappear under the neighbour's lane. Order = who wins at a junction: tracks < paved tracks < service < minor <
    tertiary … motorway, so a smaller way's lane never cuts the bigger road's lane. Bridges sort above (line-sort-key)."""
    own = {"source": "paths", "minzoom": LOW_ZOOM_SOLID}
    k = ["get", "k"]
    track = ["all", ["==", k, "t"], ["!", ["has", "pv"]]]
    cls = ["get", "class"]
    not_tunnel = ["!=", ["get", "brunnel"], "tunnel"]
    rl = {"line-join": "round", "line-cap": "round"}
    # Track lanes: exactly the gap width, so the own edges stay fully visible; slightly transparent (token), so the
    # route band under the track still tints the lane a little.
    lane = {"line-color": T("track.lane.color"), "line-opacity": T("track.lane.opacity")}
    layer(id_=FIRST_LANE, type="line", source="paths", minzoom=TRACK_DOTS_ZOOM, filter=track,
          layout=rl, paint={**lane, "line-width": Z("track.gap")})
    # bike view: the track lane, lighter the better the grade (tracktype 1 compact … 4–5 soft; 0 = unknown, as grade 2)
    tt = ["coalesce", ["get", "tt"], 0]
    layer(id_=f"track-bike-lane{BIKEVIEW}", type="line", source="paths", minzoom=LOW_ZOOM_SOLID, filter=track,
          layout={**rl, "visibility": "none"},
          paint={"line-color": ["case", ["==", tt, 1], T("track.bike.lane.compact"), ["==", tt, 3], T("track.bike.lane.loose"),
                                [">=", tt, 4], T("track.bike.lane.soft"), T("track.bike.lane.medium")],
                 "line-width": Z("track.bike.gap")})
    # paved track = small street: street lane
    slane = {"line-color": T("street.lane.color"), "line-opacity": T("street.lane.opacity")}
    layer(id_="track-own-paved-lane", type="line", **own, filter=["all", ["==", k, "t"], ["has", "pv"]],
          layout=rl, paint={**slane, "line-width": Z("street.minor.gap")})
    if FMT == 2:
        # pedestrian streets in town: a pale warm lane like a small street (not a dark line); squares (area=yes, "ar")
        # are left out – their outline is no street
        layer(id_="pedestrian-town", type="line", **own_paths(), minzoom=14,
              filter=PEDESTRIAN_TOWN, layout=rl,
              paint={"line-color": T("pedestrian.town.color"), "line-width": Z("pedestrian.town.width")})
    for gid, classes, minz, col in ROAD_GROUPS:
        f = ["all", ["in", cls, ["literal", classes]], not_tunnel]
        lay = {**rl, "line-sort-key": ON_BRIDGE}
        if gid in STREETS:
            # small streets: light lane exactly the gap between the two grey edges (edges unchanged)
            low = {"line-color": T("street.low.lane.color"), "line-opacity": T("street.lane.opacity"),
                   "line-width": Z("street.low.minor.gap")}
            street_layer(f"road-{gid}-lane", max(minz, 10), type="line", filter=f, layout=lay,
                         paint={**slane, "line-width": Z(f"street.{gid}.gap")}, low_paint=low,
                         own_paint=town_street_paint(gid, True))
            if gid == "service":
                joining_service(f"road-{gid}-lane", low, type="line", filter=f, layout=lay)
            continue
        fill = T(f"{col}.fill")
        layer(id_=f"road-{gid}", type="line", source="base", **{"source-layer": "transportation"},
              minzoom=minz, filter=f, layout=lay,
              # below z10 there is no casing: major roads in one darker colour so they stay visible ("<col>.low", lighter
              # than the casing: a calmer region view where the routes stand out – owner)
              paint={"line-color": fill if minz >= 10 else ["step", ["zoom"], T(f"{col}.low", T(f"{col}.casing")), 10, fill],
                     "line-width": Z(f"road.{gid}.width")})


def railways():
    cls = ["get", "class"]
    not_tunnel = ["!=", ["get", "brunnel"], "tunnel"]
    # Railways are an important orientation feature (owner request): visible from z8, with a light
    # casing so they read on any background, and a classic white hatch from z12.
    layer(id_="rail-casing", type="line", source="base", **{"source-layer": "transportation"}, minzoom=11,
          filter=["all", ["==", cls, "rail"], not_tunnel],
          paint={"line-color": T("rail.casing.color"), "line-width": Z("rail.casing.width")})
    layer(id_="rail", type="line", source="base", **{"source-layer": "transportation"}, minzoom=8,
          filter=["all", ["==", cls, "rail"], not_tunnel],
          paint={"line-color": T("rail.color"), "line-width": Z("rail.width")})
    layer(id_="rail-hatch", type="line", source="base", **{"source-layer": "transportation"}, minzoom=12,
          filter=["all", ["==", cls, "rail"], not_tunnel],
          paint={"line-color": T("rail.hatch.color"), "line-width": Z("rail.hatch.width"),
                 "line-dasharray": [3, 3]})
    layer(id_="aerialway", type="line", source="base", **{"source-layer": "transportation"}, minzoom=12,
          filter=["in", cls, ["literal", ["aerialway", "cable_car"]]],
          paint={"line-color": T("aerialway.color"), "line-width": Z("aerialway.width")})


def route_bands():
    # One transparent green band without edges for every activity (owner, colour from the analysis in
    # docs/design/map-colour-analysis.md), drawn over street / road lanes (they show green-tinted) and under paths and trails, so the ways stay readable.
    # opaque_bands() splits it: an opaque copy below the streets + a same-coloured see-through copy here (no dark dots).
    # extract_overlays.py merges route pieces into continuous lines (the transparent band would darken where pieces
    # meet); the original pieces of major routes come again as "majoronly" copies for the pink highlight and labels.
    # The app shows the band of the current activity (MapController.setOverlay toggles routes-<kind>*).
    # No MTB band (map vs router audit #7): mtb.brf ignores route=mtb relations and rewards cycle
    # routes, so MTB / MTB e-bike show the cycle route band ("routes-bike").
    for kind, minz in (("hike", 10), ("bike", 9)):
        vis = "visible" if kind == "hike" else "none"
        flt = ["==", ["get", "kind"], kind]
        band_w = Z("route.band.width", interp(9, 1.2, 12, 2.0, 13, 2.6, 14, 7, 15, 12, 18, 18, base=1))
        # optional dark edge on both sides of the band (theme token): the band reads on forest green and on pale land
        if T("route.band.edge.color", None):
            layer(id_=f"routes-{kind}-edge", type="line", source="routes", minzoom=minz, filter=flt,
                  layout={"line-join": "round", "line-cap": "round", "visibility": vis},
                  paint={"line-color": T("route.band.edge.color"), "line-width": Z("route.band.edge.width")})
        band = ["all", flt, ["!", ["has", "majoronly"]]]
        if kind == "bike":
            bike_route_lines(minz, band)
            continue
        band = hike_band_filter(DEFAULT_SAC_LIMIT, over=False)
        layer(id_=f"routes-{kind}", type="line", source="routes", minzoom=minz,
              filter=band,
              layout={"line-join": "round", "line-cap": "round", "visibility": vis},
              # Zoomed out the route IS a thin solid line (overview, low_fade); from LOW_FROM to LOW_TO it widens and
              # lightens into the soft band. Our own look.
              paint=route_band_paint())
        if kind == "hike":
            # pieces over trails above the user's T level (the router forbids them): grey dashes instead of the band
            # (owner after the renders: a plain grey band, no dashes)
            layer(id_="routes-hike-over", type="line", source="routes", minzoom=minz,
                  filter=hike_band_filter(DEFAULT_SAC_LIMIT, over=True),
                  layout={"line-join": "round", "line-cap": "round", "visibility": vis},
                  paint={"line-color": T("route.over.color", "#6f6f6f"),
                         "line-opacity": low_fade(T("route.over.opacity", 0.55), T("route.low.opacity", 1), band_from(), band_to()),
                         "line-width": low_to_close("route.low.width", band_w)})
            # the grey band names its level (owner 2026-11-07, "T3 im grauen Band"): a first-time user does not know
            # what grey means – the piece's "sac" as "T3" along the line, dark red with a white halo (reads on the grey
            # band and on forest green); "hx" pieces (no T level at all: via ferrata, no trail) say "×" (the bundled
            # Noto Sans has no ✕). Its filter follows the T level like the band's (ActivityLayers.hikeRouteFilters,
            # MapController.setSacLimit).
            layer(id_="routes-hike-over-label", type="symbol", source="routes", minzoom=14.5,
                  filter=hike_band_filter(DEFAULT_SAC_LIMIT, over=True),
                  layout={"symbol-placement": "line", "symbol-spacing": T("route.over.label.spacing", 130),
                          "text-field": ["case", ["has", "hx"], "×",
                                         ["concat", "T", ["to-string", ["coalesce", ["get", "sac"], ""]]]],
                          "text-font": T("font.medium"), "text-size": interp(14.5, 15, 17, 18, base=1),
                          "text-max-angle": 70, "text-padding": 2, "text-keep-upright": True, "visibility": vis},
                  paint={"text-color": T("route.over.label.color", "#B3261E"),
                         "text-halo-color": T("route.over.label.halo", "#FFFFFF"), "text-halo-width": 2.2})
        # Major routes (regional / national / international network, e.g. Via Claudia Augusta, E5, Etschradweg):
        # Komoot-like – the band itself alternates green and soft pink dashes (same width, slightly transparent, so
        # the path inside stays visible), plus the route name along the line.
        # Long distance only (net >= 3, owner, as for bikes): pink zoomed out = exactly the routes with the
        # pink-green band close in. Regional routes (net 2) get the normal band close in, the dark-green regional line
        # zoomed out (route_tiers()), and keep their name label (in the regional route colour).
        net = ["coalesce", ["get", "net"], 0]
        major = ["all", flt, [">=", net, 3]]
        named = ["all", flt, [">=", net, 2]]
        # zoomed out: the major route as a thin solid pink line on top of the green one
        layer(id_=f"routes-{kind}-major-low", type="line", source="routes", minzoom=minz, maxzoom=13.5,
              filter=major, layout={"line-join": "round", "line-cap": "round", "visibility": vis},
              paint=route_low_paint())
        layer(id_=f"routes-{kind}-major", type="line", source="routes", minzoom=13.5,
              filter=major, layout={"line-join": "round", "visibility": vis},
              paint={"line-color": T("route.major.color"), "line-width": Z("route.width"),
                     "line-opacity": T("route.major.opacity"), "line-dasharray": T("route.major.dash")})
        layer(id_=f"routes-{kind}-major-label", type="symbol", source="routes", minzoom=12,
              filter=["all", named, ["!=", ["coalesce", ["get", "name"], ""], ""]],
              layout={"symbol-placement": "line", "symbol-spacing": interp(12, 300, 16, 500),
                      "text-field": ["get", "name"], "text-font": T("font.medium"), "text-size": interp(12, 10, 16, 12, base=1),
                      "text-max-angle": 30, "text-padding": 4, "text-offset": [0, 1.0], "visibility": vis},
              paint={"text-color": ["case", [">=", net, 3], T("route.major.label.color"),
                                    T("route.regional.label.color", T("route.bike.label.color"))],
                     "text-halo-color": T("label.halo.color"), "text-halo-width": 1.5})


def bike_route_lines(minz, band):
    """Signed cycle routes for the bike activities – the same two layers as hiking (owner): a green line marks
    a way good for the bike (green_ways(), bike_map()), a band marks a signed route.
    - Local / regional routes: a wide soft mint band UNDER the way – above the road casings, below every lane / road
      fill: a street on the route gets a mint border instead of its grey edge and stays readable (also a wide main road,
      where a band below the casing hardly showed – owner, Düsseldorfer Straße); on a cycleway the path line
      runs inside it. Light while zoomed out (dense networks, e.g. NRW).
    - Long-distance routes (net >= 3: national, EuroVelo): exactly the hiking major-route look on top – the green band
      with pink dashes (thin pink line zoomed out) and the name.
    Ids: routes-bike, routes-bike-over (the long route's green band; bikes have no T-level pieces), routes-bike-major-low,
    routes-bike-major, routes-bike-major-label – the suffixes MapController.setOverlay switches."""
    lay = {"line-join": "round", "line-cap": "round", "visibility": "none"}
    first = len(L)
    # the band appears only from the overview zoom on (low_fade 0 -> its opacity), growing out of the thin line
    layer(id_="routes-bike", type="line", source="routes", minzoom=minz, filter=band, layout=lay,
          paint={"line-color": T("route.bike.color"), "line-opacity": low_fade(Z("route.bike.opacity"), 0, band_from(), band_mid()),
                 "line-width": low_to_close("route.low.width", Z("route.bike.width"))})
    # above the casings / track edges, below the lanes
    bands, L[first:] = L[first:], []
    at = next(i for i, lyr in enumerate(L) if lyr["id"] == FIRST_LANE)
    L[at:at] = bands
    # Overview (zoomed out): the route as a thin dark-green line ON the streets (above the lanes – the band below them
    # would be hidden by a street lane at these widths), fading out while the band fades in. "-low": MapController
    # switches it with routes-bike.
    layer(id_="routes-bike-low", type="line", source="routes", minzoom=minz, maxzoom=band_to(), filter=band, layout=lay,
          paint={"line-color": T("route.bike.low.color"), "line-width": Z("route.low.width"),
                 "line-opacity": low_fade(0, T("route.low.opacity", 1), band_mid(), band_to())})
    # long distance: the hiking major-route band (route_bands()); only the "majoronly" pieces carry net
    long = ["all", ["==", ["get", "kind"], "bike"], [">=", ["coalesce", ["get", "net"], 0], 3]]
    layer(id_="routes-bike-over", type="line", source="routes", minzoom=minz, filter=long, layout=lay,
          paint=route_band_paint())
    layer(id_="routes-bike-major-low", type="line", source="routes", minzoom=minz, maxzoom=13.5, filter=long, layout=lay,
          paint=route_low_paint())
    layer(id_="routes-bike-major", type="line", source="routes", minzoom=13.5, filter=long,
          layout={"line-join": "round", "visibility": "none"},
          paint={"line-color": T("route.major.color"), "line-width": Z("route.width"),
                 "line-opacity": T("route.major.opacity"), "line-dasharray": T("route.major.dash")})
    # every named route piece (today only net >= 2 pieces carry a name – extract_overlays.py merged_routes; local routes
    # such as "Radweg Rund um Hilden" get their label once the pipeline writes named pieces for them too)
    named = ["all", ["==", ["get", "kind"], "bike"], ["!=", ["coalesce", ["get", "name"], ""], ""]]
    # Long names ("Veloroute VR1 Hilden-Ohligs-Wald-Vohwinkel") need room: closer label candidates and a looser bend
    # limit than the hiking names, or a phone screen showed none (render test, schema-7 label lines)
    layer(id_="routes-bike-major-label", type="symbol", source="routes", minzoom=12, filter=named,
          layout={"symbol-placement": "line", "symbol-spacing": interp(12, 200, 16, 320),
                  "text-field": ["get", "name"], "text-font": T("font.medium"), "text-size": interp(12, 10, 16, 12, base=1),
                  "text-max-angle": 40, "text-padding": 2, "text-offset": [0, 1.0], "visibility": "none"},
          paint={"text-color": ["case", [">=", ["coalesce", ["get", "net"], 0], 3], T("route.major.label.color"),
                                T("route.bike.label.color")],
                 "text-halo-color": T("label.halo.color"), "text-halo-width": 1.5})


def route_band_paint():
    """The hiking route band (also a long-distance cycle route's band): a thin solid line in the overview, from LOW_FROM to
    LOW_TO widening and lightening into the soft transparent band."""
    band_w = Z("route.band.width", interp(9, 1.2, 12, 2.0, 13, 2.6, 14, 7, 15, 12, 18, 18, base=1))
    return {"line-color": T("route.band.color"),
            "line-opacity": low_fade(T("route.opacity"), T("route.low.opacity", 1), band_from(), band_to()),
            "line-width": low_to_close("route.low.width", band_w)}


def route_low_paint():
    """Overview line of a long-distance route (net >= 3): one pink-violet line for hiking and bikes, below LOW_FROM (owner:
    "bike roads zoomed out are red like streets – pink, a bit wider"). A light halo below it comes from
    route_halos()."""
    width = Z("route.low.major.width", interp(9, 1.2, 12, 2.0, 13, 2.6, base=1))
    return {"line-color": T("route.low.major.color", T("route.major.line.color")), "line-width": width}


def hike_band_filter(limit, over):
    """Hiking route band pieces at / below (over=False) or above (over=True) the T level `limit` (route "sac", set by
    extract_overlays.py; pieces without it count as T0), and pieces the hiking profile forbids at any level ("hx":
    via ferrata, trail_visibility=no, private – packages with router classes). MapController.setSacLimit builds the
    same two filters."""
    sac = ["coalesce", ["get", "sac"], 0]
    return ["all", ["==", ["get", "kind"], "hike"], ["!", ["has", "majoronly"]],
            ["any", [">", sac, limit], ["has", "hx"]] if over else ["all", ["<=", sac, limit], ["!", ["has", "hx"]]]]


def paths():
    """Ways for walking and riding (owner, docs/design/map-colour-analysis.md), all without white:
    path = thin black line; mountain trail = black dots (trails()); track (forest / farm road) = brown – one dashed
    line up to z14.5, then two dotted edges whose dot spacing shows the surface (tracktype); paved track = like a
    small street (two grey edges). From z13 paths and tracks come from our own exact paths.geojson (extract_overlays),
    so a dotted trail has no solid base-map line underneath. Without that file (older map packages) the base map's
    lines are drawn instead (layers marked "onpath:fallback-for": "paths", kept by the app's OptionalSources only then)."""
    cls = ["get", "class"]
    not_tunnel = ["!=", ["get", "brunnel"], "tunnel"]
    paved = ["==", ["get", "surface"], "paved"]
    base_track = ["all", ["==", cls, "track"], not_tunnel]
    foot = ["all", ["==", cls, "path"], ["!=", ["get", "subclass"], "cycleway"], not_tunnel]
    steps = ["==", ["get", "subclass"], "steps"]
    pw = Z("path.width")
    fb = {"onpath:fallback-for": "paths"}
    tl = {"source": "base", "source-layer": "transportation"}
    # zoomed out (base map): one thin solid darker line. Format 1 only: format 2's overlay "paths" has every path / track
    # at z11-12 (trails-low), with the town flag – the base map's copy would draw town footways a second time
    if FMT == 1:
        layer(id_="track-low", type="line", **tl, minzoom=12, maxzoom=LOW_ZOOM_SOLID, filter=base_track,
              layout={"line-join": "round"}, paint={"line-color": T("track.color"), "line-width": Z("track.low.width")})
        layer(id_="path-low", type="line", **tl, minzoom=12, maxzoom=LOW_ZOOM_SOLID, filter=["all", foot, ["!", steps]],
              layout={"line-join": "round"}, paint={"line-color": T("path.low.color"), "line-width": pw})
    # fallback without paths.geojson (format 1 only: format 2 always has the overlay)
    if FMT == 1:
        paths_base_fallback(tl, base_track, foot, steps, pw, fb)
    if FMT == 2:
        own = own_paths()
        cyc = ["all", ["==", SUB, "cycleway"], NOT_TUNNEL_OWN]
        layer(id_="cycleway", type="line", **own, minzoom=13, layout={"line-join": "round"},
              filter=["all", cyc, ["!", ["has", "uv"]]], paint=path_paint())
        layer(id_="cycleway-unpaved", type="line", **own, minzoom=13, layout={"line-join": "round"},
              filter=["all", cyc, ["has", "uv"]], paint={**path_paint(), "line-dasharray": T("cycleway.dash")})
        layer(id_="path-steps", type="line", **own, minzoom=14, layout={"line-join": "round"},
              filter=["all", ["==", SUB, "steps"], NOT_TUNNEL_OWN],
              paint={**path_paint(), "line-width": Z("steps.width"), "line-dasharray": T("steps.dash")})
    else:
        paths_base_lines(tl, foot, steps)
    # own exact data
    own = {"source": "paths", "minzoom": LOW_ZOOM_SOLID}
    k = ["get", "k"]
    own_flt = ["all", ["==", k, "p"], ["!", ["has", "st"]], ["<", ["get", "sac"], 2], ["<", ["coalesce", ["get", "vis"], 0], 3]]
    layer(id_="paths-own", type="line", **own,
          filter=own_flt + [["any", NOT_TOWN, NOT_TUNNEL_OWN]] if FMT == 2 else own_flt,
          layout={"line-join": "round", "line-cap": "round"}, paint=path_paint())
    if FMT == 2:
        # town passages / underpasses (tunnel = building_passage …, overlay tn): a faint dashed line from z16 – drawn
        # solid, a passage ran straight through a block of houses (owner, Hilden old town)
        # Only covered passages: tn "p" (building_passage, covered, indoor) and the old flag tn 1 (cells before the
        # split). A real underpass (tn "t": tunnel = yes under a railway / road) is a clear path, below.
        underpass = ["==", ["to-string", ["get", "tn"]], "t"]
        layer(id_="paths-tunnel-town", type="line", **own_paths(), minzoom=16,
              filter=["all", ["==", k, "p"], ["has", "tn"], ["!", underpass], TOWN], layout={"line-join": "round"},
              paint={"line-color": T("path.town.color"), "line-width": Z("path.town.width"),
                     "line-dasharray": T("path.town.tunnel.dash"),
                     "line-opacity": interp(16, 0, 17, T("path.town.tunnel.opacity"), base=1)})
        # Underpasses (owner, Hilden station: "important – make it more prominent"): a clear path line at
        # the normal path weight with thin dashed tunnel edges, above the railway and the streets it passes under.
        # Every activity, from z15. Needs tn "t" from the pipeline (cells with the old flag tn 1 keep the faint look).
        upath = ["all", underpass, ["any", ["in", k, ["literal", ["p", "l"]]],
                                    ["in", SUB, ["literal", ["footway", "cycleway", "pedestrian", "steps", "bridleway"]]]]]
        layer(id_="paths-underpass-edge", type="line", **own_paths(), minzoom=15, filter=upath,
              layout={"line-join": "round"},
              paint={"line-color": T("path.underpass.edge.color"), "line-width": Z("path.underpass.edge.width"),
                     "line-gap-width": Z("path.width"), "line-dasharray": T("path.underpass.edge.dash")})
        layer(id_="paths-underpass", type="line", **own_paths(), minzoom=15, filter=upath,
              layout={"line-join": "round", "line-cap": "round"},
              paint={"line-color": ["case", TOWN, T("path.underpass.town.color"), T("path.color")],
                     "line-width": Z("path.width")})
        # gap fix (extract_overlays.py link_pieces): the hidden sidewalk / crossing piece between a path end and the
        # nearest drawn way, drawn like the path it continues
        layer(id_="paths-link", type="line", **own, filter=["==", k, "l"],
              layout={"line-join": "round", "line-cap": "round"}, paint=path_paint())


def path_paint():
    """Path line: near-black in the country and in parks; in towns (u = 1, format 2) thin mid-grey and only from z14
    (fades in from z13) – town footways were hundreds of dark dashes zoomed out (owner). Without u (format 1,
    older cells) always the plain path line."""
    if FMT != 2:
        return {"line-color": T("path.color"), "line-width": Z("path.width")}
    return {"line-color": ["case", TOWN, T("path.town.color"), T("path.color")],
            "line-width": town_or("path.town.width", "path.width"), "line-opacity": town_fade(14)}


def paths_base_fallback(tl, base_track, foot, steps, pw, fb):
    layer(id_="track-base", type="line", **tl, minzoom=LOW_ZOOM_SOLID, filter=base_track, metadata=fb,
          layout={"line-join": "round"},
          paint={"line-color": T("track.color"), "line-width": Z("track.single.width"), "line-dasharray": T("track.dash.single")})
    layer(id_="path-base", type="line", **tl, minzoom=LOW_ZOOM_SOLID, filter=["all", foot, ["!", steps]], metadata=fb,
          layout={"line-join": "round"}, paint={"line-color": T("path.color"), "line-width": pw})


def paths_base_lines(tl, foot, steps):
    """Format 1: cycleways (black path line, unpaved dashed – green on top where good for the activity, green_ways())
    and steps from the base map."""
    cls = ["get", "class"]
    not_tunnel = ["!=", ["get", "brunnel"], "tunnel"]
    cyc = ["all", ["==", cls, "path"], ["==", ["get", "subclass"], "cycleway"], not_tunnel]
    cw = Z("path.width")  # a plain path line (owner: no blue ways)
    layer(id_="cycleway", type="line", **tl, minzoom=13, layout={"line-join": "round"},
          filter=["all", cyc, ["!=", ["get", "surface"], "unpaved"]],
          paint={"line-color": T("path.color"), "line-width": cw})
    layer(id_="cycleway-unpaved", type="line", **tl, minzoom=13, layout={"line-join": "round"},
          filter=["all", cyc, ["==", ["get", "surface"], "unpaved"]],
          paint={"line-color": T("path.color"), "line-width": cw, "line-dasharray": T("cycleway.dash")})
    layer(id_="path-steps", type="line", **tl, minzoom=14, layout={"line-join": "round"},
          filter=["all", foot, steps],
          paint={"line-color": T("path.color"), "line-width": Z("steps.width"), "line-dasharray": T("steps.dash")})


def surface_loose():
    """Bike activities only (MapController.setOverlay shows the "surface-loose-*" layers): a thin warm-brown
    edge on both sides of ways with a loose surface (gravel/stony or natural soft ground, ways.geojson surf ≥ 3)
    or bad smoothness (smooth ≥ 3). Compacted / fine gravel do not count – fine on any bike."""
    loose = ["any", [">=", ["coalesce", ["get", "surf"], 0], 3], [">=", ["coalesce", ["get", "smooth"], 0], 3]]
    # Two looks (owner: the wide brown edges around black paths were "very dominant"), theme
    # "surface.loose.mode": "edge" – a thin dotted brown edge on both sides, from surface.loose.minzoom; "line" – no edge:
    # the path itself drawn brown, and a track's two edges brown instead of grey (bike track look, track_edges()).
    mode = T("surface.loose.mode", "edge")
    minz = T("surface.loose.minzoom", 13)
    for sid, kind, gap in (("track", ["==", ["get", "k"], "t"], "track.bike.gap" if FMT == 2 else "track.gap"),
                           ("path", ["!=", ["get", "k"], "t"], "path.loose.gap")):
        if mode == "line" and sid == "path":
            paint = {"line-color": T("surface.loose.line.color"), "line-width": Z("path.width")}
        elif mode == "line":
            paint = {"line-color": T("surface.loose.line.color"), "line-width": Z("track.bike.edge.width"),
                     "line-gap-width": Z(gap)}
        else:
            paint = {"line-color": T("surface.loose.color"), "line-width": Z("surface.loose.width"), "line-gap-width": Z(gap)}
            if T("surface.loose.dash", None):
                paint["line-dasharray"] = T("surface.loose.dash")
        layer(id_=f"surface-loose-{sid}", type="line", source="ways", minzoom=minz, filter=["all", kind, loose],
              layout={"line-join": "round", "visibility": "none"}, paint=paint)


def trails():
    """Komoot-like path rule (owner), all black – difficulty by rhythm, not colour:
    no grade / T1 = solid (drawn by the base map's path layers), T2–T3 mountain hiking path = round dots,
    T4–T6 alpine path = dot-dash. An opaque light underlay under the dotted ones hides the base map's solid
    line of the same way, so only one clean row of dots shows. The T-labels along the trail give the exact grade."""
    sac = ["get", "sac"]
    # trail_visibility bad or worse: same rhythm, but sparser and lighter dots (faint trail on the ground)
    faint = [">=", ["coalesce", ["get", "vis"], 0], 3]
    graded = ["any", [">=", sac, 2], faint]
    # Zoomed out: one thin solid dark line for every graded trail (dots would only read as noise).
    # Zoomed out every path / track from our own data (the base map has them only from z12–13), so every route line
    # sits on a visible way – like Komoot. Tracks lighter than paths.
    # Towns (format 2 "u"): no footways / paths of built-up land or town parks zoomed out – they would be
    # hundreds of short dark dashes; tracks always stay.
    layer(id_="trails-low", type="line", source="lowways", minzoom=11, maxzoom=LOW_ZOOM_SOLID,
          filter=["any", ["==", ["get", "k"], "t"], ["!", ["has", "u"]]],
          layout={"line-join": "round"},
          paint={"line-color": ["case", ["==", ["get", "k"], "t"], T("track.low.color"), T("trail.low.color")],
                 # one zoom curve with the case inside (MapLibre allows only one zoom expression per property;
                 # a zoom curve inside "case" made MapLibre drop the whole layer)
                 "line-width": interp(11, ["case", ["==", ["get", "k"], "t"], T("lowways.track.width.z11", 0.6), T("lowways.path.width.z11", 0.8)],
                                      13, ["case", ["==", ["get", "k"], "t"], T("lowways.track.width.z13", 1.0), T("lowways.path.width.z13", 1.3)], base=1)})
    for sid, flt in (("mountain", ["all", [">=", sac, 2], ["<=", sac, 3]]), ("alpine", [">=", sac, 4])):
        layer(id_=f"trails-{sid}", type="line", source="trails", minzoom=LOW_ZOOM_SOLID, filter=["all", flt, ["!", faint]],
              layout={"line-cap": "round", "line-join": "round"},
              paint={"line-color": T("trail.color"), "line-width": Z("trail.width"),
                     "line-dasharray": T(f"trail.{sid}.dash")})
    for sid, flt in (("mountain", ["<=", sac, 3]), ("alpine", [">=", sac, 4])):
        layer(id_=f"trails-{sid}-faint", type="line", source="trails", minzoom=LOW_ZOOM_SOLID, filter=["all", flt, faint],
              layout={"line-cap": "round", "line-join": "round"},
              paint={"line-color": T("trail.faint.color"), "line-width": Z("trail.width"),
                     "line-dasharray": T(f"trail.faint.{sid}.dash")})
    # SAC grade ("T1" … "T6") as small black text along the trail, on the other side than the
    # trail name (offset +), so both stay readable. Low priority: dropped first when space is short.
    layer(id_="trails-sac-label", type="symbol", source="trails", minzoom=14, filter=[">=", sac, 1],
          layout={"symbol-placement": "line", "symbol-spacing": interp(14, 220, 17, 320),
                  "text-field": ["concat", "T", ["to-string", sac]], "text-font": T("font.regular"),
                  "text-size": Z("trail.sac.label.size"), "text-max-angle": 30, "text-padding": 2,
                  "text-offset": [0, 0.75]},
          paint={"text-color": T("trail.sac.label.color"), "text-halo-color": T("label.halo.color"),
                 "text-halo-width": 1.2})
    # MTB / MTB e-bike (MapController.setOverlay shows this instead of the T-label): MTB scale ("S0" … "S5") and the
    # SAC grade in one label ("T3 S2") – mtb.brf uses both; two labels on the same anchors would hide each other.
    # Every other activity sees the T-label (also the bikes: trekking / touring forbid T3+).
    t_text = ["concat", "T", ["to-string", sac]]
    s_text = ["concat", "S", ["get", "mtb"]]
    layer(id_="trails-mtb-label", type="symbol", source="trails", minzoom=14,
          filter=["any", ["has", "mtb"], [">=", sac, 1]],
          layout={"symbol-placement": "line", "symbol-spacing": interp(14, 220, 17, 320),
                  "text-field": ["case", ["all", ["has", "mtb"], [">=", sac, 1]], ["concat", t_text, " ", s_text],
                                 ["has", "mtb"], s_text, t_text], "text-font": T("font.regular"),
                  "text-size": Z("trail.sac.label.size"), "text-max-angle": 30, "text-padding": 2,
                  "text-offset": [0, 0.75], "visibility": "none"},
          paint={"text-color": T("trail.sac.label.color"), "text-halo-color": T("label.halo.color"),
                 "text-halo-width": 1.2})


def green_ways():
    """Ways made for walking or cycling, like Komoot's thin green line (owner: "there I know I can walk /
    ride well"). From the base map's transportation layer (class path + subclass + foot / bicycle tags), so no new map
    package is needed. Rule (owner): green = good for the current activity, everything else the normal black
    line – no blue ways. Depends on the activity – the app switches them (MapController.setOverlay):
    - "-foot" (hiking, visible by default): footways, pedestrian zones and cycleways (shared use is common here),
      each unless foot=no, plus paths marked foot=designated;
    - "-bike" (Bike trekking / E-bike, hidden by default): every cycleway, plus footways / pedestrian zones / paths
      with bicycle=yes|designated (cycle lanes beside streets: bike_map());
    - "-touring" (Bike touring): the same, but footways / pedestrian zones / paths only with bicycle=designated;
    - "-mtb" (MTB / MTB e-bike): like "-bike" with MTB's own difficulty limits;
    - no bike layer is green on bicycle=dismount|use_sidepath or on trails the activity's router profile avoids.
    Pedestrian zones are also drawn as a plain path line (all activities) – otherwise they are missing, because
    paths.geojson has no highway=pedestrian and the base map's path layer is only a fallback."""
    if FMT == 2:
        # same rules on the overlay's paths (sub = OSM highway; no sub + not a track = highway=path)
        src = own_paths()
        path = NOT_TUNNEL_OWN
        sub = SUB
        is_path = OWN_PATH
    else:
        src = {"source": "base", "source-layer": "transportation"}
        cls = ["get", "class"]; sub = ["get", "subclass"]
        path = ["all", ["==", cls, "path"], ["!=", ["get", "brunnel"], "tunnel"]]
        is_path = ["==", sub, "path"]
    ped = ["all", path, ["==", sub, "pedestrian"]]
    if FMT == 2:
        ped += [NOT_TOWN, ["!", ["has", "ar"]]]  # in town: pedestrian-town (lanes()); squares: no outline line
    layer(id_="pedestrian-line", type="line", **src, minzoom=13,
          filter=ped, layout={"line-join": "round", "line-cap": "round"},
          paint={"line-color": T("path.color"), "line-width": Z("greenway.width")})
    # never green when the activity may not use the way (owner, private garden footway at Plarserhof):
    # foot / bicycle = no|private, or access=no/private without foot / bicycle = yes|designated|permissive – the same
    # rule as access_restrictions(), so a way never carries both the green line and the no-entry sign
    restricted = ["has", "ac"] if FMT == 2 else ["==", ["get", "access"], "no"]

    def may_use(tag):
        val = ["coalesce", ["get", tag], ""]
        return ["all", ["!", ["in", val, ["literal", ["no", "private"]]]],
                ["any", ["!", restricted], ["in", val, ["literal", ["yes", "designated", "permissive"]]]]]
    foot = ["all", path, may_use("foot"), ["any",
            ["in", sub, ["literal", ["footway", "pedestrian", "cycleway"]]],
            ["all", is_path, ["==", ["coalesce", ["get", "foot"], ""], "designated"]]]]
    # Bikes: one layer per BRouter profile family (map vs router audit, MapController.setOverlay):
    # "-bike" = Bike trekking (trekking.brf), "-touring" = Bike touring / E-bike (touring.brf, OnPath's trekking copy for a
    # normal bike: bicycle=yes / designated paths are good, as in trekking), "-mtb" = MTB / MTB
    # e-bike (mtb.brf).
    # Never green on hard trails (format 2: overlay "sac", and "mtb" = mtb:scale where the map package
    # has it): trekking / touring forbid T3+ and add +30 on T2 and on mtb:scale 2–3, MTB forbids T4+, adds +15 on
    # T3 and ~9000 from mtb:scale 4. Format 1 (base map) has no grades – no difficulty rule there.
    bike_ok = ["all", ["!", ["in", ["coalesce", ["get", "bicycle"], ""], ["literal", ["dismount", "use_sidepath"]]]],
               may_use("bicycle")]

    def bike_way(values, max_sac, max_mtb):
        flt = ["all", path, bike_ok, ["any",
               ["==", sub, "cycleway"],
               ["all", ["any", ["in", sub, ["literal", ["footway", "pedestrian"]]], is_path],
                ["in", ["coalesce", ["get", "bicycle"], ""], ["literal", values]]]]]
        if FMT == 2:
            flt += [["<=", ["coalesce", ["get", "sac"], 0], max_sac], ["<=", ["coalesce", ["get", "mtb"], 0], max_mtb]]
        return flt
    # Router classes (format 2): green = the activity's class is "good" on a path-like way. Hiking: only ways built for
    # walking (footways, pedestrian zones, cycleways, foot=designated paths) – hiking-mountain.brf costs a plain path
    # like a footway, and plain paths keep their black / dotted difficulty look. Bikes: any path-like way (cycleway,
    # footway, pedestrian, bridleway, path) – the profile tells which ones are good. Never tracks or streets.
    hike_kind = ["all", path, ["any", ["in", sub, ["literal", ["footway", "pedestrian", "cycleway"]]],
                               ["all", is_path, ["==", ["coalesce", ["get", "foot"], ""], "designated"]]]]
    bike_kind = ["all", path, ["any", ["in", sub, ["literal", ["footway", "pedestrian", "cycleway", "bridleway"]]],
                               is_path]]
    for mode, flt, visible in (("foot", foot, True), ("bike", bike_way(["yes", "designated"], 1, 1), False),
                               ("touring", bike_way(["yes", "designated"], 1, 1), False),
                               ("mtb", bike_way(["yes", "designated"], 2, 3), False)):
        # bikes: a little wider than the hiking line – the bike's only "good way" mark (owner)
        paint = {"line-color": T("greenway.color"), "line-width": Z("greenway.width" if mode == "foot" else "greenway.bike.width")}
        if FMT == 2:
            flt = ["case", has_class(mode), ["all", hike_kind if mode == "foot" else bike_kind, class_is(mode, 0)], flt]
            # towns: hiking – no green line on town footways / sidewalks (in a town anything is walkable, the line
            # only cluttered); bikes – green ways in town only from z14 (fade in)
            flt = case_and(flt, ["!", ["has", "ar"]])
            if mode == "foot":
                flt = case_and(flt, NOT_TOWN)
            else:
                paint["line-opacity"] = town_fade(14)
        GREENWAY_FILTERS[mode] = flt
        layer(id_=f"greenway-{mode}", type="line", **src, minzoom=13 if mode == "foot" else band_from(),
              filter=flt, layout={"line-join": "round", "line-cap": "round", "visibility": "visible" if visible else "none"},
              paint=paint)


GREENWAY_FILTERS = {}  # mode -> filter of greenway-<mode> (green_ways())


# Format 2: path-like layers whose town part (u = 1) is drawn below the street lanes (above the casings and the bike
# route band), so a footway or cycleway ends at the street's edge instead of running across its lane (owner, Hilden old town: "the green line and
# black lines go into the other street"). Country and park ways keep their place above the lanes: there the hiking
# band lies under the path line, and a path meets a track or road the way it always did.
TOWN_BELOW_STREETS = ("paths-own", "paths-link", "cycleway", "cycleway-unpaved", "path-steps",
                      "greenway-bike", "greenway-touring", "greenway-mtb")
# layers drawn only in towns, moved there as they are
TOWN_ONLY_BELOW_STREETS = ("paths-tunnel-town",)


def route_tiers():
    """Route lines by zoom, one rule for hiking and bikes (owner, region view): below route.tier.regional only
    long-distance routes (net >= 3), from route.tier.regional also regional ones (net 2), from route.tier.local every
    signed route. The merged band lines carry no net (extract_overlays.py merged_routes), so they are the local tier;
    regional routes show before that from their net pieces ("majoronly"), as a "-regional" layer that MapController
    switches with the activity's route layers.
    Layer roles (keep them, other work builds on them): "routes-<kind>-major-low" = the long-distance tier (net >= 3,
    every zoom from its minzoom – region / overview data below z10 may extend it); "routes-<kind>-regional" = net 2 from
    route.tier.regional; the merged band layers = the local tier. Nothing here touches zooms below 10."""
    regional, local = T("route.tier.regional", 10), T("route.tier.local", 12.5)
    net = ["coalesce", ["get", "net"], 0]
    for lyr in list(L):
        i = lyr["id"]
        if i in ("routes-hike", "routes-hike-over", "routes-bike", "routes-bike-low"):
            lyr["minzoom"] = max(lyr.get("minzoom", 0), local)
        if i in ("routes-hike", "routes-bike-low"):
            # a regional route (net 2) before the local tier: its net pieces as the thin green line the local tier starts
            # with (hiking: the band's overview line, bikes: their dark-green overview line) - never pink (owner:
            # pink zoomed out = exactly the routes with the pink-green band close in, long distance only)
            kind = "hike" if i == "routes-hike" else "bike"
            reg = copy.deepcopy(lyr) | {"id": f"routes-{kind}-regional", "minzoom": regional, "maxzoom": local,
                                        "filter": ["all", ["==", ["get", "kind"], kind], ["==", net, 2]]}
            if kind == "hike":
                reg["paint"] = {"line-color": T("route.low.color", T("route.band.color"))}
            reg["paint"]["line-width"] = Z("route.regional.width")
            L.insert(L.index(lyr), reg)


# The wide see-through route bands (hiking green, the grey band above the T level, a long-distance cycle route's
# green band). A see-through line darkens wherever it overlaps itself – round caps where two pieces meet, a branch,
# an out-and-back stretch: dark dots along the band (owner 2026-11-12, Meran: "sieht unprofessionell aus").
# opaque_bands() draws each as two copies that never darken (owner 2026-11-13: keep the green-tinted street inside).
OPAQUE_BANDS = ("routes-hike", "routes-hike-over", "routes-bike-over")
# the see-through copy on top of the streets, switched with the band (ActivityLayers.ROUTE_SUFFIXES "-tint" / "-over-tint")
BAND_TINT = {"routes-hike": "routes-hike-tint", "routes-hike-over": "routes-hike-over-tint",
             "routes-bike-over": "routes-bike-over-tint"}
# the opaque copy goes just below the first road layer (the first casing): every street, track and town path is drawn
# on it, and the tint copy above shows them through
BAND_SLOT_BEFORE = "road-"


def _rgb(c):
    if not (isinstance(c, str) and len(c) == 7 and c[0] == "#"):
        raise ValueError(f"opaque_bands: colour {c!r} must be #rrggbb")
    return [int(c[i:i + 2], 16) for i in (1, 3, 5)]


def over_land(color, opacity, ground=None):
    """`color` drawn at `opacity` over the map's land colour (or `ground`), as one opaque #rrggbb: the same look as the
    see-through line over open land."""
    if not isinstance(opacity, (int, float)):
        raise ValueError(f"opaque_bands: opacity {opacity!r} must be a number")
    fg, bg = _rgb(color), _rgb(ground or T("land.color"))
    return "#" + "".join(f"{round(opacity * f + (1 - opacity) * b):02x}" for f, b in zip(fg, bg))


def opaque_bands():
    """The see-through route bands (OPAQUE_BANDS) as two copies that never darken where pieces overlap, and keep the
    street inside the band green-tinted (owner 2026-11-13, "wie Komoot"):
    - the band itself, opaque, in its colour pre-blended over the land colour (over_land: the same look over open
      land; from the overview line's colour at LOW_FROM to the band colour at LOW_TO), just below the first road
      layer: the streets, tracks and town paths are drawn on it.
    - "<id>-tint" (BAND_TINT) in the band's old place on the streets: the SAME colour and width, see-through
      (theme route.tint.opacity) from LOW_TO on, opaque below LOW_FROM (the overview line on the streets). Over the
      band it changes nothing – also where its pieces overlap (the same colour on the same colour); over a street,
      track or town path inside the band it tints it. Only where two pieces overlap on a street the street is tinted
      a little more – greener, never a dark dot. The exact former tint everywhere needs map data (streets knowing
      their route).
    Runs after route_tiers() (the regional line copies the band's paint and stays in the old place)."""
    lo_z, hi_z = band_from(), band_to()
    tint_op = T("route.tint.opacity", 0.5)
    moved = []
    for lid in OPAQUE_BANDS:
        lyr = next((x for x in L if x["id"] == lid), None)
        if lyr is None:
            continue
        p = lyr["paint"]
        color, opacity = p["line-color"], p.pop("line-opacity", 1)
        # the overview line may have its own colour (the grey band keeps its grey)
        low_color = color if lid == "routes-hike-over" else T("route.low.color", color)
        # opacity: low_fade(close, low) = interpolate zoom LOW_FROM low, LOW_TO close (no later stops for these bands)
        if isinstance(opacity, list):
            if not (opacity[:3] == ["interpolate", ["linear"], ["zoom"]] and opacity[3::2] == [lo_z, hi_z]):
                raise ValueError(f"opaque_bands: {lid} opacity {opacity} is not a plain low_fade")
            low_op, close_op = opacity[4], opacity[6]
        else:
            low_op = close_op = opacity
        p["line-color"] = ["interpolate", ["linear"], ["zoom"], lo_z, over_land(low_color, low_op), hi_z,
                           over_land(color, close_op)]
        # same colour, width, filter and layout as the band (MapLibre shares the tile bucket): only the opacity differs
        tint = copy.deepcopy(lyr) | {"id": BAND_TINT[lid]}
        tint["paint"]["line-opacity"] = ["interpolate", ["linear"], ["zoom"], lo_z, 1, hi_z, tint_op]
        L.insert(L.index(lyr), tint)
        L.remove(lyr)
        moved.append(lyr)
    for lyr in moved:
        if lyr["id"] == "routes-bike-over":
            # a long-distance cycle route stays green above the mint local band (routes-bike, below the lanes)
            at = next(i for i, x in enumerate(L) if x["id"] == "routes-bike") + 1
        else:
            at = next(i for i, x in enumerate(L) if x["id"].startswith(BAND_SLOT_BEFORE))
        L.insert(at, lyr)


def _plus(expr, d):
    """A width (number or zoom curve with number stops) plus d."""
    if isinstance(expr, list) and expr and expr[0] == "interpolate":
        return expr[:3] + [v if i % 2 == 0 else round(v + d, 3) for i, v in enumerate(expr[3:])]
    return round(expr + d, 3)


ROUTE_HALOS = ("routes-hike-major-low", "routes-bike-major-low")


# The thin green overview lines (regional and local routes) with a light edge of their own, when the theme has one.
LINE_HALOS = ("routes-hike-regional", "routes-hike-tint", "routes-bike-regional", "routes-bike-low")


def line_halos():
    """A thin light edge under the green overview lines (theme route.line.halo.color), gone where the band is full. Ids
    as in route_halos(). The hiking band's follows no T level: its filter takes every signed piece."""
    if not T("route.line.halo.color", None):
        return
    for lid in LINE_HALOS:
        lyr = next(x for x in L if x["id"] == lid)
        halo = copy.deepcopy(lyr) | {"id": lid + "-halo" + (HIKEVIEW if "-hike-" in lid else BIKEVIEW)}
        if lid == "routes-hike-tint":
            halo["filter"] = ["all", ["==", ["get", "kind"], "hike"], ["!", ["has", "majoronly"]]]
        halo["maxzoom"] = min(halo.get("maxzoom", 24), band_to())
        op = T("route.line.halo.opacity", 1)
        halo["paint"] = {"line-color": T("route.line.halo.color"),
                         "line-opacity": ["interpolate", ["linear"], ["zoom"], band_from(), op, band_to(), 0],
                         "line-width": _plus(Z("route.regional.width" if "regional" in lid else "route.low.width"),
                                             2 * T("route.line.halo.width"))}
        L.insert(L.index(lyr), halo)


def route_halos():
    """A thin light halo under the overview route lines (route_low_paint()), so they read on roads and towns. Its id ends in
    -hikeview / -bikeview: MapController shows it with its activity group (the route layers' own switch has fixed
    suffixes)."""
    if not T("route.low.halo.color", None):
        return
    for lid in ROUTE_HALOS:
        lyr = next((x for x in L if x["id"] == lid), None)
        if lyr is None:
            continue
        halo = copy.deepcopy(lyr) | {"id": lid + "-halo" + (HIKEVIEW if "-hike-" in lid else BIKEVIEW)}
        halo["paint"] = {"line-color": T("route.low.halo.color"), "line-opacity": T("route.low.halo.opacity", 1),
                         "line-width": _plus(lyr["paint"]["line-width"], 2 * T("route.low.halo.width"))}
        L.insert(L.index(lyr), halo)


def road_edges_on_top():
    """The thin "road-<class>-edge" lines (tertiary … motorway) go just below the first lane: above the bike route band
    and the town path copies, so a main road keeps a visible edge where a route band runs along it."""
    edges = [lyr for lyr in L if lyr["id"].startswith("road-") and lyr["id"].endswith("-edge")]
    for lyr in edges:
        L.remove(lyr)
    at = next(i for i, lyr in enumerate(L) if lyr["id"] == FIRST_LANE)
    L[at:at] = edges


def town_below_streets():
    """Split every TOWN_BELOW_STREETS layer: the layer keeps its id and place for ways outside towns (filter + not u = 1);
    a copy "<id>-town" (filter + u = 1, same paint and layout) goes just below the first lane (FIRST_LANE), above the
    casings and the bike route band. MapController.setOverlay switches a "-town" copy together with its layer (greenway-bike …)."""
    # bridges stay on top (a footbridge crosses the street): overlay "br", once extract_overlays.py writes it for paths
    below = ["all", TOWN, ["!", ["has", "br"]]]
    town = []
    for lyr in list(L):
        if lyr["id"] in TOWN_BELOW_STREETS:
            flt = lyr.get("filter", ["literal", True])
            town.append(copy.deepcopy(lyr) | {"id": lyr["id"] + "-town", "filter": case_and(flt, below)})
            lyr["filter"] = case_and(flt, ["!", below])
        elif lyr["id"] in TOWN_ONLY_BELOW_STREETS:
            L.remove(lyr)
            town.append(lyr)
    at = next(i for i, lyr in enumerate(L) if lyr["id"] == FIRST_LANE)
    L[at:at] = town


# Overview (zoomed out, low_fade): path / track / trail lines and the green good-way lines fade in from LOW_FROM to
# LOW_TO; below that they are hidden or faint (theme lowzoom.path.opacity.hike / .bike, lowzoom.goodway.opacity).
# Shared layers get a "-bikeview" twin when hiking and bikes differ (MapController shows the twin instead of its base
# layer for bike activities). The "-town" copies follow their layer.
LOW_SHARED = ("paths-own", "paths-link", "cycleway", "cycleway-unpaved", "path-steps", "pedestrian-line", "trails-low",
              "trails-mountain", "trails-alpine", "trails-mountain-faint", "trails-alpine-faint", "via-ferrata",
              "via-ferrata-ticks")
LOW_HIKE = ("access-no-dash-foot", "too-hard-foot", "track-own-single-hikeview")
LOW_BIKE = ("access-no-dash-bike", "access-no-dash-touring", "access-no-dash-mtb", "too-hard-bike", "too-hard-touring",
            "too-hard-mtb", "track-bike-edges-bikeview", "track-bike-lane-bikeview")
LOW_GOOD = ("greenway-foot",)
# bikes: a real cycleway without a sign is as welcome as a route – earlier and clearer (band_from() – band_to())
BIKE_GOOD = ("greenway-bike", "greenway-touring", "greenway-mtb", "bike-street-bikeview")


REGION_ZOOM = 7  # region packages bring the detailed map for z7-9 (docs/design/map-cells.md)


def region_view():
    """Region packages (format 2, map-cells.md): the detailed map at z7-9 where a package is installed – main roads,
    towns, forests, water, borders from the base map, long-distance routes from the overlays, relief from the package's
    pre-rendered hill shade. The app (map/Overview.kt) starts the base layers at z7 when packages are installed and keeps
    the world overview below this relief.
    - "region-relief": the package's hillshade.pmtiles (opaque tiles shaded onto the background like the overview's
      relief, the same paint as Overview.HILLSHADE_PAINT) right above the background, z7-10 – it is also what hides the
      overview inside the packages. Not a "hillshade" id: the Settings switch must not take that cover away.
    - routes-<kind>-major-low (the long-distance tier, route_tiers()) from z7: only net >= 3 lines exist there."""
    at = next(i for i, lyr in enumerate(L) if lyr["id"] == "background") + 1
    L.insert(at, {"id": "region-relief", "type": "raster", "source": "region-shade", "minzoom": REGION_ZOOM, "maxzoom": 10,
                  "paint": {"raster-resampling": "linear", "raster-fade-duration": 0, "raster-contrast": 0.25,
                            "raster-brightness-max": 0.9}})
    for lyr in L:
        if lyr["id"] in ("routes-bike-major-low", "routes-hike-major-low"):
            lyr["minzoom"] = REGION_ZOOM


def low_zoom_view():
    hike, bike = T("lowzoom.path.opacity.hike", 0), T("lowzoom.path.opacity.bike", 0)
    good = T("lowzoom.goodway.opacity", 0)

    def fade(lyr, low, lo_z=None, hi_z=None):
        p = lyr.setdefault("paint", {})
        p["line-opacity"] = low_fade(p.get("line-opacity"), low, lo_z, hi_z)

    def base_id(i):
        return i[:-len("-town")] if i.endswith("-town") else i
    for lyr in list(L):
        i = base_id(lyr["id"])
        if lyr.get("type") != "line":
            continue
        if i in LOW_HIKE:
            fade(lyr, hike)
        elif i in LOW_BIKE:
            fade(lyr, bike)
        elif i in LOW_GOOD:
            fade(lyr, good)
        elif i in BIKE_GOOD:
            fade(lyr, T("greenway.bike.low.opacity", good), band_from(), band_to())
        elif i in LOW_SHARED:
            if hike != bike:
                twin = copy.deepcopy(lyr) | {"id": lyr["id"] + BIKEVIEW}
                twin.setdefault("layout", {})["visibility"] = "none"
                fade(twin, bike)
                L.insert(L.index(lyr) + 1, twin)
            fade(lyr, hike)


def access_restrictions():
    """Ways you may not use: a red dash along the way and a small red no-entry sign repeated along it (zooms and
    strength below; no tint band). OpenMapTiles sets "access": "no" for OSM access=no/private, but many
    marked trails are "access=no + foot=yes" (closed to vehicles, open to walkers) – so the marking depends on
    the activity: the "-foot" layers (hiking, visible by default) skip ways with foot=yes, the "-bike" layers
    (bike profiles, hidden by default) skip ways with bicycle=yes. The app switches them with the activity
    (MapController.setOverlay). Only paths, tracks, minor streets and non-driveway service roads – private driveways
    would put a sign at every house; for bikes also steps. Routing (BRouter) already respects these tags."""
    cls = ["get", "class"]
    allowed = ["literal", ["yes", "designated", "permissive"]]
    # streets: service roads (not driveways / parking aisles – a sign at every house) and (map vs router
    # audit #9) minor streets (residential / unclassified / living street): BRouter forbids them for everyone
    street = ["any", ["==", cls, "minor"],
              ["all", ["==", cls, "service"],
               ["!", ["in", ["get", "service"], ["literal", ["driveway", "parking_aisle"]]]]]]
    base = ["all", ["==", ["get", "access"], "no"],
            ["any", ["in", cls, ["literal", ["path", "track"]]], street]]
    # format 2: paths and tracks come from the overlay (ac = access no/private); the service roads from the overlay
    # "streets" (OpenMapTiles attribute names) – own layers "access-no-*-<mode>-service" (switched with the others by
    # MapController.setOverlay)
    own = ["all", ["has", "ac"], ["any", ["==", ["get", "k"], "t"], OWN_PATH_CLASS]]
    service = ["all", ["==", ["get", "access"], "no"], street]
    bsrc = {"source": "base", "source-layer": "transportation"}
    parts = [("", own_paths(), own), ("-service", OWN_STREETS, service)] if FMT == 2 else [("", bsrc, base)]
    # Bikes: steps look blocked too (audit: MTB forbidden, touring 1000, trekking 40 = carry the bike),
    # unless bicycle=yes|designated (a ramp) – like any other blocked way
    steps = ["==", SUB, "steps"] if FMT == 2 else ["all", ["==", cls, "path"], ["==", ["get", "subclass"], "steps"]]

    def blocked_where(mode, where):
        return ["any", where, steps] if mode != "foot" and where is not service else where
    # Router classes (format 2): forbidden = the activity's class 2 on paths / tracks / via ferratas and on minor
    # streets / service roads (not driveways). Bike profiles differ (steps: MTB forbidden, trekking / touring only
    # expensive = black), so format 2 has one layer set per profile group; format 1 keeps foot / bike.
    class_where = {"": ["any", ["==", ["get", "k"], "t"], OWN_PATH_CLASS, ["==", SUB, "via_ferrata"]],
                   "-service": street}
    modes = ([("foot", "foot", True), ("bike", "bicycle", False), ("touring", "bicycle", False),
              ("mtb", "bicycle", False)] if FMT == 2 else [("foot", "foot", True), ("bike", "bicycle", False)])

    def blocked_filter(mode, tag, suffix, where):
        old = ["all", blocked_where(mode, where), ["!", ["in", ["coalesce", ["get", tag], ""], allowed]]]
        if FMT != 2:
            return old
        return ["case", has_class(mode), ["all", class_where[suffix], class_is(mode, 2)], old]
    # Owner (field test, industrial area): a forbidden way is never louder than a street at the same zoom.
    # No tint band (it would be wider than a minor street). Paths / tracks (they matter for hikers): a clear red
    # dash from z13 (town paths from z15, fading in), the no-entry sign from z15, sparse. Service roads / yards: a thin
    # muted dash from z14, the sign only from z17 and about once per way. Driveways / parking aisles carry no marking
    # (`street` above); private ones are not drawn below z17 at all (roads()).
    for mode, tag, visible in modes:
        vis = {"visibility": "visible" if visible else "none"}
        for suffix, src, where in parts:
            # owner (Hilden yards, "they look too important"): every forbidden marking fades – softer for
            # bikes, a little less for hiking (closed trails matter more on foot); theme forbidden.fade.<group>
            group = "hike" if mode == "foot" else "bike"
            fade = T(f"forbidden.fade.{group}", 1)
            if suffix == "-service":
                paint = {"line-color": T("forbidden.service.color"), "line-width": Z("forbidden.service.width"),
                         "line-opacity": round(T("forbidden.service.opacity") * fade, 3),
                         "line-dasharray": T("forbidden.dash", [2, 2])}
            elif mode != "foot" and T("forbidden.bike.color", None):
                # bikes (owner): a closed field / forest way is quieter, like a closed yard in town – still
                # red-dashed and signed, but never the strongest line in the forest
                op = round(T("forbidden.bike.opacity") * fade, 3)
                paint = {"line-color": T("forbidden.bike.color"), "line-width": Z("forbidden.bike.width"),
                         "line-opacity": town_fade(15, op) if FMT == 2 else op,
                         "line-dasharray": T("forbidden.dash", [2, 2])}
            else:
                paint = {"line-color": T("forbidden.color", "#c62828"), "line-width": Z("forbidden.width", 1.4),
                         "line-dasharray": T("forbidden.dash", [2, 2])}
                paint["line-opacity"] = town_fade(15, fade) if FMT == 2 else fade
            layer(id_=f"access-no-dash-{mode}{suffix}", type="line", **src, minzoom=14 if suffix else 13,
                  filter=blocked_filter(mode, tag, suffix, where), layout={"line-join": "round", **vis}, paint=paint)
        # signs: smaller, see-through and about once per way – paths / tracks from z16, service roads from z17
        group = "hike" if mode == "foot" else "bike"
        k = T("forbidden.sign.size", 1)
        for suffix, src, where in parts:
            spacing = interp(17, 900, 18, 1200) if suffix else interp(16, 600, 18, 900)
            layer(id_=f"access-no-sign-{mode}{suffix}", type="symbol", **src,
                  minzoom=17 if suffix else T("forbidden.sign.minzoom", 15),
                  filter=blocked_filter(mode, tag, suffix, where),
                  layout={"symbol-placement": "line", "symbol-spacing": spacing,
                          "icon-image": "access-no", "icon-size": interp(15, round(0.75 * k, 3), 18, round(1.0 * k, 3), base=1),
                          "icon-rotation-alignment": "viewport", "icon-allow-overlap": False, "icon-padding": 1, **vis},
                  paint={"icon-opacity": T(f"forbidden.sign.opacity.{group}", 1)})


def via_ferrata():
    """Format 2: via ferratas (highway=via_ferrata or via_ferrata_scale, overlay paths "vf") get a warning look of their
    own (owner): a dark red dashed line with short cross ticks – like the cross-hatched "Klettersteig"
    lines of Alpine club / swisstopo maps, and in red so it never reads as an ordinary trail. Drawn above the trail
    dots of the same way."""
    own = own_paths()
    vf = ["has", "vf"]
    layer(id_="via-ferrata-ticks", type="line", **own, minzoom=13, filter=vf,
          layout={"line-cap": "butt", "line-join": "miter"},
          paint={"line-color": T("viaferrata.color"), "line-width": Z("viaferrata.tick.width"),
                 "line-dasharray": T("viaferrata.tick.dash")})
    layer(id_="via-ferrata", type="line", **own, minzoom=13, filter=vf,
          layout={"line-cap": "butt", "line-join": "round"},
          paint={"line-color": T("viaferrata.color"), "line-width": Z("viaferrata.width"),
                 "line-dasharray": T("viaferrata.dash")})


# line-offset of a cycle lane beside the street: half the drawn street (lane / road fill + edge) plus ~1 px
BIKE_LANE_BIG = ["literal", ["motorway", "trunk", "primary", "secondary", "motorway_link", "trunk_link",
                             "primary_link", "secondary_link"]]


def bike_map():
    """Format 2, bike activities only (hidden by default, MapController.setOverlay): cycle lanes beside streets
    (overlay paths k="x" with cwl / cwr: thin green offset lines like the green ways – lane / track solid, shared
    lane / bus lane dashed), one-way arrows on streets
    (base map "oneway") and a blue double arrow where a one-way street is open to bikes both ways (oneway:bicycle=no)."""
    own = own_paths()
    sub = SUB

    # line-offset > 0 = right of the way's direction; one zoom curve with the class case inside. The stripe lies just
    # inside the road's edge (half the road width minus half the stripe), not on the
    # sidewalk (owner, Hagelkreuz in Hilden)
    def offset(sign):
        return interp(*[x for z, big, ter, small in ((14, 1.6, 0.9, 0.6), (16, 3.6, 2.5, 0.8), (18, 7.5, 5.9, 1.9))
                        for x in (z, ["case", ["in", sub, BIKE_LANE_BIG], sign * big, ["==", sub, "tertiary"], sign * ter,
                                      sign * small])], base=1)
    hidden = {"visibility": "none"}
    # bicycle streets (Fahrradstraße: bicycle_road / cyclestreet, overlay streets "bs", schema 7): the green "good for
    # the bike" line along the street, like any other good bike way (owner). Every bike activity.
    layer(id_=f"bike-street{BIKEVIEW}", type="line", **OWN_STREETS, minzoom=13, filter=["has", "bs"],
          layout={"line-join": "round", "line-cap": "round", **hidden},
          paint={"line-color": T("greenway.color"), "line-width": Z("greenway.bike.width"), "line-opacity": town_fade(14)})
    for side, key, sign in (("left", "cwl", -1), ("right", "cwr", 1)):
        val = ["get", key]
        side_offset = offset(sign)
        for suffix, flt, dash in (("", ["in", val, ["literal", ["l", "t", "o"]]], None),
                                  ("-shared", ["in", val, ["literal", ["s", "b"]]], T("bike.lane.shared.dash"))):
            paint = {"line-color": T("greenway.color"), "line-width": Z("bike.lane.width"), "line-offset": side_offset}
            if dash:
                paint["line-dasharray"] = dash
            layer(id_=f"bike-lane-{side}{suffix}", type="line", **own, minzoom=14,
                  filter=["all", ["==", ["get", "k"], "x"], ["has", key], flt],
                  layout={"line-join": "round", **hidden}, paint=paint)
    cls = ["get", "class"]
    # bigger roads from the base map, small streets from overlays "streets" (base map trimmed at z13+) – same arrows,
    # MapController.setOverlay switches both
    # Router classes: "cr" = the bike profiles' one-way (1 along the line, -1 against it; absent = both ways). Small
    # streets with classes show the arrow only where bikes may not ride both ways (oneway:bicycle=no, contraflow lanes).
    # Arrow colour rule (owner): DARK single arrow = one-way for everyone, bikes too; GREEN two-headed arrow =
    # one-way for cars, bikes both ways (oneway:bicycle=no, contraflow); GREEN single arrow = one-way only for bikes
    # (oneway:bicycle=yes on a two-way way, a one-way cycleway). Router classes: "cr" = the bike profiles' one-way
    # (1 / -1 along / against the line, absent = bikes both ways); ways without classes use the tags.
    def arrows(prefix, src, car_one, bike_one, rotate, size, cyc=None):
        lay = {"symbol-placement": "line", "symbol-spacing": interp(15, 80, 18, 140), "icon-rotation-alignment": "map",
               "icon-padding": 1, "icon-allow-overlap": True, **hidden}
        green_one = ["all", bike_one, ["!", car_one]] if cyc is None else ["all", bike_one, ["any", ["!", car_one], cyc]]
        dark = ["all", car_one, bike_one] if cyc is None else ["all", car_one, bike_one, ["!", cyc]]
        layer(id_=prefix, type="symbol", **src, minzoom=15, filter=dark,
              layout={**lay, "icon-image": "oneway-arrow", "icon-rotate": rotate, "icon-size": size})
        layer(id_=f"{prefix}-green{BIKEVIEW}", type="symbol", **src, minzoom=15, filter=green_one,
              layout={**lay, "icon-image": "bike-oneway-arrow", "icon-rotate": rotate, "icon-size": size})

    def both_ways(lid, src, flt):
        layer(id_=lid, type="symbol", **src, minzoom=15, filter=flt,
              layout={"symbol-placement": "line", "symbol-spacing": interp(15, 90, 18, 160), "icon-image": "bike-both-ways",
                      "icon-rotation-alignment": "map", "icon-size": interp(15, 1.0, 18, 1.4, base=1),
                      "icon-padding": 1, "icon-allow-overlap": True, **hidden})
    cls = ["get", "class"]
    # bigger roads from the base map (no bike tags there: every one-way is dark), small streets from overlays "streets"
    base_one = ["all", ["in", ["coalesce", ["get", "oneway"], 0], ["literal", [1, -1]]],
                ["!", ["in", cls, ["literal", ["path", "track", "rail", "transit", "aerialway", "cable_car"]]]]]
    base_rot = ["case", ["==", ["get", "oneway"], -1], 180, 0]
    layer(id_="bike-oneway", type="symbol", source="base", **{"source-layer": "transportation"}, minzoom=15, filter=base_one,
          layout={"symbol-placement": "line", "symbol-spacing": interp(15, 80, 18, 140), "icon-image": "oneway-arrow",
                  "icon-rotate": base_rot, "icon-rotation-alignment": "map",
                  "icon-size": interp(15, 0.95, 18, 1.25, base=1), "icon-padding": 1, "icon-allow-overlap": True, **hidden})
    s_car = ["in", ["coalesce", ["get", "oneway"], 0], ["literal", [1, -1]]]
    s_bike = ["case", ["has", "ct"], ["has", "cr"], s_car]
    s_rot = ["case", ["has", "cr"], ["case", ["==", ["get", "cr"], -1], 180, 0], base_rot]
    arrows("bike-oneway-streets", OWN_STREETS, s_car, s_bike, s_rot, interp(15, 0.95, 18, 1.25, base=1))
    # not on a way bikes may not use at all (access no / private: no class "cr" there either)
    both_ways(f"bike-both-ways-streets{BIKEVIEW}", OWN_STREETS,
              ["all", s_car, ["!", s_bike], ["!=", ["coalesce", ["get", "access"], ""], "no"]])
    # one-way paths, footways, cycleways, tracks (overlay "ow" = oneway, "owb" = oneway:bicycle; audit #13 / #14);
    # a little bigger than on streets: the arrow sits on a thin black line, not on a light lane
    owb = ["coalesce", ["get", "owb"], 9]
    way = ["any", ["==", ["get", "k"], "t"], OWN_PATH_CLASS]
    p_car = ["all", way, ["has", "ow"]]
    p_bike = ["all", way, ["case", ["has", "ct"], ["has", "cr"],
                           ["any", ["all", ["has", "ow"], ["!", ["has", "owb"]]], ["in", owb, ["literal", [1, -1]]]]]]
    p_rot = ["case", ["has", "cr"], ["case", ["==", ["get", "cr"], -1], 180, 0],
             ["has", "owb"], ["case", ["==", owb, -1], 180, 0], ["==", ["get", "ow"], -1], 180, 0]
    arrows("bike-oneway-paths", own, p_car, p_bike, p_rot, interp(15, 1.0, 18, 1.3, base=1), cyc=["==", SUB, "cycleway"])
    both_ways("bike-both-ways", own, ["all", p_car, ["!", p_bike]])


def too_hard():
    """Format 2 with router classes: ways the activity's profile excludes only for their difficulty (class 3: T3+ for
    trekking / touring, T4+ / mtb:scale 4+ for MTB, trail_visibility=no and via ferratas for hiking) – a plain grey line over the way,
    no red, no sign (owner). One layer per profile group (MapController.setOverlay)."""
    own = own_paths()
    for mode in CLASS_KEY:
        layer(id_=f"too-hard-{mode}", type="line", **own, minzoom=13,
              filter=["all", ["has", CLASS_KEY[mode]], class_is(mode, 3)],
              layout={"line-join": "round", "line-cap": "round", "visibility": "visible" if mode == "foot" else "none"},
              paint={"line-color": T("toohard.color", "#8a8a8a"), "line-opacity": T("toohard.opacity", 0.75),
                     "line-width": Z("toohard.width", 2.0)})


def barriers():
    """Format 2 with router classes: barrier nodes (gates, stiles, bollards …) the activity's profile cannot pass
    (overlays "barriers", b = blocked-profile mask, extract_overlays.py --wayclass) – the no-entry sign on the node,
    one layer per profile group (MapController.setOverlay)."""
    for mode, bit in BARRIER_BIT.items():
        layer(id_=f"barrier-blocked-{mode}", type="symbol", source="barriers", minzoom=15,
              filter=["==", ["%", ["floor", ["/", ["coalesce", ["get", "b"], 0], bit]], 2], 1],
              layout={"icon-image": "access-no", "icon-size": interp(15, 0.7, 18, 0.95, base=1),
                      "icon-allow-overlap": True, "icon-ignore-placement": False,
                      "visibility": "visible" if mode == "foot" else "none"})


def bridges():
    cls = ["get", "class"]
    bridge = ["==", ["get", "brunnel"], "bridge"]
    kw = dict(type="line", minzoom=14, layout={"line-join": "round"},
              paint={"line-color": T("bridge.casing.color"), "line-gap-width": interp(14, 3.5, 16, 8, 18, 16),
                     "line-width": Z("bridge.casing.width")})
    roads = ["minor", "tertiary", "secondary", "primary", "trunk", "motorway"][1 if FMT == 2 else 0:]
    layer(id_="bridge-casing", source="base", **{"source-layer": "transportation"},
          filter=["all", bridge, ["in", cls, ["literal", roads]]], **kw)
    if FMT == 2:  # small streets from the overlay (format 2 base map has none at z13+)
        layer(id_="bridge-casing-streets", **OWN_STREETS, filter=["all", bridge, ["==", cls, "minor"]], **kw)


def boundaries():
    layer(id_="boundary-country", type="line", source="base", **{"source-layer": "boundary"},
          filter=["all", ["<=", ["get", "admin_level"], 2], ["!=", ["get", "maritime"], 1]],
          paint={"line-color": T("boundary.country.color"), "line-width": interp(4, 1, 12, 2.5),
                 "line-dasharray": [3, 1.5]})
    layer(id_="boundary-region", type="line", source="base", **{"source-layer": "boundary"}, minzoom=7,
          filter=["all", ["in", ["get", "admin_level"], ["literal", [3, 4]]], ["!=", ["get", "maritime"], 1]],
          paint={"line-color": T("boundary.region.color"), "line-width": interp(7, 0.6, 12, 1.4),
                 "line-dasharray": [3, 2]})


def road_names(id_, which):
    layer(id_=id_, type="symbol", source="base", **{"source-layer": "transportation_name"}, minzoom=14,
          filter=which,
          layout={"symbol-placement": "line", "text-field": LINE_NAME, "text-font": T("font.minor-label"),
                  "text-size": interp(14, 10, 17, 12.5), "symbol-spacing": 300, "text-padding": 4},
          paint={"text-color": T("label.road.color"), **halo()})


def labels():
    REG, MED, ITA, MINOR = T("font.regular"), T("font.medium"), T("font.italic"), T("font.minor-label")
    h = halo()
    # water names
    layer(id_="waterway-label", type="symbol", source="base", **{"source-layer": "waterway"}, minzoom=13,
          filter=["==", ["get", "class"], "river"],
          layout={"symbol-placement": "line", "text-field": LINE_NAME, "text-font": ITA, "text-size": 12,
                  "symbol-spacing": 400, "text-letter-spacing": 0.05},
          paint={"text-color": T("label.water.color"), **h})
    layer(id_="water-label", type="symbol", source="base", **{"source-layer": "water_name"}, minzoom=10,
          layout={"text-field": ONE_NAME, "text-font": ITA, "text-size": interp(10, 11, 15, 14),
                  "text-max-width": 7},
          paint={"text-color": T("label.water.color"), **h})
    # road names
    road_names("road-label", ["!", ["in", ["get", "class"], ["literal", ["path", "track", "rail", "transit", "ferry"]]]])
    layer(id_="road-shield", type="symbol", source="base", **{"source-layer": "transportation_name"},
          minzoom=10, maxzoom=14,
          filter=["all", ["in", ["get", "class"], ["literal", ["motorway", "trunk", "primary"]]],
                  ["has", "ref"], ["<=", ["length", ["get", "ref"]], 6]],
          layout={"symbol-placement": "line", "text-field": ["get", "ref"], "text-font": MED,
                  "text-size": 10, "symbol-spacing": 450, "text-rotation-alignment": "viewport",
                  "text-padding": 20},
          paint={"text-color": T("label.shield.color"), "text-halo-color": T("label.shield.halo"),
                 "text-halo-width": 2.2})
    # saddles / passes
    layer(id_="pass-label", type="symbol", source="base", **{"source-layer": "mountain_peak"}, minzoom=12,
          filter=["all", ["==", ["get", "class"], "saddle"], ["has", "name"]],
          layout={"text-field": ["format", SIGN, {}, LATIN_LINE, SECOND_LOOK,
                                 ["case", ["has", "ele"], ["concat", "\n", ["to-string", ["get", "ele"]], " m"], ""], {}],
                  "text-font": ITA, "text-size": 11,
                  "text-max-width": 8, "text-padding": 6},
          paint={"text-color": T("label.pass.color"), **h})
    # huts: drawn from the POI overlay (poi-* layers), see pois()
    # peaks
    peak = ["all", ["in", ["get", "class"], ["literal", ["peak", "volcano"]]], ["has", "name"]]
    peak_text = ["format", "▲", {"font-scale": 0.8, "text-color": T("label.peak.icon.color")}, "\n", {},
                 SIGN, {}, SECOND_LINE, SECOND_LOOK, "\n", {},
                 ["case", ["has", "ele"], ["concat", ["to-string", ["get", "ele"]], " m"], ""],
                 {"font-scale": 0.85}]
    layer(id_="peak-label", type="symbol", source="base", **{"source-layer": "mountain_peak"}, minzoom=10,
          filter=peak,
          layout={"text-field": peak_text, "text-font": MINOR, "text-size": interp(10, 11, 15, 13),
                  "text-anchor": "top", "text-offset": [0, -0.6], "text-max-width": 8,
                  "text-padding": 8,
                  "symbol-sort-key": ["-", 0, ["coalesce", ["get", "ele"], 0]]},
          paint={"text-color": T("label.peak.color"), **h})
    # places: countries stand on no sign, they are named in the app's language. Zoomed out (overview, docs/map-pipeline.md §9b): countries z2-6, capitals and big cities (OpenMapTiles
    # rank <= 3: Munich, Milan, Vienna …) z4-5, every city from z6, towns from z8. rank = 1 is the biggest; the
    # sort key places big ones first where labels collide. Lowest layer = lowest placement priority.
    place = ["get", "class"]
    by_rank = ["coalesce", ["get", "rank"], 99]
    layer(id_="place-country", type="symbol", source="base", **{"source-layer": "place"}, minzoom=2, maxzoom=7,
          filter=["all", ["==", place, "country"], ["!", ["in", ["coalesce", ["get", "iso_a2"], ""], ["literal", MICRO_STATES]]]],
          layout={"text-field": OWN, "text-font": MED, "text-size": interp(2, 10, 6, 13),
                  "text-transform": "uppercase", "text-letter-spacing": 0.12, "text-max-width": 6,
                  "text-padding": 6, "symbol-sort-key": by_rank},
          paint={"text-color": T("label.country.color"), **h})
    layer(id_="place-hamlet", type="symbol", source="base", **{"source-layer": "place"}, minzoom=12,
          filter=["in", place, ["literal", ["hamlet", "isolated_dwelling", "neighbourhood", "quarter", "locality"]]],
          layout={"text-field": ONE_NAME, "text-font": MINOR, "text-size": interp(12, 10.5, 16, 13),
                  "text-max-width": 7, "text-padding": 4},
          paint={"text-color": T("label.hamlet.color"), **h})
    layer(id_="place-suburb", type="symbol", source="base", **{"source-layer": "place"}, minzoom=11, maxzoom=16,
          filter=["==", place, "suburb"],
          layout={"text-field": ONE_NAME, "text-font": MED, "text-size": interp(11, 11, 15, 13),
                  "text-transform": "uppercase", "text-letter-spacing": 0.1, "text-max-width": 7},
          paint={"text-color": T("label.suburb.color"), **h})
    layer(id_="place-village", type="symbol", source="base", **{"source-layer": "place"}, minzoom=10,
          filter=["==", place, "village"],
          layout={"text-field": ONE_NAME, "text-font": MED, "text-size": interp(10, 11, 14, 14, 16, 16),
                  "text-max-width": 7},
          paint={"text-color": T("label.village.color"), **h})
    layer(id_="place-town", type="symbol", source="base", **{"source-layer": "place"}, minzoom=8,
          filter=["==", place, "town"],
          layout={"text-field": TWO_NAMES, "text-font": MED, "text-size": interp(8, 11.5, 12, 15, 15, 18),
                  "text-max-width": 7, "symbol-sort-key": by_rank},
          paint={"text-color": T("label.town.color"), **h})
    layer(id_="place-city", type="symbol", source="base", **{"source-layer": "place"}, minzoom=6, maxzoom=15,
          filter=["==", place, "city"],
          layout={"text-field": TWO_NAMES, "text-font": MED, "text-size": interp(6, 12.5, 10, 16, 14, 21),
                  "text-max-width": 7, "symbol-sort-key": by_rank},
          paint={"text-color": T("label.city.color"), **h})
    layer(id_="place-city-major", type="symbol", source="base", **{"source-layer": "place"}, minzoom=4, maxzoom=6,
          filter=["all", ["==", place, "city"], ["any", ["<=", by_rank, 3], ["all", ["==", ["get", "capital"], 2], ["<=", by_rank, 6]]]],
          layout={"text-field": TWO_NAMES, "text-font": MED, "text-size": interp(4, 11, 6, 12.5),
                  "text-max-width": 7, "symbol-sort-key": by_rank},
          paint={"text-color": T("label.city.color"), **h})


# --- POIs (F-MAP-09): GeoJSON overlay from tools/extract_pois.py --------------------------------
# Icons come from the sprite (tools/make_sprite.py): "poi-<kind>" (badge) and "poi-<kind>-small" (dot).
# Tiers ("more at closer zoom"); within a tier the order is the placement priority (first = most important).
# Collision is on, so dense areas thin out; place/peak labels (above) win over POIs.
# Format 2: the app puts a POI into vector tiles only from the zoom its kind is drawn (cells/PoiTiles.kt minZoom: train
# z10, big lifts z12, every other kind z13 – Chriss 2026-11-29 / 2026-12-29, app and planner alike) – drawing a kind earlier needs that table changed too (PoiTilesStyleTest fails otherwise).
POI_TIERS = [
    # tier, icon minzoom, label minzoom (unused since 2026-11-17: every POI name from POI_NAME_ZOOM, see pois()), kinds
    # every kind from z13 (Chriss 2026-11-29 „Beide ab 13“; before: huts, restaurants … z12, others z14 / z15)
    # shelters right after huts (owner 2026-11-06: "Unterstände verschwinden zwischendurch beim Zoomen" – in tier 2 they
    # lost the collision to every tier-1 POI, water, bars and snack bars; a roof in the rain matters on foot and by bike)
    # lift stations before restaurants and cafés (Chriss 2026-12-27: „der Sessellift ist natürlich wichtiger als der
    # Gasthof“ – the inn at a top station took the lift's place)
    (1, 13, 14, ["hut", "bivouac", "lift", "ferry", "shelter", "restaurant", "cafe", "viewpoint", "spring", "waterfall", "castle", "via_ferrata"]),
    # places to stay (owner 2026-11-26, „Übernachten“) next to camping; hidden by default (PoiKinds.defaultHidden)
    (2, 13, 15, ["water", "bar", "fast_food", "camping", "hotel", "guest_house", "hostel", "church", "ruins", "cave",
                 "museum", "chapel"]),
    (3, 13, 16, ["picnic", "toilets", "info", "bike_shop", "charging", "shop", "parking"]),
]
# Bus stops have their own two layers (see pois()): zoomed out one symbol per stop name (the pair of stops on both
# sides of the road merged by extract_pois.py), from BUS_DETAIL_ZOOM every stop on its own.
BUS_ZOOM = 13
BUS_DETAIL_ZOOM = 16
# Lifts by what runs there ("lift_kind", extract_pois.py; PoiTiles.kt the same, Chriss 2026-12-29): the big ones one zoom
# before the other places (layer "poi-lift", then poi-tier1), those nobody on foot or by bike rides without a sign.
# No "lift_kind" (older maps) = as every other place.
# "lift_summer" (1 / 0 where OSM says it): a chair lift that runs in summer comes with the big ones, a big one that does not later.
LIFT_ZOOM = 12
BIG_LIFTS = ["gondola", "cable_car", "funicular"]
LIFTS_WITHOUT_SIGN = ["drag", "carpet", "goods"]
# Density limit for city POIs (owner 2026-11-13, central London; app cells/PoiDensity.kt): where more than 24
# restaurants / cafés / bars / snack bars / shops share one map tile of the zoom shown, the POI tiles give the less
# notable ones "dz" = the first zoom they are drawn at (all from z17). Data without "dz" (GeoJSON) draws as before.
POI_DENSITY_FILTER = [">=", ["zoom"], ["to-number", ["get", "dz"], 0]]
# Quiet surroundings (Chriss 2026-12-27: a lift and an inn side by side and nothing around – show both; in a town keep
# hiding by importance; app cells/PoiSpread.kt, planner poispread.ts): the POI tiles give signs that would cover each
# other there "x13" / "y13" … "x16" / "y16" = how far the icon moves at that zoom, in icon pixels. Without them: 0.
POI_SPREAD_MAX = 36          # PoiSpread.MAX_SHIFT
POI_SPREAD_ZOOMS = range(13, 17)
# tram stops are drawn like the bus stops, before them; rescue points and emergency phones come last of all: about 100,000,
# they never take the place of anything else (Chriss 2026-12-27)
POI_PRIO_EXTRA = ["tram", "bus", "rescue"]
POI_PRIO = ["train"] + [k for _, _, _, kinds in POI_TIERS for k in kinds] + POI_PRIO_EXTRA
POI_KINDS = set(POI_PRIO)
POI_SORT_UNNAMED = 50000    # > every "pr" (extract_pois.PR_LEVELS * PR_TIE)
POI_SORT_RANK_STEP = 2 * POI_SORT_UNNAMED  # one kind rank = named + unnamed band
POI_SMALL_UNTIL = 13  # tier 1 uses the small dot variant below this zoom
POI_NAME_ZOOM = 17    # POI names from here, beside their icon (owner 2026-11-17); below it icons only
LOW_ZOOM_SOLID = 13   # below this zoom dashed paths / tracks / trails are drawn solid and darker
GROUND_SYMBOLS_ZOOM = 16  # ground symbol patterns only from here (app max zoom 18: the last two zoom steps)
WETLAND_SYMBOLS_ZOOM = 14  # marsh tufts from here (Chriss 2026-12-29: as Komoot does)
ROCK_SYMBOLS_ZOOM = 14    # rock / scree symbols from here (owner 2026-10-30: back to z14, mountains only)
# Layer id suffixes MapController.setOverlay switches by activity: "-bikeview" only for bike activities, "-hikeview" only
# for hiking (owner: a quieter track / path look for bikes; hiking keeps its look)
BIKEVIEW, HIKEVIEW = "-bikeview", "-hikeview"
# first layer of lanes(): the bike route band and the town paths go just below it (above every casing / track edge)
FIRST_LANE = "track-own-lane" + HIKEVIEW
TRACK_DOTS_ZOOM = 14.5  # from here a track is two dotted edges (dot spacing = surface), below one dashed line


# The invisible key text of every POI icon symbol (see pois()): the OSM id ("n123"), else the priority, never empty.
KEY_TEXT_LAYOUT = {"text-field": ["to-string", ["coalesce", ["get", "id"], ["get", "pr"], "·"]],
                   "text-font": ["Noto Sans Regular"], "text-size": 1, "text-allow-overlap": True,
                   "text-ignore-placement": True, "text-optional": True}
KEY_TEXT_PAINT = {"text-opacity": 0}


def _match(values, fallback):
    expr = ["match", ["get", "kind"]]
    for k, v in values:
        expr += [k, v]
    return expr + [fallback]


def _spread_offset():
    """"icon-offset" from the shifts in the POI tiles: a grid of four corners, so any [x, y] comes out as it is (an
    expression cannot build an array from two numbers)."""
    m = POI_SPREAD_MAX

    def at(z):
        def num(axis):
            return ["to-number", ["get", f"{axis}{z}"], 0]

        def row(y):
            return ["interpolate", ["linear"], num("x"), -m, ["literal", [-m, y]], m, ["literal", [m, y]]]
        return ["interpolate", ["linear"], num("y"), -m, row(-m), m, row(m)]
    first, *rest = POI_SPREAD_ZOOMS
    out = ["step", ["zoom"], at(first)]
    for z in rest:
        out += [z, at(z)]
    return out


def pois():
    """POI symbols (owner 2026-11-17: "normally hidden, but at the current zoom level as I have it now (17.2) and closer,
    written out"). Each POI layer is one zoom band in two layers that never show at the same zoom:
      "poi-<x>"       below POI_NAME_ZOOM: the icon only (+ the invisible key text, below) – the icons as before;
      "poi-<x>-named" from POI_NAME_ZOOM: the icon WITH its name in one symbol – icon required, text optional, so a name
                      shows only beside its own placed icon, and the icon stays when its name has no room.
    Symbols first: a name never stands without its symbol. From z17 a name may take the room of a less important icon
    placed after it where it is crowded (owner 2026-11-17, accepted; render check: Soho z17 −8 of 52 icons, Meran z17
    −3 of 32, nothing lost elsewhere). Why the name is in the icon's symbol: a name in a layer of its own cannot know
    whether its icon was placed (MapLibre checks only boxes placed before; no "*-overlap: cooperative" in Native) – with
    the separate "-name" layers until 2026-11-17 nearly every name shown was a bare one (Hilden 2026-11-15).
    Ids start with "poi-", so the app's tap lookup, Settings POI filter and the missing-file strip treat both alike.
    "-named", never "-name": the tap lookup counts every poi- layer as a symbol layer except a text-only "-name" layer
    (PoiHit.symbolLayer); only the symbol is a tap target, never the name beside it.

    Every symbol carries a key text (KEY_TEXT, the POI's OSM id) where it has no name: MapLibre matches a tile's
    symbols with the same symbols of its parent / child tiles (CrossTileSymbolIndex) by their TEXT – every icon-only
    symbol has the empty text, so all icons of a layer fell into one group and the matching went n² (owner's Pixel in
    central London 2026-11-13: ~1 fps, 93 % of the render thread in TileLayerIndex::findMatches). The key text is never
    seen (opacity 0): in the icon layers it never collides (allow overlap + ignore placement, optional); in the name
    layers an unnamed POI's key is 1 px small, inside its own icon."""
    kind = ["get", "kind"]
    rank = _match([(k, i) for i, k in enumerate(POI_PRIO)], 99)
    # lower = placed first: kind rank, then named before unnamed, then the POI's fixed priority "pr" (0..49999,
    # extract_pois.priority(): importance + position tie-break) – without it POIs of one kind tie and the feature order
    # of each tile decides, so close restaurants swapped while zooming. Cells before schema 4 have no "pr":
    # coalesce → today's order. Integers < 2^24, exact as MapLibre's float sort key.
    pr = ["coalesce", ["to-number", ["get", "pr"]], 0]
    sort_key = ["+", ["*", rank, POI_SORT_RANK_STEP], ["case", ["has", "name"], 0, POI_SORT_UNNAMED],
                ["-", POI_SORT_UNNAMED - 1, ["max", 0, ["min", POI_SORT_UNNAMED - 1, pr]]]]
    badge = ["concat", "poi-", kind]
    has_name = ["has", "name"]
    halo = {"text-halo-color": T("label.halo.color"), "text-halo-width": T("label.halo.width")}

    def named(stops):
        """Text size: the name's size for a named POI, 1 px (the key text) for an unnamed one."""
        out = []
        for z, size in zip(stops[::2], stops[1::2]):
            out += [z, ["case", has_name, size, 1]]
        return interp(*out, base=1)

    def pair(id_, minz, maxz, label_z, flt, icon_layout, text_layout, text_size, text_color, icon_only=None):
        icon_max = min(label_z, maxz) if maxz else label_z
        if icon_max > minz:   # zoomed out: the icon only
            layer(id_=id_, type="symbol", source="pois", minzoom=minz, maxzoom=icon_max, filter=flt,
                  layout={**icon_layout, **(icon_only or {}), **KEY_TEXT_LAYOUT}, paint=dict(KEY_TEXT_PAINT))
        if maxz is None or label_z < maxz:   # the icon with its name beside it (radial offset from the point, in ems)
            layer(id_=f"{id_}-named", type="symbol", source="pois", minzoom=max(minz, label_z), filter=flt,
                  **({"maxzoom": maxz} if maxz else {}),
                  layout={**icon_layout,
                          "text-field": ["format", ["case", has_name, OUR_SIGN, KEY_TEXT_LAYOUT["text-field"]], {},
                                         ["case", has_name, OUR_SECOND_LINE, ""], SECOND_LOOK],
                          "text-size": named(text_size),
                          # the icon stays when its name has no room (owner 2026-10-23); no name without its icon
                          "text-optional": True, "text-allow-overlap": False, "text-ignore-placement": False,
                          "text-padding": 2, "text-justify": "auto", **text_layout},
                  paint={"text-color": text_color, **halo, "text-opacity": ["case", has_name, 1, 0]})

    # Bottom-most layer = least important tier; MapLibre places symbols of upper layers first.
    # Bus and tram stops: the merged pair symbol (plus unpaired stops) until BUS_DETAIL_ZOOM, then every stop.
    lift_kind = ["to-string", ["get", "lift_kind"]]
    is_bus = ["in", kind, ["literal", ["tram", "bus"]]]
    specs = [
        ("poi-rescue", 3, BUS_ZOOM, None, POI_NAME_ZOOM, ["==", kind, "rescue"]),
        (f"poi-bus-detail", 3, BUS_DETAIL_ZOOM, None, POI_NAME_ZOOM, ["all", is_bus, ["!", ["has", "merged"]]]),
        (f"poi-bus", 3, BUS_ZOOM, BUS_DETAIL_ZOOM, POI_NAME_ZOOM, ["all", is_bus, ["!", ["has", "detail"]]]),
    ] + [(f"poi-tier{tier}", tier, minz, None, POI_NAME_ZOOM, ["all", ["in", kind, ["literal", kinds]], POI_DENSITY_FILTER]
          + ([["!", ["in", lift_kind, ["literal", LIFTS_WITHOUT_SIGN]]]] if "lift" in kinds else []))
         for tier, minz, _label_z, kinds in reversed(POI_TIERS)]
    for id_, tier, minz, maxz, label_z, flt in specs:
        icon = badge
        if minz < POI_SMALL_UNTIL:
            icon = ["step", ["zoom"], ["concat", "poi-", kind, "-small"], POI_SMALL_UNTIL, badge]
        pair(id_, minz, maxz, label_z, flt,
             icon_layout={"icon-image": icon,
                          # small dots stay tiny while zoomed out, badges from z13
                          "icon-size": interp(12, 0.45, 12.9, 0.5, 13, 0.78, 15, 0.92, 17, 1.05, base=1),
                          "icon-allow-overlap": False, "icon-padding": 1,
                          "symbol-sort-key": sort_key, "symbol-z-order": "auto"},
             text_layout={"text-font": T("font.medium") if tier == 1 else T("font.minor-label"),
                          "text-variable-anchor": ["left", "right", "top", "bottom"],
                          "text-radial-offset": 1.05, "text-max-width": 8},
             text_size=[14, 10.5, 17, 12.5],
             text_color=T("poi.label.color") if tier > 1 else T("poi.label.tier1.color"),
             # signs close together in quiet surroundings stand side by side (never a train station, never from z17)
             icon_only={"icon-offset": _spread_offset()})
    # The big lifts from LIFT_ZOOM: the badge a little smaller, below place and peak names; not moved apart (no other sign is there)
    pair("poi-lift", LIFT_ZOOM, POI_TIERS[0][1], POI_NAME_ZOOM,
         ["all", ["==", kind, "lift"],
          ["any", ["all", ["in", lift_kind, ["literal", BIG_LIFTS]], ["!=", ["get", "lift_summer"], 0]],
           ["all", ["==", lift_kind, "chair"], ["==", ["get", "lift_summer"], 1]]]],
         icon_layout={"icon-image": badge, "icon-size": 0.65, "icon-allow-overlap": False, "icon-padding": 1,
                      "symbol-sort-key": sort_key, "symbol-z-order": "auto"},
         text_layout={}, text_size=[], text_color=None)
    # Train stations: always prominent (owner request) – their own top POI layers, icon from z10, name from POI_NAME_ZOOM.
    pair("poi-station", 10, None, POI_NAME_ZOOM,
         # U-Bahn stations ("detail") only from z13, after the railway stations
         ["all", ["==", kind, "train"], ["any", ["!", ["has", "detail"]], [">=", ["zoom"], 13]]],
         icon_layout={"icon-image": "poi-train",
                      "icon-size": interp(10, 0.85, 13, 0.95, 16, 1.15, base=1),
                      "icon-allow-overlap": False, "icon-padding": 1,
                      "symbol-sort-key": ["case", ["has", "detail"], 1, 0]},
         text_layout={"text-font": T("station.label.font"),
                      "text-variable-anchor": ["right", "left", "top", "bottom"],
                      "text-radial-offset": 1.1, "text-max-width": 9},
         text_size=[11, 11, 14, 12.5, 17, 14],
         text_color=T("station.label.color"))


def build(theme=DEFAULT_THEME, fmt=1, out=None):
    global FMT
    FMT = fmt
    style_theme.use(theme)
    L.clear()
    # Order matters: route bands sit above the street / road lanes (owner: under the streets only two thin
    # pale edges showed, routes on small streets looked missing – Komoot tints the street) and below paths / trails /
    # labels, so the path line inside the band stays sharp. Since 2026-11-13 opaque_bands() draws the wide bands
    # opaque below the streets + a same-coloured see-through copy here (a see-through band darkened where it overlapped).
    bg(); landcover(); hillshade(); contours(); water(); buildings(); street_space(); tunnels(); roads(); track_edges(); lanes(); route_bands(); railways(); paths()
    green_ways()
    # no soft bike glow (owner: green line = good way, band = signed route, as hiking)
    trails(); surface_loose(); access_restrictions()
    if FMT == 2:
        via_ferrata(); too_hard(); bike_map(); barriers()
    bridges(); boundaries()
    # Trail / route name labels live in their own module (owned separately from colours).
    L.extend(style_trail_names.layers(OUR_LINE_NAME))
    # POIs above the trail names: MapLibre places the upper layer's symbols first, so a route number ("40") that repeats
    # along its line must give way to a POI, or the inn vanishes at some zooms (owner field test).
    # a ferry line's name starts at its pier: below the signs, so the landing's sign keeps its place (Santander 2026-12-28)
    road_names("ferry-label", ["==", ["get", "class"], "ferry"])
    pois()
    labels()
    # bike route names on top of the label order (placed first): below the street and POI labels they lost nearly every
    # place along a street (render test: no "Veloroute VR1 …" on Düsseldorfer Straße). Only shown for bikes.
    L.append(L.pop(next(i for i, lyr in enumerate(L) if lyr["id"] == "routes-bike-major-label")))
    if FMT == 2:
        town_below_streets()
    road_edges_on_top()
    route_tiers()
    opaque_bands()
    low_zoom_view()
    if FMT == 2:
        region_view()
    line_halos()
    route_halos()
    if FMT == 2:
        # GeoJSON overlay sources -> source-layers of the one vector source "overlays"
        for lyr in L:
            if lyr.get("source") in OVERLAY_LAYERS:
                lyr["source-layer"] = OVERLAY_LAYERS[lyr["source"]]
                lyr["source"] = "overlays"
            elif lyr.get("source") == "pois":
                lyr["source-layer"] = "pois"
        # the order of keys does not matter to MapLibre, but keep id/type/source/source-layer first for reading
        L[:] = [{k: lyr[k] for k in ("id", "type", "source", "source-layer") if k in lyr} | lyr for lyr in L]
    sources = {
        "base": {"type": "vector", "url": "pmtiles://file://{DATA_DIR}/base.pmtiles",
                 "attribution": "© OpenStreetMap contributors"},
        "terrain": {"type": "raster-dem", "url": "pmtiles://file://{DATA_DIR}/terrain.pmtiles",
                    "encoding": "terrarium", "tileSize": 256},
        "contours": {"type": "vector", "url": "pmtiles://file://{DATA_DIR}/contours.pmtiles"},
    }
    if FMT == 2:
        # paths z11-14, trails / ways / trailnames z13-14, routes z9-14 (tools/build_overlays.sh)
        sources["overlays"] = {"type": "vector", "url": "pmtiles://file://{DATA_DIR}/overlays.pmtiles"}
        # region packages' relief z7-9 (region_view); stripped by the app when no package is installed
        sources["region-shade"] = {"type": "raster", "url": "pmtiles://file://{DATA_DIR}/hillshade.pmtiles", "tileSize": 256}
    else:
        sources.update(geojson_overlay_sources())
    sources.update(style_trail_names.up_sources())
    pois_geojson = {"type": "geojson", "data": "file://{DATA_DIR}/pois.geojson", "maxzoom": 14, "buffer": 32}
    metadata = {"onpath:version": 1, "onpath:theme": theme, "onpath:format": FMT}
    if FMT == 2:
        # POIs as vector tiles (layer "pois", z10-14), written by the app when it joins the cells (cells/PoiTiles.kt):
        # one GeoJSON source kept every POI in MapLibre's memory (~5.5 KB each). Without pois.pmtiles (data folder
        # only, older store) the app swaps in the GeoJSON source below (map/OptionalSources.kt "onpath:fallback-sources").
        # PoiTiles.minZoom must stay <= the minzoom of every poi-* layer per kind (PoiTilesStyleTest).
        sources["pois"] = {"type": "vector", "url": "pmtiles://file://{DATA_DIR}/pois.pmtiles"}
        metadata["onpath:fallback-sources"] = {"pois": pois_geojson}
    else:
        sources["pois"] = pois_geojson
    style = {
        "version": 8,
        "name": T("style.name", "OnPath"),
        "metadata": metadata,
        "center": [11.16, 46.67], "zoom": 12,
        "glyphs": "asset://fonts/{fontstack}/{range}.pbf",
        "sprite": "asset://sprites/onpath",
        "sources": sources,
        "layers": list(L),
    }
    out = out or out_path(theme, FMT)
    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    with open(out, "w") as f:
        json.dump(style, f, ensure_ascii=False, indent=1)
    print("wrote", os.path.abspath(out), len(L), "layers")


def geojson_overlay_sources():
    """Format 1: one GeoJSON source per overlay file."""
    return {
            "routes": {"type": "geojson", "data": "file://{DATA_DIR}/routes.geojson", "maxzoom": 14,
                       "tolerance": 0.5},
            # trails / ways lie exactly on the base map's lines: little simplification, maxzoom 16 (extract_overlays)
            "trails": {"type": "geojson", "data": "file://{DATA_DIR}/trails.geojson", "maxzoom": 16,
                       "tolerance": 0.25},
            # optional (stripped with its layers when the file is missing): tracktype / surface / smoothness
            "lowways": {"type": "geojson", "data": "file://{DATA_DIR}/lowways.geojson", "maxzoom": 12,
                        "tolerance": 1.0},
            "ways": {"type": "geojson", "data": "file://{DATA_DIR}/ways.geojson", "maxzoom": 16,
                     "tolerance": 0.25},
            # every path / track with exact geometry (k, sac, vis, tt, pv, st) – drawn from z13 instead of the base map's
            "paths": {"type": "geojson", "data": "file://{DATA_DIR}/paths.geojson", "maxzoom": 16,
                      "tolerance": 0.25},
            **style_trail_names.sources(),
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--theme", default=DEFAULT_THEME, help="theme name in tools/themes/ (default classic)")
    ap.add_argument("--all", action="store_true", help="build every theme in tools/themes/")
    ap.add_argument("--format", choices=["1", "2", "all"], default="all", help="map package format (default: both)")
    ap.add_argument("--out", help="write the one style to this file instead of the app assets (needs one theme and "
                                  "--format 1 or 2; tools/dev/push_style.sh)")
    a = ap.parse_args()
    themes = sorted(f[:-5] for f in os.listdir(style_theme.THEMES_DIR) if f.endswith(".json")) if a.all else [a.theme]
    fmts = [1, 2] if a.format == "all" else [int(a.format)]
    if a.out and (a.all or len(fmts) != 1):
        ap.error("--out writes one style: give one --theme and --format 1 or 2")
    for t in themes:
        for fmt in fmts:
            build(t, fmt, out=a.out)


if __name__ == "__main__":
    main()
