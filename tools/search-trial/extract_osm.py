#!/usr/bin/env python3
"""Peaks, mountain huts, small places, islands and lakes of one country from its OpenStreetMap extract (needs osmium-tool).

  extract_osm.py COUNTRY.osm.pbf OUT.tsv

One line each: kind, OSM id, name, other names (|), latitude, longitude, elevation (of islands and lakes the number of languages their name is
written in), 0-2 for a Wikidata and a Wikipedia entry.
"""
import json
import os
import re
import subprocess
import sys

LANGS = ("de", "en", "fr", "it", "es", "nl")
LATIN_NAME = re.compile("name:[a-z]{2}([-_]Latn|_rm|_pinyin|[-_]Latn-pinyin)")  # the local name in Latin letters
KINDS = {"tourism": {"alpine_hut": "hut", "wilderness_hut": "hut"},
         "natural": {"peak": "peak", "volcano": "peak", "hill": "hill", "ridge": "ridge", "arete": "ridge", "saddle": "saddle", "water": "lake"},
         "mountain_pass": {"yes": "saddle"},
         "place": {**{k: k for k in ("hamlet", "isolated_dwelling", "farm", "locality", "neighbourhood")}, "island": "island", "islet": "island", "archipelago": "island"}}
FILTER = [f"nwr/{k}={','.join(v for v in d if v != 'water')}" for k, d in KINDS.items()]


def corners(c):
    if isinstance(c[0], (int, float)):
        yield c
    else:
        for x in c:
            yield from corners(x)


def named_lakes(pbf, out):
    """Most water has no name, and is far more than everything else here: first only what has one, then its shores."""
    osmium = lambda *a: subprocess.run(["osmium", *a, "--overwrite"], check=True)
    osmium("tags-filter", "-R", pbf, "wr/natural=water", "-o", out + ".1.osm.pbf")
    osmium("tags-filter", "-R", out + ".1.osm.pbf", "name", "-o", out + ".2.osm.pbf")
    count = lambda what: int(subprocess.run(["osmium", "fileinfo", "-e", "-g", f"data.count.{what}", out + ".2.osm.pbf"], check=True, capture_output=True, text=True).stdout)
    some = count("ways") + count("relations") > 0  # osmium does not take an empty list of ids
    if some:
        done = subprocess.run(["osmium", "getid", "-r", "-I", out + ".2.osm.pbf", pbf, "-o", out, "--overwrite"])
        if done.returncode not in (0, 1):  # 1: some shores lie outside the extract
            done.check_returncode()
    return some


def main(pbf, out):
    small, water = out + ".osm.pbf", out + ".water.osm.pbf"
    subprocess.run(["osmium", "tags-filter", "--overwrite", "-o", small, pbf, *FILTER], check=True)
    lakes = named_lakes(pbf, water)
    with open(out, "w", encoding="utf-8") as f:
        seen = write(small, f, set())
        if lakes:
            write(water, f, seen)
    for path in (small, water + ".1.osm.pbf", water + ".2.osm.pbf", *([water] if lakes else [])):
        os.remove(path)
    print(f"{out}: {len(seen)} names")


def write(small, f, seen):
    """The named ones, each once."""
    export = subprocess.Popen(["osmium", "export", "-f", "geojsonseq", "-x", "print_record_separator=false", "-u", "type_id", small],
                              stdout=subprocess.PIPE, text=True)
    for line in filter(str.strip, export.stdout):
        o = json.loads(line)
        t = o["properties"]
        what = next((d[t[k]] for k, d in KINDS.items() if t.get(k) in d), None)
        if not t.get("name") or not what:
            continue
        kind, num = o["id"][0], int(o["id"][1:])
        if kind == "a":  # osmium's areas: a closed way comes as line and area, both are the same hut
            kind, num = "r" if num % 2 else "w", num // 2
        osm = f"{kind}{num}"
        if osm in seen:
            continue
        seen.add(osm)
        pts = list(corners(o["geometry"]["coordinates"]))
        lon, lat = ((min(p[i] for p in pts) + max(p[i] for p in pts)) / 2 for i in (0, 1))
        others = [v for k in ("alt_name", "short_name", "official_name", "int_name", *(f"name:{x}" for x in LANGS), *(k for k in t if LATIN_NAME.fullmatch(k)))
                  for v in (t.get(k) or "").split(";")]
        others = [v.strip() for v in dict.fromkeys(others) if v.strip() and v != t["name"]]
        ele = re.match(r"\d+", t.get("ele", ""))
        size = str(sum(bool(re.fullmatch("name:[a-z]{2,3}", k)) for k in t)) if what in ("island", "lake") else ele[0] if ele else ""
        row = [what, osm, t["name"], "|".join(others), f"{lat:.5f}", f"{lon:.5f}", size, str(("wikidata" in t) + any(k.startswith("wikipedia") for k in t))]
        f.write("\t".join(re.sub(r"\s", " ", v) for v in row) + "\n")
    if export.wait():
        sys.exit("osmium export failed")
    return seen


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) == 3 else sys.exit(__doc__)
