#!/usr/bin/env python3
"""The world's towns for the place search (core search/TownList.kt), from GeoNames (https://www.geonames.org, CC BY 4.0).

  tools/build_towns.py DIR OUT      # DIR holds cities5000.zip, alternateNamesV2.zip, countryInfo.txt
                                    # from https://download.geonames.org/export/dump/

OUT: gzip of UTF-8 lines  name \\t de \\t en \\t it \\t others(|) \\t lat \\t lon \\t country \\t population
- name = GeoNames' main name; de / en / it only where they differ from it; others = the names in the country's own first
  three languages. A name that reads the same for the search (SearchText.normalize) is written once.
- Left out: parts of a town (PPLX), abandoned, destroyed and historical places.
The same input gives the same bytes (sorted, no time stamp); GeoNames changes daily, so tools/towns-sources.txt (written
here too) names the source files of the list in the repo: address, date and checksum. Do not name OUT *.gz: aapt unpacks such assets.
"""
import datetime, gzip, hashlib, io, re, sys, unicodedata, zipfile
from pathlib import Path

SKIP = {"PPLX", "PPLQ", "PPLH", "PPLW", "PPLCH"}


def norm(s):
    """SearchText.normalize."""
    s = s.lower().replace("ß", "ss").replace("æ", "ae").replace("ø", "o").replace("ł", "l")
    s = "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.category(c).startswith("M"))
    s = re.sub("['’`´]", "", s)
    return re.sub(r"[\W_]+", " ", s).strip()


def lines(archive, member):
    with zipfile.ZipFile(archive) as z, z.open(member) as f:
        for l in io.TextIOWrapper(f, "utf-8"):
            yield l.rstrip("\n").split("\t")


def main(src, out):
    src = Path(src)
    langs = {}
    for l in (src / "countryInfo.txt").read_text("utf-8").splitlines():
        if l and not l.startswith("#"):
            f = l.split("\t")
            langs[f[0]] = list(dict.fromkeys(x.split("-")[0] for x in f[15].split(",") if x))[:3]
    towns = {f[0]: f for f in lines(src / "cities5000.zip", "cities5000.txt") if f[7] not in SKIP}
    names = {}  # id -> language -> (rank, name): the preferred name, then GeoNames' main name, then the oldest entry
    for f in lines(src / "alternateNamesV2.zip", "alternateNamesV2.txt"):
        t = towns.get(f[1])
        if t is None or not (f[2] in ("de", "en", "it") or f[2] in langs.get(t[8], ())):
            continue
        preferred, short, colloquial, historic = ((f[i] if i < len(f) else "") == "1" for i in (4, 5, 6, 7))
        if colloquial or historic:
            continue
        rank = (not preferred, short, f[3] != t[1], int(f[0]))
        by = names.setdefault(f[1], {})
        if f[2] not in by or rank < by[f[2]][0]:
            by[f[2]] = (rank, f[3])
    clean = lambda s: re.sub(r"[\t\n|]", " ", s).strip()
    rows = []
    for i, t in towns.items():
        main_name, by = clean(t[1]), {k: clean(v[1]) for k, v in names.get(i, {}).items()}
        cols = [by.get(k, "") if by.get(k, "") != main_name else "" for k in ("de", "en", "it")]
        seen, others = {norm(x) for x in [main_name] + cols}, []
        for k in langs.get(t[8], ()):
            if k in by and norm(by[k]) and norm(by[k]) not in seen:
                seen.add(norm(by[k])); others.append(by[k])
        rows.append("\t".join([main_name, *cols, "|".join(others), f"{float(t[4]):.3f}", f"{float(t[5]):.3f}", t[8], t[14]]))
    rows.sort(key=lambda r: (r.split("\t")[7], r))
    data = ("\n".join(rows) + "\n").encode()
    Path(out).parent.mkdir(parents=True, exist_ok=True)
    Path(out).write_bytes(gzip.compress(data, 9, mtime=0))
    src_lines = ["# The source files of app/src/main/assets/search/towns.bin – written by tools/build_towns.py", "# GeoNames, CC BY 4.0"]
    for n in ("cities5000.zip", "alternateNamesV2.zip", "countryInfo.txt"):
        f = src / n
        day = datetime.datetime.fromtimestamp(f.stat().st_mtime, datetime.timezone.utc).date()
        src_lines.append(f"https://download.geonames.org/export/dump/{n} {day} sha256:{hashlib.sha256(f.read_bytes()).hexdigest()}")
    src_lines.append(f"towns.bin {len(rows)} towns sha256:{hashlib.sha256(Path(out).read_bytes()).hexdigest()}")
    (Path(__file__).parent / "towns-sources.txt").write_text("\n".join(src_lines) + "\n")
    print(f"{len(rows)} towns, {len(data)} bytes, packed {Path(out).stat().st_size}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
