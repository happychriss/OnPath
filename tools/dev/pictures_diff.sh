#!/usr/bin/env bash
# Which newly taken website pictures differ from the ones on onpath.earth.
#   tools/dev/pictures_diff.sh <folder with the new PNGs> [--out <folder>] [--only <name,name>]
# The PNGs carry the website's source names (`D01-handy-leerer-plan-de.png`, the first two columns of help_shots.IMAGES
# in happychriss/onpath.earth). Each one goes through the website's own steps (scripts/help_shots.py: crop, 540 or
# 1200 wide, WebP quality 78) and is compared pixel by pixel with https://onpath.earth/assets/help/<name>-<lang>.webp.
# Output: one line per picture – gleich / geändert (how much) / neu (no picture on the website yet) / fehlt (the website
# names it, the folder has no PNG; a PNG no key names is „neu“ too). --out copies the PNGs of „geändert“ and „neu“ there. Needs gh, curl, Pillow.
# „gleich“ allows the WebP coder's own noise: mean difference < 2 and at most 60 pixels more than 40 off (a changed word
# is a few hundred).
set -euo pipefail
[ $# -ge 1 ] || { sed -n '2,/^set -euo/p' "$0" | sed '$d; s/^# \{0,1\}//'; exit 2; }
SRC=$1; shift; OUT=""; ONLY=""
while [ $# -gt 0 ]; do
  case $1 in --out) OUT=$2; shift 2 ;; --only) ONLY=$2; shift 2 ;; *) echo "unknown: $1" >&2; exit 2 ;; esac
done
[ -d "$SRC" ] || { echo "no folder: $SRC" >&2; exit 2; }
WORK=$(mktemp -d); trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/site" "$WORK/live"
# the website's picture list, read as data (only its assignments are run, never the module)
gh api repos/happychriss/onpath.earth/contents/help_shots.py --jq .content | base64 -d > "$WORK/site/help_shots.py"
python3 -I - "$SRC" "$WORK" "$OUT" "$ONLY" <<'EOF'
import ast, io, os, shutil, subprocess, sys
from pathlib import Path
from PIL import Image, ImageChops

src, work, out, only = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3], sys.argv[4]
tree = ast.parse((work / 'site/help_shots.py').read_text(encoding='utf-8'))
data = {}
def lit(v):
    try:
        return ast.literal_eval(v)
    except ValueError:
        return None
for node in tree.body:  # literal statements only: X = …, A, B = …, X['k'] = …, X.update(…)
    if isinstance(node, ast.Assign) and len(node.targets) == 1:
        t, v = node.targets[0], lit(node.value)
        if v is None:
            continue
        if isinstance(t, ast.Name):
            data[t.id] = v
        elif isinstance(t, ast.Tuple) and isinstance(v, tuple) and all(isinstance(e, ast.Name) for e in t.elts):
            data.update(zip((e.id for e in t.elts), v))
        elif isinstance(t, ast.Subscript) and isinstance(t.value, ast.Name) and t.value.id in data:
            data[t.value.id][lit(t.slice)] = v
    elif isinstance(node, ast.Expr) and isinstance(node.value, ast.Call):
        c = node.value.func
        if isinstance(c, ast.Attribute) and c.attr == 'update' and isinstance(c.value, ast.Name) and c.value.id in data:
            arg = lit(node.value.args[0]) if node.value.args else None
            if arg is not None:
                data[c.value.id].update(arg)
IMAGES, WIDTH = data['IMAGES'], data.get('WIDTH', 540)
WIDE, WIDE_MAX, TOP = set(data.get('WIDE', ())), data.get('WIDE_MAX', 1200), data.get('TOP', {})
pngs = {p.name: p for p in sorted(src.rglob('*.png'))}
wanted = set(only.split(',')) if only else None
if out:
    os.makedirs(out, exist_ok=True)

def site_look(png, name):
    im = Image.open(png).convert('RGB')
    if name in TOP:
        im = im.crop((0, 0, im.width, round(im.height * TOP[name])))
    target = min(WIDE_MAX, im.width) if name in WIDE else min(WIDTH, im.width)
    im = im.resize((target, round(im.height * target / im.width)), Image.LANCZOS)
    buf = io.BytesIO(); im.save(buf, 'WEBP', quality=78, method=6)
    return Image.open(io.BytesIO(buf.getvalue())).convert('RGB')

def live(dest):
    f = work / 'live' / dest
    r = subprocess.run(['curl', '-sf', '-o', str(f), f'https://onpath.earth/assets/help/{dest}'])
    return Image.open(f).convert('RGB') if r.returncode == 0 else None

def differ(new, old):
    hist = ImageChops.difference(new, old).convert('L').histogram()
    n = sum(hist)
    mean = sum(i * c for i, c in enumerate(hist)) / n
    far = sum(hist[41:]) / n
    count = sum(hist[41:])  # a changed word is a few hundred pixels – far below any share of the picture
    return None if mean < 2 and count <= 60 else f'{far:.2%} der Pixel ({count}), Mittel {mean:.1f}'

counts = {}
for name, (de_src, en_src, *_) in IMAGES.items():
    if wanted and name not in wanted:
        continue
    for lang, s in (('de', de_src), ('en', en_src)):
        if not s:
            continue
        dest = f'{name}-{lang}.webp'
        if s not in pngs:
            verdict = 'fehlt'
        else:
            new, old = site_look(pngs[s], name), live(dest)
            if old is None:
                verdict = 'neu'
            elif new.width != old.width or new.height < old.height:
                verdict = f'geändert (Größe {old.size[0]}×{old.size[1]} → {new.size[0]}×{new.size[1]})'
            else:
                # the website cut a Paparazzi picture to its content: compare the top part it kept
                cut = new.height > old.height
                v = differ(new.crop((0, 0, old.width, old.height)) if cut else new, old)
                verdict = ('gleich' + (' (oben, die Website hat das Bild unten beschnitten)' if cut else '')) if v is None else f'geändert ({v})'
            if out and verdict != 'gleich':
                shutil.copy(pngs[s], Path(out) / s)
        counts[verdict.split(' ')[0]] = counts.get(verdict.split(' ')[0], 0) + 1
        print(f'{dest:32} {s:50} {verdict}')
named = {x for v in IMAGES.values() for x in v[:2] if x}
for s in sorted(set(pngs) - named):  # a step the website does not use yet
    if wanted:
        break
    if out:
        shutil.copy(pngs[s], Path(out) / s)
    counts['neu'] = counts.get('neu', 0) + 1
    print(f'{"–":32} {s:50} neu (kein Schlüssel in help_shots.py)')
print(' · '.join(f'{k} {v}' for k, v in sorted(counts.items())))
EOF
