#!/usr/bin/env python3
"""Build the search trial's index files (README.md).

  build_index.py OUT_DIR towns [CC.places.tsv …]  # the towns of the world, from Overture's open divisions (needs pyarrow); with
                                                  # extract_cells.py's places and after "cells": also districts, more names,
                                                  # and the map cells in which a town has streets
  build_index.py OUT_DIR peaks COUNTRY.tsv …      # peaks and huts, from extract_osm.py; stations and well-known sights; after
                                                  # "towns", which say on which side of a border a place lies
  build_index.py OUT_DIR cells PARTS_DIR [COUNTRY.tsv …]  # every map cell, from extract_cells.py's output; and by itself what only
                                                  # "the next one" is asked for: goals without a name, and the huts of extract_osm.py

  build_index.py OUT_DIR shards                   # after "towns" and "peaks": both lists cut into small pieces by the letters
                                                  # of their words, so that a question reads only the pieces of its own words
The country's code is how the name of an extract's file begins; "HT_DO.…" holds two countries, "US-west.…" a part of one.

Output: towns.bin.gz, peaks.bin.gz (only for "shards" and ask_questions.mjs), and what goes online: the names and house numbers of all cells
in cells-N.bin and the pieces in pieces-N.bin, read in ranges, and where each of them is: cells.dir.gz and pieces.dir.gz.

A names file (gzip): one JSON header line padded to 4 bytes, then the sections the header lists, in order. Words are
grouped by length, so the worker compares a query word with every word of a similar length without unpacking anything.
"""
import gzip
import json
import math
import os
import re
import sys
import unicodedata
from array import array
from collections import Counter, defaultdict

from extract_osm import is_hut

OVERTURE = "overturemaps-us-west-2/release/2026-12-16.0/theme=divisions/type=division/"
PACK = 200_000_000  # bytes; wrangler puts at most 300 MB at once
JOBS = int(os.environ.get("JOBS", 0)) or None  # processes side by side; every one needs memory of its own
LANGS = ("de", "en", "fr", "it", "es", "nl")
CLASS_IMP = {"city": 50, "town": 40, "village": 25}
# countries where a town with a German name shows that first ("Bozen / Bolzano"); elsewhere the local name stands first ("京都市 / Kyoto")
GERMAN_FIRST = set("AD AL AT AX BA BE BG BY CH CY CZ DE DK EE ES FI FO FR GB GG GI GR HR HU IE IM IS IT JE LI LT LU LV MC MD ME MK MT NL NO PL PT RO RS SE SI SK SM UA VA XK".split())


def letters():
    """The table of src/letters.js."""
    text = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "src", "letters.js"), encoding="utf-8").read()
    rows = json.loads(text[text.index("{"):text.rindex("}") + 1])
    return {chr(int(k, 16) + i): "" if v == "-" else v for k, line in rows.items() for i, v in enumerate(line.split(" ")) if v != "_"}


OTHER, OTHER_SCRIPT = letters(), re.compile("[\u0530-\u139f\u1780-\u17ff\u2d30-\u2d7f]")
FRONT = "ال บ้าน อำเภอ จังหวัด ตำบล เขต แขวง เทศบาล เมือง ບ້ານ ເມືອງ ແຂວງ ភូមិ ស្រុក ខេត្ត ក្រុង ឃុំ".split()
PLAIN = {0xff01 + i: 0x21 + i for i in range(94)} | {z + i: 48 + i for i in range(10) for z in (
    0x660, 0x6f0, 0x966, 0x9e6, 0xa66, 0xae6, 0xb66, 0xbe6, 0xc66, 0xce6, 0xd66, 0xe50, 0xed0, 0xf20, 0x1040, 0x17e0)}
LONGEST = 31


def others_of(s):
    """Arabic, Thai … in Latin letters: others() in src/names.js."""
    if not OTHER_SCRIPT.search(s):
        return s
    out, run = [], ""
    for c in s + "\n":
        if c in OTHER or run and unicodedata.category(c).startswith("M"):
            run += c
            continue
        if run:
            while front := next((f for f in FRONT if run.startswith(f) and len(run) > len(f) + 2), ""):
                run = run[len(front):]
            word = "".join(OTHER.get(x, "") for x in run)
            out.append(f" 0y{word} " if word else "")
            run = ""
        out.append(c)
    return "".join(out)


def normalize(s):
    """As tokens() in src/names.js."""
    s = (s or "").translate(PLAIN).lower().replace("ß", "ss").replace("æ", "ae").replace("ø", "o").replace("ł", "l")
    s = s.replace("ð", "d").replace("đ", "d").replace("þ", "th").replace("œ", "oe").replace("ı", "i")
    s = "".join(c for c in others_of(unicodedata.normalize("NFD", s)) if not unicodedata.category(c).startswith("M"))
    s = re.sub("['’`´ʻʼʿʾ]", "", s)
    s = "".join(LATIN.get(c, c) for c in s.replace("ου", "ou"))
    return " ".join(w[:LONGEST] for w in pairs("".join(c if c.isalnum() else " " for c in s)).split())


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
LATIN |= dict(zip("әғқңөұүһҳҷҙҫҡ", "a g k n o u u h h j z s k".split()))
LATIN |= dict(zip("əɛɔɓɗƙŋħŧ", "e e o b d k n h t".split()))  # Azerbaijan, West Africa, Malta
LATIN["ь"] = ""


def words_of(*names):
    """The words of the names, all in ASCII (other scripts in Latin letters)."""
    out = set()
    for n in names:
        for w in normalize(n).split():
            if w.isascii():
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


def is_latin(s):
    return not re.search("[^\\W\\d_a-zA-Z\u00c0-\u024f\u1e00-\u1eff]", s)


def beside(name, others):
    """A name in another script with one that everyone can read: "京都市 / Kyoto"."""
    return name if is_latin(name) else next((f"{name} / {o}" for o in others if o and is_latin(o)), name)


def codes_of(path):
    """The countries of an extract, from the name of its file."""
    return re.split("[-.]", os.path.basename(path))[0].split("_")


def build_towns(out, places):
    import pyarrow.compute as pc
    import pyarrow.dataset as ds
    import pyarrow.fs as fs
    where = pc.field("subtype") == "locality"
    where &= pc.field("class").is_null() | pc.field("class").isin(list(CLASS_IMP))  # no class: a few bigger places, e.g. Meran
    rows = ds.dataset(OVERTURE, filesystem=fs.S3FileSystem(anonymous=True, region="us-west-2"), format="parquet").to_batches(
        columns=["names", "bbox", "class", "population", "country"], filter=where)
    items = []
    for r in (r for batch in rows for r in batch.to_pylist()):
        name = r["names"]["primary"]
        others = {v for k, v in (r["names"]["common"] or []) if k in LANGS and v != name}
        words = words_of(name, *others)
        if not words:
            continue
        full = {normalize(n) for n in (name, *others)}
        pop = r["population"] or 0
        imp = round(10 * math.log10(pop)) if pop > 10 else CLASS_IMP.get(r["class"], 25) - 5
        by = dict(r["names"]["common"] or [])
        if r["country"] in GERMAN_FIRST:
            german = by.get("de")
            own = " - ".join(n for n in name.split(" - ") if n != german)  # "Bolzano - Bozen"
            shown = f"{german} / {own}" if german and own and german != name else name
        else:
            shown = beside(name, [by[k] for k in ("de", "en", "fr") if k in by])
        items.append({"name": shown, "words": words, "imp": min(255, imp), "kind": r["class"] or "town", "area": r["country"] or "", "full": full,
                      "lat": round(r["bbox"]["ymin"] * 1e5), "lon": round(r["bbox"]["xmin"] * 1e5)})
    with open(os.path.join(out, "countries.tsv"), "w", encoding="utf-8") as f:
        f.writelines(f"{i['area']}\t{i['lat']}\t{i['lon']}\n" for i in items)
    if places:
        add_places(items, places, Countries(os.path.join(out, "countries.tsv")))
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


def add_places(items, paths, countries):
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
            codes = codes_of(path)
            it = {"name": name if codes[0] in GERMAN_FIRST else beside(name, names[1:]), "words": words, "full": full, "kind": kind,
                  "area": codes[0] if len(codes) == 1 else countries.of(lat, lon, codes), "lat": lat, "lon": lon,
                  "imp": min(255, round(10 * math.log10(pop))) if pop > 10 else {"city": 45, "town": 35, "village": 20, "borough": 28}.get(kind, 22)}
            items.append(it)
            near.add(it)
            new += 1
    added = len(items)
    for path in paths:
        path = path.replace(".places.tsv", ".districts.tsv")
        for line in open(path, encoding="utf-8") if os.path.exists(path) else ():
            name, others, lat, lon, cells = line.rstrip("\n").split("\t")
            names = [name, *(others.split("|") if others else [])]
            words, full, lat, lon = words_of(*names), {normalize(n) for n in names} - {""}, round(float(lat) * 1e5), round(float(lon) * 1e5)
            if not words or near.find(full, lat, lon, 15):
                continue
            codes = codes_of(path)
            it = {"name": beside(name, names[1:]), "words": words, "full": full, "kind": "area", "area": codes[0] if len(codes) == 1 else countries.of(lat, lon, codes),
                  "lat": lat, "lon": lon, "imp": 18, "cells": [int(x) << 10 | int(y) for x, y in (c.split("-") for c in cells.split())]}
            items.append(it)
            near.add(it)
    print(f"places of OpenStreetMap: {new} new, {named} with more names, {len(items) - added} districts")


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
        if len(it["cells"]) < 8 and (x << 10 | y) not in it["cells"]:
            it["cells"].append(x << 10 | y)
    print(f"{len(items) - first} names only from addresses, {sum(len(i.get('cells', ())) > 1 for i in items)} towns in several cells")


TAIL = re.compile("(.{3,}?)(hutte|haus|spitze|horn|kogel|kopf|biwak|quelle|hohle|wasserfall|(?:seil|sessel|gondel|berg)?bahn|(?:sessel|korb|ski|schlepp)?lift)$")


ALP = re.compile("(.{3,})(alm|alpe|alp)$")


def alp_words(words):
    """"Kohleralpe" is on the map as "Kohleralm", "Stiegel Alpe" as "Stiegel-Alm": one word in Bavaria, Tyrol and Vorarlberg."""
    out = set(words)
    for w in words:
        if m := ALP.match(w):
            out |= {m[1], *(m[1] + end for end in ("alm", "alpe"))}
    if out & {"alm", "alpe"} or any(ALP.match(w) for w in words):
        out |= {"alm", "alpe"}
    return out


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


# small places and heights: many, so without the pieces for a mistake in the first letters (RARELY)
SMALL = {"saddle": 13, "valley": 13, "glacier": 13, "hill": 13, "ridge": 12, "hamlet": 12, "neighbourhood": 10, "isolated_dwelling": 6, "farm": 6, "locality": 5}
# goals of a walk, known far away by the languages of their names
GOALS = {"lift": 18, "ferry": 14, "waterfall": 13, "park": 13, "viewpoint": 11, "cave": 11, "ruins": 11, "spring": 8, "shelter": 8}


STOP = 4
ALPS = ("hut", "bivouac", "isolated_dwelling", "farm", "locality", "hamlet")


def worth(kind, ele, known):
    """How important a peak, hut, station or sight is; None: a sight too little known to be found from far away."""
    if kind in SMALL:
        return SMALL[kind] + 4 * int(known)
    if kind in GOALS:
        return GOALS[kind] + min(26, round(5 * math.log2(1 + int(ele)))) + 2 * int(known)
    if kind == "county":
        return 7 + min(20, round(4 * math.log2(1 + int(ele))))
    if kind in ("region", "country"):  # behind the city of that name: Luxembourg, Salzburg
        return 9 + min(28, round(5 * math.log2(1 + int(ele)))) + 3 * int(known)
    if kind in ("island", "lake"):  # by the languages of their names
        return 9 + min(32, round(5 * math.log2(1 + int(ele)))) + 3 * int(known)
    if kind not in SIGHTS:
        return ({"hut": 28, "bivouac": 28, "train": 22}[kind] if kind != "peak" else 15 + min(int(ele or 0), 4800) // 250) + 4 * int(known)
    languages = int(ele)
    if languages + (known == "2") < {"church": 3, "hotel": 0}.get(kind, 1):
        return None
    return 14 + min(32, round(5 * math.log2(1 + languages))) + 2 * int(known)


def spoken():
    """The names people also use for a country, from src/lands.js. Not Great Britain's: England, Scotland and Wales are goals of their own."""
    text = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "src", "lands.js"), encoding="utf-8").read()
    rows = re.findall(r'([A-Z]{2}): "([^"]*)"', text[text.index("const ALSO"):text.index("};")])
    return [names.split(", ") for code, names in rows if code != "GB"]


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


class Towns:
    """The towns of one extract, for the counties and provinces: most are called like their town, and then the town is meant."""
    def __init__(self, path):
        self.at = defaultdict(list)
        path = re.sub(r"(\.regions)?\.tsv$", ".places.tsv", path)
        for line in open(path, encoding="utf-8") if os.path.exists(path) else ():
            kind, name, others, lat, lon, _ = line.rstrip("\n").split("\t")
            if kind in ("city", "town"):
                for words in {normalize(n) for n in (name, *others.split("|"))} - {""}:
                    self.at[words.split()[0]].append((words.split(), float(lat), float(lon)))

    def own_names(self, names, lat, lon):
        """The names that say no town within about 100 km: "Osttirol" of "Bezirk Lienz", none of "Provincia di Siena"."""
        def says(name):
            w = normalize(name).split()
            return any(w[i:i + len(t)] == t for i in range(len(w)) for t, a, o in self.at.get(w[i], ()) if abs(a - lat) < 1 and abs(o - lon) < 1.5)
        return [n for n in names if len(n) > 3 and not says(n)]


def few(words):
    """In little memory: ten million names have to fit into a machine of 16 GB."""
    return tuple(map(sys.intern, words))


def build_peaks(out, files):
    items, seen, alps, count, countries = [], {}, set(), defaultdict(int), Countries(os.path.join(out, "countries.tsv"))
    lands, regions = spoken(), []
    more = set()  # a summit or hut that is a viewpoint as well is the summit or the hut
    for path in files:
        if not re.search(r"\.(sights|stations)\.tsv$", path):
            more.update(l.split("\t", 2)[1] for l in open(path, encoding="utf-8") if l.startswith(("peak\t", "saddle\t", "hut\t", "bivouac\t")))
    for path in files:
        towns = None
        for line in open(path, encoding="utf-8"):
            kind, osm, name, others, lat, lon, ele, known = line.rstrip("\n").split("\t")
            if kind in ("viewpoint", "shelter") and osm in more:
                continue
            if kind == "county":
                towns = towns or Towns(path)
                own = towns.own_names([name, *others.split("|")], float(lat), float(lon))
                if not own:
                    count[kind, False] += 1
                    continue
                name, others = own[0], "|".join(own[1:])
            if kind in ("region", "county"):
                name = name.replace(" - ", " / ")  # two languages, each is what it is called: "Alto Adige / Südtirol"
            if kind == "country":
                says = {normalize(n) for n in (name, *others.split("|"))}
                others = "|".join([others, *(n for names in lands if says & set(map(normalize, names)) for n in names)])
            words, codes = peak_words(name, *others.split("|")), codes_of(path)
            if kind != "train" and osm in seen:  # near a border it stands in both countries' extracts
                seen[osm] += [c for c in codes if c not in seen[osm]]
                continue
            if not words:
                continue
            if kind in ALPS:
                words = alp_words(words)
                here = normalize(name), round(float(lat) * 50), round(float(lon) * 50)
                if here in alps and kind in ("isolated_dwelling", "locality"):  # the building, the meadow and the place of one alp, about 2 km
                    continue
                alps.add(here)
            seen[osm] = codes
            imp = worth(kind, ele, known)
            if kind == "peak":  # a peak with names in many languages is known far away
                imp += 2 * min(5, len(set(filter(None, others.split("|")))))
            count[kind, imp is not None] += 1
            if imp is None:
                continue
            if kind == "attraction" and words & AIRPORT:
                kind = "airport"
            if kind in ("region", "county", "country"):  # its point and its outline, written in two ways: "Friuli Venezia Giulia", "Friuli-Venezia Giulia"
                kind = "region" if kind == "county" else kind
                called, y, x = {normalize(n) for n in name.split(" / ")}, float(lat), float(lon)
                if any(kind == k and called & c and abs(a - y) < 1 and abs(o - x) < 1.5 for k, c, a, o in regions):
                    continue
                regions.append((kind, called, y, x))
            items.append({"name": name if codes[0] in GERMAN_FIRST else beside(name, others.split("|")), "words": few(words), "imp": imp, "kind": kind, "area": codes[0], "osm": osm,
                          "lat": round(float(lat) * 1e5), "lon": round(float(lon) * 1e5)})
    where = lambda name, lat, lon, stop: hash((normalize(name), lat // 1000, lon // 1000, stop))  # both sides of the road, about 1 km
    stops = os.path.join(out, "stops.tsv")
    once = {where(it["name"], it["lat"], it["lon"], False) for it in items if it["kind"] not in SMALL and it["kind"] not in ("peak", "train", "lake", "island", "region", "country")}
    for line in open(stops, encoding="utf-8") if os.path.exists(stops) else ():
        kind, name, words, codes, lat, lon = line.rstrip("\n").split("\t")
        stop = kind in ("bus", "tram")
        here = where(name, int(lat), int(lon), stop)
        if here in once:
            continue
        once.add(here)
        codes, osm = codes.split("_"), f"stop{len(once)}" if "_" in codes else ""
        if osm:
            seen[osm] = codes
        count[kind, True] += 1
        items.append({"name": name, "words": few(words.split() if stop else {*words.split(), *peak_words(name)}), "imp": STOP if stop else 8 if kind == "attraction" else 14, "kind": kind, "area": codes[0], "osm": osm, "lat": int(lat), "lon": int(lon)})
    if os.path.exists(stops):
        os.remove(stops)
    seen = {osm: codes for osm, codes in seen.items() if len(codes) > 1}
    for it in items:
        if len(seen.get(it["osm"], ())) > 1:
            it["area"] = countries.of(it["lat"], it["lon"], seen[it["osm"]])
    items.sort(key=lambda i: (-i["imp"], i["name"], i["lat"]))
    print("peaks file: " + ", ".join(f"{n} {k}{'' if kept else ' left out'}" for (k, kept), n in sorted(count.items())))
    write_names(os.path.join(out, "peaks.bin.gz"), items)


STREET_TAIL = re.compile("(.{3,})(strasse|gasse|weg|platz|allee|steig|promenade|ring|damm|ufer|stieg|straat|laan|gatan|vagen|veien|vegen|vej|gade|katu|tie)$")


def cell_items(paths):
    """The names of one cell from all countries that share it, and what has none there, and the house numbers as one block."""
    items, nameless, houses = [], [], bytearray()
    for path in paths:
        codes = codes_of(os.path.dirname(path))
        german_first = codes[0] in GERMAN_FIRST
        for line in open(path, encoding="utf-8"):
            kind, name, others, area, imp, lat, lon, numbers = line.rstrip("\n").split("\t")
            words = words_of(name, *others.split("|"))
            if not name:
                nameless.append({"name": "", "words": (), "imp": int(imp), "kind": kind, "area": area, "lat": int(lat), "lon": int(lon)})
            if kind == "street":
                for w in list(words):
                    if m := STREET_TAIL.match(w):
                        words |= set(m.groups())
            if not words:
                continue
            block = numbers.replace(":", "\t").replace("|", "\n").encode()
            items.append({"name": name if german_first else beside(name, others.split("|")), "words": words, "imp": int(imp), "kind": kind, "area": area, "lat": int(lat), "lon": int(lon),
                          "houses": (len(houses), len(block)), "codes": "_".join(codes)})
            houses += block
    return items, nameless, houses


def build_one(job):
    out, cell, paths, huts = job
    items, nameless, houses = cell_items(paths)
    path = os.path.join(out, "cells", cell)
    if nameless or huts:
        write_names(path + "+.bin.gz", nameless + huts, quiet=True)
        open(path + "+.houses", "wb").close()
    if not items:
        return 0, 0, 0, [], []
    write_names(path + ".bin.gz", items, quiet=True)
    with open(path + ".houses", "wb") as f:
        f.write(houses)
    # a stop is found from far away as well, unless it only has the name of its street: every town has a "Goethestraße"
    streets, stops = {normalize(it["name"]) for it in items if it["kind"] == "street"}, []
    for it in items:
        # so is a hut that is an inn or a hotel on the map ("Turnerova chata"), and a sight that few know
        far = it["kind"] in ("bus", "tram", "attraction") or it["kind"] in ("restaurant", "cafe", "bar", "hotel", "guest_house", "hostel") and is_hut(it["name"])
        if far and normalize(it["name"]) not in streets:
            stops.append((it["kind"], it["name"], " ".join(sorted(it["words"])), it["codes"], it["lat"], it["lon"]))
    towns = defaultdict(list)  # the town, and the one of the addresses, but not the nearest place, which comes first
    for it in items:
        if it["kind"] == "street":
            a = it["area"].split(", ")
            for name in a[1:] or a:
                towns[name].append((it["lat"], it["lon"]))
    extent = [(name, cell, len(p), round(sum(a for a, _ in p) / len(p)), round(sum(o for _, o in p) / len(p))) for name, p in towns.items() if name and len(p) > 1]
    return len(items), os.path.getsize(path + ".bin.gz"), len(houses), extent, stops


def cell_of(lat, lon):
    """The z10 map cell, as in extract_cells.py."""
    return f"{int((lon + 180) / 360 * 1024)}-{int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * 1024)}"


def build_cells(out, parts, files):
    from glob import glob
    from multiprocessing import Pool
    os.makedirs(os.path.join(out, "cells"), exist_ok=True)
    cells = defaultdict(list)
    for path in sorted(glob(os.path.join(parts, "*", "*.tsv"))):
        cells[os.path.basename(path)[:-4]].append(path)
    huts, seen = defaultdict(list), set()
    for path in files:
        for line in open(path, encoding="utf-8"):
            kind, osm, name, _, lat, lon, _, _ = line.rstrip("\n").split("\t")
            if kind in ("hut", "bivouac") and osm not in seen:
                seen.add(osm)
                huts[cell_of(float(lat), float(lon))].append({"name": name, "words": (), "imp": 28, "kind": kind, "area": codes_of(path)[0], "lat": round(float(lat) * 1e5), "lon": round(float(lon) * 1e5)})
    with Pool(JOBS) as pool:
        done = pool.map(build_one, [(out, c, cells.get(c, []), huts.get(c, [])) for c in sorted({*cells, *huts})], chunksize=20)
    with open(os.path.join(out, "extent.tsv"), "w", encoding="utf-8") as f:
        f.writelines("\t".join(map(str, e)) + "\n" for d in done for e in d[3])
    with open(os.path.join(out, "stops.tsv"), "w", encoding="utf-8") as f:  # for build_peaks
        f.writelines("\t".join(map(str, s)) + "\n" for d in done for s in d[4])
    size = sorted(d[1] for d in done)
    print(f"{len(done)} cells: {sum(d[0] for d in done)} names, {sum(size) / 1e6:.0f} MB packed (median {size[len(size) // 2] / 1e3:.0f} kB, "
          f"9 of 10 under {size[len(size) * 9 // 10] / 1e3:.0f} kB, largest {size[-1] / 1e6:.1f} MB), house numbers {sum(d[2] for d in done) / 1e6:.0f} MB")
    pack(out)


class Packs:
    """Many small files in a few big ones, read in ranges: 100,000 files would take hours to put online. A file is known by its place in
    all packs together, counted in steps of 4 bytes, so that 32 bits are enough."""
    def __init__(self, out, name):
        self.path, self.at, self.starts, self.f = os.path.join(out, name), 0, [], None

    def add(self, data):
        if not self.f or self.at - self.starts[-1] + len(data) > PACK:
            self.close()
            self.f = open(f"{self.path}-{len(self.starts)}.bin", "wb")
            self.starts.append(self.at)
        place, data = self.at, data + b"\0" * (-len(data) % 4)
        self.f.write(data)
        self.at += len(data)
        return place // 4

    def close(self):
        if self.f:
            self.f.close()


def write_list(path, packs, sections, **more):
    """Where the files of the packs are (Where in src/names.js): a names file's header line, and its sections."""
    packs.close()
    head = json.dumps({"starts": packs.starts, "sections": [[k, len(b)] for k, b in sections], **more}, separators=(",", ":")).encode()
    head += b" " * (3 - len(head) % 4) + b"\n"
    with open(path, "wb") as f:
        f.write(gzip.compress(head + b"".join(b + b"\0" * (-len(b) % 4) for _, b in sections), 9, mtime=0))


def pack(out):
    """The names of all cells, then their house numbers."""
    folder, packs = os.path.join(out, "cells"), Packs(out, "cells")
    number = lambda name: (lambda x, y: x << 10 | y)(*map(int, name.rstrip("+").split("-"))) | name.endswith("+") << 20
    names = sorted((f[:-7] for f in os.listdir(folder) if f.endswith(".bin.gz")), key=number)
    place, length = {}, array("I")
    for ending in (".bin.gz", ".houses"):
        place[ending] = array("I")
        for name in names:
            path = os.path.join(folder, name + ending)
            with open(path, "rb") as c:
                data = c.read()
            os.remove(path)
            place[ending].append(packs.add(data))
            if ending == ".bin.gz":
                length.append(len(data))
    os.rmdir(folder)
    write_list(os.path.join(out, "cells.dir.gz"), packs, [("cells", array("I", map(number, names)).tobytes()), ("place", place[".bin.gz"].tobytes()),
                                                          ("length", length.tobytes()), ("houses", place[".houses"].tobytes())])
    print(f"{len(names)} cells in {len(packs.starts)} packs, {packs.at / 1e6:.0f} MB")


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


ZONES = "nsearico"


def zone_of(lat, lon):
    """The part of the world, as zoneOf in src/names.js: only there a small place is found with a mistake in its first letters."""
    if lon < -30:
        return "n" if lat > 15 else "s"
    if lon < 60:
        return "e" if lat > 34 else "a"
    if lat > 45:
        return "r"
    return "i" if lon < 92 else "c" if lat > 21 else "o"


def near_keys(word):
    """The pieces for a mistake in the first letters – the same as piecesOf in src/names.js looks up. x: the first two letters; b and c:
    without the second and without the first one."""
    return ["x" + word[:2], "b" + word[0] + word[2], "c" + word[1:3]] if len(word) > 3 and word.isalpha() else []


# words that only join others, as in src/search.js: a question never looks for them, unless a name begins with them ("Las Palmas")
JOIN = set("in im am an der die das den von vom bei zu zum zur le la les de du des et il lo di del della al the of at da do dos das el los las".split())
COMMON = 300   # so many names have a common word
HEAVY = 4000   # so many, and a question that has another word does not read the pieces of this one
FULL = 12000   # names in one piece, about 400 kB: more, and it is cut by the next letter
TOP = 1500     # the most important names of a piece that was cut stay in it, for a word that is not typed to its end
WIDE = 38      # a town of 6,000: found from everywhere in the world, also with a mistake in its first letters
RARELY = 14    # a smaller place is only found with its first letters right
ITEMS, COUNT = [], Counter()  # for the processes that write the pieces


def write_piece(job):
    path, key, ids = job
    items = []
    for n in ids:
        it = ITEMS[n]
        if key[0] == "a":
            words = [w for w in it["words"] if w.startswith(key[1:])]
        else:
            words = [w for w in it["words"] if key[:3] in near_keys(w)]
        # a common word that only another of its names says ("Hotel"): in all its pieces, for the search does not load that word's own
        alias = {w for w in it["words"] if COUNT[w] > COMMON and w not in JOIN} - words_of(it["name"])
        items.append({**it, "words": {*words, *alias}, "id": n})
    write_names(path, items, quiet=True)
    with open(path, "rb") as f:
        data = f.read()
    os.remove(path)
    return data


def build_shards(out):
    from multiprocessing import get_context
    ITEMS.extend(read_names(os.path.join(out, "towns.bin.gz")) + read_names(os.path.join(out, "peaks.bin.gz")))
    COUNT.update(w for it in ITEMS for w in it["words"])
    by_word, pieces = defaultdict(lambda: array("I")), defaultdict(lambda: array("I"))
    for n, it in enumerate(ITEMS):
        begins = {n.split()[0] for n in map(normalize, it["name"].split(" / ")) if n.split()}
        zones = ZONES if it["imp"] >= WIDE else zone_of(it["lat"] / 1e5, it["lon"] / 1e5)
        words = [w for w in it["words"] if w not in JOIN or w in begins]
        for w in words:
            by_word[w].append(n)
        for k in {k + z for w in words for k in near_keys(w) for z in zones} if it["imp"] >= RARELY else ():
            pieces[k].append(n)
    best = lambda ids, most: sorted(ids, key=lambda n: (-ITEMS[n]["imp"], n))[:most]

    def cut(prefix, words):
        """a: the words that begin with the prefix. Too many names: one piece for each next letter, and here only the word itself and the most important ones."""
        ids = {n for w in words for n in by_word[w]}
        if len(prefix) > 2 and len(ids) <= FULL or len(prefix) > 9:
            pieces["a" + prefix] = array("I", best(ids, FULL))
            return
        pieces["a" + prefix] = array("I", sorted({*best(by_word.get(prefix, ()), FULL), *best(ids, TOP)}))
        longer = defaultdict(list)
        for w in words:
            if len(w) > len(prefix):
                longer[w[:len(prefix) + 1]].append(w)
        for p, some in longer.items():
            cut(p, some)

    first = defaultdict(list)
    for w in by_word:
        first[w[0]].append(w)
    for p, words in first.items():
        cut(p, words)
    # a town of a thousand that is called just so keeps the word, unless even more important names than hamlets and ponds share it ("Rybnik", "San")
    known, towns = Counter(w for it in ITEMS if it["imp"] >= RARELY for w in it["words"]), {normalize(n) for it in ITEMS if it["imp"] >= 30 and it["kind"] in CLASS_IMP for n in it["name"].split(" / ")}
    heavy = {w: c for w, c in COUNT.items() if c > HEAVY and w not in JOIN and (known[w] > HEAVY or w not in towns)}
    keys, packs, place, length = sorted(pieces), Packs(out, "pieces"), array("I"), array("I")
    with get_context("fork").Pool(JOBS, maxtasksperchild=40) as pool:
        for data in pool.imap(write_piece, ((os.path.join(out, k + ".tmp"), k, pieces[k]) for k in keys), chunksize=8):
            place.append(packs.add(data))
            length.append(len(data))
    write_list(os.path.join(out, "pieces.dir.gz"), packs, [("place", place.tobytes()), ("length", length.tobytes()), ("keys", " ".join(keys).encode())], common=heavy)
    for what, some in (("whole beginnings", "a"), ("mistakes", "xbc")):
        sizes = sorted((n, k) for k, n in zip(keys, length) if k[0] in some)
        print(f"{what}: {len(sizes)} pieces, {sum(n for n, _ in sizes) / 1e6:.0f} MB, median {sizes[len(sizes) // 2][0] / 1e3:.0f} kB, 99 of 100 under {sizes[len(sizes) * 99 // 100][0] / 1e3:.0f} kB, "
              f"largest " + ", ".join(f"{k} {n / 1e3:.0f} kB" for n, k in sizes[:-6:-1]))
    print(f"{len(ITEMS)} names, {len(heavy)} words in more than {HEAVY} names: {' '.join(sorted(heavy, key=heavy.get)[:-40:-1])}")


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
        build_cells(sys.argv[1], sys.argv[3], sys.argv[4:])
    else:
        sys.exit(__doc__)
