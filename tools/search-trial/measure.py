#!/usr/bin/env python3
"""Ask the trial's worker the same questions many times and print the times. Run it in Germany: measure.py https://…workers.dev"""
import json
import sys
import time
import urllib.parse
import urllib.request

QUESTIONS = ["Bozn", "Meraan", "Olive Hilden", "Restaurant Olive in Hilden", "Mittelstraße 40 Hilden", "Laurinstraße 5 Algund",
             "Rue des Clefs Colmar", "Insbruck"]


def ask(base, q, cold):
    url = f"{base.rstrip('/')}/search?" + urllib.parse.urlencode({"q": q, **({"cold": 1} if cold else {})})
    t = time.monotonic()
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "onpath-search-trial"}), timeout=30) as r:
        answer = json.load(r)
    return (time.monotonic() - t) * 1000, answer


def spread(values):
    v = sorted(values)
    return f"median {v[len(v) // 2]:.0f} ms, 9 of 10 under {v[min(len(v) - 1, len(v) * 9 // 10)]:.0f} ms"


def main(base):
    for cold in (True, False):
        total, waits, steps = [], {}, []
        for _ in range(5):
            for q in QUESTIONS:
                ms, a = ask(base, q, cold)
                total.append(ms)
                steps.append(len(a["trial"]["steps"]))
                for s in a["trial"]["steps"]:
                    waits.setdefault(s["name"], []).append(s["ms"])
                time.sleep(0.25)
        print("read everything again (as after a start)" if cold else "warm", f"– {len(total)} questions, at {a['trial']['colo']}")
        print("  whole answer with a new connection:", spread(total), "· steps at most", max(steps))
        for name, v in waits.items():
            print(f"  step {name}:", spread(v))
    for q in QUESTIONS:
        print(q, "→", [r["name"] for r in ask(base, q, False)[1]["rows"][:3]])


if __name__ == "__main__":
    main(sys.argv[1]) if len(sys.argv) == 2 else sys.exit(__doc__)
