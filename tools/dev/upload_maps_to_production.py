#!/usr/bin/env python3
"""Upload map areas built on this PC (map_builder.py --local DIR) into the PRODUCTION bucket – new areas only.

    python3 -I tools/dev/upload_maps_to_production.py DIR --env-file F                    # dry run (default): lists only
    python3 -I tools/dev/upload_maps_to_production.py DIR --env-file F --write --i-am-chriss-copying-to-production

Target fixed in this file: `onpath-maps-production`. An area that already has a current.json there (built on demand
meanwhile) is left as it is. Per area: every file checked against the manifest (size, SHA-256), then uploaded in the
order of docs/design/map-hosting.md: files, manifest.json, current.json last – a broken upload never shows half an
area. Resumable: an object with the same size and MD5 in the target is skipped. Nothing from status/ is uploaded.

Credentials (environment or --env-file, never printed): R2_ACCOUNT_ID, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY,
R2_JURISDICTION (default eu) – a token with Object Read & Write on onpath-maps-production only. Standard library only.
"""
import argparse
import hashlib
import json
import os
import sys
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "cloud"))
import r2  # noqa: E402
from copy_maps_to_production import CONFIRM_FLAG, ROOT, TARGET_BUCKET, VERSION_RE, load_env_file  # noqa: E402

IMMUTABLE = "public, max-age=31536000, immutable"


def content_type(name):
    """As job_build.py content_type."""
    if name.endswith(".geojson"):
        return "application/geo+json"
    return "application/json" if name.endswith(".json") else "application/octet-stream"


def digests(path):
    sha, md5 = hashlib.sha256(), hashlib.md5()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            sha.update(b)
            md5.update(b)
    return sha.hexdigest(), md5.hexdigest()


def areas(root):
    """(z, x, y) of every finished area (current.json present) below root/cells/f2/."""
    base = os.path.join(root, ROOT)
    for z in sorted(os.listdir(base)):
        for x in sorted(os.listdir(os.path.join(base, z))):
            for y in sorted(os.listdir(os.path.join(base, z, x))):
                if os.path.exists(os.path.join(base, z, x, y, "current.json")):
                    yield z, x, y


def upload_area(dst, root, area, write):
    """("new" | "there", objects, bytes); raises when the local area is not complete."""
    prefix = f"{ROOT}{'/'.join(area)}/"
    with open(os.path.join(root, prefix, "current.json"), "rb") as f:
        current = f.read()
    version = json.loads(current)["version"]
    if not VERSION_RE.match(version):
        raise ValueError(f"bad version {version!r}")
    vdir = os.path.join(root, prefix, version)
    with open(os.path.join(vdir, "manifest.json"), "rb") as f:
        manifest = f.read()
    files = []
    for e in json.loads(manifest)["files"]:
        p = os.path.join(vdir, e["name"])
        sha, md5 = digests(p)
        if os.path.getsize(p) != e["size"] or sha != e["sha256"]:
            raise ValueError(f"{e['name']} differs from the manifest")
        files.append((e["name"], p, e["size"], md5))
    if not files:
        raise ValueError("empty manifest")
    if dst.head(prefix + "current.json"):
        return "there", 0, 0
    n = size = 0
    for name, p, length, md5 in files:
        key = f"{prefix}{version}/{name}"
        have = dst.head(key)
        if have and have["size"] == length and have["etag"] == md5:
            continue
        if write:
            dst.put_file(key, p, content_type(name), IMMUTABLE)
        n, size = n + 1, size + length
    if write:
        dst.put_bytes(f"{prefix}{version}/manifest.json", manifest, "application/json", IMMUTABLE)
        dst.put_bytes(prefix + "current.json", current, "application/json", "no-cache")
    return "new", n, size


def run(dst, root, write, log=print, workers=8):
    todo, done, there, objects, size, errors = list(areas(root)), 0, 0, 0, 0, []

    def one(a):
        try:
            return a, upload_area(dst, root, a, write)
        except Exception as e:  # noqa: BLE001 – reported at the end; this area stays invisible (no current.json)
            return a, e
    with ThreadPoolExecutor(workers) as ex:
        for i, (a, r) in enumerate(ex.map(one, todo), 1):
            if isinstance(r, Exception):
                errors.append(f"{'-'.join(a)}: {type(r).__name__}: {r}")
            else:
                there += r[0] == "there"
                done += r[0] == "new"
                objects, size = objects + r[1], size + r[2]
            if i % 100 == 0:
                log(f"{i} of {len(todo)}")
    log(f"{'uploaded' if write else 'DRY RUN, would upload'}: {done} areas, {objects} files, {size / 1e9:.2f} GB; "
        f"already there: {there}; errors: {len(errors)}")
    for e in errors:
        log("ERROR " + e)
    return 1 if errors else 0


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("dir")
    p.add_argument("--env-file")
    p.add_argument("--write", action="store_true")
    p.add_argument(CONFIRM_FLAG, dest="confirmed", action="store_true")
    a = p.parse_args()
    if a.write and not a.confirmed:
        p.error(f"--write needs {CONFIRM_FLAG}")
    env = dict(os.environ)
    if a.env_file:
        load_env_file(a.env_file, env)
    if env.get("R2_BUCKET", TARGET_BUCKET) != TARGET_BUCKET:
        p.error(f"these credentials are for {env['R2_BUCKET']}, not {TARGET_BUCKET}")
    dst = r2.R2Store(r2.endpoint_from_env(env), TARGET_BUCKET, env["R2_ACCESS_KEY_ID"], env["R2_SECRET_ACCESS_KEY"])
    sys.exit(run(dst, a.dir, a.write))


if __name__ == "__main__":
    main()
