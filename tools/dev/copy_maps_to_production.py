#!/usr/bin/env python3
"""Copy the CURRENT map version of each area from the TEST bucket into the PRODUCTION bucket (R2, server-side copy).

    python3 -I tools/dev/copy_maps_to_production.py --env-file F                       # dry run (default): lists only
    python3 -I tools/dev/copy_maps_to_production.py --env-file F --cells cells.txt      # only these cells
    python3 -I tools/dev/copy_maps_to_production.py --env-file F --write --i-am-chriss-copying-to-production

One direction only: source `onpath-maps-test`, target `onpath-maps-production` (fixed in this file, no parameter).
Per area (cell z10 or region package z7): read cells/f2/<z>/<x>/<y>/current.json -> version -> copy every object
under cells/f2/<z>/<x>/<y>/<version>/ in the order of docs/design/map-hosting.md: all files except manifest.json, then
manifest.json, then current.json last. A failed area gets no current.json (the target keeps its old version) and the
run goes on; the errors are listed at the end and the exit code is 1. Nothing from status/, no old versions.
Resumable: an object that exists in the target with the same size and ETag is skipped.

Credentials: ONE token that reads TEST and writes PRODUCTION, from the environment or --env-file (KEY=VALUE lines):
R2_ACCOUNT_ID, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY, R2_JURISDICTION (default eu). Secrets are never printed.
Standard library only (the signing client is tools/cloud/r2.py).
"""
import argparse
import json
import os
import re
import sys
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "cloud"))
import r2  # noqa: E402

SOURCE_BUCKET = "onpath-maps-test"
TARGET_BUCKET = "onpath-maps-production"
ROOT = "cells/f2/"
CONFIRM_FLAG = "--i-am-chriss-copying-to-production"
VERSION_RE = re.compile(r"^[0-9A-Za-z][0-9A-Za-z._-]*$")
_NS = "{http://s3.amazonaws.com/doc/2006-03-01/}"


class R2Bucket(r2.R2Store):
    """r2.R2Store plus listing and a copy from another bucket (the same account and token)."""

    def list(self, prefix, delimiter=None):
        """(objects [{key,size,etag}], sub-prefixes) below prefix – all pages."""
        objs, prefixes, token = [], [], None
        while True:
            q = {"list-type": "2", "prefix": prefix}
            if delimiter:
                q["delimiter"] = delimiter
            if token:
                q["continuation-token"] = token
            url = f"{self.endpoint}/{self.bucket}?" + urllib.parse.urlencode(q, quote_via=urllib.parse.quote)
            h = r2.sign("GET", url, {}, r2.EMPTY_SHA256, self.ak, self.sk)
            with urllib.request.urlopen(urllib.request.Request(url, headers=h), timeout=self.timeout) as r:
                root = ET.fromstring(r.read())
            for c in root.iter(_NS + "Contents"):
                objs.append({"key": c.findtext(_NS + "Key"), "size": int(c.findtext(_NS + "Size") or 0),
                             "etag": (c.findtext(_NS + "ETag") or "").strip('"')})
            prefixes += [p.findtext(_NS + "Prefix") for p in root.iter(_NS + "CommonPrefixes")]
            if root.findtext(_NS + "IsTruncated") == "true":
                token = root.findtext(_NS + "NextContinuationToken")
            else:
                return objs, prefixes

    def copy_from(self, src_bucket, key):
        """Server-side CopyObject src_bucket/key -> this bucket/key (no bytes through this machine)."""
        h = {"x-amz-copy-source": f"/{src_bucket}/{urllib.parse.quote(key, safe='/~')}", "content-length": "0"}
        for attempt in range(3):
            try:
                with self._send("PUT", key, b"", r2.EMPTY_SHA256, dict(h)) as resp:
                    body = resp.read()
                if b"<Error>" in body:
                    raise OSError(f"copy {key} failed: {body[:300]!r}")
                return
            except (OSError, TimeoutError):
                if attempt == 2:
                    raise


def load_env_file(path, env):
    """KEY=VALUE lines (optional `export `, quotes, # comments) into env; values are never printed."""
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            k, v = line.split("=", 1)
            k = k.strip().removeprefix("export ").strip()
            env[k] = v.strip().strip("'\"")


def parse_cells(text):
    """Lines "z-x-y" or "z/x/y" (blank lines and # comments ignored) -> [(z, x, y)] as strings."""
    out = []
    for n, line in enumerate(text.splitlines(), 1):
        line = line.split("#", 1)[0].strip()
        if not line:
            continue
        parts = re.split(r"[-/]", line)
        if len(parts) != 3 or not all(p.isdigit() for p in parts):
            raise ValueError(f"line {n}: not z/x/y or z-x-y: {line!r}")
        out.append(tuple(str(int(p)) for p in parts))
    return out


def discover_cells(src):
    """All (z, x, y) that have a folder cells/f2/<z>/<x>/<y>/ in the source bucket."""
    out = []

    def sub(prefix):
        return [p[len(prefix):].strip("/") for p in src.list(prefix, "/")[1]]

    for z in sub(ROOT):
        for x in sub(f"{ROOT}{z}/"):
            for y in sub(f"{ROOT}{z}/{x}/"):
                if z.isdigit() and x.isdigit() and y.isdigit():
                    out.append((z, x, y))
    return out


class Copier:
    def __init__(self, src, dst, write=False, log=print):
        self.src, self.dst, self.write, self.log = src, dst, write, log
        self.areas = self.objects = self.bytes = self.skipped = 0
        self.errors = []
        self.missing = []

    def _same(self, o):
        h = self.dst.head(o["key"])
        return bool(h) and h["size"] == o["size"] and h["etag"] == o["etag"]

    def _put(self, o):
        """Copy one object unless the target has it; counts what was (or would be) copied."""
        if self._same(o):
            self.skipped += 1
            return
        if self.write:
            self.dst.copy_from(SOURCE_BUCKET, o["key"])
        self.objects += 1
        self.bytes += o["size"]

    def area(self, z, x, y):
        base = f"{ROOT}{z}/{x}/{y}/"
        cur_key = base + "current.json"
        raw = self.src.get_bytes(cur_key)
        if raw is None:
            self.missing.append(f"{z}-{x}-{y}")
            return False
        version = json.loads(raw)["version"]
        if not isinstance(version, str) or not VERSION_RE.match(version):
            raise ValueError(f"bad version {version!r}")
        prefix = f"{base}{version}/"
        objs = [o for o in self.src.list(prefix)[0] if o["key"].startswith(prefix)]
        manifest = [o for o in objs if o["key"] == prefix + "manifest.json"]
        if not manifest:
            raise ValueError(f"{prefix}manifest.json missing in the source")
        for o in sorted((o for o in objs if o not in manifest), key=lambda o: o["key"]):
            self._put(o)
        self._put(manifest[0])
        if self.src.get_bytes(cur_key) != raw:
            raise RuntimeError("current.json changed in the source during the copy")
        cur = next((o for o in self.src.list(cur_key)[0] if o["key"] == cur_key), None)
        if cur is None:
            raise RuntimeError("current.json vanished from the source")
        self._put(cur)
        self.areas += 1
        return True

    def run(self, cells):
        for z, x, y in cells:
            try:
                self.area(z, x, y)
            except Exception as e:  # noqa: BLE001 – reported at the end; this area keeps its old current.json
                self.errors.append(f"{z}-{x}-{y}: {type(e).__name__}: {e}")
                self.log(f"ERROR {z}-{x}-{y}: {type(e).__name__}: {e}")


def make_stores(env):
    ep = r2.endpoint_from_env(env)
    ak, sk = env["R2_ACCESS_KEY_ID"].strip(), env["R2_SECRET_ACCESS_KEY"].strip()
    return R2Bucket(ep, SOURCE_BUCKET, ak, sk), R2Bucket(ep, TARGET_BUCKET, ak, sk)


def main(argv=None, env=None, stores=None, out=print):
    ap = argparse.ArgumentParser(prog="copy_maps_to_production.py", description=__doc__.split("\n\n")[0])
    ap.add_argument("--env-file", help="KEY=VALUE file with the R2 token (never printed)")
    ap.add_argument("--cells", help="file with one z/x/y or z-x-y per line (default: every area of the source)")
    ap.add_argument("--write", action="store_true", help="really copy (default: dry run, writes nothing)")
    ap.add_argument(CONFIRM_FLAG, action="store_true", dest="confirmed", help="required together with --write")
    a = ap.parse_args(argv)
    if a.write and not a.confirmed:
        out(f"Refusing to write: --write needs {CONFIRM_FLAG} (target: {TARGET_BUCKET}).")
        return 2
    if a.confirmed and not a.write:
        out("Note: confirmation without --write – dry run only.")
    env = dict(os.environ if env is None else env)
    if a.env_file:
        load_env_file(a.env_file, env)
    try:
        cells = None
        if a.cells:
            with open(a.cells, encoding="utf-8") as f:
                cells = parse_cells(f.read())
        src, dst = stores if stores else make_stores(env)
    except (OSError, ValueError, KeyError) as e:
        out(f"Setup failed: {type(e).__name__}: {e}")
        return 2
    out(f"{'WRITE' if a.write else 'DRY RUN'}: {SOURCE_BUCKET} -> {TARGET_BUCKET}")
    try:
        if cells is None:
            cells = discover_cells(src)
    except Exception as e:  # noqa: BLE001
        out(f"Cannot list {SOURCE_BUCKET}: {type(e).__name__}: {e}")
        return 1
    c = Copier(src, dst, a.write, out)
    c.run(cells)
    verb = "copied" if a.write else "would copy"
    out(f"{len(cells)} areas looked at, {c.areas} complete; {verb} {c.objects} objects, {c.bytes / 1e6:.1f} MB; "
        f"{c.skipped} already in the target")
    if c.missing:
        out(f"no current.json in the source ({len(c.missing)}): {' '.join(c.missing[:20])}"
            + (" …" if len(c.missing) > 20 else ""))
        if a.cells:
            c.errors += [f"{m}: no current.json in the source" for m in c.missing]
    if c.errors:
        out(f"{len(c.errors)} ERRORS (their current.json was NOT written):")
        for e in c.errors:
            out("  " + e)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
