#!/usr/bin/env python3
"""The local names of the world overview's towns (overview_merge.py; owner 2026-12-26 "the local name first", docs/i18n.md).

Natural Earth has a town's name in some 25 languages, but does not say which one is spoken there, and Czech, Danish, Romanian …
are missing. GeoNames (https://www.geonames.org, CC BY 4.0) has the languages of a country and the names in them; the two
are joined by name and place, else by Natural Earth's `geonameid` (Prague's is a town in Oklahoma, Veliko Tarnovo's the next
town). DIR holds cities500.zip, alternateNamesV2.zip and countryInfo.txt from
https://download.geonames.org/export/dump/ (as for build_towns.py).

Kept as before (the app's language, no `name:latin`): a town GeoNames does not know by such a name, and a name in letters the map's font has
no glyphs for (all but Latin, Greek and Cyrillic: FontGlyphsTest) – an empty label would be worse than an English one.
"""
from difflib import SequenceMatcher
from pathlib import Path

from build_towns import lines, norm
from local_names import other_script

# Natural Earth's name_<language> columns
NE_LANGS = ("ar", "bn", "de", "el", "en", "es", "fa", "fr", "he", "hi", "hu", "id", "it", "ja", "ko", "nl", "pl", "pt", "ru",
            "sv", "tr", "uk", "ur", "vi", "zh")
OWN_LETTERS = {"be", "bg", "el", "mk", "ru", "sr", "uk"}  # GeoNames has transcriptions under these, too
# regions (country.admin1 or country.admin1.admin2) that speak another language than their country's first one
REGIONS = {**{f"CH.{c}": ("fr",) for c in ("GE", "VD", "NE", "JU", "FR", "VS")}, "CH.TI": ("it",),
           "BE.WAL": ("fr",), "BE.VLG": ("nl",), "CA.10": ("fr",)}
CO_OFFICIAL = {"ES": ("ca", "gl", "eu")}  # the sign may be in one of these: GeoNames' main name says so („Lleida“)
# regions with both languages on the sign, in the order OSM writes them ("Bolzano - Bozen")
TWO_ON_SIGN = {"BE.BRU": ("fr", "nl"), "IT.17.BZ": ("it", "de")}


NEAR = 0.3  # degrees between Natural Earth's and GeoNames' point of one town


def drawable(name):
    """Only letters the map's font has: Latin, Greek, Cyrillic."""
    return all(not c.isalpha() or c < "\u0530" or "\u1e00" <= c < "\u2000" for c in name)


class LocalNames:
    """GeoNames' entries for the towns [wanted], {key: (geonameid, lat, lon, its names)}, with their names in the languages
    spoken there."""

    def __init__(self, src, wanted):
        src = Path(src)
        self.langs = {}  # country -> its languages; none = English is an official one, its towns keep Natural Earth's name
        for l in (src / "countryInfo.txt").read_text("utf-8").splitlines():
            if l and not l.startswith("#"):
                f = l.split("\t")
                spoken = f[15].split(",")
                self.langs[f[0]] = () if f"en-{f[0]}" in spoken else (spoken[0].split("-")[0], *CO_OFFICIAL.get(f[0], ()))
        self.town = self.joined(wanted, list(lines(src / "cities500.zip", "cities500.txt")))  # key -> GeoNames' line
        by_id = {t[0]: t for t in self.town.values()}
        self.names = {}  # id -> language -> [(rank, name)]
        for f in lines(src / "alternateNamesV2.zip", "alternateNamesV2.txt"):
            t = by_id.get(f[1])
            if t is None or f[2] not in self.spoken(t)[0]:
                continue
            preferred, short, colloquial, historic = ((f[i] if i < len(f) else "") == "1" for i in (4, 5, 6, 7))
            if not (colloquial or historic):
                rank = (f[2] in OWN_LETTERS and not other_script(f[3]), f[3] != t[1], not preferred, short, int(f[0]))
                self.names.setdefault(f[1], {}).setdefault(f[2], []).append((rank, f[3].strip()))

    @staticmethod
    def joined(wanted, cities):
        ids, grid = {f[0]: f for f in cities}, {}
        for f in cities:
            grid.setdefault((int(float(f[4]) // 1), int(float(f[5]) // 1)), []).append(f)

        def near(f, lat, lon):
            return abs(float(f[4]) - lat) < NEAR and abs(float(f[5]) - lon) < NEAR * 2
        out = {}
        for key, (gid, lat, lon, names) in wanted.items():
            names = {norm(n) for n in names}
            y, x = int(lat // 1), int(lon // 1)
            f = max((c for i in (-1, 0, 1) for j in (-1, 0, 1) for c in grid.get((y + i, x + j), ())
                     if near(c, lat, lon) and names & {norm(c[1]), norm(c[2])}), key=lambda c: int(c[14] or 0), default=None)
            g = ids.get(str(gid))
            if not f and g and near(g, lat, lon) and any(SequenceMatcher(None, norm(g[2]), n).ratio() > 0.6 for n in names):
                f = g
            if f:
                out[key] = f
        return out

    def spoken(self, t):
        """(the languages of town [t], both on its sign?)"""
        country, region = t[8], f"{t[8]}.{t[10]}"
        two = TWO_ON_SIGN.get(region) or TWO_ON_SIGN.get(f"{region}.{t[11]}")
        return (two, True) if two else (REGIONS.get(region) or self.langs.get(country, ()), False)

    def of(self, key, ne, english):
        """(local name, its language or None) of a town, None when unknown. [ne]: language -> Natural Earth's name, [english]:
        its main one."""
        t = self.town.get(key)
        if t is None:
            return None
        langs, two = self.spoken(t)
        if not langs:
            return english, None
        names = self.names.get(t[0], {})

        def named(lang):
            return ne.get(lang) or (min(names[lang])[1] if lang in names else None)
        if two:
            return " - ".join(dict.fromkeys(filter(None, map(named, langs)))) or t[1], None
        for lang in langs[1:]:
            if t[1] in (n for _, n in names.get(lang, ())):
                return t[1], lang
        name = named(langs[0])
        return (name, langs[0]) if name else (t[1], None)


def town_names(local, key, ne, english):
    """The name attributes of an overview town (tools/local_names.py's rule; `name:latin` = it has its local name)."""
    de = ne.get("de")
    if local and ne.get("en") and key in local.town and ne["en"] == local.town[key][1]:  # both say so: „Copenhagen“, not the main „København“
        english = ne["en"]
    found = local.of(key, ne, english) if local else None
    if not found or not drawable(found[0]):
        return {"name": english, **({"name_de": de} if de else {})}
    name, lang = found
    if ne.get("en") == name:  # „Plzeň“ in English, too – not the main one's „Pizen“
        english = name
    out = {"name": name, **({"name_de": de} if de and de != name and lang != "de" else {}),
           **({"name_en": english} if english != name else {})}
    if other_script(name):
        out["name:nonlatin"] = 1
    return {**out, "name:latin": english if other_script(name) else name}
