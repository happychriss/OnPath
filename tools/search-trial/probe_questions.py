#!/usr/bin/env python3
"""Questions for a region outside Europe and for names in their own script (a measurement, not for main; needs pyarrow).

  probe_questions.py GEONAMES_DIR OUT.tsv CC W S E N      # towns, villages, peaks, stations (GeoNames), addresses, restaurants (Overture)
  probe_questions.py GEONAMES_DIR OUT.tsv scripts CC …    # towns and villages, in Latin letters and in their own
"""
import math
import random
import re
import sys
from pathlib import Path

import questions
from questions import lines, mistake

SCRIPT = {"JP": "[\u3005\u3040-\u30ff\u3400-\u9fff]+", "GR": "[\u0370-\u03ff ]+", "UA": "[\u0400-\u04ff' ’-]+", "BG": "[\u0400-\u04ff -]+", "RS": "[\u0400-\u04ff -]+"}
rnd = random.Random(20261226)


def main(src, out, cc, *more):
    src, rows = Path(src), []
    lands, box = (more, (-180, -90, 180, 90)) if cc == "scripts" else ([cc], tuple(map(float, more)))
    inside = lambda lat, lon: box[0] < lon < box[2] and box[1] < lat < box[3]

    def own(f):
        for a in f[3].split(","):
            if re.fullmatch(SCRIPT.get(f[8], "x"), a) and len(a) > 1:
                return a

    def add(group, some, text=lambda f: f[1], at=lambda f: (float(f[4]), float(f[5])), wrong=True):
        for k, f in enumerate(some):
            (lat, lon), turn = at(f), rnd.random() * 2 * math.pi
            me = lat + 0.27 * math.sin(turn), lon + 0.27 * math.cos(turn) / math.cos(math.radians(lat))
            put = lambda g, t, d=0: rows.append("\t".join([g, "dev", " ".join(t.split()), f"{lat + d:.5f}", f"{lon:.5f}", f"{me[0]:.4f}", f"{me[1]:.4f}"]))
            o = own(f) if len(f) > 8 else None
            if o:
                put(group + ", own script", o, 1e-5)
            put(group, text(f))
            if k % 2 == 0 and wrong and sum(c.isalpha() for c in f[1]) > 4:
                put(group + ", one mistake", text(f).replace(f[1], mistake(rnd, f[1])))

    for land in lands:
        name = f" {land}" if cc == "scripts" else ""
        towns = [f for f in lines(src / "cities500.zip", "cities500.txt") if f[8] == land and inside(float(f[4]), float(f[5])) and f[7] != "PPLX"]
        for group, lo, hi, n in (("town", 15000, 1e9, 60), ("village", 500, 5000, 80)):
            pool = [f for f in towns if lo <= int(f[14] or 0) < hi]
            add(group + "," + name, rnd.sample(pool, min(n, len(pool)))) if name else add(group, rnd.sample(pool, min(n, len(pool))))
    if cc != "scripts":
        kinds = {"PK": "peak", "MT": "peak", "RSTN": "station"}
        found = {"peak": [], "station": []}
        for f in lines(src / f"{cc}.zip", f"{cc}.txt"):
            if f[7] in kinds and inside(float(f[4]), float(f[5])) and len(f[1]) > 3:
                found[kinds[f[7]]].append(f)
        for group, pool in found.items():
            print(group, len(pool))
            add(group, rnd.sample(pool, min(100, len(pool))))
        overture(cc, box, add)
    Path(out).write_text("\n".join(rows) + "\n", encoding="utf-8")
    print(len(rows), "questions")


def overture(cc, box, add):
    import pyarrow.compute as pc
    import pyarrow.dataset as pds
    import pyarrow.fs as fs
    from questions_overture import FOOD, NUMBER_FIRST, RELEASE, point
    s3 = fs.S3FileSystem(anonymous=True, region="us-west-2")
    data = lambda t: pds.dataset(RELEASE + t, filesystem=s3, format="parquet")
    # a handful of small windows spread over the region instead of everything
    b = lambda k: pc.field("bbox", k)
    where = (b("xmin") > box[0]) & (b("xmin") < box[2]) & (b("ymin") > box[1]) & (b("ymin") < box[3])
    t = data("theme=places/type=place/").to_table(columns=["names", "addresses", "basic_category", "confidence", "geometry"], filter=where)
    good = [(None, a["names"]["primary"], a["addresses"][0]["locality"], *point(a["geometry"])) for a in t.to_pylist()
            if a["basic_category"] in FOOD and (a["confidence"] or 0) > 0.9 and a["addresses"] and a["addresses"][0]["locality"] and a["names"] and a["names"]["primary"]]
    print("restaurants", len(good))
    add("restaurant", rnd.sample(good, min(100, len(good))), lambda f: f"{f[1]}, {f[2]}", lambda f: (f[4], f[3]))
    t = data("theme=addresses/type=address/").to_table(columns=["street", "number", "postal_city", "address_levels", "geometry"], filter=where & (pc.field("country") == cc))
    print("addresses", t.num_rows)
    some = t.take(sorted(rnd.sample(range(t.num_rows), min(400, t.num_rows)))).to_pylist()
    rnd.shuffle(some)
    good = [(None, a["street"], a["number"], a["postal_city"] or next((v["value"] for v in reversed(a["address_levels"] or []) if v["value"]), None), *point(a["geometry"]))
            for a in some if a["street"] and a["number"] and a["number"][0].isdigit()]
    good = [a for a in good if a[3]][:100]
    print([g[1:4] for g in good[:8]])
    first = cc in NUMBER_FIRST or cc == "US"
    add("address", good, lambda f: f"{f[2]} {f[1]}, {f[3]}" if first else f"{f[1]} {f[2]}, {f[3]}", lambda f: (f[5], f[4]))


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) > 4 else sys.exit(__doc__)
