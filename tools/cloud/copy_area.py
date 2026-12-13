#!/usr/bin/env python3
"""Copy the published map areas of a region from one R2 bucket to another, server side (no bytes through this machine).

Made for the Play test's move to production (captain 2026-12-12; Chriss 2026-12-05 14:20: „copy Germany from the test
bucket shortly before the start, one-time key from him, deleted after“). The production doorman takes a cell as built
when its current.json and that version's manifest.json are in its bucket (queue.js `published` / „adopt“) – so a copy of
the version folder, then current.json last, is all it needs; nothing in D1 is touched.

What is copied, per format (default 2) and per cell of the region's bounding box:
  cells/f<fmt>/10/<x>/<y>/<version>/…   (all files of the version current.json points at)
  cells/f<fmt>/10/<x>/<y>/current.json  (last – a half-copied cell is never „published“)
and the same for the region packages (z7). A cell without current.json in the source is skipped; one whose target
current.json already names the same version is skipped (the script can run again).

Usage (the one-time key needs read on the source and write on the target bucket; delete it afterwards):
  R2_ACCOUNT_ID=… R2_ACCESS_KEY_ID=… R2_SECRET_ACCESS_KEY=… \\
    python3 -I tools/cloud/copy_area.py [--bbox W,S,E,N] [--src onpath-maps-test] [--dst onpath-maps-production] [--dry-run]
Default bbox: Germany. R2_JURISDICTION as in r2.py (default eu).
"""
import argparse
import concurrent.futures
import json
import math
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import r2  # noqa: E402  (same folder; -I keeps the script's own folder off the path)

GERMANY = (5.87, 47.27, 15.04, 55.06)
ZOOMS = (10, 7)  # cells, region packages (map-cells.md §20)


def tiles(z, bbox):
    """All tiles of zoom [z] that touch [bbox] (W, S, E, N in degrees)."""
    w, s, e, n = bbox
    k = 2 ** z

    def x(lon):
        return int((lon + 180.0) / 360.0 * k)

    def y(lat):
        return int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * k)

    return [(z, tx, ty) for tx in range(x(w), x(e) + 1) for ty in range(y(n), y(s) + 1)]


class Bucket:
    """The few S3 calls the copy needs: GET, list a prefix, server-side copy from another bucket."""

    def __init__(self, endpoint, name, ak, sk):
        self.endpoint, self.name, self.ak, self.sk = endpoint.rstrip("/"), name, ak, sk

    def _open(self, method, path, query="", headers=None):
        url = f"{self.endpoint}/{self.name}/{urllib.parse.quote(path, safe='/~')}" + (f"?{query}" if query else "")
        h = r2.sign(method, url, headers or {}, r2.EMPTY_SHA256, self.ak, self.sk)
        return urllib.request.urlopen(urllib.request.Request(url, data=b"" if method == "PUT" else None, method=method, headers=h), timeout=120)

    def get(self, key):
        try:
            with self._open("GET", key) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            raise

    def list(self, prefix):
        keys, token = [], None
        while True:
            q = {"list-type": "2", "prefix": prefix}
            if token:
                q["continuation-token"] = token
            with self._open("GET", "", urllib.parse.urlencode(q)) as r:
                root = ET.fromstring(r.read())
            ns = {"s": root.tag.split("}")[0].strip("{")} if root.tag.startswith("{") else {}
            p = "s:" if ns else ""
            keys += [c.findtext(f"{p}Key", namespaces=ns) for c in root.findall(f"{p}Contents", ns)]
            if root.findtext(f"{p}IsTruncated", namespaces=ns) != "true":
                return keys
            token = root.findtext(f"{p}NextContinuationToken", namespaces=ns)

    def copy_from(self, src_bucket, key, tries=6):
        h = {"x-amz-copy-source": f"/{src_bucket}/{urllib.parse.quote(key, safe='/~')}", "content-length": "0"}
        for attempt in range(tries):
            try:
                with self._open("PUT", key, headers=h) as r:
                    body = r.read()
                if b"<Error>" not in body:
                    return
                err = OSError(f"copy {key} failed: {body[:300]!r}")
            except urllib.error.HTTPError as e:
                if e.code not in (429, 500, 502, 503, 504):
                    raise
                err = e
            except (urllib.error.URLError, TimeoutError) as e:
                err = e
            # R2 answers a busy moment with 503 / 429 (Germany at 16 at once, 2026-12-12): wait and try again
            time.sleep(min(30, 2 ** attempt))
        raise err


def plan_listed(src, dst, bbox, formats, jobs=16):
    """As [plan], for a big box: one listing of each bucket instead of a look per tile – the areas the source has, their
    current.json read in parallel (Europe: ~3,600 areas instead of ~40,000 tiles looked at one by one)."""
    def cell_bases(keys):
        bases = {}
        for k in keys:
            p = k.split("/")
            if len(p) >= 6 and p[0] == "cells" and p[2].isdigit() and int(p[2]) in ZOOMS:
                bases.setdefault("/".join(p[:5]), set()).add(k)
        return bases
    want = None if bbox is None else {f"cells/f{fmt}/{z}/{x}/{y}" for fmt in formats for z in ZOOMS for (_, x, y) in tiles(z, bbox)}
    fmts = {f"f{fmt}" for fmt in formats}
    src_bases = {b: k for b, k in cell_bases(src.list("cells/")).items()
                 if (want is None or b in want) and b.split("/")[1] in fmts and f"{b}/current.json" in k}
    dst_cur = {b for b, k in cell_bases(dst.list("cells/")).items() if f"{b}/current.json" in k}

    def one(base):
        version = json.loads(src.get(f"{base}/current.json") or b"{}").get("version")
        if not version:
            return None
        if base in dst_cur and json.loads(dst.get(f"{base}/current.json") or b"{}").get("version") == version:
            return None
        files = sorted(k for k in src_bases[base] if k.startswith(f"{base}/{version}/"))
        if f"{base}/{version}/manifest.json" not in files:
            print(f"skip {base}: version {version} has no manifest.json", file=sys.stderr)
            return None
        return (base, version, files)

    with concurrent.futures.ThreadPoolExecutor(max_workers=max(1, jobs)) as pool:
        return [t for t in pool.map(one, sorted(src_bases)) if t]


def plan(src, dst, bbox, formats):
    """[(base, version, [keys of the version folder])] to copy – current.json goes after each list."""
    todo = []
    for fmt in formats:
        for z in ZOOMS:
            for (_, x, y) in tiles(z, bbox):
                base = f"cells/f{fmt}/{z}/{x}/{y}"
                cur = src.get(f"{base}/current.json")
                if cur is None:
                    continue
                version = json.loads(cur).get("version")
                if not version:
                    continue
                there = dst.get(f"{base}/current.json")
                if there is not None and json.loads(there).get("version") == version:
                    continue
                files = src.list(f"{base}/{version}/")
                if f"{base}/{version}/manifest.json" not in files:
                    print(f"skip {base}: version {version} has no manifest.json", file=sys.stderr)
                    continue
                todo.append((base, version, files))
    return todo


def main(argv=None):
    a = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    a.add_argument("--bbox", default=",".join(map(str, GERMANY)), help="W,S,E,N (default Germany)")
    a.add_argument("--all", action="store_true", help="every published area of the source (Chriss 2026-12-13: all we built)")
    a.add_argument("--src", default="onpath-maps-test")
    a.add_argument("--dst", default="onpath-maps-production")
    a.add_argument("--formats", default="2")
    a.add_argument("--dry-run", action="store_true", help="only say what would be copied")
    a.add_argument("--jobs", type=int, default=16, help="areas copied at once (each its files, then its current.json)")
    o = a.parse_args(argv)
    bbox = None if o.all else tuple(float(v) for v in o.bbox.split(","))
    ep = r2.endpoint_from_env()
    ak, sk = os.environ["R2_ACCESS_KEY_ID"].strip(), os.environ["R2_SECRET_ACCESS_KEY"].strip()
    src, dst = Bucket(ep, o.src, ak, sk), Bucket(ep, o.dst, ak, sk)
    formats = [int(f) for f in o.formats.split(",")]
    # a big box: one listing per bucket (a tile-by-tile look takes hours for Europe)
    todo = plan_listed(src, dst, bbox, formats, o.jobs) if bbox is None or len(tiles(10, bbox)) > 5_000 else plan(src, dst, bbox, formats)
    n = sum(len(f) for _, _, f in todo)
    print(f"{len(todo)} areas / packages, {n} files + {len(todo)} current.json from {o.src} to {o.dst}"
          + (" (dry run, nothing copied)" if o.dry_run else ""))
    if o.dry_run:
        for base, version, files in todo[:20]:
            print(f"  {base} {version} ({len(files)} files)")
        import collections
        print("versions:", dict(collections.Counter(v for _, v, _ in todo).most_common(40)))
        return 0
    def one(item):
        base, version, files = item
        for k in files:
            dst.copy_from(o.src, k)
        dst.copy_from(o.src, f"{base}/current.json")  # last: only now the target sees the area as published
        return base, version

    with concurrent.futures.ThreadPoolExecutor(max_workers=max(1, o.jobs)) as pool:
        for i, (base, version) in enumerate(pool.map(one, todo), 1):
            print(f"{i}/{len(todo)} {base} {version}", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
