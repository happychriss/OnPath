#!/usr/bin/env python3
"""The question list for the place search, from GeoNames (https://www.geonames.org, CC BY 4.0) – not from the index's own data.

  questions.py DIR OUT.tsv      # DIR: cities500.zip and one ZIP per country from https://download.geonames.org/export/dump/

One line each: group, half (dev: looked at while improving, test: only counted), text, latitude and longitude of the right
answer, latitude and longitude of the person asking (about 30 km away). The same files give the same list.
"""
import io
import math
import random
import re
import sys
import zipfile
from pathlib import Path

EUROPE = "AD AL AT BA BE BG BY CH CZ DE DK EE ES FI FR GB GR HR HU IE IS IT LI LT LU LV MD ME MK MT NL NO PL PT RO RS SE SI SK UA XK".split()
COUNT = {"village": 200, "peak": 200, "hut": 400, "town": 120, "station": 200}  # few of GeoNames' huts are mountain huts
STATION = {"DE": "Bahnhof {}", "AT": "Bahnhof {}", "CH": "{} Bahnhof", "FR": "Gare de {}", "IT": "Stazione {}", "ES": "Estación de {}"}
STATION_WORD = re.compile("bahnhof|bhf|gare|stazione|estaci|station|nádraží|stanica|dworzec|gara|halt|stasjon", re.I)
KEYS = ["qwertzuiop", "asdfghjkl", "yxcvbnm"]


def lines(archive, member):
    with zipfile.ZipFile(archive) as z, z.open(member) as f:
        for line in io.TextIOWrapper(f, "utf-8"):
            yield line.rstrip("\n").split("\t")


def mistake(rnd, name):
    """One typing mistake after the first letter: a letter left out, doubled, swapped with the next or hit beside."""
    at = [i for i in range(1, len(name) - 1) if name[i].isalpha() and name[i + 1].isalpha() and name[i] != name[i + 1]]
    i, how = rnd.choice(at), rnd.randrange(4)
    c = name[i]
    if how == 0:
        return name[:i] + name[i + 1:]
    if how == 1:
        return name[:i] + c + name[i:]
    row = next((k for k in KEYS if c.lower() in k), None)
    if how == 2 or not row:
        return name[:i] + name[i + 1] + c + name[i + 2:]
    p = row.index(c.lower())
    return name[:i] + row[p + 1 if p == 0 or (p + 1 < len(row) and rnd.random() < 0.5) else p - 1] + name[i + 1:]


def main(src, out):
    src, found = Path(src), {g: [] for g in COUNT}
    for f in lines(src / "cities500.zip", "cities500.txt"):
        if f[8] in EUROPE and 500 <= int(f[14] or 0) < 5000 and f[7] in ("PPL", "PPLA3", "PPLA4", "PPLA5"):
            found["village"].append(f)
        elif f[8] in EUROPE and int(f[14] or 0) >= 15000 and f[7] != "PPLX":
            found["town"].append(f)
    for z in sorted(src.glob("??.zip")):
        for f in lines(z, z.stem + ".txt"):
            kind = {"PK": "peak", "MT": "peak", "HUT": "hut", "HUTS": "hut", "RSTN": "station"}.get(f[7])
            if kind and len(f[1]) >= 5:
                if kind == "station" and not STATION_WORD.search(f[1]):
                    f[1] = STATION.get(f[8], "{} station").format(f[1])
                found[kind].append(f)
    rnd = random.Random(20261225)
    with open(out, "w", encoding="utf-8") as o:
        for group, n in COUNT.items():
            pool = sorted((f for f in found[group] if sum(c.isalpha() for c in f[1]) >= 5), key=lambda f: int(f[0]))
            print(f"{group}: {len(pool)} in GeoNames")
            for k, f in enumerate(rnd.sample(pool, min(n, len(pool)))):
                lat, lon, turn = float(f[4]), float(f[5]), rnd.random() * 2 * math.pi
                me = (lat + 0.27 * math.sin(turn), lon + 0.27 * math.cos(turn) / math.cos(math.radians(lat)))
                texts = [(group, f[1])] + ([(group + ", one mistake", mistake(rnd, f[1]))] if k % 2 == 0 else [])
                for g, text in texts:
                    o.write("\t".join([g, "dev" if k % 4 < 2 else "test", text, f"{lat:.5f}", f"{lon:.5f}", f"{me[0]:.4f}", f"{me[1]:.4f}"]) + "\n")


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) == 3 else sys.exit(__doc__)
