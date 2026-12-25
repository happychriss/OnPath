#!/usr/bin/env python3
"""Addresses and restaurants for the question list, from Overture Maps – data the index itself does not use.

  questions_overture.py OUT.tsv      # needs pyarrow; format: questions.py

Addresses come from the countries' own registers, restaurants from Meta, Microsoft and Foursquare. Every country gives the
same number, so a big one does not decide the result. The same release gives the same list.
"""
import math
import random
import struct
import sys
from concurrent.futures import ThreadPoolExecutor

from questions import EUROPE, mistake

RELEASE = "overturemaps-us-west-2/release/2026-12-16.0/"
GROUPS, EACH = 10, 2  # row groups per country, questions per row group
NUMBER_FIRST = {"FR", "GB", "IE", "LU", "MT"}
FOOD = {"restaurant", "cafe", "casual_eatery", "pizza_restaurant", "bar", "pub", "bistro", "coffee_shop", "gastropub"}


def point(wkb):
    return struct.unpack("<xxxxxdd", wkb[:21])


def groups_of(ds, theme, column):
    """Country (or place on the map) of every row group, from the files' statistics."""
    def one(f):
        f.ensure_complete_metadata()
        m = f.metadata
        cols = {m.row_group(0).column(c).path_in_schema: c for c in range(m.num_columns)}
        return [(f, g, [m.row_group(g).column(cols[c]).statistics for c in column]) for g in range(m.num_row_groups)]
    with ThreadPoolExecutor(16) as pool:
        return [x for l in pool.map(one, ds.get_fragments()) for x in l]


def main(out):
    import pyarrow.dataset as pds
    import pyarrow.fs as fs
    s3 = fs.S3FileSystem(anonymous=True, region="us-west-2")
    data = lambda t: pds.dataset(RELEASE + t, filesystem=s3, format="parquet")
    rnd = random.Random(20261226)
    picks = []

    by = {}
    for f, g, (s,) in groups_of(data("theme=addresses/type=address/"), "addresses", ["country"]):
        if s and s.has_min_max and s.min == s.max and s.min in EUROPE:
            by.setdefault(s.min, []).append((f, g))
    for cc in sorted(by):
        for f, g in rnd.sample(by[cc], min(GROUPS, len(by[cc]))):
            picks.append(("address", cc, f, g, rnd.randrange(1 << 30)))
    places = []
    for f, g, (x0, x1, y0, y1) in groups_of(data("theme=places/type=place/"), "places", ["bbox.xmin", "bbox.xmax", "bbox.ymin", "bbox.ymax"]):
        if x0 and x0.min > -25 and x1.max < 42 and y0.min > 34 and y1.max < 72:
            places.append((f, g))
    for f, g in rnd.sample(places, min(260, len(places))):
        picks.append(("restaurant", "", f, g, rnd.randrange(1 << 30)))

    def read(p):
        group, cc, f, g, seed = p
        r, part = random.Random(seed), f.subset(row_group_ids=[g])
        if group == "address":
            t = part.to_table(columns=["street", "number", "postal_city", "address_levels", "geometry"]).to_pylist()
            good = [(cc, a["street"], a["number"], a["postal_city"] or next((v["value"] for v in reversed(a["address_levels"] or []) if v["value"]), None), *point(a["geometry"]))
                    for a in r.sample(t, min(400, len(t))) if a["street"] and a["number"] and a["number"][0].isdigit()]
            good = [a for a in good if a[3]]
        else:
            t = part.to_table(columns=["names", "basic_category", "addresses", "confidence", "operating_status", "geometry"]).to_pylist()
            good = [(a["addresses"][0]["country"], a["names"]["primary"], None, a["addresses"][0]["locality"], *point(a["geometry"])) for a in t
                    if a["basic_category"] in FOOD and (a["confidence"] or 0) > 0.9 and a["addresses"] and a["addresses"][0]["locality"]
                    and a["addresses"][0]["country"] in EUROPE and a["names"] and a["names"]["primary"]]
        return group, r.sample(good, min(6, len(good)))
    with ThreadPoolExecutor(16) as pool:
        found = list(pool.map(read, picks))

    count, k = {}, 0
    with open(out, "w", encoding="utf-8") as o:
        for group, rows in found:
            for cc, name, number, city, lon, lat in rows[:EACH if group == "address" else 6]:
                if sum(c.isalpha() for c in name) < 5 or count.get((group, cc), 0) >= GROUPS * EACH:
                    continue
                count[group, cc] = count.get((group, cc), 0) + 1
                street = name if not number else f"{number} {name}" if cc in NUMBER_FIRST else f"{name} {number}"
                half, turn = "dev" if k % 4 < 2 else "test", rnd.random() * 2 * math.pi
                near = lambda deg: f"{lat + deg * math.sin(turn):.4f}\t{lon + deg * math.cos(turn) / math.cos(math.radians(lat)):.4f}"
                texts = [(group, f"{street}, {city}", 0.27), (group + ", no town", street, 0.027)]
                if k % 2 == 0:
                    texts.append((group + ", one mistake", f"{street.replace(name, mistake(rnd, name))}, {city}", 0.27))
                for g, text, deg in texts:
                    o.write("\t".join([g, half, " ".join(text.split()), f"{lat:.5f}", f"{lon:.5f}", near(deg), cc]) + "\n")
                k += 1
    print({g: sum(n for (h, _), n in count.items() if h == g) for g in ("address", "restaurant")}, " ".join(f"{g[0]}:{cc}={n}" for (g, cc), n in sorted(count.items())))


if __name__ == "__main__":
    main(sys.argv[1]) if len(sys.argv) == 2 else sys.exit(__doc__)
