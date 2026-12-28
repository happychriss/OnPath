"""python3 -m unittest tools/dev/test_upload_maps_to_production.py – local folders instead of buckets."""
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import upload_maps_to_production as up  # noqa: E402


class Store(up.r2.LocalStore):
    def __init__(self, root):
        super().__init__(root)
        self.puts = []

    def put_file(self, key, path, *a):
        self.puts.append(key)
        super().put_file(key, path)

    def put_bytes(self, key, data, *a):
        self.puts.append(key)
        super().put_bytes(key, data)


def make(root, cell, data=b"map"):
    d = os.path.join(root, "cells/f2", *cell.split("-"))
    os.makedirs(os.path.join(d, "v1"))
    with open(os.path.join(d, "v1", "base.pmtiles"), "wb") as f:
        f.write(data)
    with open(os.path.join(d, "v1", "manifest.json"), "w") as f:
        json.dump({"files": [{"name": "base.pmtiles", "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}]}, f)
    with open(os.path.join(d, "current.json"), "w") as f:
        json.dump({"version": "v1"}, f)
    return d


class UploadTest(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.src, self.dst = os.path.join(t.name, "src"), Store(os.path.join(t.name, "dst"))

    def run_it(self, write=True):
        return up.run(self.dst, self.src, write, log=lambda m: None, workers=1)

    def test_files_then_manifest_then_current(self):
        make(self.src, "10-1-2")
        self.assertEqual(0, self.run_it())
        self.assertEqual([f"cells/f2/10/1/2/{n}" for n in ("v1/base.pmtiles", "v1/manifest.json", "current.json")], self.dst.puts)

    def test_dry_run_writes_nothing(self):
        make(self.src, "10-1-2")
        self.assertEqual(0, self.run_it(write=False))
        self.assertEqual([], self.dst.puts)

    def test_an_area_already_there_stays(self):
        make(self.src, "10-1-2")
        self.dst.put_bytes("cells/f2/10/1/2/current.json", b'{"version": "other"}')
        self.dst.puts.clear()
        self.assertEqual(0, self.run_it())
        self.assertEqual([], self.dst.puts)

    def test_a_broken_area_is_not_published_and_the_rest_goes_on(self):
        with open(os.path.join(make(self.src, "10-1-2"), "v1", "base.pmtiles"), "wb") as f:
            f.write(b"bad")
        make(self.src, "10-1-3")
        self.assertEqual(1, self.run_it())
        self.assertIsNone(self.dst.head("cells/f2/10/1/2/current.json"))
        self.assertIsNotNone(self.dst.head("cells/f2/10/1/3/current.json"))

    def test_resume_skips_files_already_uploaded(self):
        make(self.src, "10-1-2")
        self.dst.put_bytes("cells/f2/10/1/2/v1/base.pmtiles", b"map")
        self.dst.puts.clear()
        self.assertEqual(0, self.run_it())
        self.assertEqual(["cells/f2/10/1/2/v1/manifest.json", "cells/f2/10/1/2/current.json"], self.dst.puts)


class UpdatePlacesTest(unittest.TestCase):
    """A places-only version beside the published one: production has v1, the PC built v2 (pois) from it."""
    AREA, P = ("10", "1", "2"), "cells/f2/10/1/2/"

    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.src, self.dst, self.notes = os.path.join(t.name, "src"), Store(os.path.join(t.name, "dst")), []
        self.put_version(self.dst.root, "v1", {"base.pmtiles": b"map", "pois.geojson": b"old"})
        self.put_version(self.src, "v2", {"base.pmtiles": b"map", "pois.geojson": b"new"}, reused_from="v1")
        os.remove(os.path.join(self.src, self.P, "v2/base.pmtiles"))

    def put_version(self, root, v, files, **more):
        d = os.path.join(root, self.P, v)
        os.makedirs(d)
        for n, data in files.items():
            with open(os.path.join(d, n), "wb") as f:
                f.write(data)
        with open(os.path.join(d, "manifest.json"), "w") as f:
            json.dump({"cell": "10-1-2", "version": v, "files": [
                {"name": n, "size": len(b), "sha256": hashlib.sha256(b).hexdigest()} for n, b in files.items()], **more}, f)
        with open(os.path.join(root, self.P, "current.json"), "w") as f:
            json.dump({"version": v}, f)

    def update(self, write=True):
        return up.update_area(self.dst, self.src, self.AREA, write, self.notes.append)[0]

    def test_new_places_the_rest_copied_and_the_way_back(self):
        self.assertEqual("updated", self.update(write=False))
        self.assertEqual(([], []), (self.dst.puts, self.notes))
        self.assertEqual("updated", self.update())
        self.assertEqual([self.P + n for n in ("v2/pois.geojson", "v2/manifest.json", "current.json")], self.dst.puts)
        self.assertEqual((b"map", b"new", b"old"), tuple(self.dst.get_bytes(self.P + n) for n in (
            "v2/base.pmtiles", "v2/pois.geojson", "v1/pois.geojson")))
        self.assertEqual("there", self.update())
        line = {"area": "10-1-2", "from": "v1", "to": "v2"}
        self.assertEqual([line], self.notes)
        self.assertEqual("back", up.rollback_area(self.dst, line, True)[0])
        self.assertEqual("v1", up.shown(self.dst, self.P))
        self.assertEqual("there", up.rollback_area(self.dst, line, True)[0])

    def test_an_area_rebuilt_meanwhile_stays_both_ways(self):
        self.put_version(self.dst.root, "v3", {"base.pmtiles": b"newer", "pois.geojson": b"x"})
        self.assertEqual("changed", self.update())
        self.assertEqual("changed", up.rollback_area(self.dst, {"area": "10-1-2", "from": "v1", "to": "v2"}, True)[0])
        self.assertEqual([], self.dst.puts)

    def test_a_kept_file_that_is_not_the_published_one_publishes_nothing(self):
        p = os.path.join(self.src, self.P, "v2/manifest.json")
        with open(p) as f:
            m = json.load(f)
        m["files"][0]["sha256"] = "0" * 64
        with open(p, "w") as f:
            json.dump(m, f)
        with self.assertRaises(ValueError):
            self.update()
        self.assertEqual(([], "v1"), (self.dst.puts, up.shown(self.dst, self.P)))

    def test_only_the_published_manifest_here_is_not_built_yet(self):
        os.remove(os.path.join(self.src, self.P, "v2/pois.geojson"))
        self.assertEqual("unbuilt", self.update())

    def test_the_target_is_the_one_the_credentials_name(self):
        self.assertEqual(up.target_bucket("production", {}), "onpath-maps-production")
        self.assertEqual(up.target_bucket("test", {"R2_BUCKET": "onpath-maps-test"}), "onpath-maps-test")
        for target, env in [("production", {"R2_BUCKET": "onpath-maps-test"}), ("test", {}), ("test", {"R2_BUCKET": "onpath-maps-production"})]:
            with self.assertRaises(ValueError):
                up.target_bucket(target, env)

    def test_writing_to_production_still_needs_the_flag_and_test_refuses_it(self):
        tool = up.__file__
        for args in (["d", "--update-places", "--journal", "j", "--write"], ["d", "--target", "test"],
                     ["d", "--target", "test", "--update-places", "--journal", "j", "--write", up.CONFIRM_FLAG]):
            r = subprocess.run([sys.executable, tool, *args], capture_output=True, text=True, env={"PATH": os.environ["PATH"]})
            self.assertEqual(r.returncode, 2, r.stderr)


if __name__ == "__main__":
    unittest.main()
