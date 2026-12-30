#!/usr/bin/env python3
"""Write down what the world overview was built from (tools/build_overview.sh).

  overview_sources.py PLANETILER_SOURCES_DIR PLANETILER_VERSION OUT.txt

GeoNames' files (the towns' local names, overview_names.py) lie in the folder "geonames" beside the others.

One line per source file: address, date, checksum. Date = the newest entry inside the zip (for a plain file its
own): the day the source was made, not the day it was downloaded. Fails when a source is missing – an overview without its sources is not published.
"""
import hashlib
import sys
import time
import zipfile
from pathlib import Path

SOURCES = [
    ("water-polygons-split-3857.zip", "https://osmdata.openstreetmap.de/download/water-polygons-split-3857.zip",
     "© OpenStreetMap contributors, ODbL 1.0"),
    ("natural_earth_vector.sqlite.zip", "https://naciscdn.org/naturalearth/packages/natural_earth_vector.sqlite.zip",
     "Natural Earth, public domain"),
    *((f"geonames/{n}", f"https://download.geonames.org/export/dump/{n}", "GeoNames, CC BY 4.0")
      for n in ("cities500.zip", "alternateNamesV2.zip", "countryInfo.txt")),
]


def line(path, url, licence):
    if path.suffix == ".zip":
        with zipfile.ZipFile(path) as z:
            y, m, d = max(i.date_time for i in z.infolist())[:3]
    else:
        y, m, d = time.gmtime(path.stat().st_mtime)[:3]
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return f"{url} {y:04}-{m:02}-{d:02} sha256:{h.hexdigest()} ({licence})"


def main(folder, planetiler, out):
    rows = [line(Path(folder) / name, url, licence) for name, url, licence in SOURCES]
    Path(out).write_text("\n".join(["# Sources of the OnPath world overview – written by tools/overview_sources.py",
                                    f"# Planetiler {planetiler}", *rows]) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(*sys.argv[1:])
