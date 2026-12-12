"""copy_area.py: which areas a copy plans (a fake bucket – no network)."""
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import copy_area  # noqa: E402


class Fake:
    def __init__(self, objs):
        self.objs = dict(objs)

    def get(self, key):
        v = self.objs.get(key)
        return None if v is None else v.encode()

    def list(self, prefix):
        return sorted(k for k in self.objs if k.startswith(prefix))


class CopyAreaTest(unittest.TestCase):
    def test_germany_has_its_cells_and_packages(self):
        z10 = copy_area.tiles(10, copy_area.GERMANY)
        self.assertIn((10, 544, 355), z10)  # München
        self.assertTrue(708 <= len(z10) < 1100, len(z10))  # the box: more than the 708 built German cells (outside ones are skipped)
        self.assertIn((7, 68, 44), copy_area.tiles(7, copy_area.GERMANY))

    def test_plans_published_cells_only_and_skips_what_the_target_has(self):
        base = "cells/f2/10/544/355"
        src = Fake({f"{base}/current.json": json.dumps({"version": "v1"}), f"{base}/v1/manifest.json": "{}",
                    f"{base}/v1/a.pmtiles": "x", "cells/f2/10/545/355/current.json": json.dumps({"version": "v2"})})
        todo = copy_area.plan(src, Fake({}), (11.5, 48.1, 11.6, 48.2), [2])
        self.assertEqual([(base, "v1", [f"{base}/v1/a.pmtiles", f"{base}/v1/manifest.json"])], todo)
        # the target already names that version: nothing to do (the copy can run again)
        self.assertEqual([], copy_area.plan(src, Fake({f"{base}/current.json": json.dumps({"version": "v1"})}), (11.5, 48.1, 11.6, 48.2), [2]))


    def test_a_big_box_plans_from_one_listing_the_same(self):
        base = "cells/f2/10/544/355"
        src = Fake({f"{base}/current.json": json.dumps({"version": "v1"}), f"{base}/v1/manifest.json": "{}", f"{base}/v1/a.pmtiles": "x",
                    f"{base}/v0/old.pmtiles": "x", "cells/f2/10/1/1/current.json": json.dumps({"version": "v9"})})
        todo = copy_area.plan_listed(src, Fake({}), (11.5, 48.1, 11.6, 48.2), [2], jobs=2)
        self.assertEqual([(base, "v1", [f"{base}/v1/a.pmtiles", f"{base}/v1/manifest.json"])], todo)


if __name__ == "__main__":
    unittest.main()
