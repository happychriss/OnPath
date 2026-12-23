#!/usr/bin/python3
"""Restaurants with town, address and position from Wikivoyage (en, de) – travel-guide entries, not OpenStreetMap. voyage_fetch.py OUT.tsv"""
import json, re, sys, urllib.parse, urllib.request, random
from concurrent.futures import ThreadPoolExecutor
def api(l, **p):
    r = urllib.request.Request(f"https://{l}.wikivoyage.org/w/api.php?" + urllib.parse.urlencode({**p, "format": "json", "formatversion": 2}), headers={"User-Agent": "place-search-sim/0.1"})
    return json.load(urllib.request.urlopen(r, timeout=40))
C = {"en": ["Germany", "Austria", "Switzerland", "Italy", "France", "Netherlands", "Belgium", "Poland", "Czech Republic", "Slovenia", "Denmark", "Spain", "Portugal", "England", "Scotland", "Wales"],
     "de": ["Deutschland", "Österreich", "Schweiz", "Italien", "Frankreich", "Niederlande", "Belgien", "Polen", "Tschechien", "Slowenien", "Dänemark", "Spanien", "Portugal", "England", "Schottland"]}
def country(a):
    l, c = a; q = (f'hastemplate:Eat "{c}" insource:/lat *= *[0-9]/' if l == "en" else f'hastemplate:vCard "{c}" insource:"restaurant" insource:/lat *= *[0-9]/')
    out = []
    try: pages = api(l, action="query", generator="search", gsrsearch=q, gsrsort="random", gsrlimit=50, prop="revisions", rvprop="content", rvslots="main")["query"]["pages"]
    except Exception as e: print("failed", a, e); return out
    for p in pages:
        t = p["title"]; x = p["revisions"][0]["slots"]["main"]["content"]
        for m in re.finditer(r"\{\{\s*(eat|vCard)\b((?:[^{}]|\{\{[^{}]*\}\})*)\}\}", x, re.I):
            f = {k.strip().lower(): v.strip() for k, v in (s.split("=", 1) for s in re.split(r"\|(?![^\[]*\]\])", m.group(2)) if "=" in s)}
            if m.group(1).lower() == "vcard" and "restaurant" not in f.get("type", ""): continue
            try: la, lo = float(f.get("lat", "")), float(f.get("long", ""))
            except ValueError: continue
            n = re.sub(r"\[\[(?:[^|\]]*\|)?([^\]]*)\]\]|''+|<[^>]*>", r"\1", f.get("name", "")).strip()
            if n and re.search(r"[A-Za-z]{3}", n) and len(n) < 45 and 35 < la < 61 and -11 < lo < 25: out.append((c, n, t.split("/")[0].split(" (")[0], re.sub(r"\[\[|\]\]|''+|<[^>]*>|\t|\n", "", f.get("address", "")), la, lo, f"{l}wikivoyage:{t}"))
    return out
with ThreadPoolExecutor(3) as e: r = [x for y in e.map(country, [(l, c) for l in C for c in C[l]]) for x in y]
with open(sys.argv[1], "w") as f:
    for x in sorted(set(r)): f.write("\t".join(map(str, x)) + "\n")
print(len(r))
