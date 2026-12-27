#!/usr/bin/env python3
"""Regions, countries and provinces from a small map of its own to the list of the index: python3 test/test_regions.py (needs osmium-tool)."""
import os
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, HERE)
from build_index import build_peaks, read_names


def tag(**t):
    code = lambda s: "".join(c if c.isalnum() and c.isascii() else f"%{ord(c):x}%" for c in s)
    return "T" + ",".join(f"{code(k.replace('__', ':'))}={code(v)}" for k, v in t.items())


nodes, ways, relations = [], [], []


def point(lat, lon, **t):
    nodes.append(f"n{len(nodes) + 1} v1 {tag(**t)} x{lon} y{lat}")
    return len(nodes)


def outline(lat, lon, **t):
    a, b, c, d = (point(lat + y, lon + x) for y, x in ((-.1, -.1), (-.1, .1), (.1, .1), (.1, -.1)))
    ways.append(f"w{len(ways) + 1} v1 T Nn{a},n{b},n{c},n{d},n{a}")
    relations.append(f"r{len(relations) + 1} v1 {tag(type='boundary', boundary='administrative', **t)} Mw{len(ways)}@outer")


point(42.6, 12.7, place="country", name="Italia", name__de="Italien", wikidata="Q38")
point(43.4, 11.1, place="state", name="Toscana", name__de="Toskana", wikidata="Q1273")
outline(43.4, 11.1, admin_level="4", name="Toscana", name__de="Toskana", wikidata="Q1273")  # the same once more
outline(43.5, 11.2, admin_level="4", name="Regione - Toscana", wikidata="Q1273")  # and written in another way
outline(43.3, 11.3, admin_level="6", name="Siena", short_name="SI", wikidata="Q16272")  # like its town: no goal of its own
outline(46.7, 11.4, admin_level="6", name="Bolzano - Bozen", alt_name="Alto Adige - Südtirol", wikidata="Q15111")
outline(46.8, 12.7, admin_level="6", name="Bezirk Lienz", alt_name="Osttirol", wikidata="Q1")
outline(50.4, -4.8, admin_level="6", name="Cornwall", wikidata="Q23148")
outline(47.0, 9.0, admin_level="6", name="Zone 7")  # nobody knows it
point(16.0, -24.0, place="country", name="Cabo Verde", name__de="Kap Verde", wikidata="Q1011")
point(47.3, 11.4, natural="mountain_range", name="Nordkette")

with tempfile.TemporaryDirectory() as d:
    with open(d + "/map.opl", "w") as f:
        f.write("\n".join(nodes + ways + relations) + "\n")
    subprocess.run(["osmium", "cat", "--no-progress", d + "/map.opl", "-o", d + "/map.osm.pbf"], check=True)
    subprocess.run([sys.executable, HERE + "/extract_osm.py", d + "/map.osm.pbf", d + "/IT.tsv"], check=True)
    with open(d + "/IT.places.tsv", "w", encoding="utf-8") as f:
        f.write("town\tSiena\t\t43.32\t11.33\t53000\ncity\tBolzano - Bozen\tBozen|Bolzano\t46.5\t11.35\t100000\ntown\tLienz\t\t46.83\t12.77\t12000\n")
    build_peaks(d, [d + "/IT.tsv"])
    cv = next(i for i in read_names(d + "/peaks.bin.gz") if i["name"] == "Cabo Verde")
    assert {"kap", "verden", "kapverden"} <= set(cv["words"]), cv["words"]  # as people say it
    found = sorted((i["kind"], i["name"]) for i in read_names(d + "/peaks.bin.gz"))
want = [("country", "Cabo Verde"), ("country", "Italia"), ("region", "Alto Adige / Südtirol"), ("region", "Cornwall"), ("region", "Osttirol"), ("region", "Toscana"), ("ridge", "Nordkette")]
assert found == want, found
print("ok")
