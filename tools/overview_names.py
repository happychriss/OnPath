#!/usr/bin/env python3
"""The local names of the world overview's towns (overview_merge.py; owner 2026-12-26 "the local name first", docs/i18n.md).

  tools/overview_names.py NE.sqlite OUT.tsv      # asks Wikidata (CC0), a few minutes; OUT: id \\t language \\t name

Natural Earth has a town's name in some 25 languages (from Wikidata, too), but does not say which one is spoken there, and Czech,
Danish, Romanian … are missing. So: the language of the country or region from the tables below, and the town's name in it from
Wikidata, by the id Natural Earth gives.

Kept as before (the app's language, no `name:latin`): a town of a country not in LANG_OF – the map's font has no glyphs for Arabic,
Chinese … (only Latin, Greek, Cyrillic: FontGlyphsTest), an empty label would be worse than an English one – or without a name there.
"""
import csv
import io
import re
import sqlite3
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

from local_names import other_script

# Natural Earth's name_<language> columns the overview uses
NE_LANGS = ("de", "en")
# language -> its countries (ISO 3166); en = Natural Earth's own name stands
LANG_OF = {country: lang for lang, countries in {
    "en": "US GB IE AU NZ CA ZA IN PH NG KE UG GH ZM ZW BW NA MW LS SZ SL LR GM JM GY BZ BS TT BB AG DM GD KN LC VC FJ PG SB VU TO WS SG "
          "MT MU SC GI IM FK KY TC BM GU AS VI MP SS RW",
    "de": "DE AT LI CH", "fr": "FR MC LU GF GP MQ RE YT NC PF CI SN CM CD CG GA BF ML NE TD CF TG BJ GN MG HT BI", "it": "IT SM VA",
    "es": "ES MX AR PE CL CO BO VE PY EC UY DO GT CU HN NI CR SV PA GQ PR", "pt": "PT BR AO MZ GW CV ST", "nl": "NL BE SR AW CW",
    "da": "DK", "fo": "FO", "nb": "NO SJ", "sv": "SE AX", "fi": "FI", "is": "IS", "et": "EE", "lv": "LV", "lt": "LT", "pl": "PL",
    "cs": "CZ", "sk": "SK", "hu": "HU", "sl": "SI", "hr": "HR", "bs": "BA ME", "sr": "RS", "mk": "MK", "sq": "AL XK", "el": "GR CY",
    "bg": "BG", "ro": "RO MD", "uk": "UA", "be": "BY", "ru": "RU", "kk": "KZ", "ky": "KG", "tg": "TJ", "mn": "MN", "tr": "TR",
    "az": "AZ", "uz": "UZ", "tk": "TM", "ca": "AD", "vi": "VN", "id": "ID", "ms": "MY BN", "sw": "TZ",
}.items() for country in countries.split()}
# (country, Natural Earth's adm1name) with another language than the country's
REGIONS = {**{("CH", r): "fr" for r in ("Genève", "Vaud", "Neuchâtel", "Valais", "Fribourg", "Jura")}, ("CH", "Ticino"): "it",
           **{("BE", r): "fr" for r in ("Liege", "Namur", "Hainaut", "Luxembourg", "Walloon Brabant")}, ("CA", "Québec"): "fr",
           ("ES", "Cataluña"): "ca", ("ES", "Islas Baleares"): "ca", ("ES", "Galicia"): "gl"}
# both languages on the sign, in the order OSM writes them ("Bolzano - Bozen")
TWO_ON_SIGN = {"Q239": ("fr", "nl"), "Q6526": ("it", "de")}


DISTRICT = re.compile(r"^(городской округ|Municipio de) ")  # Natural Earth's id is sometimes the district's, not the town's


def languages(qid, country, region):
    """The languages on the sign of a town, () = keep it as it is."""
    lang = REGIONS.get((country, region)) or LANG_OF.get(country)
    return TWO_ON_SIGN.get(qid) or ((lang,) if lang else ())


def drawable(name):
    """Only letters the map's font has: Latin, Greek, Cyrillic."""
    return all(not c.isalpha() or c < "\u0530" or "\u1e00" <= c < "\u2000" for c in name)


def read(path):
    """{(id, language): name} of the file main() wrote."""
    return {(q, lang): name for q, lang, name in (l.split("\t") for l in Path(path).read_text("utf-8").splitlines())}


def town_names(local, qid, country, region, ne, english):
    """The name attributes of an overview town (tools/local_names.py's rule; `name:latin` = it has its local name).
    [local]: read(); [ne]: language -> Natural Earth's name, [english]: its main one."""
    langs = languages(qid, country, region)
    name = english if langs == ("en",) else " - ".join(dict.fromkeys(filter(None, (local.get((qid, k)) for k in langs))))
    de = ne.get("de")
    if not name or not drawable(name):
        return {"name": english, **({"name_de": de} if de else {})}
    en = ne.get("en") or english
    if english == name and langs != ("en",) and not en.startswith(name):  # its main name is the local one: „København“
        english = en
    if en == name:  # „Plzeň“ in English, too – not the main one's „Pizen“
        english = name
    out = {"name": name, **({"name_de": de} if de and de != name and langs != ("de",) else {}),
           **({"name_en": english} if english != name else {})}
    if other_script(name):
        out["name:nonlatin"] = 1
    return {**out, "name:latin": english if other_script(name) else name}


def main(db, out):
    want = {}  # language -> ids
    for qid, country, region, land in sqlite3.connect(db).execute(
            "select wikidataid, iso_a2, adm1name, adm0name from ne_10m_populated_places"):
        for lang in languages(qid, "XK" if land == "Kosovo" else country, region) if qid else ():
            if lang != "en":
                want.setdefault(lang, set()).add(qid)
    rows = []
    for lang, ids in sorted(want.items()):
        ids = sorted(ids)
        for i in range(0, len(ids), 250):
            q = (f"SELECT ?i ?l WHERE {{ VALUES ?i {{ {' '.join('wd:' + x for x in ids[i:i + 250])} }} "
                 f"?i rdfs:label ?l . FILTER(LANG(?l) = \"{lang}\") }}")
            req = urllib.request.Request("https://query.wikidata.org/sparql", urllib.parse.urlencode({"query": q}).encode(),
                                         {"Accept": "text/csv", "User-Agent": "map-overview-names/1.0"})
            with urllib.request.urlopen(req, timeout=90) as r:
                rows += [(x["i"].rsplit("/", 1)[1], lang, DISTRICT.sub("", " ".join(x["l"].split())))
                         for x in csv.DictReader(io.StringIO(r.read().decode("utf-8")))]
            time.sleep(1)
    Path(out).write_text("".join("\t".join(r) + "\n" for r in sorted(rows)), "utf-8")
    print(f"{len(rows)} names of {sum(map(len, want.values()))} asked for, {len(want)} languages")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
