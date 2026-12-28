#!/usr/bin/env python3
"""Questions for the goals of a walk in Europe – lifts, stops, huts, bivouacs, alps, viewpoints, springs … – not from the index's own data.

  questions_goals.py DIR OUT.tsv      # DIR: keeps what is downloaded; the format is that of questions.py

From Wikidata (CC0), GeoNames (CC BY 4.0) and the stops of Switzerland (Federal Office of Transport, open data; with every lift that
has a licence). They change daily, so the list is drawn once and kept: questions-goals.tsv. Nobody lists car parks, shelters or toilets
apart from the map: there are no questions for them.
"""
import csv
import io
import json
import math
import random
import re
import sys
import urllib.request
import zipfile
from collections import defaultdict
from pathlib import Path

from questions import EUROPE, mistake
from questions_sights import ask

COUNT = {"lift": 140, "bus": 140, "hut": 140, "bivouac": 140, "alp": 140, "viewpoint": 140, "spring": 140, "waterfall": 70, "cave": 70, "park": 70, "valley": 70, "glacier": 50, "ferry": 50}  # there are only 80 bivouacs
WIKIDATA = {"lift": "Q44696264 Q498002 Q13409250 Q1576693 Q850767 Q142031", "hut": "Q182676", "bivouac": "Q879208 Q21073100", "alp": "Q2082774", "bus": "Q953806", "viewpoint": "Q6017969"}
ITEMS = 'SELECT ?i ?c ?l WHERE {{ hint:Query hint:optimizer "None". ?i wdt:P31 wd:{}. ?i wdt:P625 ?c. ?i wdt:P17 ?s. ?s wdt:P297 ?l }}'
NAMES = 'SELECT ?i ?n (LANG(?n) AS ?in) WHERE {{ hint:Query hint:optimizer "None". VALUES ?i {{ {} }} ?i rdfs:label ?n }}'
SOME = 1500  # of one kind: of the 25,000 bus stops not every name is needed
SPEAK = {"AT": "de", "DE": "de", "CH": "de", "LI": "de", "IT": "it", "FR": "fr", "ES": "es", "PL": "pl", "SI": "sl", "CZ": "cs", "SK": "sk", "PT": "pt", "NO": "nb", "SE": "sv", "BG": "bg", "GB": "en"}
ALPS = "AT CH DE FR IT LI SI".split()  # where an alp is one; Norway and Sweden have more, of another kind
GEONAMES = {"HUT": "hut", "HUTS": "hut", "GRAZ": "alp", "SPNG": "spring", "FLLS": "waterfall", "CAVE": "cave", "VAL": "valley", "GLCR": "glacier", "RESN": "park"}
FILES = "AT CH DE IT FR SI ES NO".split()
STOPS = "https://data.geo.admin.ch/ch.bav.haltestellen-oev/haltestellen-oev/haltestellen-oev_2056_de.csv.zip"
RIDE = {"Bus": "bus", "Sesselbahn": "lift", "Kabinenbahn": "lift", "Standseilbahn": "lift", "Schiff": "ferry"}
BIVOUAC, ALP = re.compile(r"\b(biwak|bivacc?o|bivouac|bivak)|biwak\b", re.I), re.compile(r"(alm|alpe?|malga|planina)\b", re.I)
ARTICLE = re.compile(r"^(arrêt|télésiège|téléphérique|station) (de la |de l'|des |du |de )?", re.I)  # Wikidata's word for the kind, which nobody types before a stop

NUMBER = re.compile(r"\s*\([^)]*\d[^)]*\)$")  # of the stop


def load(folder, name, url):
    path = folder / name
    if not path.exists():
        with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "place-search-question-list/1.0"}), timeout=100) as r:
            path.write_bytes(r.read())
    return path


def sort_of(kind, name):
    """A hut that is a bivouac or an alp by its name counts there, whatever the source calls it."""
    return "bivouac" if kind == "hut" and BIVOUAC.search(name) else "alp" if kind == "hut" and ALP.search(name) else kind


def wikidata(folder):
    for kind, of in WIKIDATA.items():
        kept = folder / f"wikidata-{kind}.json"
        if not kept.exists():
            found = {}
            for b in (b for c in of.split() for b in ask(ITEMS.format(c))):
                at = b["c"]["value"].removeprefix("Point(").removesuffix(")").split()
                if b["l"]["value"] in EUROPE and len(at) == 2:
                    found[b["i"]["value"].rsplit("/", 1)[1]] = b["l"]["value"], float(at[1]), float(at[0])
            some, names = random.Random(20261227).sample(sorted(found), min(SOME, len(found))), defaultdict(dict)
            for k in range(0, len(some), 250):
                for b in ask(NAMES.format(" ".join("wd:" + i for i in some[k:k + 250]))):
                    names[b["i"]["value"].rsplit("/", 1)[1]][b["in"]["value"]] = b["n"]["value"]
            kept.write_text(json.dumps([(names[i].get(SPEAK.get(found[i][0], "-")) or names[i].get("mul"), *found[i]) for i in some]))
        for name, land, lat, lon in json.loads(kept.read_text()):  # the name as the place itself says it
            if name:
                yield sort_of(kind, name), land, NUMBER.sub("", ARTICLE.sub("", name)) if kind == "bus" else name, lat, lon


def geonames(folder):
    for cc in FILES:
        with zipfile.ZipFile(load(folder, cc + ".zip", f"https://download.geonames.org/export/dump/{cc}.zip")) as z, z.open(cc + ".txt") as f:
            for line in io.TextIOWrapper(f, "utf-8"):
                r = line.split("\t")
                if kind := GEONAMES.get(r[7]):
                    yield sort_of(kind, r[1]), cc, r[1], float(r[4]), float(r[5])


def swiss(folder):
    with zipfile.ZipFile(load(folder, "stops.zip", STOPS)) as z, z.open("Betriebspunkt.csv") as f:
        for r in csv.DictReader(io.TextIOWrapper(f, "utf-8-sig")):
            if (kind := RIDE.get(r["Verkehrsmittel_Bezeichnung"])) and r["Betriebspunkttyp_Bezeichnung"] == "Haltestelle" and not r["Gueltigkeit_EndeGueltigkeit"]:
                y, x = (float(r["E"]) - 2600000) / 1e6, (float(r["N"]) - 1200000) / 1e6  # swisstopo's formula, exact to a metre
                lon = 2.6779094 + 4.728982 * y + 0.791484 * y * x + 0.1306 * y * x * x - 0.0436 * y ** 3
                lat = 16.9023892 + 3.238272 * x - 0.270978 * y * y - 0.002528 * x * x - 0.0447 * y * y * x - 0.0140 * x ** 3
                yield kind, "CH", r["Name"], lat * 100 / 36, lon * 100 / 36


def main(folder, out):
    folder, pools = Path(folder), defaultdict(dict)
    folder.mkdir(exist_ok=True)
    for source, rows in (("Wikidata", wikidata(folder)), ("GeoNames", geonames(folder)), ("Switzerland", swiss(folder))):
        for kind, land, name, lat, lon in rows:
            if source == "GeoNames" and kind == "hut" or kind == "alp" and land not in ALPS:  # GeoNames' huts are mostly barns
                continue
            if kind in COUNT and sum(c.isalpha() for c in name) >= 5:
                pools[kind].setdefault((source, land), {})[name, round(lat, 2), round(lon, 2)] = lat, lon
    rnd = random.Random(20261227)
    with open(out, "w", encoding="utf-8") as o:
        for group, count in COUNT.items():
            # in turn from every source and country, so that the longest list does not decide
            piles = [rnd.sample(sorted(p.items()), len(p)) for _, p in sorted(pools[group].items())]
            some = []
            while len(some) < count and any(piles):
                some += [p.pop() for p in piles if p]
            some = some[:count]
            print(f"{group}: {len(some)} of {sum(map(len, pools[group].values()))}, " + ", ".join(f"{s} {l} {len(p)}" for (s, l), p in sorted(pools[group].items())))
            for k, ((name, _, _), (lat, lon)) in enumerate(rnd.sample(some, len(some))):
                turn = rnd.random() * 2 * math.pi
                me = lat + 0.27 * math.sin(turn), lon + 0.27 * math.cos(turn) / math.cos(math.radians(lat))
                for g, text in [(group, name)] + ([(group + ", one mistake", mistake(rnd, name))] if k % 2 == 0 else []):
                    o.write("\t".join([g, "dev" if k % 4 < 2 else "test", " ".join(text.split()), f"{lat:.5f}", f"{lon:.5f}", f"{me[0]:.4f}", f"{me[1]:.4f}"]) + "\n")


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) == 3 else sys.exit(__doc__)
