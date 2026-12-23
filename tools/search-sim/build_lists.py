#!/usr/bin/python3
"""Town lists of different sizes in TownList's format, same rules as build_towns.py on fix/place-search-towns-first.
build_lists.py GEONAMES_DIR(alternateNamesV2, countryInfo) SRC_DIR(cities*, allCountries) OUT_DIR"""
import gzip, re, sys, unicodedata, zipfile, io
from multiprocessing import get_context
Process = get_context("fork").Process
from pathlib import Path
G, S, O = map(Path, sys.argv[1:4])
SKIP = {"PPLX", "PPLQ", "PPLH", "PPLW", "PPLCH"}
EU = set("AD AL AT BA BE BG BY CH CY CZ DE DK EE ES FI FO FR GB GG GI GR HR HU IE IM IS IT JE LI LT LU LV MC MD ME MK MT NL NO PL PT RO RS SE SI SK SM UA VA XK".split())
def norm(s):
    s = s.lower().replace("ß", "ss").replace("æ", "ae").replace("ø", "o").replace("ł", "l")
    s = "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.category(c).startswith("M"))
    return re.sub(r"[\W_]+", " ", re.sub("['’`´]", "", s)).strip()
def lines(a, m):
    with zipfile.ZipFile(a) as z, z.open(m) as f:
        for l in io.TextIOWrapper(f, "utf-8"): yield l.rstrip("\n").split("\t")
langs = {}
for l in (G / "countryInfo.txt").read_text("utf-8").splitlines():
    if l and l[0] != "#":
        f = l.split("\t"); langs[f[0]] = list(dict.fromkeys(x.split("-")[0] for x in f[15].split(",") if x))[:3]
def build(name, towns):
    names = {}
    for f in lines(G / "alternateNamesV2.zip", "alternateNamesV2.txt"):
        t = towns.get(f[1])
        if t is None or not (f[2] in ("de", "en", "it") or f[2] in langs.get(t[8], ())): continue
        p, sh, co, hi = ((f[i] if i < len(f) else "") == "1" for i in (4, 5, 6, 7))
        if co or hi: continue
        rank = (not p, sh, f[3] != t[1], int(f[0])); by = names.setdefault(f[1], {})
        if f[2] not in by or rank < by[f[2]][0]: by[f[2]] = (rank, f[3])
    clean = lambda s: re.sub(r"[\t\n|]", " ", s).strip(); rows = []
    for i, t in towns.items():
        mn, by = clean(t[1]), {k: clean(v[1]) for k, v in names.get(i, {}).items()}
        cols = [by.get(k, "") if by.get(k, "") != mn else "" for k in ("de", "en", "it")]
        seen, oth = {norm(x) for x in [mn] + cols}, []
        for k in langs.get(t[8], ()):
            if k in by and norm(by[k]) and norm(by[k]) not in seen: seen.add(norm(by[k])); oth.append(by[k])
        rows.append("\t".join([mn, *cols, "|".join(oth), f"{float(t[4]):.3f}", f"{float(t[5]):.3f}", t[8], t[14]] + ([t[7]] if name == "nature" else [])))
    rows.sort(key=lambda r: (r.split("\t")[7], r)); d = ("\n".join(rows) + "\n").encode()
    (O / (name + ".bin")).write_bytes(gzip.compress(d, 9, mtime=0))
    print(name, len(rows), "rows,", round(len(d) / 1e6, 2), "MB raw,", round((O / (name + ".bin")).stat().st_size / 1e6, 2), "MB packed", flush=True)
def cities(n): build(n, {f[0]: f for f in lines((G if n == "cities5000" else S) / (n + ".zip"), n + ".txt") if f[7] not in SKIP})
NAT = {"MT", "MTS", "PK", "PKS", "PASS", "HUT", "HUTS", "LK", "LKS", "RSV", "PRK", "RESN", "RHSE", "FLLS", "CSTL"}
def full():
    ps, eu1, na = {}, {}, {}
    for f in lines(S / "allCountries.zip", "allCountries.txt"):
        if f[8] in EU:
            if f[6] == "P" and f[7] not in SKIP: ps[f[0]] = f
            elif f[7] in NAT: na[f[0]] = f
    a = [Process(target=build, args=x) for x in (("all-eu", ps), ("nature", na))]
    [x.start() for x in a]; [x.join() for x in a]
P = [Process(target=cities, args=(n,)) for n in ("cities5000", "cities1000", "cities500")] + [Process(target=full)]
[p.start() for p in P]; [p.join() for p in P]
