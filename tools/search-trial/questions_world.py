#!/usr/bin/env python3
"""The question list for every country outside Europe, from GeoNames and Overture – not from the index's own data. By it a
country's places, peaks, addresses and restaurants are released, each by itself (release.py).

  questions_world.py DIR OUT.tsv [CC …]   # DIR: cities500.zip and allCountries.zip from https://download.geonames.org/export/dump/;
                                          # needs pyarrow; format: questions.py, the groups are "town, US", "peak, JP, own script" …

Every question is asked from about 30 km away (ask_questions.mjs … near). The same files give the same list.
"""
import math
import random
import re
import sys
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from build_index import GERMAN_FIRST
from questions import lines
from questions_overture import FOOD, NUMBER_FIRST, RELEASE, groups_of, point

EACH = 100
FIRST = NUMBER_FIRST | {"US", "CA", "AU", "NZ", "ZA", "SG", "HK", "PH", "IN"}  # "12 Main Street"
CYRILLIC = "[\u0400-\u04ff .-]+"
# the letters in which people of a country write its names, where they are not Latin
SCRIPT = {"JP": "[\u3005\u3040-\u30ff\u3400-\u9fff]+", "CN": "[\u3400-\u9fff]+", "TW": "[\u3400-\u9fff]+", "HK": "[\u3400-\u9fff]+", "KR": "[\uac00-\ud7af]+",
          **{c: CYRILLIC for c in "RU KZ KG TJ MN".split()}}


def main(src, out, *only):
    src, rnd, pool = Path(src), random.Random(20261226), defaultdict(list)
    wanted = lambda cc: len(cc) == 2 and cc not in GERMAN_FIRST and (not only or cc in only)
    for f in lines(src / "cities500.zip", "cities500.txt"):
        people = int(f[14] or 0)
        if wanted(f[8]) and f[7] != "PPLX":
            if people >= 15000:
                pool["town", f[8]].append(f)
            elif 500 <= people < 5000:
                pool["village", f[8]].append(f)
    for f in lines(src / "allCountries.zip", "allCountries.txt"):
        if f[7] in ("PK", "MT") and wanted(f[8]) and len(f[1]) > 3:
            pool["peak", f[8]].append(f)
    around = {cc: [(float(f[4]), float(f[5])) for f in fs] for (kind, cc), fs in pool.items() if kind == "town"}
    rows = []

    def add(kind, cc, text, lat, lon, script=""):
        half = "dev" if len(rows) % 4 < 2 else "test"
        turn = rnd.random() * 2 * math.pi
        rows.append("\t".join([f"{kind}, {cc}{script}", half, " ".join(text.split()), f"{lat:.5f}", f"{lon:.5f}", f"{lat + 0.27 * math.sin(turn):.4f}",
                               f"{lon + 0.27 * math.cos(turn) / math.cos(math.radians(lat)):.4f}"]))

    for (kind, cc), fs in sorted(pool.items()):
        fs.sort(key=lambda f: int(f[0]))
        for f in rnd.sample(fs, min(EACH, len(fs))):
            add(kind, cc, f[1], float(f[4]), float(f[5]))
            own = cc in SCRIPT and next((a for a in f[3].split(",") if len(a) > 1 and re.fullmatch(SCRIPT[cc], a)), None)
            if own:
                add(kind, cc, own, float(f[4]), float(f[5]) + 1e-5, ", own script")
    for kind, cc, text, lat, lon in overture(rnd, around, wanted):
        add(kind, cc, text, lat, lon)
    Path(out).write_text("\n".join(rows) + "\n", encoding="utf-8")
    print(len(rows), "questions about", len({r.split("\t")[0][-2:] for r in rows}), "countries")


def overture(rnd, around, wanted):
    """Restaurants near ten towns of every country, and addresses from ten parts of its register, where there is one."""
    import pyarrow.dataset as pds
    import pyarrow.fs as fs
    s3 = fs.S3FileSystem(anonymous=True, region="us-west-2")
    data = lambda t: pds.dataset(RELEASE + t, filesystem=s3, format="parquet")
    registers = defaultdict(list)
    for f, g, (s,) in groups_of(data("theme=addresses/type=address/"), "addresses", ["country"]):
        if s and s.has_min_max and s.min == s.max and wanted(s.min):
            registers[s.min].append((f, g))
    parts = [("address", cc, f, g) for cc in sorted(registers) for f, g in rnd.sample(registers[cc], min(10, len(registers[cc])))]
    boxes = [(f, g, x0.min, x1.max, y0.min, y1.max) for f, g, (x0, x1, y0, y1)
             in groups_of(data("theme=places/type=place/"), "places", ["bbox.xmin", "bbox.xmax", "bbox.ymin", "bbox.ymax"]) if x0]
    seen = set()
    for cc in sorted(around):
        for lat, lon in rnd.sample(around[cc], min(10, len(around[cc]))):
            for f, g, x0, x1, y0, y1 in boxes:
                if x0 <= lon <= x1 and y0 <= lat <= y1 and x1 - x0 < 5 and (cc, f.path, g) not in seen:
                    seen.add((cc, f.path, g))
                    parts.append(("restaurant", cc, f, g))
    print(len(parts), "parts of Overture's data")

    def read(p):
        kind, cc, f, g = p
        part = f.subset(row_group_ids=[g])
        if kind == "address":
            t = part.to_table(columns=["street", "number", "postal_city", "address_levels", "geometry"])
            some = t.take(sorted(random.Random(g).sample(range(t.num_rows), min(300, t.num_rows)))).to_pylist()
            found = [(a["street"], a["number"], a["postal_city"] or next((v["value"] for v in reversed(a["address_levels"] or []) if v["value"]), None), a["geometry"])
                     for a in some if a["street"] and a["number"] and a["number"][0].isdigit()]
            texts = [(f"{n} {s}, {city}" if cc in FIRST else f"{s} {n}, {city}", geo) for s, n, city, geo in found if city]
        else:
            t = part.to_table(columns=["names", "basic_category", "addresses", "confidence", "geometry"]).to_pylist()
            texts = [(f"{a['names']['primary']}, {a['addresses'][0]['locality']}", a["geometry"]) for a in t
                     if a["basic_category"] in FOOD and (a["confidence"] or 0) > 0.9 and a["addresses"] and a["addresses"][0]["locality"]
                     and a["addresses"][0]["country"] == cc and a["names"] and a["names"]["primary"]]
        return kind, cc, texts
    found = defaultdict(list)
    with ThreadPoolExecutor(16) as pool:
        for kind, cc, texts in pool.map(read, parts):
            found[kind, cc] += [(kind, cc, text, *reversed(point(geo))) for text, geo in random.Random(len(texts)).sample(texts, min(30, len(texts)))]
    for key in sorted(found):
        yield from rnd.sample(found[key], min(EACH, len(found[key])))


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) > 2 else sys.exit(__doc__)
