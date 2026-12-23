#!/usr/bin/python3
"""report.py RUNS_DIR – the check run by group and by what our data holds; each improvement on its own"""
import csv, re, sys
from collections import Counter, defaultdict
D = sys.argv[1] + "/"; read = lambda f: list(csv.DictReader(open(D + f + ".tsv"), delimiter="\t", quoting=3))
c = {r["id"]: r["state"] for r in read("ceiling-check")}
kind = lambda g: "Adresse" if g.startswith("adresse") else "Restaurant" if g.startswith("rest") else "Hotel/Museum/Rathaus"
top = lambda r: r["rank"] in ("1", "2", "3"); ds = lambda r: [int(x) for x in re.findall(r" (\d+) m\)", r["top3"])]
pct = lambda a, b: f"{100 * a / b:.0f} %" if b else "–"
print("| Lauf | Gruppe | Fragen (Gebiet gebaut) | Platz 1 | in den ersten 3 | davon in unseren Daten: gefunden | bis 500 m | 1. Zeile > 10 km daneben | Gebiete | MB Median / P90 |\n|---|---|---|---|---|---|---|---|---|---|")
for run in ("check-1-today", "check-2-split", "check-3-postcode", "check-4-neighbours", "check-5-list1000", "check-6-list500", "check-7-final"):
    try: rows = read(run)
    except FileNotFoundError: continue
    for k in ("Adresse", "Restaurant", "Hotel/Museum/Rathaus"):
        l = [r for r in rows if kind(r["group"]) == k and c.get(r["id"]) != "unbuilt"]; t = [r for r in l if c.get(r["id"]) == "there"]; b = sorted(int(r["bytes"]) for r in l); n = len(l)
        print(f"| {run} | {k} | {n} | {pct(sum(r['rank'] == '1' for r in l), n)} | {pct(sum(map(top, l)), n)} | {pct(sum(map(top, t)), len(t))} von {len(t)} | {pct(sum(any(d <= 500 for d in ds(r)) for r in l), n)} | {pct(sum(bool(ds(r)) and ds(r)[0] > 10000 for r in l), n)} | {sum(int(r['cells']) for r in l) / n:.1f} | {b[n // 2] / 1e6:.1f} / {b[n * 9 // 10] / 1e6:.1f} |")
rows = read("check-7-final"); g = defaultdict(list)
for r in rows:
    if r["group"].startswith("adresse") and c.get(r["id"]) != "unbuilt": g[r["group"][8:]].append(r)
print("\n| Land | Adressen | in den ersten 3 (100 m) | richtige Straße (500 m) | Hausnummer in unseren Daten |\n|---|---|---|---|---|")
for k, l in sorted(g.items()): print(f"| {k} | {len(l)} | {pct(sum(map(top, l)), len(l))} | {pct(sum(any(d <= 500 for d in ds(r)) for r in l), len(l))} | {pct(sum(c.get(r['id']) == 'there' for r in l), len(l))} |")
print("\nstates", Counter((kind(r["group"]), c.get(r["id"]), top(r)) for r in rows))
