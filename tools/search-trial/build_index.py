#!/usr/bin/env python3
"""Build the search trial's index files (README.md).

  build_index.py OUT_DIR towns [CC.places.tsv …]  # the towns of Europe, from Overture's open divisions (needs pyarrow); with
                                                  # extract_cells.py's places and after "cells": also districts, more names,
                                                  # and the map cells in which a town has streets
  build_index.py OUT_DIR peaks COUNTRY.tsv …      # peaks and huts, from extract_osm.py
  build_index.py OUT_DIR cells PARTS_DIR          # every map cell of Europe, from extract_cells.py's output
  build_index.py OUT_DIR 10/531/342 [10/x/y …]    # single cells, from the published ones

Output: towns.bin.gz, peaks.bin.gz, cells/X-Y.bin.gz and cells/X-Y.houses (read in ranges).

A names file (gzip): one JSON header line padded to 4 bytes, then the sections the header lists, in order. Words are
grouped by length, so the worker compares a query word with every word of a similar length without unpacking anything.
"""
import gzip
import json
import math
import os
import re
import sqlite3
import sys
import tempfile
import urllib.request
from array import array
from collections import defaultdict

DATA = "https://plan.onpath.earth/data/cells/f2/"
OVERTURE = "overturemaps-us-west-2/release/2026-12-16.0/theme=divisions/type=division/"
EUROPE = (-25.0, 34.0, 40.0, 71.0)
LANGS = ("de", "en", "fr", "it", "es", "nl")
CLASS_IMP = {"city": 50, "town": 40, "village": 25}
POI_IMP = {"peak": 25, "hut": 30, "saddle": 20, "castle": 22, "museum": 20, "train": 25, "waterfall": 20}


def normalize(s):
    """As tokens() in src/names.js."""
    import unicodedata
    s = (s or "").lower().replace("ß", "ss").replace("æ", "ae").replace("ø", "o").replace("ł", "l")
    s = s.replace("ð", "d").replace("đ", "d").replace("þ", "th").replace("œ", "oe").replace("ı", "i")
    s = "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.category(c).startswith("M"))
    s = re.sub("['’`´]", "", s)
    s = "".join(LATIN.get(c, c) for c in s.replace("ου", "ou"))
    return " ".join("".join(c if c.isalnum() else " " for c in s).split())


# Greek and Cyrillic letter by letter, the same table as LATIN in src/names.js
LATIN = dict(zip("αβγδεζηθικλμνξοπρσςτυφχψω", "a v g d e z i th i k l m n x o p r s s t y f ch ps o".split()))
LATIN |= dict(zip("абвгґдеєжзиіїйклмнопрстуфхцчшщъыьэюяђјљњћџѓќѕ",
                  "a b v g g d e ye zh z i i i i k l m n o p r s t u f kh ts ch sh sht a y e yu ya dj j lj nj c dz g k dz".split()))
LATIN["ь"] = ""


def words_of(*names):
    """The ASCII words of the names (Greek and Cyrillic in Latin letters)."""
    out = set()
    for n in names:
        for w in normalize(n).split():
            if w.isascii() and len(w) <= 31:
                out.add(w)
    return out


def letters_of(word):
    """Which letters a word has, one bit each (a digit shares bit 26) – as lettersOf in src/names.js."""
    m = 0
    for c in word:
        m |= 1 << (ord(c) - 97 if "a" <= c <= "z" else 26)
    return m


def write_names(path, items, quiet=False):
    """items: dicts name, words, lat, lon (1e-5 degrees), imp 0-255, and optional kind, area, houses (offset, length)."""
    post = defaultdict(list)
    for i, it in enumerate(items):
        for w in it["words"]:
            post[w].append(i)
    order = sorted(post, key=lambda w: (len(w), w))
    groups = defaultdict(int)
    for w in order:
        groups[len(w)] += 1
    kinds = sorted({it.get("kind", "") for it in items})
    areas = sorted({it.get("area", "") for it in items})
    kind_at, area_at = {k: i for i, k in enumerate(kinds)}, {a: i for i, a in enumerate(areas)}
    names = [it["name"].encode() for it in items]
    offs = array("I", [0])
    for n in names:
        offs.append(offs[-1] + len(n))
    poff, plist = array("I", [0]), array("I")
    for w in order:
        plist.extend(post[w])
        poff.append(len(plist))
    cell_off, cell_at = array("I", [0]), array("I")
    for it in items:
        cell_at.extend(it.get("cells", ()))
        cell_off.append(len(cell_at))
    sections = [
        ("lat", array("i", [it["lat"] for it in items]).tobytes()),
        ("lon", array("i", [it["lon"] for it in items]).tobytes()),
        ("nameOff", offs.tobytes()),
        ("postOff", poff.tobytes()),
        ("post", plist.tobytes()),
        ("letters", array("I", [letters_of(w) for w in order]).tobytes()),
        ("houseOff", array("I", [it.get("houses", (0, 0))[0] for it in items]).tobytes()),
        ("houseLen", array("I", [it.get("houses", (0, 0))[1] for it in items]).tobytes()),
        ("area", array("H", [area_at[it.get("area", "")] for it in items]).tobytes()),
        *([("cellOff", cell_off.tobytes()), ("cellAt", cell_at.tobytes())] if cell_at else []),
        ("imp", bytes(it["imp"] for it in items)),
        ("kind", bytes(kind_at[it.get("kind", "")] for it in items)),
        ("names", b"".join(names)),
        ("words", "".join(order).encode()),
    ]
    head = json.dumps({"format": 1, "items": len(items), "groups": sorted(groups.items()), "kinds": kinds, "areas": areas,
                       "sections": [[k, len(b)] for k, b in sections]}, ensure_ascii=False).encode()
    head += b" " * (3 - len(head) % 4) + b"\n"  # length a multiple of 4 with the line break
    body = b"".join(b + b"\0" * (-len(b) % 4) for _, b in sections)
    with open(path, "wb") as f:
        f.write(gzip.compress(head + body, 9, mtime=0))
    if quiet:
        return
    print(f"{path}: {len(items)} names, {len(order)} words, {os.path.getsize(path) / 1e6:.2f} MB packed, "
          f"{(len(head) + len(body)) / 1e6:.1f} MB unpacked")


def build_towns(out, places):
    import pyarrow.compute as pc
    import pyarrow.dataset as ds
    import pyarrow.fs as fs
    w, s, e, n = EUROPE
    b = lambda k: pc.field("bbox", k)
    where = (b("xmin") > w) & (b("xmin") < e) & (b("ymin") > s) & (b("ymin") < n) & (pc.field("subtype") == "locality")
    where &= pc.field("class").is_null() | pc.field("class").isin(list(CLASS_IMP))  # no class: a few bigger places, e.g. Meran
    table = ds.dataset(OVERTURE, filesystem=fs.S3FileSystem(anonymous=True, region="us-west-2"), format="parquet").to_table(
        columns=["names", "bbox", "class", "population", "country"], filter=where)
    items = []
    for r in table.to_pylist():
        name = r["names"]["primary"]
        others = {v for k, v in (r["names"]["common"] or []) if k in LANGS and v != name}
        words = words_of(name, *others)
        if not words:
            continue
        full = {normalize(n) for n in (name, *others)}
        pop = r["population"] or 0
        imp = round(10 * math.log10(pop)) if pop > 10 else CLASS_IMP.get(r["class"], 25) - 5
        german = next((v for k, v in (r["names"]["common"] or []) if k == "de"), None)
        shown = f"{german} / {name}" if german and german != name else name
        items.append({"name": shown, "words": words, "imp": min(255, imp), "kind": r["class"] or "town", "area": r["country"] or "", "full": full,
                      "lat": round(r["bbox"]["ymin"] * 1e5), "lon": round(r["bbox"]["xmin"] * 1e5)})
    if places:
        add_places(items, places)
        add_cells(items, os.path.join(out, "extent.tsv"))
    items.sort(key=lambda i: (-i["imp"], i["name"]))
    write_names(os.path.join(out, "towns.bin.gz"), items)


class Near:
    """Places by their names and position."""
    def __init__(self, items):
        self.by = defaultdict(list)
        for it in items:
            self.add(it)

    def add(self, it):
        for n in it["full"]:
            self.by[n].append(it)

    def find(self, names, lat, lon, km):
        best = None
        for n in names:
            for it in self.by.get(n, ()):
                d = math.hypot(it["lat"] - lat, (it["lon"] - lon) * math.cos(math.radians(lat / 1e5))) * 1.113e-3
                if d < km and (not best or d < best[0]):
                    best = d, it
        return best and best[1]


def add_places(items, paths):
    """OpenStreetMap's other names of the towns, and the districts, which Overture's towns leave out."""
    near, new, named = Near(items), 0, 0
    for path in paths:
        for line in open(path, encoding="utf-8"):
            kind, name, others, lat, lon, pop = line.rstrip("\n").split("\t")
            names = [name, *(others.split("|") if others else [])]
            words, full = words_of(*names), {normalize(n) for n in names} - {""}
            if not words or not full:
                continue
            lat, lon, pop = round(float(lat) * 1e5), round(float(lon) * 1e5), int(pop[:8] or 0)
            it = near.find(full, lat, lon, 4 if kind in CLASS_IMP else 2)
            if it:
                named += not words <= it["words"]
                it["words"], it["full"] = it["words"] | words, it["full"] | full
                continue
            it = {"name": name, "words": words, "full": full, "kind": kind, "area": os.path.basename(path)[:2], "lat": lat, "lon": lon,
                  "imp": min(255, round(10 * math.log10(pop))) if pop > 10 else {"city": 45, "town": 35, "village": 20, "borough": 28}.get(kind, 22)}
            items.append(it)
            near.add(it)
            new += 1
    print(f"places of OpenStreetMap: {new} new, {named} with more names")


def add_cells(items, path):
    """The map cells in which a town has streets – a municipality may be far larger than the surroundings of its middle. Names
    that only addresses use ("Viby J", "'s-Gravenhage") become towns of their own."""
    near, first = Near(items), len(items)
    lines = [line.rstrip("\n").split("\t") for line in open(path, encoding="utf-8")]
    for name, cell, n, lat, lon in sorted(lines, key=lambda r: (-int(r[2]), r[0], r[1])):
        n, lat, lon, full = int(n), int(lat), int(lon), {normalize(name)} - {""}
        it = near.find(full, lat, lon, 40)
        if not it:
            words = words_of(name)
            if n < 5 or not words:
                continue
            it = {"name": name, "words": words, "full": full, "kind": "area", "area": "", "lat": lat, "lon": lon, "imp": 18}
            items.append(it)
            near.add(it)
        x, y = map(int, cell.split("-"))
        it.setdefault("cells", [])
        if len(it["cells"]) < 8:
            it["cells"].append(x << 10 | y)
    print(f"{len(items) - first} names only from addresses, {sum(len(i.get('cells', ())) > 1 for i in items)} towns in several cells")


TAIL = re.compile("(.{3,})(hutte|haus|spitze|horn|kogel|kopf)$")


def peak_words(*names):
    """The words of the names, also written together ("olpererhutte") and apart ("olperer", "hutte")."""
    out = words_of(*names)
    for n in names:
        w = [x for x in normalize(n).split() if x.isascii()]
        out |= {a + b for a, b in zip(w, w[1:]) if len(a + b) <= 31}
    for w in list(out):
        if m := TAIL.match(w):
            out |= set(m.groups())
    return out


def build_peaks(out, files):
    items, seen = [], set()
    for path in files:
        for line in open(path, encoding="utf-8"):
            kind, osm, name, others, lat, lon, ele, known = line.rstrip("\n").split("\t")
            words = peak_words(name, *others.split("|"))
            if osm in seen or not words:  # a peak on the border stands in both countries' extracts
                continue
            seen.add(osm)
            imp = ({"hut": 28, "train": 22}[kind] if kind != "peak" else 15 + min(int(ele or 0), 4800) // 250) + 4 * int(known)
            items.append({"name": name, "words": words, "imp": imp, "kind": kind, "area": os.path.basename(path)[:2],
                          "lat": round(float(lat) * 1e5), "lon": round(float(lon) * 1e5)})
    items.sort(key=lambda i: (-i["imp"], i["name"], i["lat"]))
    write_names(os.path.join(out, "peaks.bin.gz"), items)


STREET_TAIL = re.compile("(.{3,})(strasse|gasse|weg|platz|allee|steig|promenade|ring|damm|ufer|stieg|straat|laan|gatan|vagen|veien|vegen|vej|gade|katu|tie)$")


def cell_items(paths):
    """The names of one cell from all countries that share it, and their house numbers as one block."""
    items, houses = [], bytearray()
    for path in paths:
        for line in open(path, encoding="utf-8"):
            kind, name, others, area, imp, lat, lon, numbers = line.rstrip("\n").split("\t")
            words = words_of(name, *others.split("|"))
            if kind == "street":
                for w in list(words):
                    if m := STREET_TAIL.match(w):
                        words |= set(m.groups())
            if not words:
                continue
            block = numbers.replace(":", "\t").replace("|", "\n").encode()
            items.append({"name": name, "words": words, "imp": int(imp), "kind": kind, "area": area, "lat": int(lat), "lon": int(lon),
                          "houses": (len(houses), len(block))})
            houses += block
    return items, houses


def build_one(job):
    out, cell, paths = job
    items, houses = cell_items(paths)
    if not items:
        return 0, 0, 0, []
    path = os.path.join(out, "cells", cell)
    write_names(path + ".bin.gz", items, quiet=True)
    with open(path + ".houses", "wb") as f:
        f.write(houses)
    towns = defaultdict(list)  # the town, and the one of the addresses, but not the nearest place, which comes first
    for it in items:
        if it["kind"] == "street":
            a = it["area"].split(", ")
            for name in a[1:] or a:
                towns[name].append((it["lat"], it["lon"]))
    extent = [(name, cell, len(p), round(sum(a for a, _ in p) / len(p)), round(sum(o for _, o in p) / len(p))) for name, p in towns.items() if name and len(p) > 1]
    return len(items), os.path.getsize(path + ".bin.gz"), len(houses), extent


def build_cells(out, parts):
    from glob import glob
    from multiprocessing import Pool
    os.makedirs(os.path.join(out, "cells"), exist_ok=True)
    cells = defaultdict(list)
    for path in sorted(glob(os.path.join(parts, "??", "*.tsv"))):
        cells[os.path.basename(path)[:-4]].append(path)
    with Pool() as pool:
        done = pool.map(build_one, [(out, c, p) for c, p in sorted(cells.items())], chunksize=20)
    with open(os.path.join(out, "extent.tsv"), "w", encoding="utf-8") as f:
        f.writelines("\t".join(map(str, e)) + "\n" for d in done for e in d[3])
    size = sorted(d[1] for d in done)
    print(f"{len(done)} cells: {sum(d[0] for d in done)} names, {sum(size) / 1e6:.0f} MB packed (median {size[len(size) // 2] / 1e3:.0f} kB, "
          f"9 of 10 under {size[len(size) * 9 // 10] / 1e3:.0f} kB, largest {size[-1] / 1e6:.1f} MB), house numbers {sum(d[2] for d in done) / 1e6:.0f} MB")


def fetch(path):
    req = urllib.request.Request(DATA + path, headers={"User-Agent": "onpath-search-trial"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def build_cell(out, cell):
    z, x, y = cell.split("/")
    base = f"{cell}/{json.loads(fetch(cell + '/current.json'))['version']}/"
    items = []
    for f in json.loads(fetch(base + "pois.geojson"))["features"]:
        p, (lon, lat) = f["properties"], f["geometry"]["coordinates"][:2]
        if p.get("name") and words_of(p["name"]):
            items.append({"name": p["name"], "words": words_of(p["name"], p.get("alt")), "imp": POI_IMP.get(p["kind"], 10),
                          "kind": p["kind"], "lat": round(lat * 1e5), "lon": round(lon * 1e5)})
    houses = bytearray()
    with tempfile.NamedTemporaryFile(suffix=".sqlite") as t:
        t.write(fetch(base + f"addresses/{z}-{x}-{y}.sqlite"))
        t.flush()
        db = sqlite3.connect(t.name)
        town = {i: n for i, n in db.execute("SELECT id, name FROM town")}
        numbers = defaultdict(list)
        for s, num, lat, lon in db.execute("SELECT street, num, lat, lon FROM house"):
            numbers[s].append((num, lat, lon))
        extra = defaultdict(set)  # the word table holds stem and suffix of compound names ("laurin", "strasse")
        for w, s in db.execute("SELECT w, street FROM word"):
            extra[s].add(w)
        for i, name, alt, tn, loc, lat, lon in db.execute("SELECT id, name, alt, town, loc, lat, lon FROM street"):
            words = words_of(name, alt) | {w for w in extra[i] if w.isascii() and len(w) <= 31}
            if not words:
                continue
            line = "\n".join(f"{n}\t{a - lat}\t{o - lon}" for n, a, o in numbers[i]).encode()
            area = ", ".join(dict.fromkeys(v for v in (town.get(loc), town.get(tn)) if v))
            items.append({"name": name, "words": words, "imp": 5, "kind": "street", "area": area, "lat": lat, "lon": lon,
                          "houses": (len(houses), len(line))})
            houses += line
        db.close()
    os.makedirs(os.path.join(out, "cells"), exist_ok=True)
    write_names(os.path.join(out, "cells", f"{x}-{y}.bin.gz"), items)
    with open(os.path.join(out, "cells", f"{x}-{y}.houses"), "wb") as f:
        f.write(houses)


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    os.makedirs(sys.argv[1], exist_ok=True)
    if sys.argv[2] == "towns":
        build_towns(sys.argv[1], sys.argv[3:])
    elif sys.argv[2] == "peaks":
        build_peaks(sys.argv[1], sys.argv[3:])
    elif sys.argv[2] == "cells":
        build_cells(sys.argv[1], sys.argv[3])
    else:
        for c in sys.argv[2:]:
            build_cell(sys.argv[1], c)
