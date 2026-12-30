#!/usr/bin/env python3
"""Extract outdoor POIs from an OSM .pbf into a compact GeoJSON point file (F-MAP-09).

Output: OUT_DIR/pois.geojson, one Point per POI (nodes as is; ways and multipolygons as centroid).
Properties (only when present): id ("n123"/"w123"/"r123"), kind, name (local), name_de / name_en … (local_names.py), ele,
opening_hours, phone, website, wikipedia, cuisine, alt (other names for the search, see alt_names()), of a lift lift_kind and lift_summer (see
kind_lifts()); always "pr" (placement priority on the map, see priority()).

Usage: python3 extract_pois.py input.osm.pbf OUT_DIR minlon minlat maxlon maxlat
Tests: cd tools && python3 -m unittest -v test_extract_pois
"""
import json
import math
import re
import sys
import unicodedata
import zlib
from collections import Counter, defaultdict

import osmium
from shapely.geometry import LineString, Polygon

from local_names import local_names

pbf = out_dir = None
minlon = minlat = maxlon = maxlat = 0.0  # set by main() from the command line

YES = ("yes", "true", "1")


def classify(t):
    """Return the short kind key for an OSM tag set, or None."""
    g = t.get
    am, tour, nat, hist = g("amenity"), g("tourism"), g("natural"), g("historic")
    # a tower to climb for the view (Chriss 2026-12-27): the viewpoint's sign, so the apps that are out show it too
    if tour == "viewpoint" or g("man_made") == "tower" and g("tower:type") == "observation" and g("access") not in ("private", "no"):
        return "viewpoint"
    if tour == "alpine_hut":
        return "hut"
    if tour == "wilderness_hut":
        return "bivouac"
    if am == "restaurant":
        return "restaurant"
    if am in ("cafe", "ice_cream"):
        return "cafe"
    if am in ("bar", "pub", "biergarten"):
        return "bar"
    if am == "fast_food":
        return "fast_food"
    if am in ("drinking_water", "water_point") or (g("man_made") in ("water_tap", "water_well") and g("drinking_water") in YES) \
            or (am in ("fountain", "watering_place") and g("drinking_water") in YES):
        return "water"
    if nat == "spring":
        return "spring"
    if am == "shelter":
        return "shelter"
    if tour == "picnic_site":
        return "picnic"
    if am == "toilets":
        return "toilets"
    if am == "parking" and g("access") not in ("private", "no", "customers") and g("parking") != "underground":
        return "parking"
    if g("highway") == "bus_stop":
        return "bus"
    if g("railway") in ("station", "halt") and g("station") == "funicular":
        return "lift"
    if g("railway") in ("station", "halt") and g("station") != "funicular" and g("usage") != "tourism":
        return "train"
    if g("aerialway") == "station":
        return "lift"
    # a landing, or a stop that says a ferry calls there (many small piers have only that)
    if (am == "ferry_terminal" or g("ferry") == "yes" and g("public_transport") in ("platform", "station", "stop_position")) \
            and g("foot") != "no" and g("access") not in ("private", "no"):
        return "ferry"
    if g("railway") == "tram_stop":
        return "tram"
    if g("highway") == "via_ferrata" and g("access") not in ("private", "no"):
        return "via_ferrata"
    # a sign with a number to tell the rescue service, or an emergency phone (those of a motorway go: off_motorway())
    # and those down in a station
    if g("highway") == "emergency_access_point" or (g("emergency") == "phone" and g("indoor") != "yes"
                                                    and not (g("level") or g("layer") or "").startswith("-")):
        return "rescue"
    if g("waterway") == "waterfall" or nat == "waterfall":
        return "waterfall"
    if hist == "castle":
        return "castle"
    if hist == "ruins":
        return "ruins"
    if am == "place_of_worship":
        return "chapel" if (g("building") == "chapel" or g("place_of_worship") == "chapel") else "church"
    if nat == "cave_entrance":
        return "cave"
    if tour == "camp_site":
        return "camping"
    # places to stay (owner 2026-11-26, the „Übernachten“ chip; core PoiKinds.LODGING): hotels and motels, guest houses
    # (Pension, B&B), hostels – not holiday flats / chalets (tourism=apartment / chalet: rented by the week, no front desk)
    if tour in ("hotel", "motel"):
        return "hotel"
    if tour == "guest_house":
        return "guest_house"
    if tour == "hostel":
        return "hostel"
    if tour == "museum":
        return "museum"
    if tour == "information" and g("information") == "office":
        return "info"
    if am == "bicycle_repair_station" or g("shop") == "bicycle":
        return "bike_shop"
    if am == "charging_station" and g("bicycle") in YES:
        return "charging"
    if g("shop") in ("supermarket", "convenience", "bakery"):
        return "shop"
    # an alp that is only a name on the map (no house, no inn): found by the search, no sign (Chriss 2026-12-27)
    if g("place") in ("locality", "isolated_dwelling", "farm") and PASTURE.search(g("name") or ""):
        return "place"
    return None


PASTURE = re.compile(r"(alm|alpe?|malga|alpage)( |$|-|/)|malga|\balpe ", re.I)


def clean(v, maxlen=200):
    v = " ".join((v or "").split())  # one space between words: "Vellau  -  Velloi" is a sign in two languages too
    return v[:maxlen] if v else None


def ele(v):
    try:
        e = float(str(v).replace(",", ".").replace("m", "").strip())
        return int(round(e)) if -500 < e < 9000 else None
    except ValueError:
        return None


PR_LEVELS = 50  # importance levels; pr = level * PR_TIE + tie, so 0 <= pr < 50000
PR_TIE = 1000


def importance(t):
    """0..PR_LEVELS-1: how notable a POI is by its OSM tags (a well-mapped place with a Wikipedia article and opening
    hours before a bare node). Orders POIs of the same kind only – the kind rank comes first in the style."""
    g = t.get
    s = 0
    if g("wikipedia") or g("wikidata"):
        s += 12
    if g("website") or g("contact:website") or g("url"):
        s += 4
    if g("opening_hours"):
        s += 4
    if g("phone") or g("contact:phone") or g("contact:mobile"):
        s += 2
    if g("cuisine"):
        s += 1
    s += min(sum(1 for _ in t), 40) // 4  # more tags = better mapped (0..10)
    return min(s, PR_LEVELS - 1)


def priority(imp, lon, lat):
    """Placement priority "pr" (higher = placed first where symbols collide; make_style.pois() sort key). Fixed per
    POI, so the same POI wins at every zoom and in every tile (field report, Bad Waldsee: restaurants swapped
    while zooming – all of a kind had one sort key and the feature order of each tile decided). Equal importance is
    broken by a hash of the rounded position: deterministic and, unlike the id, the same in a cell build (renumbered
    extract) and a region build."""
    tie = zlib.crc32(f"{lon:.5f},{lat:.5f}".encode()) % PR_TIE
    return int(imp) * PR_TIE + tie


def add_priorities(feats):
    """props() stores the importance level in "pr"; the position tie-break is added once positions are final (after
    the bus-stop merge)."""
    for f in feats:
        lon, lat = f["geometry"]["coordinates"]
        f["properties"]["pr"] = priority(f["properties"].get("pr", 0), lon, lat)
    return feats


ALT_NAMES = ("name", "name:de", "name:it", "name:fr", "name:lld", "name:rm", "alt_name", "loc_name", "short_name", "official_name", "name:en")


def words(s):
    return re.findall(r"\w+", "".join(c for c in unicodedata.normalize("NFD", s.casefold()) if not unicodedata.combining(c)))


def alt_names(shown, names, least=3):
    """The other names the search finds a place by, joined by "|", or None: the second language on the signs („Seggiovia Velloi“
    beside „Sessellift Vellau“), a lift's line. Only what says a word of [least] letters that [shown] and the names before do not have."""
    known, out = set(words(shown or "")), []
    for n in names:
        for one in (n or "").split(";"):
            # „Vellau - Velloi“: the part that is not shown
            for part in re.split(r"\s+[-–/|]\s+", one.replace("|", " / ")):
                part = clean(part, 80)
                new = set(words(part or "")) - known
                if part and any(len(w) >= least for w in new):
                    out.append(part)
                    known |= new
    return "|".join(out[:4]) or None


def lift_alt(p, names):
    """alt_names() of the lift station [p] with these [names]: „Wildkogelbahn I“ says more than „Talstation Wildkogelbahn“."""
    return alt_names(p.get("name"), names, least=1)


def props(prefix, oid, kind, t):
    p = {"id": f"{prefix}{oid}", "kind": kind}
    names = local_names(t, clean)
    ref = clean(t.get("ref"), 40) if t.get("highway") == "emergency_access_point" else None
    if ref:  # the number is what the rescue service asks for
        names = {k: v if v == 1 or ref in v else f"{v} ({ref})" for k, v in names.items()} or {"name": ref}
    p.update(names)
    alt = alt_names(names.get("name"), [t.get(k) for k in ALT_NAMES], least=1 if kind == "lift" else 3)
    if alt:
        p["alt"] = alt
    e = ele(t.get("ele")) if t.get("ele") else None
    if e is not None:
        p["ele"] = e
    for key, srcs in (("opening_hours", ("opening_hours",)), ("phone", ("phone", "contact:phone", "contact:mobile")),
                      ("website", ("website", "contact:website", "url")), ("wikipedia", ("wikipedia",)),
                      ("cuisine", ("cuisine",))):
        for s in srcs:
            v = clean(t.get(s))
            if v:
                p[key] = v
                break
    if kind == "lift":  # what the station itself says; kind_lifts() adds what its line says
        summer = runs_in_summer(t)
        if t.get("station") == "funicular":
            p["lift_kind"] = "funicular"
        if summer is not None:
            p["lift_summer"] = summer
    if kind == "train" and t.get("station") == "subway":
        p["detail"] = 1  # a city has a hundred: drawn from z13, the railway stations from z10
    p["pr"] = importance(t)  # level only; add_priorities() makes it the final "pr"
    return p


def inside(lon, lat):
    return minlon <= lon <= maxlon and minlat <= lat <= maxlat


class Handler(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.feats = []
        self.seen = set()
        self.motorways = []  # [(lon, lat)…]
        self.lines = []  # (local_names, [(lon, lat)…]) of the cable cars, chairlifts and funiculars with a name
        self.outlines = {}  # id -> [(lon, lat)…] of the lift stations mapped as a building or a platform
        self.lifts = []  # (lift kind, runs in summer, [(lon, lat)…]) of every lift's line

    def add(self, prefix, oid, kind, t, lon, lat):
        if not inside(lon, lat):
            return
        key = (prefix, oid)
        if key in self.seen:
            return
        self.seen.add(key)
        self.feats.append({"type": "Feature",
                           "geometry": {"type": "Point", "coordinates": [round(lon, 5), round(lat, 5)]},
                           "properties": props(prefix, oid, kind, t)})

    def node(self, n):
        kind = classify(n.tags)
        if kind and n.location.valid():
            self.add("n", n.id, kind, n.tags, n.location.lon, n.location.lat)

    def way(self, w):
        if lift_line(w.tags):
            pts = [(n.lon, n.lat) for n in w.nodes if n.location.valid()]
            if pts:
                self.lines.append((local_names(w.tags, clean), pts))
        lift = lift_kind(w.tags)
        if lift:
            pts = [(n.lon, n.lat) for n in w.nodes if n.location.valid()]
            if pts:
                self.lifts.append((lift, runs_in_summer(w.tags), pts))
        if w.tags.get("highway") in ("motorway", "motorway_link") or w.tags.get("motorroad") == "yes":
            self.motorways.append([(n.lon, n.lat) for n in w.nodes if n.location.valid()])
        kind = classify(w.tags)
        if not kind:
            return
        try:
            coords = [(n.lon, n.lat) for n in w.nodes]
        except osmium.InvalidLocationError:
            return
        if not coords:
            return
        if kind == "lift":
            self.outlines[f"w{w.id}"] = coords
        if len(coords) >= 4 and coords[0] == coords[-1]:
            pt = Polygon(coords).representative_point()
        elif len(coords) >= 2:
            pt = LineString(coords).interpolate(0.5, normalized=True)
        else:
            pt = None
        if pt is not None:
            self.add("w", w.id, kind, w.tags, pt.x, pt.y)
        else:
            self.add("w", w.id, kind, w.tags, *coords[0])

    def area(self, a):
        if a.from_way():
            return  # closed ways handled in way()
        kind = classify(a.tags)
        if not kind:
            return
        try:
            wkb = osmium.geom.WKBFactory().create_multipolygon(a)
        except Exception:
            return
        from shapely import wkb as swkb
        pt = swkb.loads(wkb, hex=True).representative_point()
        self.add("r", a.orig_id(), kind, a.tags, pt.x, pt.y)


LIFT_LINES = ("cable_car", "gondola", "mixed_lift", "chair_lift")
STATION_REACH = 60.0  # metres from a lift's station to the line that ends or stops there


def lift_line(t):
    """The name of a lift's line people ride on foot or by bike, else None."""
    if t.get("aerialway") in LIFT_LINES or t.get("railway") == "funicular":
        return local_names(t, clean).get("name")
    return None


def name_lifts(feats, lines):
    """A station without a name gets its line's; one with a name of its own is also found by the line's („Männlichenbahn“).
    Returns how many got a name."""
    named = 0
    for f in feats:
        p = f["properties"]
        if p["kind"] != "lift":
            continue
        lon, lat = f["geometry"]["coordinates"]
        k = 111320 * math.cos(math.radians(lat))
        near = sorted(((min(math.hypot((x - lon) * k, (y - lat) * 110540) for x, y in pts), names) for names, pts in lines),
                      key=lambda dn: (dn[0], dn[1]["name"]))
        near = [names for d, names in near if d <= STATION_REACH]
        if near and not p.get("name"):
            p.update(near[0])
            named += 1
        alt = lift_alt(p, p.get("alt", "").split("|") + [v for names in near for k, v in names.items() if v != 1])
        if alt:
            p["alt"] = alt
    return named


# aerialway=* -> lift_kind; the station itself only says that it is one
LIFT_KINDS = {"cable_car": "cable_car", "gondola": "gondola", "mixed_lift": "gondola", "chair_lift": "chair",
              "drag_lift": "drag", "t-bar": "drag", "j-bar": "drag", "platter": "drag", "rope_tow": "drag",
              "magic_carpet": "carpet", "goods": "goods"}
# a station of several lifts is one of the first of these
LIFT_RANK = ("cable_car", "funicular", "gondola", "chair", "drag", "carpet", "goods")
ON_LINE = 5.0  # metres: the station is a point of the line itself
MONTHS = ("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
MONTH_RANGE = re.compile(r"\b({0})\b(?:\s+\d+)?(?:\s*-\s*({0})\b)?".format("|".join(MONTHS)))


def lift_kind(t):
    """The kind of lift a line is, else None."""
    return "funicular" if t.get("railway") == "funicular" else LIFT_KINDS.get(t.get("aerialway"))


def runs_in_summer(t):
    """1 / 0 when OSM says that a lift runs in summer or not, None when it says nothing (most of them)."""
    access = t.get("aerialway:summer:access") or t.get("aerialway:access:summer")
    if access:
        return 0 if access == "no" else 1
    if t.get("seasonal") in ("winter", "summer", "no"):
        return 0 if t.get("seasonal") == "winter" else 1
    said = False
    for rule in (t.get("opening_hours") or "").split(";"):
        if re.search(r"\b(off|closed)\b", rule):
            continue
        for a, b in MONTH_RANGE.findall(rule):
            said = True
            a = MONTHS.index(a)
            b = MONTHS.index(b) if b else a
            if any((m - a) % 12 <= (b - a) % 12 for m in (6, 7)):  # July or August
                return 1
    return 0 if said else None


def kind_lifts(feats, lines):
    """Gives each lift station "lift_kind" (LIFT_RANK) and, where OSM says it, "lift_summer" 1 / 0 from the lines that end or
    stop there: the lines it is a point of, else those within STATION_REACH. No line of a known kind there: neither
    is written (apps draw such a station as a lift like any). Returns how many got a kind."""
    n = 0
    for f in feats:
        p = f["properties"]
        if p["kind"] != "lift":
            continue
        lon, lat = f["geometry"]["coordinates"]
        k = 111320 * math.cos(math.radians(lat))
        near = [(min(math.hypot((x - lon) * k, (y - lat) * 110540) for x, y in pts), kind, summer) for kind, summer, pts in lines]
        near = [l for l in near if l[0] <= ON_LINE] or [l for l in near if l[0] <= STATION_REACH]
        if near and "lift_kind" not in p:
            p["lift_kind"] = min((kind for _, kind, _ in near), key=LIFT_RANK.index)
        said = [summer for _, kind, summer in near if kind == p.get("lift_kind") and summer is not None]
        if said and "lift_summer" not in p:
            p["lift_summer"] = max(said)
        n += "lift_kind" in p
    return n


OUTLINE_REACH = 30.0  # metres from a station's building to the point of the same station
SAME_STATION = 60.0  # metres between two stations of one name
# words that say no more than which end of a lift it is, as words() gives them (de, it, fr, en, sl)
END_WORDS = set("""station bergstation talstation mittelstation zwischenstation umlenkstation berg tal mitte
    stazione monte valle intermedia intermedio arrivo partenza a di
    gare amont aval intermediaire superieure inferieure depart arrivee sommet de d en du
    top bottom upper lower middle mid valley mountain summit base intermediate
    postaja zgornja spodnja vmesna""".split())


def metres_to(lon, lat, line):
    """Metres from a point to a line of (lon, lat); 0 inside a closed one."""
    k = 111320 * math.cos(math.radians(lat))
    pts = [((x - lon) * k, (y - lat) * 110540) for x, y in line]
    best, within = min(math.hypot(x, y) for x, y in pts), False
    for (ax, ay), (bx, by) in zip(pts, pts[1:]):
        dx, dy = bx - ax, by - ay
        t = max(0.0, min(1.0, -(ax * dx + ay * dy) / ((dx * dx + dy * dy) or 1.0)))
        best = min(best, math.hypot(ax + t * dx, ay + t * dy))
        if (ay > 0) != (by > 0) and ax - ay * dx / dy > 0:
            within = not within
    return 0.0 if within and line[0] == line[-1] else best


def ropes_at(f, lines):
    """Which of [lines] (Handler.lifts) a station is a point of, else the nearest one within STATION_REACH: their numbers."""
    near = sorted((metres_to(*f["geometry"]["coordinates"], pts), i) for i, (_, _, pts) in enumerate(lines))
    return {i for d, i in near if d <= ON_LINE} or {i for d, i in near[:1] if d <= STATION_REACH}


def without_outlines(feats, outlines, lines):
    """A station mapped twice, as its building and as a point on the lift's line (Talstation Wildkogelbahn, Chriss
    2026-12-30), is one: the point stays and takes what only the building says. A building without a point in it
    or within OUTLINE_REACH stays, and one that another lift ends in (its rope, not the point's)."""
    points = [f for f in feats if f["properties"]["kind"] == "lift" and f["properties"]["id"] not in outlines]
    ropes = {id(f): ropes_at(f, lines) for f in points}
    gone = set()
    for f in feats:
        p = f["properties"]
        outline = outlines.get(p["id"])
        if not outline:
            continue
        own = {i for i, (_, _, pts) in enumerate(lines) if any(metres_to(*end, outline) <= ON_LINE for end in (pts[0], pts[-1]))}
        near = sorted(((metres_to(*q["geometry"]["coordinates"], outline), q["properties"]["id"], q) for q in points
                       if not own or not ropes[id(q)] or own & ropes[id(q)]), key=lambda n: n[:2])
        if not near or near[0][0] > OUTLINE_REACH:
            continue
        gone.add(id(f))
        take_over(near[0][2]["properties"], p)
    return [f for f in feats if id(f) not in gone]


def take_over(p, other):
    """[p] of a station gets what only [other], the same station, says; another name is found by the search."""
    names = lambda q: {k: v for k, v in q.items() if k.startswith("name")}
    if not p.get("name"):
        p.update(names(other))
    alt = lift_alt(p, [v for v in names(other).values() if v != 1] + p.get("alt", "").split("|") + other.get("alt", "").split("|"))
    if alt:
        p["alt"] = alt
    for k, v in other.items():
        if k not in ("alt", "pr", "lift_kind", "lift_summer") and not k.startswith("name"):
            p.setdefault(k, v)
    if "lift_summer" in other and p.get("lift_kind") == other.get("lift_kind"):
        p["lift_summer"] = max(p.get("lift_summer", 0), other["lift_summer"])
    p["pr"] = max(p["pr"], other["pr"])


def one_station(feats, lines):
    """Stations of one name within SAME_STATION are one: the biggest lift's (LIFT_RANK), a point before a building. A name
    that says only which end it is („Bergstation“) counts for stations of the same rope alone: three lifts meet on many a summit."""
    rank = lambda p: LIFT_RANK.index(p["lift_kind"]) if p.get("lift_kind") in LIFT_RANK else len(LIFT_RANK)
    kept, gone = defaultdict(list), set()
    lifts = [f for f in feats if f["properties"]["kind"] == "lift" and f["properties"].get("name")]
    for f in sorted(lifts, key=lambda f: (rank(f["properties"]), f["properties"]["id"][0] != "n", -len(f["properties"]), f["properties"]["id"])):
        name = f["properties"]["name"]
        says = tuple(words(name)) or (name,)
        ropes = ropes_at(f, lines) if set(says) <= END_WORDS else None
        for g, others in kept[says]:
            if metres_to(*f["geometry"]["coordinates"], [g["geometry"]["coordinates"]]) <= SAME_STATION and (ropes is None or ropes & others):
                gone.add(id(f))
                take_over(g["properties"], f["properties"])
                break
        else:
            kept[says].append((f, ropes))
    return [f for f in feats if id(f) not in gone]


MOTORWAY_REACH = 40.0  # metres from the middle of a carriageway to its emergency phones


def off_motorway(feats, motorways):
    """Without the emergency phones of the motorways: nobody walks there."""
    from shapely.geometry import Point
    from shapely.strtree import STRtree
    phones = [f for f in feats if f["properties"]["kind"] == "rescue"]
    if not phones or not motorways:
        return feats
    k = 111320 * math.cos(math.radians(phones[0]["geometry"]["coordinates"][1]))  # one map area is small
    flat = lambda lon, lat: (lon * k, lat * 110540)
    tree = STRtree([LineString([flat(*c) for c in line]) for line in motorways if len(line) >= 2])
    gone = {id(f) for f in phones if len(tree.query(Point(flat(*f["geometry"]["coordinates"])), "dwithin", MOTORWAY_REACH))}
    return [f for f in feats if id(f) not in gone]


# metres: one landing mapped twice (the pier and its building, the berths of one ferry), one via ferrata in several pieces
ONE_REACH = {"ferry": 150.0, "via_ferrata": 500.0}


def one_each(feats):
    """Ferry landings (via ferratas) within [ONE_REACH] whose names say the same („Barreiro“, „Terminal Fluvial do Barreiro“, a berth
    without a name) are one: the one with the most tags stays. Piers with names of their own all stay."""
    kept, out = [], []
    for f in sorted(feats, key=lambda f: ("name" not in f["properties"], -len(f["properties"]), f["properties"]["id"])):
        kind = f["properties"]["kind"]
        if kind in ONE_REACH:
            lon, lat = f["geometry"]["coordinates"]
            says = set(words(f["properties"].get("name") or ""))
            k = 111320 * math.cos(math.radians(lat))
            if any(math.hypot((x - lon) * k, (y - lat) * 110540) <= ONE_REACH[kind] and (says <= w or w <= says) for of, x, y, w in kept if of == kind):
                continue
            kept.append((kind, lon, lat, says))
        out.append(f)
    return out


MERGE_KINDS = {"bus": 80.0, "tram": 80.0}  # kind -> merge radius in metres (same-name stops on both sides of a road)


def merge_duplicates(feats):
    """Same-kind, same-name POIs closer than MERGE_KINDS[kind] metres (the two bus stops of a pair) get one
    extra feature at their midpoint with "merged": 1 (drawn zoomed out, one symbol per stop name), while the
    originals stay with "detail": 1 (drawn zoomed in, so the user can pick the right side). The merged feature
    carries the properties of the member with the most tags. Returns (features, number of merged members)."""
    groups = defaultdict(list)
    rest = []
    for f in feats:
        p = f["properties"]
        if p["kind"] in MERGE_KINDS and p.get("name"):
            groups[(p["kind"], p["name"].casefold())].append(f)
        else:
            rest.append(f)
    merged = 0
    for (kind, _), fs in groups.items():
        radius = MERGE_KINDS[kind]
        clusters = []  # [features]
        for f in fs:
            lon, lat = f["geometry"]["coordinates"]
            for cl in clusters:
                clon, clat = cl[0]["geometry"]["coordinates"]
                dx = (lon - clon) * 111320 * math.cos(math.radians(lat))
                dy = (lat - clat) * 110540
                if math.hypot(dx, dy) <= radius:
                    cl.append(f)
                    break
            else:
                clusters.append([f])
        for cl in clusters:
            if len(cl) == 1:
                rest.append(cl[0])
                continue
            merged += len(cl) - 1
            keep = max(cl, key=lambda f: (len(f["properties"]), f["properties"]["id"]))
            lon = sum(f["geometry"]["coordinates"][0] for f in cl) / len(cl)
            lat = sum(f["geometry"]["coordinates"][1] for f in cl) / len(cl)
            rest.append({**keep, "geometry": {"type": "Point", "coordinates": [round(lon, 5), round(lat, 5)]},
                         "properties": {**keep["properties"], "merged": 1}})
            for f in cl:
                rest.append({**f, "properties": {**f["properties"], "detail": 1}})
    return rest, merged


def main():
    global pbf, out_dir, minlon, minlat, maxlon, maxlat
    pbf, out_dir = sys.argv[1], sys.argv[2]
    minlon, minlat, maxlon, maxlat = map(float, sys.argv[3:7])
    h = Handler()
    h.apply_file(pbf, locations=True)
    stations = len(h.feats)
    h.feats = without_outlines(h.feats, h.outlines, h.lifts)
    print("lift stations mapped twice", stations - len(h.feats))
    print("lifts named by their line", name_lifts(h.feats, h.lines))
    print("lifts of a known kind", kind_lifts(h.feats, h.lifts))
    stations = len(h.feats)
    h.feats = one_station(h.feats, h.lifts)
    print("lift stations of one name", stations - len(h.feats))
    h.feats = one_each(off_motorway(h.feats, h.motorways))
    h.feats, merged = merge_duplicates(h.feats)
    add_priorities(h.feats)
    print("merged duplicates", merged)
    # stable order: important kinds first (helps symbol placement priority ties)
    h.feats.sort(key=lambda f: f["properties"]["id"])
    out = f"{out_dir}/pois.geojson"
    with open(out, "w") as f:
        json.dump({"type": "FeatureCollection", "features": h.feats}, f, separators=(",", ":"), ensure_ascii=False)
    c = Counter(f["properties"]["kind"] for f in h.feats)
    print("pois", len(h.feats), dict(sorted(c.items(), key=lambda kv: -kv[1])))


if __name__ == "__main__":
    main()
