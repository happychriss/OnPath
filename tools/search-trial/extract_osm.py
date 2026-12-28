#!/usr/bin/env python3
"""Peaks, mountain huts, valleys, glaciers, small places, islands, lakes, regions and countries of one country from its OpenStreetMap extract (needs osmium-tool).

  extract_osm.py COUNTRY.osm.pbf OUT.tsv [regions]      # regions: only these, the country and mountain ranges, beside names that are there already

One line each: kind, OSM id, name, other names (|), latitude, longitude, elevation (of islands, lakes, regions and countries the number of languages their name is
written in), 0-2 for a Wikidata and a Wikipedia entry.
"""
import json
import os
import re
import subprocess
import sys

LANGS = ("de", "en", "fr", "it", "es", "nl")
LATIN_NAME = re.compile("name:[a-z]{2}([-_]Latn|_rm|_pinyin|[-_]Latn-pinyin)")  # the local name in Latin letters
KINDS = {"tourism": {"alpine_hut": "hut", "wilderness_hut": "bivouac"},
         "natural": {"peak": "peak", "volcano": "peak", "hill": "hill", "ridge": "ridge", "arete": "ridge", "mountain_range": "ridge", "saddle": "saddle", "valley": "valley", "gorge": "valley", "glacier": "glacier", "water": "lake"},
         "mountain_pass": {"yes": "saddle"},
         "place": {**{k: k for k in ("hamlet", "isolated_dwelling", "farm", "locality", "neighbourhood")}, "island": "island", "islet": "island", "archipelago": "island", "country": "country", "state": "region", "province": "region", "region": "region"}}
# Alps, huts and bivouacs that are only a building, a meadow or a shelter on the map, by a word of their name. With one of
# the other tags they are a hut, a restaurant or a hotel already.
HUT = re.compile(r"alm|alpe?|alpen?hütte|hütte|hytt[ae]|hütta|stuga|baita|malga|casera|capanna|cabane|rifugio|chata|koča|schronisko|bivacco|biva[ck]|biwak|bivouac|refuge|refugio|schutzhaus", re.I)
HUT_END = re.compile(r"\w{3,}(?:alm|alpe|hütte|hytt[ae]|stuga|stugan|biwak)$", re.I)
BUILT = {"landuse": {"meadow": "locality", "grass": "locality", "farmyard": "isolated_dwelling"}, "natural": {"grassland": "locality"}}
FILTER = [f"nwr/{k}={','.join(v for v in d if v != 'water')}" for k, d in KINDS.items()]
# the states and regions that have no point of their own on the map, as outlines: Toscana, Bayern, Bretagne. Below level 4 are the counties, provinces and districts.
# Those as well, when the encyclopedia knows them, as "county": Cornwall, Savoie, Oberbayern, South Tyrol (build_index.py leaves out what is called like its town).
LEVELS, COUNTY, WIDE = ("3", "4"), ("5", "6"), ("island", "lake", "region", "country", "county")
WIDE_FILTER = ["n/place=country", "nwr/place=state,province,region", "nwr/natural=mountain_range"]
MORE = ["nwr/building", "nwr/amenity=shelter", *(f"nwr/{k}={','.join(d)}" for k, d in BUILT.items())]


def is_hut(name):
    return any(HUT.fullmatch(w) or HUT_END.fullmatch(w) for w in re.split(r"[^\w]+", name))


def alp(t):
    """What a named building, meadow or shelter is: a hut or bivouac to sleep in, a house on an alp, a place – or None."""
    name = t.get("name", "")
    if not is_hut(name):
        return None
    if t.get("amenity") == "shelter":
        return ("bivouac" if re.search("biva|biwak|bivouac", name, re.I) else "hut") if t.get("shelter_type") not in ("public_transport", "picnic_shelter", "sun_shelter") else None
    if any(k in t for k in ("amenity", "tourism", "shop", "office", "craft", "highway")):
        return None
    if t.get("building", "no") != "no":
        return "isolated_dwelling"
    return next((d[t[k]] for k, d in BUILT.items() if t.get(k) in d), None)


def region(t):
    if t.get("boundary") != "administrative":
        return None
    return "region" if t.get("admin_level") in LEVELS else "county" if t.get("admin_level") in COUNTY and ("wikidata" in t or "wikipedia" in t) else None


def corners(c):
    if isinstance(c[0], (int, float)):
        yield c
    else:
        for x in c:
            yield from corners(x)


def named(pbf, out, what):
    """Most water, buildings and meadows have no name, and are far more than everything else here: first only what has one,
    then its corners. False: there is none, and no file."""
    osmium = lambda *a: subprocess.run(["osmium", *a, "--overwrite"], check=True)
    osmium("tags-filter", "-R", pbf, *what, "-o", out + ".1.osm.pbf")
    osmium("tags-filter", "-R", out + ".1.osm.pbf", "name", "-o", out + ".2.osm.pbf")
    count = lambda what: int(subprocess.run(["osmium", "fileinfo", "-e", "-g", f"data.count.{what}", out + ".2.osm.pbf"], check=True, capture_output=True, text=True).stdout)
    some = sum(map(count, ("nodes", "ways", "relations"))) > 0  # osmium does not take an empty list of ids
    if some:
        done = subprocess.run(["osmium", "getid", "-r", "-I", out + ".2.osm.pbf", pbf, "-o", out, "--overwrite"])
        if done.returncode not in (0, 1):  # 1: some corners lie outside the extract
            done.check_returncode()
    for path in (out + ".1.osm.pbf", out + ".2.osm.pbf"):
        os.remove(path)
    return some


def main(pbf, out, only=None):
    seen, parts = set(), [out + f".{i}.osm.pbf" for i in range(4)]
    subprocess.run(["osmium", "tags-filter", "--overwrite", "-o", parts[0], pbf, *(WIDE_FILTER if only else FILTER)], check=True)
    found = [True, not only and named(pbf, parts[1], MORE), not only and named(pbf, parts[2], ["wr/natural=water"]), named(pbf, parts[3], [f"r/admin_level={','.join(LEVELS + COUNTY)}"])]
    with open(out, "w", encoding="utf-8") as f:
        for path, some in zip(parts, found):
            if some:
                write(path, f, seen)
                os.remove(path)
    print(f"{out}: {sum(isinstance(s, str) for s in seen)} names")


def write(small, f, seen):
    """The named ones, each once."""
    export = subprocess.Popen(["osmium", "export", "-f", "geojsonseq", "-x", "print_record_separator=false", "-u", "type_id", small],
                              stdout=subprocess.PIPE, text=True)
    for line in filter(str.strip, export.stdout):
        o = json.loads(line)
        t = o["properties"]
        what = next((d[t[k]] for k, d in KINDS.items() if t.get(k) in d), None) or region(t) or alp(t)
        if not t.get("name") or not what:
            continue
        kind, num = o["id"][0], int(o["id"][1:])
        if kind == "a":  # osmium's areas: a closed way comes as line and area, both are the same hut
            kind, num = "r" if num % 2 else "w", num // 2
        osm = f"{kind}{num}"
        same = (what, t["name"]) if what in ("region", "country") else osm  # the point and the outline of one region
        if osm in seen or same in seen or what == "county" and ("region", t["name"]) in seen:
            continue
        seen.add(same)
        seen.add(osm)
        pts = list(corners(o["geometry"]["coordinates"]))
        lon, lat = ((min(p[i] for p in pts) + max(p[i] for p in pts)) / 2 for i in (0, 1))
        others = [v for k in ("alt_name", "short_name", "official_name", "old_name", "loc_name", "int_name", *(f"name:{x}" for x in LANGS), *(k for k in t if LATIN_NAME.fullmatch(k)))
                  for v in (t.get(k) or "").split(";")]
        others = [v.strip() for v in dict.fromkeys(others) if v.strip() and v != t["name"]]
        ele = re.match(r"\d+", t.get("ele", ""))
        size = str(sum(bool(re.fullmatch("name:[a-z]{2,3}", k)) for k in t)) if what in WIDE else ele[0] if ele else ""
        row = [what, osm, t["name"], "|".join(others), f"{lat:.5f}", f"{lon:.5f}", size, str(("wikidata" in t) + any(k.startswith("wikipedia") for k in t))]
        f.write("\t".join(re.sub(r"\s", " ", v) for v in row) + "\n")
    if export.wait():
        sys.exit("osmium export failed")
    return seen


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) == 3 or sys.argv[3:] == ["regions"] else sys.exit(__doc__)
