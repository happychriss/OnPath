"""Not for main: how many of the names that the index does not know stand in Wikidata (CC0) for a place near by."""
import collections, json, sys, time, urllib.parse, urllib.request
from build_index import normalize, words_of

rows = [l.rstrip("\n").split("\t") for l in open(sys.argv[1], encoding="utf-8")]
ids = sorted({i for r in rows for i in r[-1].split(",")})
names = {}
for k in range(0, len(ids), 50):
    url = "https://www.wikidata.org/w/api.php?" + urllib.parse.urlencode({"action": "wbgetentities", "format": "json", "props": "labels|aliases", "ids": "|".join(ids[k:k + 50])})
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "place-search-trial/1.0"}), timeout=60) as f:
        for i, e in json.load(f).get("entities", {}).items():
            names[i] = [(lang, v["value"]) for lang, v in e.get("labels", {}).items()] + [(lang, v["value"]) for lang, vs in e.get("aliases", {}).items() for v in vs]
    time.sleep(1)
print(len(ids), "ids,", len(names), "read, names each", sum(map(len, names.values())) / max(1, len(names)))
count, langs = collections.defaultdict(collections.Counter), collections.Counter()
for r in rows:
    q, qn = words_of(r[3]), normalize(r[3])
    hit = {lang for i in r[-1].split(",") for lang, n in names.get(i, ()) if normalize(n) == qn or q <= words_of(n)}
    count[r[0]]["found" if hit else "not found"] += 1
    if hit:
        count[r[0]]["found without ceb, sv"] += bool(hit - {"ceb", "sv"})
        count[r[0]]["found in en, de, fr, es, it, nl"] += bool(hit & {"en", "de", "fr", "es", "it", "nl", "mul", "en-gb"})
        langs.update(hit)
for c, v in count.items():
    print("WD", c, dict(v))
print("WD", langs.most_common(15))
