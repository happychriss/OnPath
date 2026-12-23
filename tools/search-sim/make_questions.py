#!/usr/bin/python3
"""The fixed question lists, made BEFORE any run. make_questions.py WD_DIR ALL_EU_BIN OUT_DIR
Truth: Wikidata (P625) for the drawn ones, German/English Wikipedia coordinates for the hand-written ones; never OpenStreetMap."""
import csv, gzip, json, random, re, sys, unicodedata, urllib.parse, urllib.request
from collections import defaultdict
from math import radians, cos, hypot
from pathlib import Path
OLIVE = (51.16814, 6.93203, "NRW Liegenschaftskataster: Mittelstrasse 70, Hilden")
WD, EUF, OUT = map(Path, sys.argv[1:4]); R = random.Random(20261223)
def norm(s):
    s = s.lower().replace("ß", "ss").replace("ø", "o").replace("ł", "l").replace("æ", "ae")
    return re.sub(r"[\W_]+", " ", re.sub("['’`´]", "", "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c)[0] != "M"))).strip()
def dist(a, b, c, d): return 111195 * hypot(a - c, (b - d) * cos(radians(a)))
gn = defaultdict(list); grid = defaultdict(list)
for l in gzip.decompress(EUF.read_bytes()).decode().splitlines():
    f = l.split("\t"); grid[(int(float(f[5]) * 5), int(float(f[6]) * 5))].append((float(f[5]), float(f[6]), f[7]))
    for n in f[:4] + f[4].split("|"):
        if n: gn[norm(n)].append((float(f[5]), float(f[6])))
def rows(name):
    f = WD / (name + ".csv")
    if not f.exists(): return []
    seen, o = set(), []
    for r in csv.DictReader(f.open()):
        m = re.match(r"Point\((\S+) (\S+)\)", r["c"] or "")
        if not m or r["i"] in seen or re.match(r"Q\d+$", r["iLabel"] or "Q1"): continue
        seen.add(r["i"]); r["lon"], r["lat"] = map(float, m.groups()); r["q"] = r["i"].split("/")[-1]; o.append(r)
    R.shuffle(o); return o
def address(r):
    a = re.sub(r"\s+", " ", r["a"]).strip(" ,"); t = r["tLabel"]
    if len(a) > 70 or ";" in a or "/" in a or not re.search(r"[A-Za-zÀ-ž]{3}", a): return None
    pc = re.search(r"\b\d{4,5}\b[, ]+[A-Za-zÀ-ž]|\b\d{2}-\d{3}\b|\b\d{3} \d{2}\b|\b[A-Z]{1,2}\d\w? \d[A-Z]{2}\b", a)
    street = re.sub(r"\b\d{4,5}\b.*", "", a) if pc else a
    if not re.search(r"\b\d{1,3} ?[a-zA-Z]?\b", street) or re.search(r"\d+ ?[-–,+&] ?\d+", street) or a.count(",") > (3 if pc else 1): return None
    if pc: return a, True
    if not t or not any(dist(r["lat"], r["lon"], *p) < 15000 for p in gn.get(norm(t), [])): return None
    return (a if norm(t) in norm(a) else f"{a}, {t}"), False
def typo(s):
    ws = [m for m in re.finditer(r"[^\W\d_]{5,}", s)]; m = max(ws, key=lambda m: len(m.group())); i = R.randrange(m.start() + 1, m.end() - 1)
    return R.choice([s[:i] + s[i + 1:], s[:i] + s[i] + s[i:], s[:i] + s[i + 1] + s[i] + s[i + 2:] if s[i] != s[i + 1] else s[:i] + s[i + 1:]])
def cc_of(la, lo):
    c = [p for dy in (-1, 0, 1) for dx in (-1, 0, 1) for p in grid[(int(la * 5) + dy, int(lo * 5) + dx)]]
    return min(c, key=lambda p: dist(la, lo, p[0], p[1]))[2] if c else None
core, wide = [], []
def put(to, g, q, r, tol, src=None): to.append((g, q, r["lat"], r["lon"], tol, r.get("iLabel", q), src or "wikidata:" + r["q"]))
LOCAL, NET = ["ES", "PT", "GB"], ["DE", "AT", "CH", "IT", "FR", "NL", "BE", "PL", "CZ", "SI", "DK"]; NONE = ["SE", "NO", "GR", "HR", "RO"]
addr = {}
for cc in LOCAL + NET + NONE:
    l = []
    for k in ("hotel", "townhall", "hut", "museum"):
        n = 0
        for r in rows(f"addr-{k}-{cc}"):
            x = address(r)
            if x: r["text"], r["pc"], r["k"] = x[0], x[1], k; l.append(r); n += 1
            if n == 60: break
    R.shuffle(l); addr[cc] = l
for cc in NET + LOCAL:
    for r in addr[cc][:3 if cc in ("DE", "AT", "CH", "IT", "FR") else 2]: put(core, "adresse", r["text"], r, 100)
    for r in addr[cc][3:21]: put(wide, "adresse-" + cc if True else "", r["text"], r, 100)
for cc in ("DE", "AT", "CH", "IT", "FR", "ES", "NL", "GB"):
    if len(addr[cc]) < 6: print("few addresses", cc, len(addr[cc])); continue
    r = addr[cc][-1]; put(core, "adresse-ohne-ort", re.sub(r",?\s*\b\d{4,5}\b.*$", "", r["text"]) if r["pc"] else re.sub(r",[^,]*$", "", r["text"]), r, 100)
    put(core, "adresse-tippfehler", typo(addr[cc][-2]["text"]), addr[cc][-2], 100)
for cc in NONE:
    for r in addr[cc][:2]: put(core, "nicht-gebaut", r["text"], r, 100)
small, tiny = [], []
for cc in NET + LOCAL:
    m = [r for k in ("muni", "village") for r in rows(f"name-{k}-{cc}")]
    s = [r for r in m if r["p"] and 500 <= float(r["p"]) < 5000]; t = [r for r in m + rows(f"name-hamlet-{cc}") if (r["p"] and float(r["p"]) < 500)]
    h = [r for r in rows(f"name-hamlet-{cc}")]
    R.shuffle(s); R.shuffle(t)
    small += s[:1]; tiny += (t or h)[:1]
    for r in s[1:41]: put(wide, "dorf-500-5000", r["iLabel"], r, 2000)
    for r in t[1:31]: put(wide, "ort-unter-500", r["iLabel"], r, 2000)
    for r in h[:15]: put(wide, "weiler", r["iLabel"], r, 2000)
for r in small: put(core, "dorf-500-5000", r["iLabel"], r, 2000)
for r in tiny: put(core, "ort-unter-500", r["iLabel"], r, 2000)
for k, g, n, tol in (("hut", "huette", 8, 300), ("peak", "gipfel", 8, 300), ("lake", "see", 6, 1500), ("park", "park", 5, 15000)):
    l = [r for cc in (["DE", "AT", "CH", "IT", "FR", "SI", "ES", "GB", "PL", "CZ"]) for r in [x for x in rows(f"name-{k}-{cc}") if re.search(r"[A-Za-z]{3}", x["iLabel"])][:25]]
    R.shuffle(l)
    for r in l[:n]: put(core, g, r["iLabel"], r, tol)
    for r in l[n:]: put(wide, g, r["iLabel"], r, tol)
# restaurants with town: Wikivoyage entries (name, town, position by its writers), at most 2 per town, 7 per country in the core of 60+
vo = defaultdict(list); per = defaultdict(int)
v = [l.split("\t") for l in (WD / "voyage.tsv").read_text().splitlines()]; R.shuffle(v)
for x in v:
    la, lo = float(x[4]), float(x[5]); cc = cc_of(la, lo)
    if cc and per[x[2]] < 1 and not norm(x[2]) in norm(x[1]): per[x[2]] += 1; vo[cc].append({"iLabel": x[1], "t": x[2], "a": x[3], "lat": la, "lon": lo, "src": x[6].strip()})
print("restaurants per country", {k: len(l) for k, l in vo.items()})
for cc in NET + LOCAL:
    for r in vo[cc][:3]: put(core, "restaurant", f"{r['iLabel']}, {r['t']}", r, 300, r["src"])
    for r in vo[cc][3:13]: put(wide, "restaurant-" + cc, f"{r['iLabel']}, {r['t']}", r, 300, r["src"])
    n = 0
    for r in vo[cc][13:]: # the addresses as the travel guide writes them
        if re.search(r"\b\d{1,3} ?[a-zA-Z]?$", r["a"]) and "," not in r["a"].rsplit(" ", 1)[0].rstrip(",") and n < 6: n += 1; put(wide, "adresse-" + cc, f"{r['a']}, {r['t']}", r, 100, r["src"])
for q in ("Restaurant Olive in Hilden", "Olive Hilden", "Restaurant Olive Hilden"): put(core, "pflichtfall", q, {"lat": OLIVE[0], "lon": OLIVE[1], "iLabel": "Restaurant Olive"}, 300, OLIVE[2])
# hotels, museums and town halls by name with town
for cc in NET + LOCAL:
    for i, r in enumerate(addr[cc][30:36]):
        if r["tLabel"] and norm(r["tLabel"]) not in norm(r["iLabel"]) and any(dist(r["lat"], r["lon"], *p) < 15000 for p in gn.get(norm(r["tLabel"]), [])): put(core if i == 0 else wide, "poi-mit-ort", f"{r['iLabel']}, {r['tLabel']}", r, 300)
# hand-written: query -> Wikipedia article (language, title)
HAND = {"stadt": [("Hamburg",)*2, ("Wien",)*2, ("Lyon",)*2, ("Porto",)*2, ("Krakau",)*2, ("Göteborg",)*2, ("Edinburgh",)*2, ("Garmisch-Partenkirchen",)*2, ("Bruneck",)*2, ("Zermatt",)*2, ("Boston",)*2, ("Kapstadt",)*2, ("Queenstown", "Queenstown (Neuseeland)"), ("Kathmandu",)*2],
 "andere-sprache": [("Meran",)*2, ("Merano", "Meran"), ("Bozen",)*2, ("Bolzano", "Bozen"), ("Mailand",)*2, ("Milano", "Mailand"), ("Genève", "Genf"), ("Geneva", "Genf"), ("Praha", "Prag"), ("Warszawa", "Warschau"), ("Liège", "Lüttich"), ("Lüttich",)*2, ("København", "Kopenhagen"), ("Brixen",)*2, ("Bressanone", "Brixen"), ("Sterzing",)*2, ("Vipiteno", "Sterzing"), ("St. Ulrich in Gröden",)*2, ("Ortisei", "St. Ulrich in Gröden")],
 "umlaut": [("Zürich",)*2, ("Zurich", "Zürich"), ("Zuerich", "Zürich"), ("Koeln", "Köln"), ("Koln", "Köln"), ("Muenchen", "München"), ("Fuessen", "Füssen"), ("Malaga", "Málaga"), ("Lodz", "Łódź"), ("Aarhus",)*2, ("Århus", "Aarhus")],
 "ort-tippfehler": [("Oberstorf", "Oberstdorf"), ("Berchtesgarden", "Berchtesgaden"), ("Insbruck", "Innsbruck"), ("Garmich-Partenkirchen", "Garmisch-Partenkirchen"), ("Chamonnix", "Chamonix-Mont-Blanc"), ("Nürnbreg", "Nürnberg"), ("Salzbrug", "Salzburg"), ("Zermat", "Zermatt"), ("Grenobel", "Grenoble"), ("Barzelona", "Barcelona")],
 "mehrdeutig": [("Neustadt an der Weinstraße",)*2, ("Neustadt Weinstraße", "Neustadt an der Weinstraße"), ("Frankfurt", "Frankfurt am Main"), ("Frankfurt Oder", "Frankfurt (Oder)"), ("Freiburg", "Freiburg im Breisgau"), ("Rothenburg", "Rothenburg ob der Tauber"), ("Santiago de Compostela",)*2, ("Valencia",)*2, ("St. Johann in Tirol",)*2, ("Halle",  "Halle (Saale)")],
 "huette": [("Rotwandhaus",)*2, ("Höllentalangerhütte",)*2, ("Meraner Hütte",)*2, ("Knorrhütte",)*2, ("Refuge du Goûter", "Goûterhütte"), ("Rifugio Lagazuoi", "Rifugio Lagazuoi")],
 "gipfel": [("Zugspitze",)*2, ("Watzmann",)*2, ("Ortler",)*2, ("Triglav",)*2, ("Ben Nevis",)*2, ("Feldberg Schwarzwald", "Feldberg (Berg im Schwarzwald)")],
 "see": [("Königssee", "Königssee"), ("Lago di Braies", "Pragser Wildsee"), ("Eibsee",)*2, ("Lac d'Annecy", "Lac d’Annecy")],
 "park": [("Nationalpark Berchtesgaden",)*2, ("Nationalpark Eifel",)*2, ("Parc national des Écrins", "Nationalpark Écrins")]}
TOL = {"huette": 300, "gipfel": 300, "see": 3000, "park": 15000}
titles = sorted({t for l in HAND.values() for _, t in l}); pos = {}
for i in range(0, len(titles), 40):
    u = "https://de.wikipedia.org/w/api.php?" + urllib.parse.urlencode({"action": "query", "prop": "coordinates", "titles": "|".join(titles[i:i + 40]), "redirects": 1, "colimit": "max", "format": "json", "formatversion": 2})
    j = json.load(urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "place-search-sim/0.1"})))["query"]
    al = {x["to"]: x["from"] for k in ("redirects", "normalized") for x in j.get(k, [])}
    for p in j["pages"]:
        if p.get("coordinates"):
            c = p["coordinates"][0]; t = p["title"]
            while t: pos[t] = (c["lat"], c["lon"]); t = al.get(t) if al.get(t) not in pos else None
for g, l in HAND.items():
    for q, t in l:
        if t not in pos: print("no coordinates:", g, q, t); continue
        put(core, g, q, {"lat": pos[t][0], "lon": pos[t][1], "iLabel": t}, TOL.get(g, 3000 if g != "stadt" else 5000), "dewiki:" + t)
for n, l in (("questions-core", core), ("questions-wide", wide)):
    with (OUT / (n + ".tsv")).open("w") as f:
        f.write("# id\tgroup\tquery\tlat\tlon\ttolerance_m\twanted\tsource (truth; never OpenStreetMap)\n")
        for i, x in enumerate(l): f.write("\t".join([f"{n[10]}{i + 1}", *map(lambda v: re.sub(r"[\t\n]", " ", str(v)), x)]) + "\n")
    c = defaultdict(int)
    for x in l: c[x[0]] += 1
    print(n, len(l), dict(c))
