#!/usr/bin/env python3
"""Which countries the search may answer alone: a table from the counted questions, and the map areas for src/coverage.js, which the captain reads before it is used.

  release.py HITS.txt COUNTRIES.tsv OUT.js      # HITS: what ask_questions.mjs printed for questions_world.py's list;
                                                  # COUNTRIES: written by build_index.py "towns" (needs numpy, scipy)
  release.py PHOTON.tsv COUNTRIES.tsv OUT.js 85   # the same questions put to Photon as well: a kind is released where this search has
                                                  # at least 85 of 100 of Photon's right answers. PHOTON: group, half, where the
                                                  # person is, questions, right here, right in Photon (first three rows; tabs)

A kind is released in a country when enough of its questions have the right answer in the first three rows, in every script asked;
otherwise the app keeps asking Photon for it there.
"""
import json
import re
import sys
from collections import defaultdict

from build_index import GERMAN_FIRST as EUROPE  # measured by itself with all the other question lists: every kind is released

LEAST = {"place": 95, "peak": 90, "address": 80, "poi": 80}  # of 100 (the captain, 2026-12-26)
KIND = {"town": "place", "village": "place", "peak": "peak", "address": "address", "restaurant": "poi"}
ENOUGH = 15  # questions: with fewer nothing is said about a country
# most names there are written in letters that the search does not know yet
UNREADABLE = set("AE AF BD BH BT DZ EG ER ET IL IN IQ IR JO KH KW LA LB LK LY MA MM MR MV NP OM PK PS QA SA SD SY TH TN YE AM GE".split())
STEP = 1  # degrees


def rates(path, which="all"):
    count = defaultdict(lambda: [0, 0])
    for line in open(path, encoding="utf-8"):
        m = re.match(rf"(?:dev|test)\s+{which}\s+(\w+), (\w\w)(, own script)?\s+30 km away\s+(\d+)\s+first\s+\d+ %\s+three\s+(\d+) %", line)
        if m:
            c = count[m[2], KIND[m[1]], bool(m[3])]
            c[0] += int(m[4])
            c[1] += round(int(m[4]) * int(m[5]) / 100)
    return count


def beside_photon(path):
    """The right answers of this search and of Photon, for the questions of the countries."""
    ours, photon = defaultdict(lambda: [0, 0]), defaultdict(lambda: [0, 0])
    for line in open(path, encoding="utf-8"):
        group, _, where, *n = line.rstrip("\n").split("\t")[:6]
        m = re.fullmatch(r"(\w+), ([A-Z]{2})(, own script)?", group)
        if m and m[1] in KIND and where == "30 km away":
            for c, right in ((ours, n[1]), (photon, n[2])):
                c[m[2], KIND[m[1]], bool(m[3])][0] += int(n[0])
                c[m[2], KIND[m[1]], bool(m[3])][1] += int(right)
    return ours, photon


def as_good_as(photon, share):
    return lambda key, n, right: 100 * right >= share * photon[key][1]


def good_enough(key, n, right):
    return 100 * right / n >= LEAST[key[1]]


def released(count, good=good_enough):
    out = defaultdict(set)
    for cc, kind in {k[:2] for k in count}:
        some = [((cc, kind, own), *count[cc, kind, own]) for own in (False, True) if (cc, kind, own) in count]
        if cc not in UNREADABLE and some[0][1] >= ENOUGH and all(good(key, n, right) for key, n, right in some if n >= ENOUGH):
            out[cc].add(kind)
    return out


def boxes(cells):
    """The cells as few rectangles as a simple way finds: rows of neighbours, then equal rows above each other."""
    runs, out = defaultdict(list), []
    for x, y in sorted(cells, key=lambda c: (c[1], c[0])):
        row = runs[y]
        if row and row[-1][1] == x:
            row[-1][1] = x + 1
        else:
            row.append([x, x + 1])
    open_ = {}
    for y in range(min(runs, default=0), max(runs, default=0) + 2):
        now = {tuple(r) for r in runs.get(y, ())}
        for r in [r for r in open_ if r not in now]:
            out.append([r[0] * STEP, open_.pop(r) * STEP, r[1] * STEP, y * STEP])
        for r in now:
            open_.setdefault(r, y)
    return sorted(out)


def main(hits, countries, out, share=None):
    import numpy as np
    from scipy.spatial import cKDTree
    if share:
        count, there = beside_photon(hits)
        may = released(count, as_good_as(there, float(share)))
    else:
        count, there = rates(hits), rates(hits, "in the data")
        may = released(count)
    cell = lambda v: "–" if not v[0] else f"{100 * v[1] / v[0]:.0f} % ({v[0]})"
    if share:
        print("| Land | Orte: wir / Photon | Gipfel | Adressen | Lokale | eigene Suche für |\n|---|---|---|---|---|---|")
    else:
        print("| Land | Orte | davon in den Daten | eigene Schrift | Gipfel | eigene Schrift | Adressen | Lokale | eigene Suche für |\n|---|---|---|---|---|---|---|---|---|")
    for cc in sorted({k[0] for k in count}):
        if share:
            both = [((count[cc, k, False]), there[cc, k, False]) for k in LEAST]
            v = [f"{ours[1]} / {photon[1]} von {ours[0]}" if ours[0] else "–" for ours, photon in both]
        else:
            v = [cell(count.get((cc, "place", False), (0, 0))), cell(there.get((cc, "place", False), (0, 0)))]
            v += [cell(count.get((cc, k, own), (0, 0))) for k, own in (("place", True), ("peak", False), ("peak", True), ("address", False), ("poi", False))]
        print(f"| {cc} | " + " | ".join(v) + f" | {', '.join(k for k in LEAST if k in may[cc]) or '–'} |")
    towns = [line.rstrip("\n").split("\t") for line in open(countries, encoding="utf-8")]
    towns = [(c, int(la) / 1e5, int(lo) / 1e5) for c, la, lo in towns if c]
    # a cell belongs to the countries of all towns in it, and an empty one to the country of the nearest town, up to 3 degrees away
    of = defaultdict(set)
    for c, la, lo in towns:
        of[int(lo // STEP), int(la // STEP)].add(c)
    tree = cKDTree([(la, lo) for _, la, lo in towns])
    grid = [(x, y) for x in range(-180 // STEP, 180 // STEP) for y in range(-60 // STEP, 84 // STEP) if (x, y) not in of]
    far, at = tree.query(np.array([((y + 0.5) * STEP, (x + 0.5) * STEP) for x, y in grid]), distance_upper_bound=3)
    for c, d, i in zip(grid, far, at):
        if np.isfinite(d):
            of[c].add(towns[i][0])
    may |= {c: set(LEAST) for c in EUROPE}
    same = defaultdict(list)  # the kinds that all countries of a cell have: its region
    for c, some in of.items():
        same[tuple(k for k in LEAST if all(k in may.get(x, ()) for x in some))].append(c)
    result = [{"kinds": list(kinds), "boxes": boxes(cells)} for kinds, cells in sorted(same.items()) if kinds]
    with open(out, "w", encoding="utf-8") as f:
        f.write("// Written by release.py from the counted questions. What this service knows itself, said in every answer to the app: where it need\n"
                "// not ask another search as well. Boxes: west, south, east, north; a cell on a border has only the kinds of all its countries.\n"
                "export const COVERAGE = [\n")
        for r in result:
            f.write(f"  {json.dumps(r, separators=(',', ':'))},\n")
        f.write("];\n")
    print("\nFlächen: " + ", ".join(f"{'+'.join(r['kinds'])} {len(r['boxes'])}" for r in result))


if __name__ == "__main__":
    main(*sys.argv[1:]) if len(sys.argv) in (4, 5) else sys.exit(__doc__)
