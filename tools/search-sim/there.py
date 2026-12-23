#!/usr/bin/python3
"""there.py RUN CEILING – the wanted thing is in our data, but not in rows 1-3"""
import csv, sys
c = {r["id"]: r for r in csv.DictReader(open(sys.argv[2]), delimiter="\t", quoting=3)}
for r in csv.DictReader(open(sys.argv[1]), delimiter="\t", quoting=3):
    if r["id"] in c and c[r["id"]]["state"] == "there" and r["rank"] not in ("1", "2", "3") and r["group"] != "adresse-ohne-ort": print(r["id"], r["query"], "| have:", c[r["id"]]["nearest"], "| town", r["town"], r["cells"], "|", r["top3"][:210])
