"""Which names of an OSM object the map data carries (owner 2026-12-26, "the local name first", docs/i18n.md "Place names"):

  name           the local name, as it stands on the signs
  name_de/_en    the name in an app language, only when it is another text than `name`
  name:nonlatin  1 when `name` is in another script and OSM has the name in Latin letters: `name:latin`

The app and the style choose from them (core search/PlaceNames.kt, make_style.py); without name_<language> the local name counts.
"""
import re

LANGS = ("de", "en")
LATIN = re.compile(r"[A-Za-zÀ-ɏḀ-ỿ]")


def other_script(name):
    """Has letters, and none of them Latin („Скопје“; a stop called „12“ is not in another script)."""
    return any(c.isalpha() for c in name) and not LATIN.search(name)


def latin_name(tags):
    """The name in Latin letters, as OSM has it, else None."""
    keys = sorted(t.k if hasattr(t, "k") else t for t in tags)
    for k in [k for k in keys if k.startswith("name:") and k.lower().endswith("-latn")] + ["int_name", "name:en", "name:de"]:
        v = (tags.get(k) or "").strip()
        if v and not other_script(v):
            return v
    return None


def local_names(tags, clean, own=None):
    """{name, name_de …} of an object's tags, {} without a name. [clean]: the text of one tag as shown, or a false value.
    [own]: the name in an app language where OSM has none (a trail: the first language of its sign)."""
    name = clean(tags.get("name"))
    named = {lang: clean(tags.get(f"name:{lang}")) or None for lang in LANGS}
    name = name or named["de"] or named["en"]
    if not name:
        return {}
    out = {"name": name}
    for lang in LANGS:
        v = named[lang] or own
        if v and v != name:
            out[f"name_{lang}"] = v
    latin = clean(latin_name(tags)) if other_script(name) else None
    if latin:
        out["name:nonlatin"], out["name:latin"] = 1, latin
    return out


def route_names(tags):
    """The names of a signed route as (key, value) pairs, () without one: whole, a route's " - " is no second language."""
    return tuple(local_names(tags, lambda n: (n or "").strip()).items())
