#!/usr/bin/env python3
"""Generate core/.../poi/KindSigns.kt: the map's pictograms (tools/icons/, chosen in make_sprite.py KINDS) as SVG paths.

The lists (search, favourites, place card, POI details, the planner's search and map content) draw them sharp at any size, so a kind
looks the same there and on the map. Every pictogram is 15 x 15 and looks the same with the even-odd fill rule.

Run: python3 tools/make_kind_signs.py            write the file (after make_sprite.py, when a kind or pictogram changed)
"""
import ast
import html
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "core", "src", "main", "kotlin", "com", "onpath", "app", "poi", "KindSigns.kt")
# search-only kinds that are one of the map's kinds under another name (search/Place.kt SearchKinds)
SAME_AS = {"store": "shop"}
# kinds of the search only whose character a phone may draw as an emoji (♣, ⛴)
LISTS_ONLY = {"park": "custom-park", "ferry": "custom-ferry"}


def kinds():
    """KINDS of make_sprite.py, read without importing it (it needs cairosvg)."""
    for node in ast.parse(open(os.path.join(HERE, "make_sprite.py"), encoding="utf-8").read()).body:
        if isinstance(node, ast.Assign) and node.targets[0].id == "KINDS":
            return {k: icon for k, (_, icon) in ast.literal_eval(node.value).items() if icon}
    raise SystemExit("KINDS not found in make_sprite.py")


def path(icon):
    svg = open(os.path.join(HERE, "icons", icon + ".svg"), encoding="utf-8").read()
    if 'viewBox="0 0 15 15"' not in svg or "transform=" in svg or set(re.findall(r"<([a-z]+)", svg)) - {"svg", "path", "xml"}:
        raise SystemExit(f"{icon}.svg: only plain paths in a 15 x 15 view box are read")
    return " ".join(" ".join(html.unescape(d).split()) for d in re.findall(r'\sd="([^"]*)"', svg))


def main():
    by_icon = {}
    ks = kinds()
    ks.update({k: ks[of] for k, of in SAME_AS.items()})
    ks.update(LISTS_ONLY)
    for k, icon in ks.items():
        by_icon.setdefault(icon, []).append(k)
    rows = "\n".join('        %s -> "%s"' % (", ".join(f'"{k}"' for k in keys), path(icon)) for icon, keys in by_icon.items())
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(f'''package com.onpath.app.poi

/**
 * The pictogram the map draws for a kind, for the lists: search, favourites, place card, POI details, the planner. One SVG path in a
 * [SIZE] x [SIZE] box, filled even-odd, white on the kind's colour. **Generated** by `tools/make_kind_signs.py` from `tools/icons/`
 * (Maki, Temaki: CC0) – do not edit.
 */
object KindSigns {{
    const val SIZE = 15

    /** null = the map has no pictogram for [kind] (a town, a peak, an address …): its [PoiKind.glyph] is shown. */
    fun path(kind: String): String? = when (kind) {{
{rows}
        else -> null
    }}
}}
''')


if __name__ == "__main__":
    main()
