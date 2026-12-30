"""Offline tests for the cloud builder helpers: cd tools/cloud && python3 -m unittest -v test_cloud"""
import datetime
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import job_build  # noqa: E402
import osm_sources  # noqa: E402
import r2  # noqa: E402
import src_objects  # noqa: E402
from cells import buffered_bbox, cell_bbox  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
INDEX = os.path.join(HERE, "testdata", "geofabrik-index-subset.json")


class SigV4(unittest.TestCase):
    def test_signing_key_aws_example(self):
        # AWS docs "Examples of how to derive a signing key"
        k = r2.signing_key("wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY", "20120215", "us-east-1", "iam")
        self.assertEqual(k.hex(), "f4780e2d9f65fa895f9c67b32ce1baf0b0d8a43505a000a1a9e090d414db404d")

    def test_s3_get_object_aws_example(self):
        # AWS S3 docs "Signature Calculations for the Authorization Header" – GET Object example
        h = r2.sign("GET", "https://examplebucket.s3.amazonaws.com/test.txt", {"Range": "bytes=0-9"},
                    r2.EMPTY_SHA256, "AKIAIOSFODNN7EXAMPLE", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
                    region="us-east-1", now=datetime.datetime(2013, 5, 24, tzinfo=datetime.timezone.utc))
        self.assertIn("SignedHeaders=host;range;x-amz-content-sha256;x-amz-date", h["authorization"])
        self.assertTrue(h["authorization"].endswith(
            "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"), h["authorization"])

    def test_endpoint_eu_jurisdiction_by_default(self):
        # our buckets were created with EU jurisdiction: only the .eu. endpoint reaches them
        self.assertEqual(r2.endpoint_from_env({"R2_ACCOUNT_ID": "abc123"}),
                         "https://abc123.eu.r2.cloudflarestorage.com")
        self.assertEqual(r2.endpoint_from_env({"R2_ACCOUNT_ID": "abc123", "R2_JURISDICTION": "default"}),
                         "https://abc123.r2.cloudflarestorage.com")
        self.assertEqual(r2.endpoint_from_env({"R2_ACCOUNT_ID": "x", "R2_ENDPOINT": "http://localhost:9000/"}),
                         "http://localhost:9000")
        s = r2.from_env({"R2_ACCOUNT_ID": "abc123", "R2_BUCKET": "onpath-maps-test",
                         "R2_ACCESS_KEY_ID": "k", "R2_SECRET_ACCESS_KEY": "s"})
        self.assertEqual(s._url("a/b.json"), "https://abc123.eu.r2.cloudflarestorage.com/onpath-maps-test/a/b.json")

    def test_wrangler_toml_buckets_are_eu(self):
        with open(os.path.join(HERE, "worker", "wrangler.toml")) as f:
            toml = f.read()
        for b in ("onpath-maps-test", "onpath-maps-production"):
            self.assertIn(f'bucket_name = "{b}"\njurisdiction = "eu"', toml)

    def test_local_store_refuses_escape(self):
        with tempfile.TemporaryDirectory() as d:
            s = r2.LocalStore(d)
            s.put_bytes("status/f1/a.json", b"{}")
            self.assertEqual(s.get_bytes("status/f1/a.json"), b"{}")
            self.assertIsNone(s.get_bytes("status/f1/missing.json"))
            with self.assertRaises(ValueError):
                s.put_bytes("../x", b"")


class Cells(unittest.TestCase):
    def test_parse(self):
        self.assertEqual(job_build.parse_cells("10-543-361, 10/544/361 10-543-361"), [(10, 543, 361), (10, 544, 361)])
        for bad in ("11-1-1", "10-1024-1", "abc", "7-128-1", "9-1-1"):
            with self.assertRaises(ValueError):
                job_build.parse_cells(bad)

    def test_parse_region_package(self):
        # region packages (z7, map-cells.md) go through the same job
        self.assertEqual(job_build.parse_cells("7-66-42 10-531-342 7/66/43"), [(7, 66, 42), (10, 531, 342), (7, 66, 43)])

    def test_bbox_on_the_prime_meridian_and_equator_has_no_exponent(self):
        # field bug 7-63-42 (England, east edge 0°): --inset printed the east edge as "-1e-07"; Python 3.12's
        # argparse (job image) takes that for an option, so build_hillshade.py --bbox got 3 values ("Build step
        # 'shade' failed"). Every negative value must look like a number to argparse 3.12: -digits[.digits]
        import re
        neg_number = re.compile(r"^-\d+$|^-\d*\.\d+$")  # argparse 3.12.3 _negative_number_matcher
        cells_py = os.path.join(HERE, "..", "cells", "cells.py")
        for z, x, y in ((7, 63, 42), (7, 64, 42), (7, 66, 63), (7, 66, 64), (10, 511, 340), (10, 512, 340)):
            for extra in ([], ["--inset"], ["--buffer-km", "10"], ["--ring-z12", "--inset"]):
                out = subprocess.run([sys.executable, cells_py, "bbox", str(z), str(x), str(y)] + extra,
                                     check=True, capture_output=True, text=True).stdout.strip()
                vals = out.split(",")
                self.assertEqual(len(vals), 4, out)
                for v in vals:
                    self.assertNotIn("e", v.lower(), (z, x, y, extra, out))
                    if v.startswith("-"):
                        self.assertRegex(v, neg_number, (z, x, y, extra, out))
                b = cell_bbox(z, x, y)
                if extra == ["--inset"]:  # the values are unchanged, only written without an exponent
                    self.assertEqual([float(v) for v in vals],
                                     [b[0] + 1e-7, b[1] + 1e-7, b[2] - 1e-7, b[3] - 1e-7])
                if extra == []:
                    self.assertEqual([float(v) for v in vals], list(b))

    def test_package_routes_only_long_distance(self):
        import package_routes as pr
        self.assertEqual(pr.route_of({"type": "route", "route": "bicycle", "network": "icn", "ref": "EV15",
                                      "name": "Rheinradweg", "name:de": "Rheinradweg (DE)"}),
                         ("bike", 4, "EV15", (("name", "Rheinradweg"), ("name_de", "Rheinradweg (DE)"))))
        self.assertEqual(pr.route_of({"type": "route", "route": "foot", "network": "iwn", "name:de": "Fernweg"})[3], (("name", "Fernweg"),))
        self.assertEqual(pr.route_of({"type": "route", "route": "foot", "network": "nwn", "name": "Rheinsteig"})[:2],
                         ("hike", 3))
        for tags in ({"type": "route", "route": "bicycle", "network": "rcn"},      # regional: z11+ from the cells
                     {"type": "route", "route": "hiking", "network": "lwn"},
                     {"type": "route", "route": "bicycle", "network": "ncn", "network:type": "node_network"},
                     {"type": "route", "route": "mtb", "network": "ncn"},          # no MTB band in the style
                     {"type": "route", "route": "road", "network": "e-road"},
                     {"type": "multipolygon", "route": "bicycle", "network": "icn"}):
            self.assertIsNone(pr.route_of(tags), tags)

    def test_pinned_source(self):
        # the mechanism stays; sources.json pins nothing (owner: South Tyrol uses the automatic choice)
        with open(os.path.join(HERE, "sources.json")) as f:
            real = json.load(f)
        self.assertEqual(real["sources"], [])
        self.assertNotIn("max_downloads_per_day", real)
        self.assertIsNone(osm_sources.pick_pinned(real, cell_bbox(10, 543, 361)))
        src = {"sources": [{"id": "pin", "url": "u", "cover": [[10.55, 46.20, 11.95, 46.85]]}]}
        self.assertEqual(osm_sources.pick_pinned(src, cell_bbox(10, 543, 361))["id"], "pin")  # Meran
        self.assertIsNone(osm_sources.pick_pinned(src, cell_bbox(10, 536, 360)))             # Swiss side


class SourceSelection(unittest.TestCase):
    """Extract choice for cell + 5 km on a subset of the real Geofabrik index (testdata/, 2026-10-21)."""
    regions = osm_sources.load_index(INDEX)

    def ids(self, x, y):
        return [r.id for r in osm_sources.select(self.regions, buffered_bbox(cell_bbox(10, x, y), 5))]

    def test_index_flags(self):
        by = {r.id: r for r in self.regions}
        self.assertTrue(by["austria"].leaf and by["austria"].country)
        self.assertTrue(by["nord-est"].leaf and by["nord-est"].country)      # italy has the ISO code
        self.assertFalse(by["italy"].leaf)
        self.assertFalse(by["alps"].country)                                  # special extract, never a leaf choice
        self.assertTrue(by["us"].leaf)                                        # states' parent is north-america ...

    def test_inside_one_country_leaf(self):
        self.assertEqual(self.ids(544, 361), ["nord-est"])      # Bozen
        self.assertEqual(self.ids(545, 362), ["nord-est"])      # Dolomites
        self.assertEqual(self.ids(547, 358), ["austria"])       # Kitzbühel
        self.assertEqual(self.ids(558, 355), ["austria"])       # Vienna
        self.assertEqual(self.ids(536, 358), ["switzerland"])   # Zürich
        self.assertEqual(self.ids(534, 361), ["switzerland"])   # Grindelwald
        self.assertEqual(self.ids(539, 361), ["switzerland"])   # Davos
        self.assertEqual(self.ids(302, 377), ["us/new-york"])   # Albany: the state, not the whole "us"

    def test_border_cells_take_the_leaves_smallest_first(self):
        # documented choice: the country leaves the buffered cell touches, cut one by one and merged (no alps/dach)
        self.assertEqual(self.ids(543, 361), ["nord-est", "austria"])     # Meran: 5 km reach the Ötztal ridge
        self.assertEqual(self.ids(544, 359), ["nord-est", "austria"])     # Innsbruck: buffer reaches the Brenner
        self.assertEqual(self.ids(543, 360), ["nord-est", "austria"])     # Ötztal (Obergurgl)
        self.assertEqual(self.ids(539, 362), ["switzerland", "nord-ovest"])  # Engadin (St. Moritz)
        self.assertEqual(self.ids(544, 358), ["oberbayern", "austria"])   # north of Innsbruck
        self.assertEqual(self.ids(539, 359), ["liechtenstein", "switzerland", "austria"])
        self.assertEqual(self.ids(541, 361), ["switzerland", "nord-ovest", "nord-est", "austria"])  # Scuol: 4
        self.assertEqual(self.ids(301, 385), ["us/new-jersey", "us/new-york"])  # NYC: "us" is a container

    def test_sea(self):
        self.assertEqual(self.ids(398, 405), [])   # mid Atlantic
        self.assertEqual(self.ids(529, 393), [])   # Mediterranean between Corsica and the Balearics
        self.assertEqual(self.ids(0, 0), [])

    def test_bodensee_takes_five_leaves_not_dach_or_alps(self):
        # Germany pre-build 2026-10-30: with at most 4 leaves these fell back to dach (over max_extract_mb – the cell
        # could not be built) and alps (2.3 GB); every z10 cell of Europe needs at most 5 (osm_sources module doc)
        self.assertEqual(self.ids(538, 357), ["tuebingen-regbez", "freiburg-regbez", "schwaben", "switzerland",
                                              "austria"])                                     # Konstanz / Lindau
        self.assertEqual(self.ids(539, 358), ["liechtenstein", "tuebingen-regbez", "schwaben", "switzerland",
                                              "austria"])                                     # Bregenz
        self.assertGreaterEqual(osm_sources.MAX_EXTRACTS, 5)

    def test_city_state_cells_take_the_surrounding_state(self):
        # Germany pre-build 2026-10-30: niedersachsen holds bremen, brandenburg holds berlin – both were dropped as
        # "containers", so these cells were cut from the city extract alone (nearly empty, failed in the overlays)
        self.assertEqual(self.ids(535, 330), ["niedersachsen"])   # Wilhelmshaven / Jadebusen (was: bremen)
        self.assertEqual(self.ids(536, 330), ["niedersachsen"])   # Bremerhaven (was: bremen – Niedersachsen missing)
        self.assertEqual(self.ids(549, 334), ["brandenburg"])     # Oranienburg (was: berlin)
        self.assertEqual(self.ids(550, 335), ["brandenburg"])     # Berlin centre + 5 km reaches Brandenburg

    def test_collection_and_enclosed_leaf(self):
        def reg(rid, w, s, e, n):
            r = osm_sources.Region({"properties": {"id": rid, "urls": {"pbf": rid}},
                                    "geometry": {"type": "Polygon", "coordinates": [
                                        [[w, s], [e, s], [e, n], [w, n], [w, s]]]}})
            r.country = True  # (load_index sets it from the ISO codes)
            return r
        land, city, other = reg("land", 0, 0, 10, 10), reg("city", 4, 4, 5, 5), reg("other", 10, 0, 20, 10)
        regions = [land, city, other]
        sel = lambda box: [r.id for r in osm_sources.select(regions, box)]  # noqa: E731
        self.assertEqual(sel((4.2, 4.2, 4.8, 4.8)), ["city"])            # inside the city: the small extract
        self.assertEqual(sel((4.5, 4.5, 6, 6)), ["land"])                # city + land around it: land has both
        self.assertEqual(sel((4.5, 4.5, 11, 6)), ["land", "other"])      # city inside land: not cut twice
        # a leaf holding COLLECTION_MIN others is a collection ("us"): the small leaves are cut instead
        parts = [reg(f"p{i}", 2 * i + 1, 1, 2 * i + 3, 3) for i in range(osm_sources.COLLECTION_MIN)]
        big = reg("big", 0, 0, 2 * len(parts) + 2, 10)
        self.assertEqual([r.id for r in osm_sources.select([big] + parts, (2, 1.5, 4, 2.5))], ["p0", "p1"])

    def test_too_many_leaves_falls_back_to_a_containing_leaf(self):
        box = buffered_bbox(cell_bbox(10, 541, 361), 5)
        self.assertEqual([r.id for r in osm_sources.select(self.regions, box, max_extracts=2)], ["alps"])

    def test_too_many_leaves_and_nothing_containing_takes_them_all(self):
        # never drop a leaf: the 4 largest of 5 left luxembourg out of 10-529-349 (a hole in the map)
        countries = [r for r in self.regions if r.country]     # without alps / dach nothing contains the Bodensee
        box = buffered_bbox(cell_bbox(10, 538, 357), 5)
        self.assertEqual(len(osm_sources.select(countries, box, max_extracts=2)), 5)

    def test_geometry(self):
        sq = {"properties": {"id": "sq", "urls": {"pbf": "u"}}, "geometry": {"type": "Polygon", "coordinates": [
            [[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]], [[4, 4], [6, 4], [6, 6], [4, 6], [4, 4]]]}}
        r = osm_sources.Region(sq)
        self.assertTrue(r.contains_box((1, 1, 3, 3)))
        self.assertFalse(r.contains_box((3, 3, 5, 5)))       # overlaps the hole
        self.assertFalse(r.contains_box((5.5, 5.5, 5.8, 5.8)))  # inside the hole
        self.assertFalse(r.contains_box((9, 9, 11, 11)))
        self.assertTrue(r.intersects_box((9, 9, 11, 11)))
        self.assertTrue(r.intersects_box((-5, -5, 15, 15)))  # region inside the box
        self.assertFalse(r.intersects_box((11, 11, 12, 12)))


FAKE_BUILD = r"""#!/usr/bin/env bash
# fake build_cell.sh: Z X Y → $DATA_ROOT/cells/f$FORMAT/Z/X/Y/<date>/ + current.json
set -e
echo "[00:00:00] ==> cut"; echo "[00:00:01] ==> base"
[ "$3" = 999 ] && { echo "ERROR: step base failed (log: x)"; exit 1; }
D="$DATA_ROOT/cells/f$FORMAT/$1/$2/$3"; V="$D/2026-10-19"; mkdir -p "$V"
printf 'tiles' > "$V/base.pmtiles"; printf '{}' > "$V/build.json"
mkdir -p "$V/addresses"; printf "db" > "$V/addresses/$1-$2-$3.sqlite"
cat > "$V/manifest.json" <<EOF
{"cell": "$1-$2-$3", "osm_date": "2026-10-19", "total_size": 5,
 "files": [{"name": "base.pmtiles", "size": 5, "sha256": "x", "url": "cells/f2/$1/$2/$3/2026-10-19/base.pmtiles"}]}
EOF
echo '{"version": "2026-10-19"}' > "$D/current.json"
echo "[00:00:02] ==> manifest"
"""


class StepBarRule(unittest.TestCase):
    """The bar from the builder's step lines never goes back (parallel lanes, captain 2026-12-05)."""

    @staticmethod
    def feed(lines, table=None):
        bar = job_build.StepBar(table or job_build.STEP_PROGRESS)
        return [bar.line(f"[12:00:00] {x}") for x in lines]

    def test_one_after_the_other_as_before(self):
        seq = ["cut", "renumber", "base", "base-own", "base-trim", "overlays", "overlays-tiles", "overlays-own", "pois",
               "pois-ids", "clip", "addresses", "terrain", "contours", "contours-own", "suggest", "manifest"]
        lines = [x for s in seq for x in (f"==> {s}", f"<== {s} 1.0 s, peak 9 MB")]
        got = [p for (st, p), l in zip(self.feed(lines), lines) if l.startswith("==>")]
        self.assertEqual(got, [job_build.STEP_PROGRESS[s] for s in seq])

    def test_parallel_lanes_never_back_and_move_by_what_ended(self):
        lines = ["==> cut", "<== cut", "==> renumber", "<== renumber",
                 "==> base", "==> overlays", "==> pois", "==> terrain",  # the four lanes start together
                 "<== terrain", "==> contours", "<== pois", "==> pois-ids", "<== pois-ids", "==> clip", "<== clip",
                 "==> addresses", "<== contours", "==> contours-own", "<== contours-own", "<== base", "==> base-own",
                 "<== base-own", "==> base-trim", "<== base-trim", "<== addresses", "<== overlays", "==> overlays-tiles",
                 "<== overlays-tiles", "==> overlays-own", "<== overlays-own", "==> suggest", "<== suggest",
                 "==> manifest", "<== manifest"]
        out = self.feed(lines)
        ps = [p for _, p in out]
        self.assertEqual(ps, sorted(ps), "never back")
        at = dict(zip(lines, ps))
        # the lanes' starts do not jump the bar to terrain's 0.76: only base's own start counts (nothing else ran)
        self.assertEqual(at["==> terrain"], job_build.STEP_PROGRESS["base"])
        self.assertLess(at["<== terrain"], job_build.STEP_PROGRESS["terrain"])
        self.assertEqual(at["==> suggest"], job_build.STEP_PROGRESS["suggest"])
        self.assertEqual(at["==> manifest"], job_build.STEP_PROGRESS["manifest"])
        self.assertEqual([s for s, _ in out if s][:5], ["cut", "renumber", "base", "overlays", "pois"])

    def test_a_package_without_end_lines_moves_at_each_start(self):
        lines = ["==> cut", "==> base", "==> routes"]
        self.assertEqual([p for _, p in self.feed(lines, job_build.PACKAGE_STEP_PROGRESS)],
                         [job_build.PACKAGE_STEP_PROGRESS[s] for s in ("cut", "base", "routes")])


class BuilderFlow(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        t = self.tmp.name
        self.fake = os.path.join(t, "build_cell.sh")
        with open(self.fake, "w") as f:
            f.write(FAKE_BUILD)
        os.makedirs(os.path.join(t, "src", "osm", "geofabrik"))
        shutil.copyfile(INDEX, os.path.join(t, "src", "osm", "geofabrik", "index-v1.json"))
        with open(os.path.join(t, "sources.json"), "w") as f:
            json.dump({"max_age_days": 30, "sources": [
                {"id": "test", "url": "https://example.invalid/test.osm.pbf", "cover": [[-180, -86, 180, 86]]}]}, f)
        self.env = {"PATH": os.environ["PATH"], "SRC_DIR": os.path.join(t, "src"), "WORK": os.path.join(t, "work"),
                    "DATA_ROOT": os.path.join(t, "store"), "R2_LOCAL_DIR": os.path.join(t, "r2"),
                    "SOURCES_JSON": os.path.join(t, "sources.json"), "BUILD_CELL": self.fake,
                    "CLOUD_RUN_EXECUTION": "onpath-cell-test-abc12", "FORMAT": "2"}
        self.downloads = []
        self.slept = []

    def tearDown(self):
        self.tmp.cleanup()

    def download(self, url, dest):
        self.downloads.append(url)
        with open(dest, "wb") as f:
            f.write(b"\0" * 1_100_000)

    def builder(self, **kw):
        return job_build.Builder(self.env, download=self.download, sleep=self.slept.append, **kw)

    def real_sources(self):
        self.env["SOURCES_JSON"] = os.path.join(HERE, "sources.json")

    def src(self, *p):
        return os.path.join(self.env["SRC_DIR"], "osm", *p)

    def status(self, cid):
        with open(os.path.join(self.tmp.name, "r2", "status", "f2", f"{cid}.json")) as f:
            return json.load(f)

    def test_builds_uploads_and_reports(self):
        b = self.builder()
        self.assertEqual(b.main([(10, 543, 361), (10, 544, 361)]), 0)
        r = os.path.join(self.tmp.name, "r2", "cells", "f2", "10", "543", "361")
        self.assertEqual(json.load(open(os.path.join(r, "current.json"))), {"version": "2026-10-19"})
        self.assertTrue(os.path.exists(os.path.join(r, "2026-10-19", "base.pmtiles")))
        self.assertTrue(os.path.exists(os.path.join(r, "2026-10-19", "manifest.json")))
        self.assertTrue(os.path.exists(os.path.join(r, "2026-10-19", "addresses", "10-543-361.sqlite")))  # sub folder
        s = self.status("10-543-361")
        self.assertEqual((s["state"], s["version"], s["size"], s["execution"]),
                         ("ready", "2026-10-19", 5, "onpath-cell-test-abc12"))
        # one download for both cells, saved to the bucket for the next execution
        self.assertEqual(len(self.downloads), 1)
        self.assertTrue(os.path.exists(os.path.join(self.tmp.name, "src", "osm", "test.osm.pbf")))
        # local output removed after upload (Cloud Run disk = memory)
        self.assertFalse(os.path.exists(os.path.join(self.env["DATA_ROOT"], "cells", "f2", "10", "543", "361",
                                                     "2026-10-19")))

    def test_status_says_the_machine_size(self):
        # build-eta (captain 2026-12-05): the doorman averages builds of the size now – every status says it (JOB_CPU)
        self.builder().main([(10, 543, 361)])
        self.assertNotIn("cpu", self.status("10-543-361"))  # not rendered (local runs): no size, no guess
        self.env["JOB_CPU"] = "2"
        self.builder().main([(10, 544, 361)])
        s = self.status("10-544-361")
        self.assertEqual((s["state"], s["cpu"]), ("ready", 2.0))
        self.assertGreaterEqual(s["source_s"], 0)
        self.assertIsNone(job_build.machine_cpu({"JOB_CPU": "${JOB_CPU}"}))

    def test_fresh_source_from_bucket_is_not_downloaded(self):
        os.makedirs(os.path.join(self.env["SRC_DIR"], "osm"), exist_ok=True)
        with open(os.path.join(self.env["SRC_DIR"], "osm", "test.osm.pbf"), "wb") as f:
            f.write(b"\0" * 1_100_000)
        self.builder().main([(10, 543, 361)])
        self.assertEqual(self.downloads, [])
        self.assertEqual(self.status("10-543-361")["state"], "ready")

    def test_failed_step_is_reported_plainly(self):
        self.builder().main([(10, 543, 999)])
        s = self.status("10-543-999")
        self.assertEqual((s["state"], s["reason"]), ("failed", "Build step 'base' failed"))

    # a stock run (or a build of another area) replaced the extract while this one cut it: gcsfuse gives the reader
    # ESTALE, the cut fails (captain 2026-12-05) – cut once more in the same run, only when the extract really changed
    CUT_FAILS = r"""#!/usr/bin/env bash
set -e
n=$(cat "$WORK/calls" 2>/dev/null || echo 0); n=$((n + 1)); echo $n > "$WORK/calls"
echo "[00:00:00] ==> cut"
if [ $n = 1 ]; then
  [ "${REPLACE:-0}" = 1 ] && echo '{"downloaded": 4102444800}' > "${SRC_PBF%.osm.pbf}.meta.json"
  echo "Stale file handle"; echo "ERROR: step cut failed (log: x)"; exit 1
fi
""" + FAKE_BUILD.split("\n", 2)[2]

    def cut_fails(self, replace):
        with open(self.fake, "w") as f:
            f.write(self.CUT_FAILS)
        os.makedirs(self.env["WORK"], exist_ok=True)
        self.env["REPLACE"] = "1" if replace else "0"
        self.builder().main([(10, 543, 361)])
        with open(os.path.join(self.env["WORK"], "calls")) as f:
            return int(f.read()), self.status("10-543-361")

    def test_a_cut_that_fails_on_a_replaced_extract_is_cut_once_more(self):
        calls, s = self.cut_fails(replace=True)
        self.assertEqual((calls, s["state"]), (2, "ready"))

    def test_a_cut_that_fails_on_the_same_extract_stays_a_failure(self):
        calls, s = self.cut_fails(replace=False)
        self.assertEqual((calls, s["state"], s["reason"]), (1, "failed", "Build step 'cut' failed"))

    def test_no_source(self):
        self.real_sources()
        self.builder().main([(10, 0, 0)])
        s = self.status("10-0-0")
        self.assertEqual((s["state"], s["reason"], s["permanent"]), ("failed", job_build.NO_SOURCE, True))
        self.assertEqual(self.downloads, [])

    def test_choose_sources(self):
        self.real_sources()
        b = self.builder()
        # Meran: no pin – nord-est, plus austria where the 5 km buffer crosses the main ridge
        self.assertEqual([s["id"] for s in b.choose_sources(10, 543, 361)], ["nord-est", "austria"])
        self.assertEqual([s["id"] for s in b.choose_sources(10, 545, 362)], ["nord-est"])  # Bozen south
        got = b.choose_sources(10, 544, 359)  # Innsbruck
        self.assertEqual([s["url"] for s in got], ["https://download.geofabrik.de/europe/italy/nord-est-latest.osm.pbf",
                                                   "https://download.geofabrik.de/europe/austria-latest.osm.pbf"])
        self.assertEqual([s["path"] for s in got], [self.src("geofabrik", "europe", "italy", "nord-est.osm.pbf"),
                                                    self.src("geofabrik", "europe", "austria.osm.pbf")])

    def test_region_package_builds_and_reports_like_a_cell(self):
        self.assertEqual(self.builder().main([(7, 68, 44)]), 0)
        r = os.path.join(self.tmp.name, "r2", "cells", "f2", "7", "68", "44")
        self.assertEqual(json.load(open(os.path.join(r, "current.json"))), {"version": "2026-10-19"})
        self.assertEqual(self.status("7-68-44")["state"], "ready")

    def test_region_package_sources_cover_the_package_plus_10_km(self):
        self.real_sources()
        boxes = []
        real = osm_sources.select

        def spy(regions, box, *a, **kw):
            boxes.append(box)
            return real(regions, box, *a, **kw)
        osm_sources.select = spy
        try:
            got = self.builder().choose_sources(7, 68, 44)  # Innsbruck's package: Tyrol, Bavaria, South Tyrol
        finally:
            osm_sources.select = real
        self.assertEqual(boxes, [buffered_bbox(cell_bbox(7, 68, 44), job_build.PACKAGE_BUFFER_KM)])
        self.assertIn("austria", [s["id"] for s in got])

    def test_border_cell_downloads_both_and_passes_both(self):
        self.real_sources()
        envs = []

        def popen(*a, **kw):
            envs.append(kw["env"])
            return subprocess.Popen(*a, **kw)
        self.builder(run=popen).main([(10, 544, 359), (10, 547, 358)])  # Innsbruck (AT + IT), Kitzbühel (AT)
        self.assertEqual(self.status("10-544-359")["state"], "ready")
        self.assertEqual(self.status("10-544-359")["sources"], ["nord-est", "austria"])
        self.assertEqual(len(self.downloads), 2)  # austria once for both cells
        self.assertEqual(envs[0]["SRC_PBF"], self.src("geofabrik", "europe", "italy", "nord-est.osm.pbf") + " "
                         + self.src("geofabrik", "europe", "austria.osm.pbf"))
        self.assertEqual(envs[1]["SRC_PBF"], self.src("geofabrik", "europe", "austria.osm.pbf"))
        meta = json.load(open(self.src("geofabrik", "europe", "austria.meta.json")))
        self.assertEqual((meta["id"], meta["size"]), ("austria", 1_100_000))
        self.assertFalse(os.path.exists(self.src("geofabrik", "europe", "austria.osm.pbf.lock")))
        self.assertFalse(os.path.exists(self.src("downloads.json")))  # no daily download limit

    def test_old_extract_is_downloaded_again(self):
        self.real_sources()
        p = self.src("geofabrik", "europe", "austria.osm.pbf")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "wb") as f:
            f.write(b"\0" * 1_100_000)
        with open(self.src("geofabrik", "europe", "austria.meta.json"), "w") as f:
            json.dump({"downloaded": 1}, f)
        self.builder().main([(10, 547, 358)])
        self.assertEqual(self.downloads, ["https://download.geofabrik.de/europe/austria-latest.osm.pbf"])
        with open(self.src("geofabrik", "europe", "austria.meta.json"), "w") as f:
            json.dump({"downloaded": int(time.time())}, f)
        self.downloads.clear()
        self.builder().main([(10, 547, 358)])
        self.assertEqual(self.downloads, [])

    def test_no_daily_download_limit(self):
        # owner: many downloads in the last day do not hold back a new area
        self.real_sources()
        with open(self.src("downloads.json"), "w") as f:
            json.dump({"downloads": [{"t": int(time.time()), "url": "x"}] * 50}, f)
        self.builder().main([(10, 547, 358)])
        s = self.status("10-547-358")
        self.assertEqual(s["state"], "ready")
        self.assertNotIn("defer", s)
        self.assertEqual(self.downloads, ["https://download.geofabrik.de/europe/austria-latest.osm.pbf"])

    def test_waits_for_another_jobs_download(self):
        self.real_sources()
        p = self.src("geofabrik", "europe", "austria.osm.pbf")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p + ".lock", "w") as f:
            json.dump({"execution": "other", "t": int(time.time())}, f)

        def sleep(s):  # the other job finishes while we wait
            self.slept.append(s)
            with open(p, "wb") as f:
                f.write(b"\0" * 1_100_000)
            os.remove(p + ".lock")
        job_build.Builder(self.env, download=self.download, sleep=sleep).main([(10, 547, 358)])
        self.assertEqual(self.slept, [20])
        self.assertEqual(self.downloads, [])
        self.assertEqual(self.status("10-547-358")["state"], "ready")

    def test_stale_lock_is_taken_over(self):
        self.real_sources()
        p = self.src("geofabrik", "europe", "austria.osm.pbf")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p + ".lock", "w") as f:
            json.dump({"execution": "crashed", "t": 1}, f)
        self.builder().main([(10, 547, 358)])
        self.assertEqual(len(self.downloads), 1)
        self.assertFalse(os.path.exists(p + ".lock"))

    def test_too_large_extract_is_refused_for_good(self):
        self.real_sources()

        def download(url, dest):
            raise job_build.SourceTooLarge("9000 MB")
        job_build.Builder(self.env, download=download, sleep=self.slept.append).main([(10, 547, 358)])
        s = self.status("10-547-358")
        self.assertEqual((s["state"], s["reason"], s["permanent"]), ("failed", job_build.TOO_LARGE, True))

    def test_download_error_is_retryable(self):
        self.real_sources()

        def download(url, dest):
            raise OSError("connection reset")
        job_build.Builder(self.env, download=download, sleep=self.slept.append).main([(10, 547, 358)])
        s = self.status("10-547-358")
        self.assertEqual((s["state"], s["reason"]), ("failed", job_build.UNAVAILABLE))
        self.assertNotIn("permanent", s)
        self.assertFalse(os.path.exists(self.src("geofabrik", "europe", "austria.osm.pbf.lock")))

    def test_retry_skips_cells_already_published(self):
        self.builder().main([(10, 543, 361)])
        calls = []

        def popen(*a, **kw):
            calls.append(a)
            return subprocess.Popen(*a, **kw)
        b = job_build.Builder(self.env, download=self.download, run=popen)
        b.main([(10, 543, 361)])
        self.assertEqual(calls, [])

    def test_ready_status_has_measured_times(self):
        self.real_sources()
        self.builder().main([(10, 547, 358)])  # austria downloaded for it
        s = self.status("10-547-358")
        self.assertTrue(s["new_source"])
        self.assertEqual(s["download_mb"], 1.1)
        self.assertGreaterEqual(s["build_s"], 0)
        self.assertIn("download_s", s)
        self.env["CLOUD_RUN_EXECUTION"] = "onpath-cell-test-next"
        self.builder().main([(10, 547, 358)])  # next execution: cached now
        self.assertFalse(self.status("10-547-358")["new_source"])

    def test_lock_held_by_a_parallel_execution_on_another_machine(self):
        # the lock is only in the bucket (the GCS API sees it), not in this machine's mount: still waits, no download
        self.real_sources()
        p = self.src("geofabrik", "europe", "austria.osm.pbf")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        local = src_objects.FileObjects(self.env["SRC_DIR"])
        remote = {"osm/geofabrik/europe/austria.osm.pbf.lock":
                  json.dumps({"execution": "other", "t": int(time.time()), "eta_at": int(time.time()) + 50}).encode()}

        class Remote(src_objects.FileObjects):
            def create_if_absent(self, name, data):
                return False if name in remote else local.create_if_absent(name, data)

            def read(self, name):
                return remote.get(name) or local.read(name)

            def stat(self, name):
                return {"size": len(remote[name]), "mtime": time.time()} if name in remote else local.stat(name)

        statuses = []

        def sleep(s):  # the other execution finishes while we wait
            statuses.append(self.status("10-547-358"))
            with open(p, "wb") as f:
                f.write(b"\0" * 1_100_000)
            del remote["osm/geofabrik/europe/austria.osm.pbf.lock"]
        job_build.Builder(self.env, download=self.download, sleep=sleep, objects=Remote(self.env["SRC_DIR"])).main(
            [(10, 547, 358)])
        self.assertEqual(self.downloads, [])
        self.assertEqual(statuses[0]["step"], "download")
        self.assertTrue(45 <= statuses[0]["source_eta_s"] <= 50)  # the downloader's ETA from the lock
        s = self.status("10-547-358")
        self.assertEqual(s["state"], "ready")
        self.assertTrue(s["new_source"])  # waited for a fresh extract


class GcsLocks(unittest.TestCase):
    def test_create_if_absent_uses_generation_precondition(self):
        import urllib.error
        calls = []

        class Resp(io.BytesIO):
            status = 200

            def __enter__(self):
                return self

            def __exit__(self, *a):
                return False

        def opener(req, timeout=None):
            url = req.full_url if hasattr(req, "full_url") else req
            calls.append((req.get_method(), url))
            if "metadata.google.internal" in url:
                return Resp(json.dumps({"access_token": "t", "expires_in": 3600}).encode())
            if "ifGenerationMatch=0" in url and len(calls) > 2:
                raise urllib.error.HTTPError(url, 412, "precondition", {}, None)
            if url.endswith("?alt=media"):
                raise urllib.error.HTTPError(url, 404, "nf", {}, None)
            if "fields=size,updated" in url:
                return Resp(json.dumps({"size": "123", "updated": "2026-10-21T10:00:00.000Z"}).encode())
            return Resp(b"{}")
        g = src_objects.GcsObjects("bkt", opener=opener)
        self.assertTrue(g.create_if_absent("osm/a b.osm.pbf.lock", b"{}"))
        self.assertFalse(g.create_if_absent("osm/a b.osm.pbf.lock", b"{}"))  # someone else holds it
        self.assertIn("ifGenerationMatch=0", calls[1][1])
        self.assertIn("name=osm%2Fa%20b.osm.pbf.lock", calls[1][1])
        self.assertIsNone(g.read("osm/x"))
        st = g.stat("osm/x")
        self.assertEqual(st["size"], 123)
        self.assertEqual(datetime.datetime.fromtimestamp(st["mtime"], datetime.timezone.utc).hour, 10)
        self.assertEqual(sum(1 for c in calls if "metadata" in c[1]), 1)  # token cached

    def test_from_env(self):
        self.assertIsInstance(src_objects.from_env({"SRC_BUCKET": "b"}, "/src"), src_objects.GcsObjects)
        self.assertIsInstance(src_objects.from_env({}, "/src"), src_objects.FileObjects)
        self.assertIsInstance(src_objects.from_env({"SRC_BUCKET": "b", "SRC_LOCKS": "file"}, "/src"),
                              src_objects.FileObjects)


# ------------------------------------------------------------------------------------- partial rebuild (map-hosting)
LAYER_FILES = {"base": "base.pmtiles", "overlays": "overlays.pmtiles", "pois": "pois.geojson",
               "addresses": "addresses/{cid}.sqlite", "terrain": "terrain.pmtiles", "contours": "contours.pmtiles",
               "suggest": "suggest.bin"}

# fake build_cell.sh for partial rebuilds: writes one small file per built layer (content = layer + schema) and the
# manifest through the real cells.write_manifest – with the layer schemas of the test (FAKE_LAYER_SCHEMA)
FAKE_PARTIAL_BUILD = r"""#!/usr/bin/env bash
set -e
echo "[00:00:00] ==> cut"; echo "[00:00:01] ==> overlays"
[ -n "$FAKE_FAIL_PARTIAL" ] && [ -n "$LAYERS" ] && { echo "ERROR: step overlays failed (log: x)"; exit 1; }
exec python3 - "$@" <<'PY'
import json, os, sys
sys.path.insert(0, os.environ["CELLS_DIR"])
import cells
cells.LAYER_SCHEMA.update(json.loads(os.environ["FAKE_LAYER_SCHEMA"]))
cells.CELL_SCHEMA = max(cells.LAYER_SCHEMA.values())
z, x, y = map(int, sys.argv[1:4])
cid = f"{z}-{x}-{y}"
layers = os.environ.get("LAYERS", "").split()
base = json.load(open(os.environ["BASE_MANIFEST"])) if layers else None
osm = os.environ.get("OSM_DATE") or os.environ.get("FAKE_OSM_DATE", "2026-10-19")
ver = cells.version_name(osm, cells.CELL_SCHEMA, int(os.environ.get("REBUILD") or 1))
dest = os.path.join(os.environ["DATA_ROOT"], "cells", "f2", str(z), str(x), str(y))
vdir = os.path.join(dest, ver)
os.makedirs(os.path.join(vdir, "addresses"), exist_ok=True)
files = json.loads(os.environ["LAYER_FILES"])
for name, f in files.items():
    if not layers or name in layers:
        with open(os.path.join(vdir, f.format(cid=cid)), "w") as fh:
            fh.write(f"{name} s{cells.LAYER_SCHEMA[name]} built")
            if name == "suggest" and os.environ.get("SUGGEST_FROM"):
                fh.write(" from " + " ".join(sorted(n.partition(".")[0] for n in os.listdir(os.environ["SUGGEST_FROM"]))))
cells.write_manifest(z, x, y, vdir, osm, "test", f"cells/f2/{z}/{x}/{y}/{ver}", 2, ver, None, None,
                     layers or None, base)
json.dump({"version": ver}, open(os.path.join(dest, "current.json"), "w"))
print("[00:00:02] ==> manifest", flush=True)
PY
"""


class PartialRebuild(unittest.TestCase):
    """Per-layer schema: only the stale layers are built, the rest is copied from the published version."""
    S7 = {k: 7 for k in LAYER_FILES}

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        t = self.tmp.name
        self.fake = os.path.join(t, "build_cell.sh")
        with open(self.fake, "w") as f:
            f.write(FAKE_PARTIAL_BUILD)
        with open(os.path.join(t, "sources.json"), "w") as f:
            json.dump({"max_age_days": 30, "sources": [
                {"id": "test", "url": "https://example.invalid/test.osm.pbf", "cover": [[-180, -86, 180, 86]]}]}, f)
        os.makedirs(os.path.join(t, "src", "osm"))
        with open(os.path.join(t, "src", "osm", "test.osm.pbf"), "wb") as f:
            f.write(b"\0" * 1_100_000)
        self.env = {"PATH": os.environ["PATH"], "SRC_DIR": os.path.join(t, "src"), "WORK": os.path.join(t, "work"),
                    "DATA_ROOT": os.path.join(t, "store"), "R2_LOCAL_DIR": os.path.join(t, "r2"),
                    "SOURCES_JSON": os.path.join(t, "sources.json"), "BUILD_CELL": self.fake,
                    "CLOUD_RUN_EXECUTION": "exec-1", "FORMAT": "2", "CELLS_DIR": os.path.join(HERE, "..", "cells"),
                    "LAYER_FILES": json.dumps(LAYER_FILES), "FAKE_LAYER_SCHEMA": json.dumps(self.S7)}
        self.r2 = os.path.join(t, "r2")
        self.calls = []

    def tearDown(self):
        self.tmp.cleanup()

    def build(self, schema, execution, osm="2026-10-19", store=None, **env):
        """One job run with these layer schemas (as if cells.py had them)."""
        e = dict(self.env, FAKE_LAYER_SCHEMA=json.dumps(schema), CLOUD_RUN_EXECUTION=execution, FAKE_OSM_DATE=osm,
                 **env)

        def popen(*a, **kw):
            self.calls.append(kw["env"].get("LAYERS", ""))
            return subprocess.Popen(*a, **kw)
        from unittest import mock
        with mock.patch.dict(job_build.cell_tools.LAYER_SCHEMA, schema), \
                mock.patch.object(job_build.cell_tools, "CELL_SCHEMA", max(schema.values())):
            b = job_build.Builder(e, run=popen, osm_date=lambda paths: osm, download=None, store=store)
            b.main([(10, 543, 361)])
        with open(os.path.join(self.r2, "status", "f2", "10-543-361.json")) as f:
            return json.load(f)

    def cell(self, *p):
        return os.path.join(self.r2, "cells", "f2", "10", "543", "361", *p)

    def manifest(self, version):
        with open(self.cell(version, "manifest.json")) as f:
            return json.load(f)

    def test_overlays_only_bump_builds_overlays_and_copies_the_rest(self):
        self.build(self.S7, "exec-1")
        m7 = self.manifest("2026-10-19-s7")
        self.assertEqual(m7["layers"]["overlays"], {"schema": 7, "version": "2026-10-19-s7"})
        s = self.build(dict(self.S7, overlays=8), "exec-2")
        self.assertEqual(self.calls, ["", "overlays suggest"])  # suggest is computed from the overlays (LAYER_INPUTS)
        self.assertEqual((s["state"], s["version"], s["layers"], s["reused_from"]),
                         ("ready", "2026-10-19-s8", ["overlays", "suggest"], "2026-10-19-s7"))
        self.assertEqual(json.load(open(self.cell("current.json"))), {"version": "2026-10-19-s8"})
        m8 = self.manifest("2026-10-19-s8")
        self.assertEqual((m8["schema"], m8["reused_from"]), (8, "2026-10-19-s7"))
        self.assertEqual(m8["layers"]["overlays"], {"schema": 8, "version": "2026-10-19-s8"})
        self.assertEqual(m8["layers"]["base"], {"schema": 7, "version": "2026-10-19-s7"})
        old = {f["name"]: f for f in m7["files"]}
        self.assertEqual(sorted(old), sorted(f["name"] for f in m8["files"]))  # same file set, all in the new folder
        for f in m8["files"]:
            p = self.cell("2026-10-19-s8", f["name"])
            self.assertEqual(f["url"], f"cells/f2/10/543/361/2026-10-19-s8/{f['name']}")
            self.assertEqual((os.path.getsize(p), r2.file_sha256(p)), (f["size"], f["sha256"]))  # app check holds
            if f["name"] in ("overlays.pmtiles", "suggest.bin"):
                self.assertNotEqual(f["sha256"], old[f["name"]]["sha256"])
                self.assertEqual(open(p).read(), "overlays s8 built" if f["name"] == "overlays.pmtiles" else
                                 "suggest s7 built from base pois terrain")
            else:
                self.assertEqual(f["sha256"], old[f["name"]]["sha256"])
        self.assertEqual(m8["total_size"], sum(f["size"] for f in m8["files"]))
        # a third bump (pois) keeps the overlays of s8 and the base of s7, recorded per layer
        self.build(dict(self.S7, overlays=8, pois=9), "exec-3")
        m9 = self.manifest("2026-10-19-s9")
        self.assertEqual(self.calls[-1], "pois suggest")
        self.assertEqual({k: v["version"][-2:] for k, v in m9["layers"].items()},
                         {"base": "s7", "overlays": "s8", "pois": "s9", "addresses": "s7", "terrain": "s7",
                          "contours": "s7", "suggest": "s9"})

    def test_rebuild_on_the_same_osm_date_gets_a_new_version_name(self):
        """A pipeline fix rebuilt on the same OSM date: phones compare names only, so the repaired cell needs a new
        one (the published folder is immutable and cached). Still "-s<schema>" at the end."""
        self.build(self.S7, "exec-1")
        s = self.build(self.S7, "exec-2")
        self.assertEqual((s["state"], s["version"]), ("ready", "2026-10-19.2-s7"))
        self.assertEqual(json.load(open(self.cell("current.json"))), {"version": "2026-10-19.2-s7"})
        self.assertEqual(job_build.cell_tools.schema_of(s["version"]), 7)
        m = self.manifest("2026-10-19.2-s7")
        self.assertEqual((m["version"], m["osm_date"]), ("2026-10-19.2-s7", "2026-10-19"))
        self.assertTrue(all(f["url"].startswith("cells/f2/10/543/361/2026-10-19.2-s7/") for f in m["files"]))
        self.assertEqual(self.manifest("2026-10-19-s7")["version"], "2026-10-19-s7")  # the old folder untouched
        self.assertEqual(self.build(self.S7, "exec-3")["version"], "2026-10-19.3-s7")
        # a schema bump or a new OSM date is a new name anyway: no number
        self.assertEqual(self.build(dict(self.S7, overlays=8), "exec-4")["version"], "2026-10-19-s8")
        self.assertEqual(self.build(self.S7, "exec-5", osm="2026-10-26")["version"], "2026-10-26-s7")
        self.assertEqual(self.calls, ["", "", "", "overlays suggest", ""])

    def test_new_extract_date_builds_the_whole_cell(self):
        self.build(self.S7, "exec-1")
        s = self.build(dict(self.S7, overlays=8), "exec-2", osm="2026-10-26")
        self.assertEqual(self.calls, ["", ""])
        self.assertNotIn("layers", s)
        self.assertEqual(self.manifest("2026-10-26-s8")["layers"]["base"]["version"], "2026-10-26-s8")

    def test_partial_off_and_failed_partial_build_whole(self):
        self.build(self.S7, "exec-1")
        self.build(dict(self.S7, overlays=8), "exec-2", PARTIAL="0")
        self.assertEqual(self.calls, ["", ""])
        s = self.build(dict(self.S7, overlays=8, terrain=9), "exec-3", FAKE_FAIL_PARTIAL="1")
        self.assertEqual(self.calls[2:], ["suggest terrain", ""])  # partial failed → whole, same execution
        self.assertEqual((s["state"], s["version"]), ("ready", "2026-10-19-s9"))
        self.assertNotIn("reused_from", self.manifest("2026-10-19-s9"))

    def test_only_pois_keeps_every_other_file_whatever_the_osm_date(self):
        """New kinds of places (lifts, ferry landings): the phones load one small file per area, not the map again."""
        s = self.build(self.S7, "exec-0", ONLY_LAYERS="pois")
        self.assertEqual((s["state"], self.calls), ("failed", []))  # nothing published: never built whole
        self.build(self.S7, "exec-1")
        s = self.build(self.S7, "exec-2", osm="2026-12-20", ONLY_LAYERS="pois")
        self.assertEqual(self.calls, ["", "pois"])
        self.assertEqual((s["state"], s["version"], s["layers"]), ("ready", "2026-10-19.2-s7", ["pois"]))
        old, new = ({f["name"]: f["sha256"] for f in self.manifest(v)["files"]} for v in ("2026-10-19-s7", "2026-10-19.2-s7"))
        self.assertEqual({k: v for k, v in old.items() if k != "pois.geojson"}, {k: v for k, v in new.items() if k != "pois.geojson"})
        # the first folder is gone from the bucket: still a new, higher name, never one a phone may have had before
        import shutil
        shutil.rmtree(self.cell("2026-10-19-s7"))
        self.assertEqual(self.build(self.S7, "exec-2b", ONLY_LAYERS="pois")["version"], "2026-10-19.3-s7")
        # a version with an older layer, or a build that fails: not built whole either, the published one stays
        n = len(self.calls)
        self.assertEqual(self.build(dict(self.S7, overlays=8), "exec-3", ONLY_LAYERS="pois")["state"], "failed")
        self.assertEqual(self.build(self.S7, "exec-4", ONLY_LAYERS="pois", FAKE_FAIL_PARTIAL="1")["state"], "failed")
        self.assertEqual(self.calls[n:], ["pois"])
        self.assertEqual(json.load(open(self.cell("current.json"))), {"version": "2026-10-19.3-s7"})
        with self.assertRaises(ValueError):
            self.build(self.S7, "exec-5", ONLY_LAYERS="base")

    def test_only_pois_beside_the_published_manifest_alone(self):
        """A local build before the upload: the other files stay in the published version, only pois + manifest are written."""
        self.build(self.S7, "exec-1")
        old = self.manifest("2026-10-19-s7")
        for f in old["files"]:
            os.remove(self.cell("2026-10-19-s7/" + f["name"]))
        with self.assertRaises(ValueError):
            self.build(self.S7, "exec-2", KEPT_FILES="stay")
        s = self.build(self.S7, "exec-3", ONLY_LAYERS="pois", KEPT_FILES="stay")
        self.assertEqual((s["state"], s["version"]), ("ready", "2026-10-19.2-s7"))
        self.assertEqual(sorted(os.listdir(self.cell("2026-10-19.2-s7"))), ["manifest.json", "pois.geojson"])
        self.assertEqual({f["name"] for f in self.manifest("2026-10-19.2-s7")["files"]}, {f["name"] for f in old["files"]})

    def test_copy_failure_falls_back_to_download_with_sha256_check(self):
        self.build(self.S7, "exec-1")

        class NoCopy(r2.LocalStore):
            def copy(self, src, dst):
                raise OSError("CopyObject not allowed")
        s = self.build(dict(self.S7, overlays=8), "exec-2", store=NoCopy(self.r2))
        self.assertEqual(s["state"], "ready")
        for f in self.manifest("2026-10-19-s8")["files"]:
            self.assertEqual(r2.file_sha256(self.cell("2026-10-19-s8", f["name"])), f["sha256"])
        # a published file that no longer matches its manifest is never reused
        with open(self.cell("2026-10-19-s8", "contours.pmtiles"), "w") as f:
            f.write("damaged")
        s = self.build(dict(self.S7, overlays=9), "exec-3", store=NoCopy(self.r2))
        self.assertEqual((s["state"], s["reason"]), ("failed", "Upload failed"))
        self.assertIn("sha256", s["detail"])
        self.assertEqual(json.load(open(self.cell("current.json"))), {"version": "2026-10-19-s8"})
        # a damaged input of the suggest file (fetched for the build, LAYER_INPUTS): the cell is built whole
        with open(self.cell("2026-10-19-s8", "terrain.pmtiles"), "w") as f:
            f.write("damaged")
        s = self.build(dict(self.S7, overlays=10), "exec-4", store=NoCopy(self.r2))
        self.assertEqual(self.calls[-2:], ["overlays suggest", ""])
        self.assertEqual((s["state"], s["version"]), ("ready", "2026-10-19-s10"))

    # ---- the decision and the merge on their own (cells.py)
    def published(self, version="2026-10-19-s7", **kw):
        m = {"cell": "10-543-361", "format": 2, "osm_date": "2026-10-19", "version": version,
             "files": [{"name": f.format(cid="10-543-361"), "size": 3, "sha256": "a" * 64, "url": "u"}
                       for f in LAYER_FILES.values()]}
        m.update(kw)
        return m

    def test_rebuild_plan(self):
        from unittest import mock
        plan = job_build.cell_tools.rebuild_plan
        with mock.patch.dict(job_build.cell_tools.LAYER_SCHEMA, overlays=8, pois=8):
            self.assertEqual(plan(self.published(), "2026-10-19", 10, 543, 361), ["overlays", "pois", "suggest"])
            # recorded per-layer schemas win over the version's
            rec = {"overlays": {"schema": 8, "version": "x"}, "pois": {"schema": 7, "version": "y"}}
            self.assertEqual(plan(self.published("2026-10-19-s8", layers=rec), "2026-10-19", 10, 543, 361),
                             ["pois", "suggest"])
            for why, args in {
                "other OSM date": (self.published(), "2026-10-26", 10, 543, 361),
                "other cell": (self.published(), "2026-10-19", 10, 543, 362),
                "region package": (self.published(cell="7-67-45"), "2026-10-19", 7, 67, 45),
                "format 1": (self.published(format=1), "2026-10-19", 10, 543, 361),
                "older than partial rebuilds": (self.published("2026-10-19-s6"), "2026-10-19", 10, 543, 361),
                "unknown file": (self.published(files=self.published()["files"] + [
                    {"name": "x.bin", "size": 1, "sha256": "a" * 64, "url": "u"}]), "2026-10-19", 10, 543, 361),
                "required layer missing": (self.published(files=[
                    f for f in self.published()["files"] if f["name"] != "terrain.pmtiles"]), "2026-10-19", 10, 543,
                    361),
                "no sha256": (self.published(files=[dict(f, sha256="") for f in self.published()["files"]]),
                              "2026-10-19", 10, 543, 361),
                "nothing published": (None, "2026-10-19", 10, 543, 361),
            }.items():
                self.assertIsNone(plan(*args), why)
        # the real table: an s7 cell gets the overlays of schema 8 (routelines), the pois of schema 10 (lodging) and the
        # suggest file computed from them
        s7 = self.published(files=[f for f in self.published()["files"] if f["name"] != "suggest.bin"])
        self.assertEqual(plan(s7, "2026-10-19", 10, 543, 361), ["overlays", "pois", "suggest"])
        # schema 10 (lodging POIs) on an s9 cell: the pois and the suggest file computed from them
        s9 = dict(s7, version="2026-10-19-s9", layers={"overlays": {"schema": 8, "version": "2026-10-19-s8"},
                                                       "suggest": {"schema": 9, "version": "2026-10-19-s9"}})
        self.assertEqual(plan(s9, "2026-10-19", 10, 543, 361), ["pois", "suggest"])
        # schema 9 (suggest file) on an s8 cell, which has no suggest.bin yet (pois as of schema 9): only that file
        s8 = dict(s7, version="2026-10-19-s8", layers={"overlays": {"schema": 8, "version": "2026-10-19-s8"}})
        with mock.patch.dict(job_build.cell_tools.LAYER_SCHEMA, pois=7):
            self.assertEqual(plan(s8, "2026-10-19", 10, 543, 361), ["suggest"])
            # a layer the suggest file is computed from changes: both are built
            with mock.patch.dict(job_build.cell_tools.LAYER_SCHEMA, terrain=10):
                self.assertEqual(plan(s8, "2026-10-19", 10, 543, 361), ["suggest", "terrain"])
        # nothing stale (a plain rebuild) and everything stale: whole cell, as before
        cur = f"2026-10-19-s{job_build.cell_tools.CELL_SCHEMA}"
        self.assertIsNone(plan(self.published(cur), "2026-10-19", 10, 543, 361))
        with mock.patch.dict(job_build.cell_tools.LAYER_SCHEMA, {k: 8 for k in LAYER_FILES}):
            self.assertIsNone(plan(self.published(), "2026-10-19", 10, 543, 361))
        # optional layers may be missing: contours of a cell at sea level are not built again for it
        no_contours = self.published(files=[f for f in self.published()["files"] if f["name"] != "contours.pmtiles"])
        with mock.patch.dict(job_build.cell_tools.LAYER_SCHEMA, overlays=8, pois=7, suggest=7):
            self.assertEqual(plan(no_contours, "2026-10-19", 10, 543, 361), ["overlays", "suggest"])

    def test_merge_refuses_mixing_cells_or_dates(self):
        c = job_build.cell_tools
        with tempfile.TemporaryDirectory() as d:
            with open(os.path.join(d, "overlays.pmtiles"), "w") as f:
                f.write("new")
            with self.assertRaises(ValueError):
                c.write_manifest(10, 543, 361, d, "2026-10-26", "t", "p", 2, "2026-10-26-s8", layers=["overlays"],
                                 base=self.published())
            with self.assertRaises(ValueError):  # a built file of a layer that was not to be rebuilt
                c.write_manifest(10, 543, 361, d, "2026-10-19", "t", "p", 2, "v", layers=["pois"],
                                 base=self.published())
            base = self.published(wayclass={"touring.brf": "h"})
            m = c.write_manifest(10, 543, 361, d, "2026-10-19", "t", "cells/f2/10/543/361/v8", 2, "v8",
                                 layers=["overlays"], base=base)
            self.assertNotIn("wayclass", m)  # rebuilt overlays: the build's own hash (none given here)
            self.assertEqual(m["license"]["url"], "https://opendatacommons.org/licenses/odbl/1-0/")  # ODbL 4.2
            self.assertEqual(len(m["files"]), len(LAYER_FILES))
            self.assertTrue(all(f["url"].startswith("cells/f2/10/543/361/v8/") for f in m["files"]))
            os.remove(os.path.join(d, "overlays.pmtiles"))
            with open(os.path.join(d, "pois.geojson"), "w") as f:
                f.write("{}")
            m = c.write_manifest(10, 543, 361, d, "2026-10-19", "t", "p", 2, "v8", layers=["pois"], base=base)
            self.assertEqual(m["wayclass"], {"touring.brf": "h"})  # kept overlays keep their router-class hash

    def test_layer_schema_is_in_step_with_the_cell_schema_and_the_doorman(self):
        c = job_build.cell_tools
        self.assertEqual(c.CELL_SCHEMA, max(c.LAYER_SCHEMA.values()))
        self.assertEqual(set(c.LAYER_SCHEMA), set(job_build.LAYER_STEPS))
        with open(os.path.join(HERE, "worker", "wrangler.toml")) as f:
            self.assertIn(f'CELL_SCHEMA = "{c.CELL_SCHEMA}"', f.read())
        self.assertEqual(c.schema_of("2026-10-19-s8"), 8)
        self.assertEqual(c.schema_of("2026-10-19"), 1)
        self.assertEqual(c.schema_of("2026-10-19-dev10301200-s8"), 8)

    def test_partial_progress_moves_evenly(self):
        p = job_build.partial_progress(["overlays"])
        self.assertEqual((p["cut"], p["upload"]), (0.0, 0.98))
        self.assertTrue(0 < p["overlays"] < p["overlays-tiles"] < p["manifest"])
        self.assertGreater(p["manifest"], 0.9)
        t = job_build.partial_progress(["terrain"])  # no OSM layer: no cut
        self.assertEqual((t["terrain"], t["upload"]), (0.0, 0.98))
        seq = [p[s] for s in ("cut", "merge", "renumber", "overlays", "overlays-tiles", "overlays-own", "manifest")]
        self.assertEqual(seq, sorted(seq))

    def test_r2_copy_request_is_signed_with_the_copy_source(self):
        h = r2.sign("PUT", "https://a.eu.r2.cloudflarestorage.com/bkt/cells/f2/x/v8/base.pmtiles",
                    {"x-amz-copy-source": "/bkt/cells/f2/x/v7/base.pmtiles", "content-length": "0"},
                    r2.EMPTY_SHA256, "k", "s")
        self.assertIn("SignedHeaders=content-length;host;x-amz-content-sha256;x-amz-copy-source;x-amz-date",
                      h["authorization"])
        sent = []

        class Resp(io.BytesIO):
            def __enter__(self):
                return self

            def __exit__(self, *a):
                return False
        s = r2.R2Store("https://a.eu.r2.cloudflarestorage.com", "bkt", "k", "s")
        s._send = lambda method, key, body=None, sha=None, headers=None: (
            sent.append((method, key, headers)) or Resp(b"<CopyObjectResult><ETag>\"e\"</ETag></CopyObjectResult>"))
        s.copy("cells/f2/x/v7/a b.pmtiles", "cells/f2/x/v8/a b.pmtiles")
        self.assertEqual(sent, [("PUT", "cells/f2/x/v8/a b.pmtiles",
                                 {"x-amz-copy-source": "/bkt/cells/f2/x/v7/a%20b.pmtiles", "content-length": "0"})])
        s._send = lambda *a, **kw: Resp(b"<Error><Code>InternalError</Code></Error>")
        with self.assertRaises(OSError):
            s.copy("a", "b")


class ExtractsInStock(unittest.TestCase):
    """job_build.Builder.stock – the doorman's night run (captain 2026-12-05): which extracts, the same lock as a build,
    an abort leaves no half extract. BuilderFlow's set-up and helpers, not its tests."""
    tearDown = BuilderFlow.tearDown
    download = BuilderFlow.download
    builder = BuilderFlow.builder
    real_sources = BuilderFlow.real_sources

    def setUp(self):
        BuilderFlow.setUp(self)
        self.real_sources()  # the Geofabrik index (test subset), no pinned extracts
        self.env["STOCK_DAYS"] = "25"

    def put(self, b, region_id, age_days):
        src = b.source_for(next(r for r in b.regions() if r.id == region_id))
        os.makedirs(os.path.dirname(src["path"]), exist_ok=True)
        with open(src["path"], "wb") as f:
            f.write(b"\0" * 1_100_000)
        with open(b._meta_path(src["path"]), "w") as f:
            json.dump({"downloaded": int(time.time() - age_days * 86400)}, f)
        return src

    def test_candidates_are_the_leaves_a_build_picks_europe_first(self):
        b = self.builder()
        ids = [r.id for r in b.stock_candidates()]
        self.assertIn("slovenia", ids)
        self.assertIn("us/new-york", ids)
        for never in ("europe", "dach", "alps", "germany", "us", "north-america"):  # containers / collections
            self.assertNotIn(never, ids)
        self.assertLess(max(ids.index(i) for i in ids if not i.startswith("us/")), min(ids.index(i) for i in ids if i.startswith("us/")))

    def test_missing_first_then_the_oldest_and_never_more_than_per_run(self):
        b = self.builder()
        cands = [r.id for r in b.stock_candidates()]
        for i, rid in enumerate(cands):  # everything there and fresh …
            self.put(b, rid, 1)
        self.put(b, "slovenia", 29)      # … but two old ones and one missing
        self.put(b, "austria", 40)
        os.remove(b.source_for(next(r for r in b.regions() if r.id == "us/new-jersey"))["path"])
        self.downloads.clear()
        done = b.stock(2)
        self.assertEqual(done, ["us/new-jersey", "austria"])
        self.assertEqual(len(self.downloads), 2)
        self.assertEqual(b.max_age_s, 30 * 86400, "a build's max age is back afterwards")

    def test_a_build_waiting_for_the_same_extract_gets_it_without_a_second_download(self):
        import threading
        b = self.builder()
        cands = [r.id for r in b.stock_candidates()]
        for rid in cands:
            if rid != "slovenia":
                self.put(b, rid, 1)
        started, go = threading.Event(), threading.Event()

        def slow(url, dest):
            started.set()
            go.wait(10)
            self.download(url, dest)
        stock = job_build.Builder(self.env, download=slow, sleep=lambda s: None)
        t = threading.Thread(target=stock.stock, args=(12,))
        t.start()
        started.wait(10)
        # a user's build needs Slovenia now: it waits on the stock run's lock (its sleep lets the download finish)
        user = job_build.Builder(dict(self.env, CLOUD_RUN_EXECUTION="onpath-cell-test-user1"), download=self.download,
                                 sleep=lambda s: (go.set(), time.sleep(0.05)))
        src = user.source_for(next(r for r in user.regions() if r.id == "slovenia"))
        self.assertEqual(user.ensure_source(src, "10-543-361"), src["path"])
        t.join(10)
        self.assertEqual(len(self.downloads), 1, "loaded once, by the stock run")
        self.assertTrue(user.waited_for_source)

    def test_an_abort_in_the_middle_leaves_no_half_extract_and_the_next_follows(self):
        b = self.builder()
        for rid in [r.id for r in b.stock_candidates()]:
            if rid not in ("slovenia", "austria"):
                self.put(b, rid, 1)

        def breaks(url, dest):
            with open(dest, "wb") as f:
                f.write(b"\0" * 500_000)
            if "slovenia" in url:
                raise OSError("connection reset in the middle")
            self.download(url, dest)
        b.download = breaks
        done = b.stock(12)
        self.assertEqual(done, ["austria"])
        sl = b.source_for(next(r for r in b.regions() if r.id == "slovenia"))["path"]
        self.assertFalse(os.path.exists(sl), "no half extract where builds look")
        self.assertFalse(os.path.exists(sl + ".lock"), "the lock is gone")



if __name__ == "__main__":
    unittest.main()
