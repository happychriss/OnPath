#!/usr/bin/python3
"""score.py RUN.tsv … – hits in row 1 / rows 1–3 / anywhere, per group."""
import csv, re, sys
from collections import defaultdict
for f in sys.argv[1:]:
    g = defaultdict(list)
    for r in csv.DictReader(open(f), delimiter="\t", quoting=csv.QUOTE_NONE): g[r["group"].split("-")[0] if r["group"].startswith("adresse-") and len(r["group"]) == 10 else r["group"]].append(r)
    print("==", f.split("/")[-1])
    for k, l in g.items():
        n = len(l); h = lambda c: sum(c(int(r["rank"])) for r in l); b = sorted(int(r["bytes"]) for r in l); m = sorted(float(r["ms1"]) + float(r["ms2"]) for r in l)
        ds = lambda r: [int(x) for x in re.findall(r" (\d+) m\)", r["top3"])]; near = sum(any(d <= 500 for d in ds(r)) for r in l); wrong = sum(bool(ds(r)) and ds(r)[0] > 10000 for r in l)
        print(f"{k:22} n={n:4}  1st {100*h(lambda x: x == 1)/n:4.0f}%  top3 {100*h(lambda x: 0 < x < 4)/n:4.0f}%  any {100*h(lambda x: x > 0)/n:4.0f}%  ≤500m {100*near/n:4.0f}%  1st>10km {100*wrong/n:3.0f}%  MB med {b[n//2]/1e6:.2f} p90 {b[n*9//10]/1e6:.2f}  areas {sum(int(r['cells']) for r in l)/n:.1f}  ms med {m[n//2]:.0f}")
