#!/usr/bin/env python3
"""trim_base.sh's tile-join filters (format 2 base map) and the styles that read the base map's name lines.

Captain 2026-12-09 (street names in the voice): the name lines of path / track / cycleway / service stay in
"transportation_name" at z14 – additive, old apps must notice nothing: no style may draw them as labels (the map's trail
names come from overlays "trailnames"). Run: cd tools && python3 -m unittest test_trim_base
"""
import json
import os
import re
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)


def filters():
    """{layer: filter} of the -j argument in trim_base.sh, with the shell variables put in."""
    src = open(os.path.join(HERE, "trim_base.sh")).read()
    env = dict(re.findall(r"^([A-Z_]+)='(.*)'$", src, re.M))
    j = re.search(r'-j "(.*)"', src).group(1).replace('\\"', '"')
    j = re.sub(r"\$([A-Z_]+)", lambda m: env[m.group(1)], j)
    return json.loads(j)


def legacy(f, zoom, props, geom="LineString"):
    """Evaluates the legacy (tile-join -j) filter forms trim_base.sh uses."""
    op = f[0]
    if op == "all":
        return all(legacy(g, zoom, props, geom) for g in f[1:])
    key = f[1]
    val = zoom if key == "$zoom" else geom if key == "$type" else props.get(key)
    if op == "in":
        return val in f[2:]
    if op == "==":
        return val == f[2]
    if op == ">=":
        return val is not None and val >= f[2]
    raise ValueError(op)


def kept(layer, zoom, props, geom="LineString"):
    f = filters()[layer]
    assert f[0] == "none", f
    return not legacy(f[1], zoom, props, geom)


class TrimBaseTest(unittest.TestCase):
    def test_path_and_track_names_stay_at_z14(self):
        for cls, sub in (("path", "path"), ("path", "cycleway"), ("path", "footway"), ("track", None)):
            self.assertTrue(kept("transportation_name", 14, {"class": cls, "subclass": sub, "name": "Am Rotkamp"}), cls)
            # z13 as before (the overlay draws there; the voice reads z14)
            self.assertFalse(kept("transportation_name", 13, {"class": cls, "subclass": sub, "name": "Am Rotkamp"}), cls)
        for cls in ("service", "minor", "primary"):
            self.assertTrue(kept("transportation_name", 13, {"class": cls}), cls)
            self.assertTrue(kept("transportation_name", 14, {"class": cls}), cls)

    def test_lines_trimmed_as_before(self):
        for cls in ("path", "track", "minor", "service"):
            self.assertFalse(kept("transportation", 13, {"class": cls}), cls)
            self.assertFalse(kept("transportation", 14, {"class": cls}), cls)
            self.assertTrue(kept("transportation", 12, {"class": cls}), cls)
        self.assertTrue(kept("transportation", 14, {"class": "primary"}))
        self.assertFalse(kept("park", 14, {}, geom="Point"))

    def test_no_style_draws_path_or_track_names(self):
        """Every style the app ships (and the planner's copy of it) leaves out class path / track in its name labels."""
        styles = [os.path.join(ROOT, "app/src/main/assets/style/onpath.json"),
                  os.path.join(ROOT, "app/src/main/assets/style/f2/onpath.json")]
        for p in styles:
            s = json.load(open(p))
            labels = [ly for ly in s["layers"] if ly.get("source-layer") == "transportation_name" and ly["type"] == "symbol"]
            self.assertTrue(labels, p)
            for ly in labels:
                text = json.dumps(ly.get("filter"))
                if ly["id"] == "road-label":
                    self.assertIn('["!", ["in", ["get", "class"], ["literal", ["path", "track"', text, (p, ly["id"]))
                    self.assertIn('"ferry"', text, (p, ly["id"]))
                elif ly["id"] == "ferry-label":  # its line starts at the pier: placed after every sign, the landing's too
                    self.assertEqual(ly["filter"], ["==", ["get", "class"], "ferry"], p)
                    ids = [x["id"] for x in s["layers"]]
                    self.assertLess(ids.index("ferry-label"), min(i for i, x in enumerate(ids) if x.startswith("poi-")), p)
                else:  # road shields: only motorway / trunk / primary
                    self.assertNotIn('"path"', text, (p, ly["id"]))
                    self.assertNotIn('"track"', text, (p, ly["id"]))


if __name__ == "__main__":
    unittest.main()
