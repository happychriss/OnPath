# not for main: which extracts hold the missing areas (their outlines, .poly)
curl -fsS https://download.geofabrik.de/index-v1-nogeom.json | python3 -c '
import json, sys
for f in json.load(sys.stdin)["features"]:
    p = f["properties"]
    print("GEO", p["id"], p.get("parent"), ",".join(p.get("iso3166-1:alpha2", [])), p["urls"]["pbf"].split(".de/")[1])' | grep -iE "guadel|martin|guyan|mayot|reuni|carib|falk|georgia|central-america|bermuda|antarc|wallis|christmas|cocos|tuvalu|nauru|niue|tokelau|pitcairn| south-america|indian-ocean|france "
cat > points.txt <<'P'
AG 17.1 -61.8
AI 18.22 -63.05
AW 12.5 -69.97
BB 13.18 -59.55
BM 32.3 -64.78
BQ 12.18 -68.26
CW 12.17 -69
DM 15.42 -61.35
FK -51.8 -59.5
GD 12.1 -61.68
GF 4 -53
GP 16.2 -61.5
GS -54.4 -36.6
KN 17.3 -62.72
KY 19.3 -81.25
LC 13.9 -60.97
MF 18.07 -63.05
MQ 14.65 -61
MS 16.74 -62.19
PM 46.9 -56.3
SX 18.03 -63.07
TC 21.8 -72.0
TT 10.45 -61.3
VC 13.25 -61.2
VG 18.43 -64.62
RE -21.1 55.5
YT -12.8 45.15
IO -7.3 72.4
TF -49.3 69.5
BV -54.4 3.4
HM -53.1 73.5
P
for f in central-america/central-america south-america/south-america europe/france/france north-america/canada/canada north-america/north-america africa/africa asia/asia antarctica/antarctica europe/france/guadeloupe/guadeloupe europe/france/martinique/martinique europe/france/guyane/guyane europe/france/reunion/reunion europe/france/mayotte/mayotte north-america/canada/newfoundland-and-labrador/newfoundland-and-labrador; do
  sleep 1
  curl -fsS -o a.poly "https://download.geofabrik.de/$f.poly" || { echo "NO $f"; continue; }
  python3 - "$f" <<'P'
import sys
rings, r = [], None
for l in open("a.poly").read().split("\n")[1:]:
    v = l.split()
    if len(v) == 2: r.append((float(v[0]), float(v[1])))
    elif v and v[0] != "END": r = []; rings.append((not v[0].startswith("!"), r))
def inside(r, x, y):
    c = False
    for (a, b), (d, e) in zip(r, r[1:] + r[:1]):
        if (b > y) != (e > y) and x < (d - a) * (y - b) / (e - b) + a: c = not c
    return c
print("HAS", sys.argv[1], " ".join(c for c, la, lo in map(str.split, open("points.txt")) if any(k and inside(r, float(lo), float(la)) for k, r in rings)))
P
done
