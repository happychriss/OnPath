#!/usr/bin/python3
"""postcode list (GeoNames, CC BY 4.0): build_postal.py SRC_DIR OUT – cc, postcode, place, lat, lon"""
import gzip, sys, zipfile, io
from pathlib import Path
EU = set("AD AL AT BA BE BG BY CH CY CZ DE DK EE ES FI FO FR GG GI GR HR HU IE IM IS IT JE LI LT LU LV MC MD ME MK MT NL NO PL PT RO RS SE SI SK SM UA VA XK".split())
seen = {}
with zipfile.ZipFile(Path(sys.argv[1]) / "postal.zip") as z, z.open("allCountries.txt") as f:
    for l in io.TextIOWrapper(f, "utf-8"):
        c = l.rstrip("\n").split("\t")
        if c[0] in EU and c[9]: seen.setdefault((c[0], c[1].replace(" ", "").replace("-", "").split("CEDEX")[0], c[2]), (float(c[9]), float(c[10])))
one = {}
for (cc, pc, n), p in seen.items(): one.setdefault((cc, pc), []).append(p)
d = "\n".join(f"{cc}\t{pc}\t{n}\t{la:.3f}\t{lo:.3f}" for (cc, pc, n), (la, lo) in sorted(seen.items())).encode(); b = gzip.compress(d, 9, mtime=0); Path(sys.argv[2]).write_bytes(b)
e = gzip.compress("\n".join(f"{cc}\t{pc}\t{sum(x[0] for x in l)/len(l):.2f}\t{sum(x[1] for x in l)/len(l):.2f}" for (cc, pc), l in sorted(one.items())).encode(), 9)
print(len(seen), "rows packed", len(b) / 1e6, "MB;", len(one), "postcodes only, packed", len(e) / 1e6, "MB")
