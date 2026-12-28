#!/usr/bin/env python3
"""Streets, house numbers, places to eat and stay, stations, lifts and other goals of one country, sorted by z10 map cell.

  extract_cells.py COUNTRY.osm.pbf OUT_DIR CC      # needs osmium-tool and pip install osmium shapely scipy numpy

Writes OUT_DIR/CC/X-Y.tsv, one line each: kind, name (may be missing, NAMELESS), other names (|), area, importance, latitude and longitude (1e-5 degrees),
house numbers ("40:12:-30|…", the position relative to the street; "12~30~2:12:-30:40:-90" = 12, 14 … 30 on a line between two points). And in extract_osm.py's format OUT_DIR/CC.stations.tsv and
OUT_DIR/CC.sights.tsv: castles, museums, churches, hotels and other sights with an entry in Wikidata or Wikipedia, with the
number of languages their name is written in instead of a height (how well known a place is); as well every named lift,
viewpoint, waterfall, cave, spring, ruin, shelter, park and ferry, known or not (FAR). And
OUT_DIR/CC.places.tsv: kind, name, all other names (|), latitude, longitude, inhabitants of towns, villages and districts.
Outside Europe OUT_DIR/CC.districts.tsv as well: name, other names, latitude, longitude, map cells (space) of a boundary that no town has the name of,
the cells with the most places to go: addresses there often name only the district ("Yuen Long District").

Which town a street belongs to: OpenStreetMap's boundaries mean different things in every country (a municipality is level 8
in Germany, 7 in Portugal, Berlin is 4). So no table per country: a boundary counts as a town when a city, town or village of
the same name lies inside it, and the smallest such boundary around the street wins; without one the nearest place does.
"""
import math
import os
import re
import subprocess
import sys
import time
from array import array
from collections import defaultdict

import numpy as np
import osmium
import shapely
from osmium.filter import KeyFilter, TagFilter
from scipy.spatial import cKDTree
from shapely import wkb

from build_index import codes_of, GERMAN_FIRST, normalize
from extract_osm import LATIN_NAME

LANGS = ("de", "en", "fr", "it", "es", "nl")
TOWN, PLACE = ("city", "town", "village"), ("city", "town", "village", "hamlet")
DISTRICT = ("borough", "suburb", "quarter")
ROAD = ("motorway trunk primary secondary tertiary unclassified residential living_street pedestrian service track road footway path cycleway steps "
        "bridleway").split()
AMENITY = {"restaurant": "restaurant", "cafe": "cafe", "ice_cream": "cafe", "bar": "bar", "pub": "bar", "biergarten": "bar", "fast_food": "fast_food", "food_court": "fast_food", "nightclub": "bar",
           "bus_station": "bus", "drinking_water": "water", "water_point": "water", "fountain": "water", "parking": "parking", "toilets": "toilets", "charging_station": "charging",
           "bicycle_repair_station": "bike_shop", "ferry_terminal": "ferry"}
SHOP = {"bakery": "bakery", "pastry": "bakery", "coffee": "cafe", "bicycle": "bike_shop", **dict.fromkeys(("supermarket", "convenience", "butcher", "greengrocer", "deli", "farm"), "shop")}
# goals of a walk, by themselves
GOAL = {"natural": {"waterfall": "waterfall", "cave_entrance": "cave", "spring": "spring", "hot_spring": "spring"}, "waterway": {"waterfall": "waterfall"}, "historic": {"ruins": "ruins"},
        "boundary": {"national_park": "park", "protected_area": "park"}, "leisure": {"nature_reserve": "park"}, "highway": {"bus_stop": "bus"}, "aerialway": {"station": "lift"}, "railway": {"tram_stop": "tram"}}
LIFT = ("cable_car", "gondola", "mixed_lift", "chair_lift", "drag_lift", "t-bar", "j-bar", "platter", "rope_tow", "magic_carpet")  # lines, often the only thing with the lift's name
FAR = ("lift", "viewpoint", "waterfall", "cave", "spring", "ruins", "shelter", "park", "ferry")  # also found from far away
TOURISM = {"hotel": "hotel", "motel": "hotel", "guest_house": "guest_house", "chalet": "guest_house", "hostel": "hostel", "museum": "museum", "camp_site": "camping", "caravan_site": "camping", "viewpoint": "viewpoint", "picnic_site": "picnic"}
IMP = {"train": 25, "hamlet": 15, "museum": 20, "castle": 22, "hotel": 12, "camping": 12, "attraction": 18, "church": 14, "lift": 16, "waterfall": 14, "park": 14, "viewpoint": 12, "cave": 12, "ruins": 12,
       "shop": 8, "shelter": 8, "picnic": 6, "info": 8, "water": 5, "ferry": 14, "bus": 5, "tram": 5, "parking": 5, "bike_shop": 6, "toilets": 3, "charging": 3}
SIGHT = ("castle", "museum", "attraction", "church", "hotel")
# a sight by itself, and what is one only when Wikidata or Wikipedia knows it
ATTRACTION = {"tourism": ("attraction", "zoo", "theme_park", "aquarium", "gallery")}
KNOWN = {"historic": ("monument", "fort", "archaeological_site", "city_gate", "aqueduct", "tower", "palace", "manor"),
         "amenity": ("theatre",), "leisure": ("stadium", "park"), "man_made": ("tower", "lighthouse", "bridge", "observatory"),
         "aeroway": ("aerodrome",)}
CHURCH = {"amenity": ("place_of_worship", "monastery"), "historic": ("church", "monastery"), "building": ("cathedral", "church", "basilica")}
# places to go drawn as several outlines (relations): the ways of the kinds above
OUTLINES = [("railway", "station"), ("historic", "castle"), *(("tourism", v) for v in TOURISM), *(("amenity", v) for v in AMENITY), *(("shop", v) for v in SHOP),
            *((k, v) for d in (ATTRACTION, KNOWN, CHURCH, GOAL) for k, vs in d.items() for v in vs), ("amenity", "shelter"), ("tourism", "information")]
SAME_PLACE = 250  # 1e-5 degrees, about 250 m: the two sides of a bus stop, a station as point and outline, a lift's line and its station
MORE_NAMES = ("official_name", "old_name", "loc_name")
NAMELESS = ("lift", "bus", "water", "spring", "toilets", "shelter", "viewpoint", "camping")  # kept without a name as well: "the next bus stop"
ONCE = {*FAR, *NAMELESS, "tram", "parking"}
SAME_STREET = 0.02  # degrees: houses without their street in the same town join the street of that name this close


def known(t):
    return "wikidata" in t or "wikipedia" in t


def kind_of(t):
    if t.get("railway") in ("station", "halt") and t.get("station") != "funicular" and t.get("usage") != "tourism":
        return "train"
    if t.get("aerialway") in LIFT or t.get("railway") == "funicular" or t.get("railway") == "station" and t.get("station") == "funicular":
        return "lift"
    if t.get("historic") == "castle":
        return "castle"
    is_in = lambda d: any(t.get(k) in v for k, v in d.items())
    kind = TOURISM.get(t.get("tourism")) or AMENITY.get(t.get("amenity")) or SHOP.get(t.get("shop")) or next((d[t.get(k)] for k, d in GOAL.items() if t.get(k) in d), None)
    if kind:
        return kind
    if known(t) and is_in(CHURCH):
        return "church"
    if t.get("amenity") == "shelter" and t.get("shelter_type") != "public_transport":
        return "shelter"
    if t.get("man_made") == "tower" and t.get("tower:type") == "observation":
        return "viewpoint"
    if t.get("tourism") == "information" and t.get("information") in ("office", "visitor_centre"):
        return "info"
    if is_in(ATTRACTION) or known(t) and is_in(KNOWN):
        return "attraction"
    return "church" if t.get("amenity") == "place_of_worship" else None


def goal(t):
    """What a place to go is, if it has a name or is of use without."""
    kind = kind_of(t)
    return kind if "name" in t or kind in NAMELESS and t.get("aerialway", "station") == "station" and t.get("railway") != "funicular" else None


def street_of(t):
    """The street of an address, or the place it is counted in; Japan counts the blocks of a quarter: "3-12" there is house 12 of block 3."""
    if t.get("addr:block_number") and "addr:street" not in t:
        return t.get("addr:quarter", "") + t.get("addr:neighbourhood", "")
    return t.get("addr:street") or t.get("addr:place")


def number_of(t):
    block = t.get("addr:block_number") if "addr:street" not in t else None
    return "-".join(v.replace(" ", "") for v in (block, t.get("addr:housenumber")) if v)


STEP = {"odd": 2, "even": 2, "all": 1}


class Ranges:
    """Lines along a street with a numbered point at each end: the numbers between them (Canada, Brazil and the United States have most so)."""
    def __init__(self, pbf):
        self.ends, self.ways = {}, []
        for o in osmium.FileProcessor(pbf, osmium.osm.WAY).with_filter(KeyFilter("addr:interpolation")):
            step = STEP.get(o.tags["addr:interpolation"])
            if step:
                self.ways.append((step, street_of(o.tags), o.tags.get("addr:city", ""), [n.ref for n in o.nodes]))
                self.ends.update((n.ref, None) for n in o.nodes)

    def point(self, o, x, y):
        num = o.tags.get("addr:housenumber", "")
        if o.id in self.ends and num.isdecimal():
            self.ends[o.id] = int(num), street_of(o.tags), o.tags.get("addr:city", ""), x, y

    def lines(self):
        """street, "12~30~2", the first point, the last one, town"""
        for step, street, city, nodes in self.ways:
            some = [e for e in map(self.ends.get, nodes) if e]
            for a, b in zip(some, some[1:]):
                a, b = sorted((a, b), key=lambda e: e[0])
                name = street or a[1] or b[1]
                if name and step < b[0] - a[0] < 2000:
                    yield name, f"{a[0]}~{b[0]}~{step}", a[3:], b[3:], city or a[2] or b[2]


def all_names(t):
    keys = ("alt_name", "official_name", "old_name", "short_name", "int_name", "loc_name")
    out = [v.strip() for k, vs in ((x.k, x.v) for x in t) if k in keys or (re.fullmatch("name:[a-z]{2,3}", k) or LATIN_NAME.fullmatch(k)) for v in vs.split(";")]
    return "|".join(v for v in dict.fromkeys(out) if v and v != t["name"] and "|" not in v)


def others(t, more=()):
    out = [v.strip() for k in ("alt_name", "short_name", "int_name", *more, *(f"name:{x}" for x in LANGS)) for v in (t.get(k) or "").split(";")]
    out += [x.v.strip() for x in t if LATIN_NAME.fullmatch(x.k)]
    return "|".join(v for v in dict.fromkeys(out) if v and v != t.get("name"))


class Ids(dict):
    """Strings to numbers, in the order they come."""
    def __missing__(self, k):
        self[k] = n = len(self)
        return n


def read(pbf):
    """One pass over the country: roads, addresses, places and boundaries as arrays."""
    text = Ids()
    road, house, poi, place, bounds, towns, sights = [array("i") for _ in range(3)], [array("i") for _ in range(7)], [], [], [], [], []
    ranges = Ranges(pbf)
    make = osmium.geom.WKBFactory()
    there = defaultdict(list)

    def beside(kind, name, x, y):
        """Something of this kind and name stands close by already; if not, now this does."""
        key, here = (kind, normalize(name)), (x // SAME_PLACE, y // SAME_PLACE)
        if any(abs(a - x) < SAME_PLACE and abs(b - y) < SAME_PLACE for i in (-1, 0, 1) for k in (-1, 0, 1) for a, b in there.get((*key, here[0] + i, here[1] + k), ())):
            return True
        there[(*key, *here)].append((x, y))
        return False

    fp = (osmium.FileProcessor(pbf).with_locations()
          .with_areas(TagFilter(("boundary", "administrative"), *OUTLINES))
          .with_filter(KeyFilter("addr:housenumber", "highway", "amenity", "tourism", "railway", "historic", "place", "boundary", "building",
                                 "leisure", "man_made", "aeroway", "waterway", "shop", "aerialway", "natural")))
    for o in fp:
        t = o.tags
        if o.is_area():
            level = t.get("admin_level", "")
            if t.get("boundary") == "administrative" and level.isdigit() and 4 <= int(level) <= 10 and "name" in t:
                try:
                    bounds.append((t["name"], all_names(t), int(level), shapely.simplify(wkb.loads(make.create_multipolygon(o), hex=True), 0.0002)))
                except Exception as e:  # a broken boundary, e.g. cut at the edge of the extract
                    print(f"skip boundary {t['name']}: {e}", file=sys.stderr)
            if o.from_way() or not goal(t):
                continue
            rim = [n.location for ring in o.outer_rings() for n in ring]
            if not rim:  # an outline that does not close
                continue
            la, lo = ((min(v) + max(v)) / 2 for v in ([p.lat for p in rim], [p.lon for p in rim]))
        elif o.is_node():
            at = o.location
            if not at.valid():
                continue
            la, lo = at.lat, at.lon
            ranges.point(o, round(la * 1e5), round(lo * 1e5))
            if t.get("place") in PLACE and "name" in t:
                place.append((t["place"], t["name"], la, lo))
            if t.get("place") in TOWN + DISTRICT and "name" in t:
                towns.append((t["place"], t["name"], all_names(t), f"{la:.5f}", f"{lo:.5f}", re.sub("[^0-9]", "", t.get("population", ""))))
        elif o.is_way():
            if not (("highway" in t and "name" in t) or "addr:housenumber" in t or goal(t)):
                continue
            n = len(o.nodes)
            try:  # the middle of a road; of a building the middle between two corners across
                a, b = o.nodes[n // 2].location, o.nodes[0 if n > 3 and o.nodes[0].ref == o.nodes[-1].ref else n // 2].location
                if t.get("aerialway") in LIFT or t.get("railway") == "funicular":  # where one gets in: its lower end is drawn first
                    a = b = o.nodes[0].location
                la, lo = (a.lat + b.lat) / 2, (a.lon + b.lon) / 2
            except osmium.InvalidLocationError:  # expected: nodes beyond the edge of the extract
                continue
        else:
            continue
        x, y = round(la * 1e5), round(lo * 1e5)
        if "highway" in t and "name" in t and o.is_way() and t["highway"].removesuffix("_link") in ROAD:
            for a, v in zip(road, (text[t["name"], others(t)], x, y)):
                a.append(v)
        street = "addr:housenumber" in t and street_of(t)
        if street:
            for a, v in zip(house, (text[street, ""], text[number_of(t), None], x, y, text[t.get("addr:city", ""), None], 0, 0)):
                a.append(v)
        kind, name = goal(t) or ("hamlet" if t.get("place") == "hamlet" and o.is_node() and "name" in t else None), t.get("name", "")
        if kind and not (kind in ONCE and beside(kind, name, x, y)):
            poi.append((kind, name, others(t, MORE_NAMES), IMP.get(kind, 10) + 5 * known(t), x, y))
            if name and (kind in SIGHT and known(t) or kind in FAR):
                sort = "r" if o.is_area() else "n" if o.is_node() else "w"
                sights.append((kind, f"{sort}{o.orig_id() if o.is_area() else o.id}", name, others(t, MORE_NAMES), f"{la:.5f}", f"{lo:.5f}",
                               str(sum(bool(re.fullmatch("name:[a-z]{2,3}", x.k)) for x in t)), str(("wikidata" in t) + ("wikipedia" in t))))
    for street, numbers, (x, y), (x2, y2), city in ranges.lines():
        for a, v in zip(house, (text[street, ""], text[numbers, None], x, y, text[city, None], x2, y2)):
            a.append(v)
    return list(text), [np.array(a, dtype=np.int64) for a in road], [np.array(a, dtype=np.int64) for a in house], poi, place, bounds, towns, sights


class Where:
    """The town and the nearest place of many points at once."""
    def __init__(self, place, bounds):
        self.place = place + [("", "", 0, 0)]  # the last one: no place within 0.15 degrees
        self.scale = math.cos(math.radians(np.mean([p[2] for p in place]))) if place else 1
        self.tree = cKDTree([(p[2], p[3] * self.scale) for p in place]) if place else None
        towns = defaultdict(list)
        for kind, name, la, lo in place:
            if kind in TOWN:
                for part in name.split(" - ") + [name]:
                    towns[normalize(part)].append((lo, la))
        self.towns, self.districts = [], []
        for name, others, level, g in bounds:
            inside = [p for part in name.split(" - ") + [name] for p in towns.get(normalize(part), ())]
            if inside and shapely.contains_xy(g, np.array(inside)).any():
                self.towns.append((g.area, name, g))
            elif level <= 7:
                self.districts.append((name, others, g))
        self.towns.sort(key=lambda t: -t[0])  # big ones first, a smaller one inside overwrites

    def __call__(self, la, lo):
        grid = la // 100 * 10 ** 6 + lo // 100  # points within about 100 m share their answer
        _, first, back = np.unique(grid, return_index=True, return_inverse=True)
        y, x = la[first] / 1e5, lo[first] / 1e5
        near = self.tree.query(np.c_[y, x * self.scale], distance_upper_bound=0.15, workers=-1)[1] if self.tree else np.zeros(len(y), int)
        town, order = np.full(len(y), -1), np.argsort(y)
        ys, xs = y[order], x[order]
        for i, (_, _, g) in enumerate(self.towns):
            w, s, e, n = g.bounds
            a, b = np.searchsorted(ys, (s, n))
            hit = np.nonzero((xs[a:b] >= w) & (xs[a:b] <= e))[0] + a
            if len(hit):
                shapely.prepare(g)
                town[order[hit[shapely.contains_xy(g, xs[hit], ys[hit])]]] = i
        return town[back], near[back]

    def text(self, town, near, city=""):
        out = [self.place[near][1]]
        out += [self.towns[town][1]] if town >= 0 else []
        return ", ".join(dict.fromkeys(v for v in (*out, city) if v))


def districts(where, la, lo, most=8):
    """Name, other names, a point inside, and the map cells of the points that lie in it, the ones with the most first."""
    order = np.argsort(la)
    ys, xs = la[order] / 1e5, lo[order] / 1e5
    cx, cy = cell_of(la[order], lo[order])
    for name, others, g in where.districts:
        w, s, e, n = g.bounds
        a, b = np.searchsorted(ys, (s, n))
        hit = np.nonzero((xs[a:b] >= w) & (xs[a:b] <= e))[0] + a
        if len(hit):
            shapely.prepare(g)
            hit = hit[shapely.contains_xy(g, xs[hit], ys[hit])]
        if len(hit):
            at, count = np.unique(np.c_[cx[hit], cy[hit]], axis=0, return_counts=True)
            best = at[np.argsort(-count, kind="stable")[:most]].tolist()
            mid = g.representative_point()
            yield name, others, f"{mid.y:.5f}", f"{mid.x:.5f}", " ".join(f"{x}-{y}" for x, y in best)


def cell_of(la, lo):
    r = np.radians(la / 1e5)
    return ((lo / 1e5 + 180) / 360 * 1024).astype(int), ((1 - np.arcsinh(np.tan(r)) / np.pi) / 2 * 1024).astype(int)


def main(pbf, out, cc):
    t0 = time.time()
    said = lambda s: print(f"{cc} {time.time() - t0:5.0f} s  {s}", flush=True)
    small = os.path.join(out, cc + ".small.osm.pbf")
    os.makedirs(os.path.join(out, cc), exist_ok=True)
    subprocess.run(["osmium", "tags-filter", "--no-progress", "--overwrite", "-o", small, pbf, "nwr/addr:housenumber", "w/addr:interpolation", "w/highway=" + ",".join(ROAD + [r + "_link" for r in ROAD[:5]]),
                    *(f"nwr/{k}={v}" for k, v in OUTLINES), "nw/railway=halt", "w/aerialway=" + ",".join(LIFT), "w/railway=funicular",
                    "r/boundary=administrative", "n/place=" + ",".join(PLACE + DISTRICT)], check=True)
    said(f"filtered: {os.path.getsize(small) / 1e6:.0f} of {os.path.getsize(pbf) / 1e6:.0f} MB")
    text, road, house, poi, place, bounds, towns, sights = read(small)
    os.remove(small)
    for ending, lines in ((".places.tsv", towns), (".sights.tsv", sights)):
        with open(os.path.join(out, cc + ending), "w", encoding="utf-8") as f:
            f.writelines("\t".join(" ".join(v.split()) for v in l) + "\n" for l in lines)
    where = Where(place, bounds)
    said(f"read: {len(road[0])} roads, {len(house[0])} addresses, {len(poi)} places to go, {len(sights)} of them known sights, {len(place)} places, {len(bounds)} boundaries, {len(where.towns)} of them towns")

    keys = Ids()
    key = np.array([keys[normalize(s[0])] if s[1] is not None else -1 for s in text], dtype=np.int64)  # equal names, however written
    nr, nh = len(road[0]), len(house[0])
    la, lo = np.r_[road[1], house[2]], np.r_[road[2], house[3]]
    town, near = where(la, lo) if nr + nh else (np.zeros(0, int), np.zeros(0, int))
    names = np.r_[road[0], house[0]]
    code = (key[names] << 38) | ((town + 1) << 20) | near  # a street: its name, its town and the nearest place
    _, first, row = np.unique(code, return_index=True, return_inverse=True)
    roads_in = np.zeros(len(first), bool)
    roads_in[row[:nr]] = True
    # houses whose street lies just across the border of town or place: join it
    mean = lambda v: np.bincount(row, v) / np.bincount(row)
    rla, rlo, same = mean(la), mean(lo), defaultdict(list)
    for r in np.nonzero(roads_in)[0]:
        name, alt = text[names[first[r]]]
        for k in {normalize(v) for v in (name, *alt.split("|"))}:
            same[keys[k]].append(r)
    to = np.arange(len(first))
    for r in np.nonzero(~roads_in)[0]:
        near_by = [(abs(rla[c] - rla[r]) + abs(rlo[c] - rlo[r]) * 0.65, c) for c in same.get(key[names[first[r]]], ())]
        if near_by and min(near_by)[0] < SAME_STREET * 1e5:
            to[r] = min(near_by)[1]
    row = to[row]
    said(f"streets: {len(set(to.tolist()))}, {int(roads_in.sum())} of them with a road")

    # the point of a street: its member nearest to the middle – a road where there is one
    n = len(first)
    use = np.r_[np.ones(nr, bool), ~roads_in[row[nr:]]]
    cnt = np.maximum(np.bincount(row[use], minlength=n), 1)
    mla, mlo = np.bincount(row[use], la[use], n) / cnt, np.bincount(row[use], lo[use], n) / cnt
    idx = np.nonzero(use)[0]
    idx = idx[np.lexsort((np.hypot(la[idx] - mla[row[idx]], (lo[idx] - mlo[row[idx]]) * 0.65), row[idx]))]
    r_of, pos = np.unique(row[idx], return_index=True)
    member = dict(zip(r_of.tolist(), idx[pos].tolist()))
    # its houses
    hrow = row[nr:]
    order = np.argsort(hrow, kind="stable")
    starts = np.searchsorted(hrow[order], r_of), np.searchsorted(hrow[order], r_of, "right")
    cells, houses = defaultdict(list), 0
    cx, cy = cell_of(la, lo)
    hn, ha, ho, hc, ha2, ho2 = (a[order].tolist() for a in house[1:])
    for r, a, b in zip(r_of.tolist(), starts[0].tolist(), starts[1].tolist()):
        m = member[r]
        name, alt = text[names[m]]
        y, x, seen, city = int(la[m]), int(lo[m]), {}, defaultdict(int)
        for i in range(a, b):
            seen.setdefault(text[hn[i]][0], f"{ha[i] - y}:{ho[i] - x}" + (f":{ha2[i] - y}:{ho2[i] - x}" if ha2[i] or ho2[i] else ""))
            city[text[hc[i]][0]] += 1
        houses += len(seen)
        post = max(city, key=city.get) if city else ""
        line = ("street", name, alt, where.text(town[m], near[m], post), "5", str(y), str(x), "|".join(f"{k.replace('|', ' ').replace(':', ' ')}:{v}" for k, v in seen.items()))
        cells[cx[m], cy[m]].append(line)
    if poi:
        pla, plo = np.array([p[4] for p in poi]), np.array([p[5] for p in poi])
        (pt, pn), (px, py) = where(pla, plo), cell_of(pla, plo)
        with open(os.path.join(out, cc + ".stations.tsv"), "w", encoding="utf-8") as f:
            for i, (kind, name, alt, imp, y, x) in enumerate(poi):
                cells[px[i], py[i]].append((kind, name, alt, where.text(pt[i], pn[i]), str(imp), str(y), str(x), ""))
                if kind == "train":
                    f.write("\t".join(" ".join(v.split()) for v in ("train", f"s{cc}{i}", name, alt, f"{y / 1e5:.5f}", f"{x / 1e5:.5f}", "", str((imp > 25) * 2))) + "\n")
        if not set(codes_of(cc)) & GERMAN_FIRST:
            with open(os.path.join(out, cc + ".districts.tsv"), "w", encoding="utf-8") as f:
                f.writelines("\t".join(" ".join(v.split()) for v in l) + "\n" for l in districts(where, pla, plo))
    for (x, y), lines in cells.items():
        with open(os.path.join(out, cc, f"{x}-{y}.tsv"), "w", encoding="utf-8") as f:
            f.writelines("\t".join(" ".join(v.split()) for v in l) + "\n" for l in lines)
    said(f"written: {len(cells)} cells, {len(r_of)} streets, {houses} house numbers, {len(poi)} places to go")


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) == 4 else sys.exit(__doc__)
