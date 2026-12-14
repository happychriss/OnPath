"""python3 -m unittest tools/dev/test_upload_maps_to_production.py – local folders instead of buckets."""
import hashlib
import json
import os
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


if __name__ == "__main__":
    unittest.main()
