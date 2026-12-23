#!/usr/bin/python3
"""lsfail.py RUN.tsv GROUP-REGEX [N] – what failed (not in rows 1-3)"""
import csv, re, sys
l = [r for r in csv.DictReader(open(sys.argv[1]), delimiter="\t", quoting=3) if re.search(sys.argv[2], r["group"]) and r["rank"] not in ("1", "2", "3")]
for r in l[:int(sys.argv[3]) if len(sys.argv) > 3 else 999]: print(r["id"], r["rank"], r["query"], "| town", r["town"], "areas", r["cells"], "unbuilt", r["not_built"], "|", r["top3"][:170])
