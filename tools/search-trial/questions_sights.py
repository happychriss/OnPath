#!/usr/bin/env python3
"""Well-known places to go for the question list, from Wikidata (https://www.wikidata.org, CC0) – not from the index's own data.

  questions_sights.py OUT.tsv      # format: questions.py

How well known a place is: the number of Wikipedias (and sisters) that write about it. A sample of every sort, so that the
many churches do not decide the result. Wikidata changes daily, so the list is drawn once and kept: questions-sights.tsv.
"""
import json
import math
import random
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

from questions import EUROPE, mistake

# sort → its classes in Wikidata, the fewest articles, how many questions
SORTS = {
    "castle": ("Q23413 Q751876 Q16560 Q57831 Q879050 Q17715832", 12, 50), "museum": ("Q33506 Q207694 Q17431399 Q16735822 Q588140 Q2087181", 12, 40),
    "church": ("Q2977 Q16970 Q163687 Q44613 Q160742 Q120560 Q56242215", 15, 40), "sight": ("Q4989906 Q570116 Q12518 Q839954 Q43501 Q194195 Q153562 Q12280 Q39715 Q82117", 15, 50),
    "stadium or airport": ("Q483110 Q1248784 Q1154710 Q644371", 15, 20), "hotel": ("Q27686", 3, 60),
}
ASK = """SELECT ?i ?c ?land WHERE {{ hint:Query hint:optimizer "None". ?i wdt:P31 wd:{of}. ?i wikibase:sitelinks ?n. FILTER(?n >= {least}) ?i wdt:P625 ?c. ?i wdt:P17 ?l. ?l wdt:P297 ?land.
FILTER NOT EXISTS {{ ?i wdt:P576 ?gone }} }}"""  # one class at a time and in this order, else it takes longer than Wikidata allows
NAMES = """SELECT ?i ?name WHERE {{ VALUES ?i {{ {items} }} ?i rdfs:label ?name FILTER(LANG(?name) = "{lang}") }}"""

def ask(query):
    url = "https://query.wikidata.org/sparql?format=json&query=" + urllib.parse.quote(query)
    for turn in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "place-search-question-list/1.0"}), timeout=90) as r:
                return json.load(r)["results"]["bindings"]
        except (OSError, ValueError) as e:
            said = [l for l in e.read().decode(errors="replace").splitlines() if "xception" in l][:1] if isinstance(e, urllib.error.HTTPError) else ""
            print(f"Wikidata, try {turn + 1}: {e} {said}", file=sys.stderr)
            time.sleep(30)
    sys.exit("Wikidata does not answer")


def main(out):
    rnd, seen = random.Random(20261226), set()
    with open(out, "w", encoding="utf-8") as o:
        for sort, (classes, least, count) in SORTS.items():
            found = {}
            for of in classes.split():
                for b in ask(ASK.format(of=of, least=least)):
                    v = {k: x["value"] for k, x in b.items()}
                    at = v["c"].removeprefix("Point(").removesuffix(")").split()
                    if v["land"] in EUROPE and len(at) == 2:
                        found.setdefault(v["i"].rsplit("/", 1)[1], (float(at[1]), float(at[0])))
                time.sleep(2)
            pool = sorted((i, at) for i, at in found.items() if i not in seen and 34 < at[0] < 71 and -25 < at[1] < 40)
            print(f"{sort}: {len(pool)} in Wikidata")
            some, names = rnd.sample(pool, min(count, len(pool))), {}
            for lang in ("en", "de"):  # the German name where there is one
                names |= {b["i"]["value"].rsplit("/", 1)[1]: b["name"]["value"] for b in ask(NAMES.format(items=" ".join("wd:" + i for i, _ in some), lang=lang))}
            group = "hotel" if sort == "hotel" else "sight"
            for k, (i, (lat, lon)) in enumerate(some):
                seen.add(i)
                name = names.get(i, "")
                if sum(c.isalpha() for c in name) < 5:
                    continue
                turn = rnd.random() * 2 * math.pi
                me = lat + 0.27 * math.sin(turn), lon + 0.27 * math.cos(turn) / math.cos(math.radians(lat))
                for g, text in [(group, name)] + ([(group + ", one mistake", mistake(rnd, name))] if k % 2 == 0 else []):
                    o.write("\t".join([g, "dev" if k % 4 < 2 else "test", text, f"{lat:.5f}", f"{lon:.5f}", f"{me[0]:.4f}", f"{me[1]:.4f}"]) + "\n")


if __name__ == "__main__":
    main(sys.argv[1]) if len(sys.argv) == 2 else sys.exit(__doc__)
