#!/usr/bin/python3
"""Raw candidates for the search simulation from Wikidata (not from OpenStreetMap). wd_fetch.py OUTDIR"""
import csv, io, json, sys, time, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
out = Path(sys.argv[1])
CC = {"DE": ("Q183", "de"), "AT": ("Q40", "de"), "CH": ("Q39", "de"), "IT": ("Q38", "it"), "FR": ("Q142", "fr"), "NL": ("Q55", "nl"),
      "BE": ("Q31", "nl"), "PL": ("Q36", "pl"), "CZ": ("Q213", "cs"), "SI": ("Q215", "sl"), "DK": ("Q35", "da"),
      "ES": ("Q29", "es"), "PT": ("Q45", "pt"), "GB": ("Q145", "en"),
      "SE": ("Q34", "sv"), "NO": ("Q20", "no"), "GR": ("Q41", "el"), "HR": ("Q224", "hr"), "RO": ("Q218", "ro")}
KINDS = {"townhall": "Q543654", "hotel": "Q27686", "hut": "Q182676", "museum": "Q33506", "restaurant": "Q11707"}
NAMES = {"hut": "Q182676", "peak": "Q8502", "lake": "Q23397", "park": "Q46169", "village": "Q532", "hamlet": "Q5084"}
MUNI = {"DE": "Q262166", "AT": "Q667509", "CH": "Q70208", "IT": "Q747074", "FR": "Q484170", "CZ": "Q5153359", "ES": "Q2074737",
        "PT": "Q1131296", "NL": "Q2039348", "BE": "Q493522", "SI": "Q15221374", "PL": "Q3558970"}
def ask(job):
    name, q = job
    f = out / (name + ".csv")
    if f.exists() and f.stat().st_size > 10: return name, "cached"
    for t in range(3):
        try:
            r = urllib.request.Request("https://query.wikidata.org/sparql", urllib.parse.urlencode({"query": q}).encode(),
                                       {"User-Agent": "place-search-sim/0.1", "Accept": "text/csv"})
            b = urllib.request.urlopen(r, timeout=65).read(); f.write_bytes(b); return name, b.count(b"\n") - 1
        except Exception as e: err = str(e); time.sleep(3 + 5 * t)
    return name, "FAILED " + err
jobs = []
for cc, (q, l) in CC.items():
    lab = f'SERVICE wikibase:label {{ bd:serviceParam wikibase:language "{l},de,en". }}'
    for k, c in KINDS.items():
        jobs.append((f"addr-{k}-{cc}", f'SELECT ?i ?iLabel ?c ?a ?tLabel WHERE {{ {{ SELECT ?i ?c ?a ?t WHERE {{ ?i wdt:P31 wd:{c}; wdt:P17 wd:{q}; wdt:P6375 ?a; wdt:P625 ?c; wdt:P131 ?t. }} LIMIT 600 }} {lab} }}'))
    for k, c in NAMES.items():
        jobs.append((f"name-{k}-{cc}", f'SELECT ?i ?iLabel ?c ?tLabel ?p WHERE {{ {{ SELECT ?i ?c ?t ?p WHERE {{ ?i wdt:P31 wd:{c}; wdt:P17 wd:{q}; wdt:P625 ?c. OPTIONAL {{ ?i wdt:P131 ?t }} OPTIONAL {{ ?i wdt:P1082 ?p }} }} LIMIT 1500 }} {lab} }}'))
    if cc in MUNI:
        jobs.append((f"name-muni-{cc}", f'SELECT ?i ?iLabel ?c ?tLabel ?p WHERE {{ {{ SELECT ?i ?c ?t ?p WHERE {{ ?i wdt:P31 wd:{MUNI[cc]}; wdt:P625 ?c; wdt:P1082 ?p. OPTIONAL {{ ?i wdt:P131 ?t }} }} LIMIT 1500 }} {lab} }}'))
with ThreadPoolExecutor(4) as ex:
    for n, r in ex.map(ask, jobs): print(n, r, flush=True)
