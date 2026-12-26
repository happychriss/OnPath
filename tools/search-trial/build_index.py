#!/usr/bin/env python3
"""Build the search trial's index files (README.md).

  build_index.py OUT_DIR towns [CC.places.tsv …]  # the towns of Europe, from Overture's open divisions (needs pyarrow); with
                                                  # extract_cells.py's places and after "cells": also districts, more names,
                                                  # and the map cells in which a town has streets
  build_index.py OUT_DIR peaks COUNTRY.tsv …      # peaks and huts, from extract_osm.py; stations and well-known sights; after
                                                  # "towns", which say on which side of a border a place lies
  build_index.py OUT_DIR cells PARTS_DIR          # every map cell of Europe, from extract_cells.py's output

  build_index.py OUT_DIR shards                   # after "towns" and "peaks": both lists cut into small pieces by the letters
                                                  # of their words, so that a question reads only the pieces of its own words

Output: towns.bin.gz, peaks.bin.gz, and the names and house numbers of all cells in pack-N.bin, read in ranges (cells.json.gz).

A names file (gzip): one JSON header line padded to 4 bytes, then the sections the header lists, in order. Words are
grouped by length, so the worker compares a query word with every word of a similar length without unpacking anything.
"""
import gzip
import json
import math
import os
import re
import sys
from array import array
from collections import Counter, defaultdict

OVERTURE = "overturemaps-us-west-2/release/2026-12-16.0/theme=divisions/type=division/"
EUROPE = tuple(map(float, os.environ["BOX"].split())) if "BOX" in os.environ else (-25.0, 34.0, 40.0, 71.0)
PACK = 200_000_000  # bytes; wrangler puts at most 300 MB at once
LANGS = ("de", "en", "fr", "it", "es", "nl")
CLASS_IMP = {"city": 50, "town": 40, "village": 25}
NOT_EUROPE = "MA DZ TN LY EG SY LB IL PS JO IQ SA IR EH".split()  # inside the box, but nobody's names or streets are in the index


def normalize(s):
    """As tokens() in src/names.js."""
    import unicodedata
    s = (s or "").lower().replace("ß", "ss").replace("æ", "ae").replace("ø", "o").replace("ł", "l")
    s = s.replace("ð", "d").replace("đ", "d").replace("þ", "th").replace("œ", "oe").replace("ı", "i")
    s = "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.category(c).startswith("M"))
    s = re.sub("['’`´]", "", s)
    s = "".join(LATIN.get(c, c) for c in s.replace("ου", "ou"))
    return " ".join(pairs("".join(c if c.isalnum() else " " for c in s)).split())


HAN = re.compile("[\u3005-\u3007\u3040-\u30ff\u3400-\u9fff\uac00-\ud7af\u1100-\u11ff]+")


def pairs(s):
    """Chinese, Japanese and Korean have no spaces: every two neighbouring letters are a word ("0z" and their numbers), as in src/names.js."""
    def one(m):
        r = [f"{ord(c):04x}" for c in m[0]]
        return " " + " ".join("0z" + a + b for a, b in zip(r, r[1:])) + " " if len(r) > 1 else f" 0z{r[0]} "
    return HAN.sub(one, s)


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
        *([("id", array("I", [it["id"] for it in items]).tobytes())] if items and "id" in items[0] else []),
        ("lat", array("i", [it["lat"] for it in items]).tobytes()),
        ("lon", array("i", [it["lon"] for it in items]).tobytes()),
        ("nameOff", offs.tobytes()),
        ("postOff", poff.tobytes()),
        ("post", plist.tobytes()),
        ("letters", array("I", [letters_of(w) for w in order]).tobytes()),
        *((k, array("I", [it.get("houses", (0, 0))[n] for it in items]).tobytes()) for n, k in enumerate(("houseOff", "houseLen")) if any("houses" in it for it in items)),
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
        if r["country"] in NOT_EUROPE:
            continue
        name = r["names"]["primary"]
        others = {v for k, v in (r["names"]["common"] or []) if k in LANGS and v != name}
        words = words_of(name, *others)
        if not words:
            continue
        full = {normalize(n) for n in (name, *others)}
        pop = r["population"] or 0
        imp = round(10 * math.log10(pop)) if pop > 10 else CLASS_IMP.get(r["class"], 25) - 5
        german = next((v for k, v in (r["names"]["common"] or []) if k == "de"), None)
        own = " - ".join(n for n in name.split(" - ") if n != german)  # "Bolzano - Bozen"
        shown = f"{german} / {own}" if german and own and german != name else name
        items.append({"name": shown, "words": words, "imp": min(255, imp), "kind": r["class"] or "town", "area": r["country"] or "", "full": full,
                      "lat": round(r["bbox"]["ymin"] * 1e5), "lon": round(r["bbox"]["xmin"] * 1e5)})
    with open(os.path.join(out, "countries.tsv"), "w", encoding="utf-8") as f:
        f.writelines(f"{i['area']}\t{i['lat']}\t{i['lon']}\n" for i in items)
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


SIGHTS = ("castle", "museum", "attraction", "church", "hotel")
AIRPORT = set("flughafen airport aeroport aeroporto aeropuerto lufthavn flygplats lotnisko letiste letisko aerodrom".split())


def worth(kind, ele, known):
    """How important a peak, hut, station or sight is; None: a sight too little known to be found from far away."""
    if kind not in SIGHTS:
        return ({"hut": 28, "train": 22}[kind] if kind != "peak" else 15 + min(int(ele or 0), 4800) // 250) + 4 * int(known)
    languages = int(ele)
    if languages + (known == "2") < {"church": 3, "hotel": 0}.get(kind, 1):
        return None
    return 14 + min(32, round(5 * math.log2(1 + languages))) + 2 * int(known)


class Countries:
    """The country of the nearest town: an extract reaches a little beyond its border."""
    def __init__(self, path):
        self.at = defaultdict(list)
        for line in open(path, encoding="utf-8") if os.path.exists(path) else ():
            c, lat, lon = line.split("\t")
            self.at[int(lat) // 20000, int(lon) // 20000].append((int(lat), int(lon), c))

    def of(self, lat, lon, among):
        y, x, wide = lat // 20000, lon // 20000, math.cos(math.radians(lat / 1e5))
        near = [(math.hypot(a - lat, (o - lon) * wide), c) for i in (-1, 0, 1) for k in (-1, 0, 1) for a, o, c in self.at.get((y + i, x + k), ()) if c in among]
        return min(near)[1] if near else among[0]


def build_peaks(out, files):
    items, seen, count, countries = [], {}, defaultdict(int), Countries(os.path.join(out, "countries.tsv"))
    for path in files:
        for line in open(path, encoding="utf-8"):
            kind, osm, name, others, lat, lon, ele, known = line.rstrip("\n").split("\t")
            words, cc = peak_words(name, *others.split("|")), os.path.basename(path)[:2]
            if kind != "train" and osm in seen:  # near a border it stands in both countries' extracts
                seen[osm].append(cc)
                continue
            if not words:
                continue
            seen[osm] = [cc]
            imp = worth(kind, ele, known)
            count[kind, imp is not None] += 1
            if imp is None:
                continue
            if kind == "attraction" and words & AIRPORT:
                kind = "airport"
            items.append({"name": name, "words": words, "imp": imp, "kind": kind, "area": cc, "osm": osm,
                          "lat": round(float(lat) * 1e5), "lon": round(float(lon) * 1e5)})
    for it in items:
        if len(seen[it["osm"]]) > 1:
            it["area"] = countries.of(it["lat"], it["lon"], seen[it["osm"]])
    items.sort(key=lambda i: (-i["imp"], i["name"], i["lat"]))
    print("peaks file: " + ", ".join(f"{n} {k}{'' if kept else ' left out'}" for (k, kept), n in sorted(count.items())))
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
    pack(out)


def pack(out):
    """All cells in a few big files, read in ranges: 25,000 small files would take hours to put online. cells.json.gz says
    where each cell is: its pack, offset and length, then the pack and offset of its house numbers."""
    folder, where, packs = os.path.join(out, "cells"), {}, 0
    names = sorted(f[:-7] for f in os.listdir(folder) if f.endswith(".bin.gz"))
    for ending in (".bin.gz", ".houses"):
        f, size = None, 0
        for name in names:
            with open(os.path.join(folder, name + ending), "rb") as c:
                data = c.read()
            os.remove(os.path.join(folder, name + ending))
            if not f or size + len(data) > PACK:
                if f:
                    f.close()
                f, size, packs = open(os.path.join(out, f"pack-{packs}.bin"), "wb"), 0, packs + 1
            where.setdefault(name, []).extend([packs - 1, size, len(data)] if ending == ".bin.gz" else [packs - 1, size])
            f.write(data)
            size += len(data)
        if f:
            f.close()
    os.rmdir(folder)
    with open(os.path.join(out, "cells.json.gz"), "wb") as f:
        f.write(gzip.compress(json.dumps(where, separators=(",", ":")).encode(), 9, mtime=0))
    print(f"{len(where)} cells in {packs} packs")


def read_names(path):
    """The items of a names file, as write_names got them."""
    with gzip.open(path) as f:
        b = f.read()
    end = b.index(b"\n") + 1
    head, at, s = json.loads(b[:end]), end, {}
    for k, n in head["sections"]:
        s[k] = b[at:at + n]
        at += n + (-n % 4)
    ints = {k: array("i" if k in ("lat", "lon") else "H" if k == "area" else "I", s[k]) for k in ("lat", "lon", "nameOff", "postOff", "post", "area", "cellOff", "cellAt") if k in s}
    items, w, at = [], 0, 0
    for i in range(head["items"]):
        it = {"name": s["names"][ints["nameOff"][i]:ints["nameOff"][i + 1]].decode(), "words": [], "lat": ints["lat"][i], "lon": ints["lon"][i],
              "imp": s["imp"][i], "kind": head["kinds"][s["kind"][i]], "area": head["areas"][ints["area"][i]]}
        if "cellOff" in ints and ints["cellOff"][i] < ints["cellOff"][i + 1]:
            it["cells"] = ints["cellAt"][ints["cellOff"][i]:ints["cellOff"][i + 1]]
        items.append(it)
    for length, count in head["groups"]:
        for _ in range(count):
            word = s["words"][at:at + length].decode()
            at += length
            for i in ints["post"][ints["postOff"][w]:ints["postOff"][w + 1]]:
                items[i]["words"].append(word)
            w += 1
    return items


def shard_keys(word):
    """The pieces in which a word stands – the same letters as piecesOf in src/names.js looks up. a: how it begins; b and c: without
    its second and its first letter, for a mistake there. A pair of Chinese or Japanese letters: the first one, in 256 heaps."""
    if word.startswith("0z"):
        return ["a0z" + word[3:5]]
    if len(word) < 4 or not word.isalpha():
        return ["a" + word[:2]]
    return ["a" + word[:2], "b" + word[0] + word[2], "c" + word[1:3]]


def write_shard(job):
    path, items = job
    write_names(path, items, quiet=True)
    with open(path, "rb") as f:
        data = f.read()
    os.remove(path)
    return data


# words that only join others, as in src/search.js: a question never looks for them, unless a name begins with them ("Las Palmas")
JOIN = set("in im am an der die das den von vom bei zu zum zur le la les de du des et il lo di del della al the of at da do dos das el los las".split())


COMMON = 300  # so many names have a common word


def build_shards(out):
    from multiprocessing import Pool
    items = read_names(os.path.join(out, "towns.bin.gz")) + read_names(os.path.join(out, "peaks.bin.gz"))
    shards, count = defaultdict(list), Counter(w for it in items for w in it["words"])
    for n, it in enumerate(items):
        by, begins = defaultdict(list), {n.split()[0] for n in map(normalize, it["name"].split(" / ")) if n.split()}
        for w in it["words"]:
            if w in JOIN and w not in begins:
                continue
            for k in shard_keys(w):
                by[k].append(w)
        # a common word that only another of its names says ("Hotel"): in all its pieces, for the search does not load that word's own
        alias = {w for w in it["words"] if count[w] > COMMON and w not in JOIN} - words_of(it["name"])
        for k, words in by.items():
            words = {*words, *alias}
            shards[k].append({**it, "words": words, "id": n})
    keys, where, sizes, at = sorted(shards), {}, [], 0
    with open(os.path.join(out, "shards.bin"), "wb") as f, Pool() as pool:
        for k, data in zip(keys, pool.imap(write_shard, ((os.path.join(out, k + ".tmp"), shards[k]) for k in keys), chunksize=8)):
            where[k] = [at, len(data)]
            f.write(data)
            at += len(data)
            sizes.append(len(data))
    with open(os.path.join(out, "shards.json.gz"), "wb") as f:
        f.write(gzip.compress(json.dumps(where, separators=(",", ":")).encode(), 9, mtime=0))
    sizes.sort()
    print(f"{len(items)} names in {len(keys)} pieces, {at / 1e6:.0f} MB, median {sizes[len(sizes) // 2] / 1e3:.0f} kB, largest {sizes[-1] / 1e6:.2f} MB")


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    os.makedirs(sys.argv[1], exist_ok=True)
    if sys.argv[2] == "towns":
        build_towns(sys.argv[1], sys.argv[3:])
    elif sys.argv[2] == "peaks":
        build_peaks(sys.argv[1], sys.argv[3:])
    elif sys.argv[2] == "shards":
        build_shards(sys.argv[1])
    elif sys.argv[2] == "cells":
        build_cells(sys.argv[1], sys.argv[3])
    else:
        sys.exit(__doc__)
