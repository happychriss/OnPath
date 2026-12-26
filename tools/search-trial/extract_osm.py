#!/usr/bin/env python3
"""Peaks and mountain huts of one country from its OpenStreetMap extract (needs osmium-tool).

  extract_osm.py COUNTRY.osm.pbf OUT.tsv

One line each: kind, OSM id, name, other names (|), latitude, longitude, elevation, 0-2 for a Wikidata and a Wikipedia entry.
"""
import json
import re
import subprocess
import sys

LANGS = ("de", "en", "fr", "it", "es", "nl")
LATIN_NAME = re.compile("name:[a-z]{2}([-_]Latn|_rm|_pinyin|[-_]Latn-pinyin)")  # the local name in Latin letters
FILTER = ["nwr/tourism=alpine_hut,wilderness_hut", "nwr/natural=peak,volcano"]


def corners(c):
    if isinstance(c[0], (int, float)):
        yield c
    else:
        for x in c:
            yield from corners(x)


def main(pbf, out):
    small = out + ".osm.pbf"
    subprocess.run(["osmium", "tags-filter", "--overwrite", "-o", small, pbf, *FILTER], check=True)
    export = subprocess.Popen(["osmium", "export", "-f", "geojsonseq", "-x", "print_record_separator=false", "-u", "type_id", small],
                              stdout=subprocess.PIPE, text=True)
    seen = set()
    with open(out, "w", encoding="utf-8") as f:
        for line in export.stdout:
            o = json.loads(line)
            t = o["properties"]
            hut = t.get("tourism") in ("alpine_hut", "wilderness_hut")
            if not t.get("name") or not (hut or t.get("natural") in ("peak", "volcano")):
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
            row = ["hut" if hut else "peak", osm, t["name"], "|".join(others), f"{lat:.5f}", f"{lon:.5f}", ele[0] if ele else "",
                   str(("wikidata" in t) + any(k.startswith("wikipedia") for k in t))]
            f.write("\t".join(re.sub(r"\s", " ", v) for v in row) + "\n")
    if export.wait():
        sys.exit("osmium export failed")
    print(f"{out}: {len(seen)} names")


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) == 3 else sys.exit(__doc__)
