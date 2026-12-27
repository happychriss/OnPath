#!/usr/bin/env python3
"""Upload map areas built on this PC (map_builder.py --local DIR) into the PRODUCTION bucket – new areas, or new places
of areas that are there (--update-places).

    python3 -I tools/dev/upload_maps_to_production.py DIR --env-file F                    # dry run (default): lists only
    python3 -I tools/dev/upload_maps_to_production.py DIR --env-file F --write --i-am-chriss-copying-to-production

Target fixed in this file: `onpath-maps-production`. An area that already has a current.json there (built on demand
meanwhile) is left as it is. Per area: every file checked against the manifest (size, SHA-256), then uploaded in the
order of docs/design/map-hosting.md: files, manifest.json, current.json last – a broken upload never shows half an
area. Resumable: an object with the same size and MD5 in the target is skipped. Nothing from status/ is uploaded.

New versions of areas that are there – places only (map_builder.py --only-layers pois --local DIR):

    … DIR --update-places --journal J.jsonl [--cells F]              # dry run; with --write + the flag: publishes
    … --rollback J.jsonl [--cells F]                                 # the versions from before, same rules

An area is updated only while production still shows the version it was built from (manifest `reused_from`); one that was
rebuilt meanwhile is listed as "changed" and left alone. The kept files are copied inside the bucket and compared
(size + ETag), the new ones uploaded, then manifest.json, then the journal line {area, from, to}, then current.json. The
old version's folder is never touched (the doorman's cleanup keeps the current and the previous version), so a rollback
only points current.json back – and only where it still shows the version of the journal.

    … --target test …                                                # the same two on the TEST bucket, tried there first

--target test (only with --update-places / --rollback) needs the TEST credentials (R2_BUCKET=onpath-maps-test in them) and
no confirm flag; without it the target is production and --write needs the flag. Each target has its own journal.

Credentials (environment or --env-file, never printed): R2_ACCOUNT_ID, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY,
R2_JURISDICTION (default eu) – a token with Object Read & Write on onpath-maps-production only. Standard library only.
"""
import argparse
import hashlib
import json
import os
import sys
import threading
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "cloud"))
import r2  # noqa: E402
from copy_maps_to_production import CONFIRM_FLAG, ROOT, SOURCE_BUCKET, TARGET_BUCKET, VERSION_RE, load_env_file  # noqa: E402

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


def shown(dst, prefix):
    raw = dst.get_bytes(prefix + "current.json")
    return json.loads(raw)["version"] if raw else None


def update_area(dst, root, area, write, note):
    """("updated" | "there" | "changed" | "unbuilt", objects, bytes); raises when a file is not what the manifest says."""
    prefix = f"{ROOT}{'/'.join(area)}/"
    with open(os.path.join(root, prefix, "current.json"), "rb") as f:
        current = f.read()
    version = json.loads(current)["version"]
    vdir = os.path.join(root, prefix, version)
    with open(os.path.join(vdir, "manifest.json"), "rb") as f:
        manifest = f.read()
    m = json.loads(manifest)
    old = m.get("reused_from")
    if not os.path.exists(os.path.join(vdir, "pois.geojson")):
        return "unbuilt", 0, 0  # only the published manifest lies here
    if m["version"] != version or m["cell"] != "-".join(area) or not all(VERSION_RE.match(v or "") for v in (version, old)) \
            or version == old:
        raise ValueError(f"bad versions {old!r} → {version!r}")
    now = shown(dst, prefix)
    if now != old:
        return ("there" if now == version else "changed"), 0, 0
    was = {e["name"]: e for e in json.loads(dst.get_bytes(f"{prefix}{old}/manifest.json"))["files"]}
    if set(was) != {e["name"] for e in m["files"]}:
        raise ValueError("other files than the published version")
    n = size = 0
    for e in m["files"]:
        name, key, p = e["name"], f"{prefix}{version}/{e['name']}", os.path.join(vdir, e["name"])
        if os.path.exists(p):
            sha, md5 = digests(p)
            if os.path.getsize(p) != e["size"] or sha != e["sha256"]:
                raise ValueError(f"{name} differs from the manifest")
            if write:
                dst.put_file(key, p, content_type(name), IMMUTABLE)
            n, size = n + 1, size + e["size"]
            continue
        if (was[name]["size"], was[name]["sha256"]) != (e["size"], e["sha256"]):
            raise ValueError(f"{name} is not the published version's")
        src = dst.head(f"{prefix}{old}/{name}")
        if not src or src["size"] != e["size"]:
            raise ValueError(f"{name} of {old} is missing or has another size")
        if write:
            dst.copy(f"{prefix}{old}/{name}", key)
            if dst.head(key) != src:
                raise ValueError(f"the copy of {name} differs")
    if write:
        dst.put_bytes(f"{prefix}{version}/manifest.json", manifest, "application/json", IMMUTABLE)
        if shown(dst, prefix) != old:
            return "changed", 0, 0  # rebuilt while the files were copied
        note({"area": "-".join(area), "from": old, "to": version})
        dst.put_bytes(prefix + "current.json", current, "application/json", "no-cache")
    return "updated", n, size


def rollback_area(dst, line, write):
    prefix = f"{ROOT}{line['area'].replace('-', '/')}/"
    now = shown(dst, prefix)
    if now != line["to"]:
        return ("there" if now == line["from"] else "changed"), 0, 0
    if not dst.head(f"{prefix}{line['from']}/manifest.json"):
        raise ValueError(f"{line['from']} is gone")
    if write:
        dst.put_bytes(prefix + "current.json", json.dumps({"version": line["from"]}).encode(), "application/json", "no-cache")
    return "back", 0, 0


def run_all(todo, one, write, log=print, workers=8):
    """[one](item) for every item; prints the counts per result, the areas left alone and the errors. 1 on errors."""
    counts, objects, size, errors, left = {}, 0, 0, [], []

    def safe(a):
        try:
            return a, one(a)
        except Exception as e:  # noqa: BLE001 – reported at the end; this area keeps the version it shows
            return a, e
    with ThreadPoolExecutor(workers) as ex:
        for i, (a, r) in enumerate(ex.map(safe, todo), 1):
            name = a["area"] if isinstance(a, dict) else "-".join(a)
            if isinstance(r, Exception):
                errors.append(f"{name}: {type(r).__name__}: {r}")
            else:
                counts[r[0]] = counts.get(r[0], 0) + 1
                objects, size = objects + r[1], size + r[2]
                if r[0] == "changed":
                    left.append(name)
            if i % 100 == 0:
                log(f"{i} of {len(todo)}")
    log(f"{'done' if write else 'DRY RUN'}: {counts}, {objects} files, {size / 1e6:.1f} MB uploaded; errors: {len(errors)}")
    if left:
        log("changed meanwhile, left alone: " + " ".join(left))
    for e in errors:
        log("ERROR " + e)
    return 1 if errors else 0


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


def target_bucket(target, env):
    """The bucket of [target]; raises when the credentials are not for it. TEST credentials must name their bucket."""
    bucket = {"production": TARGET_BUCKET, "test": SOURCE_BUCKET}[target]
    if env.get("R2_BUCKET", TARGET_BUCKET) != bucket:
        raise ValueError(f"these credentials are for {env.get('R2_BUCKET', TARGET_BUCKET)}, not {bucket}")
    return bucket


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("dir", nargs="?")
    p.add_argument("--update-places", action="store_true")
    p.add_argument("--journal", help="--update-places: one JSON line per published area is added here")
    p.add_argument("--rollback", metavar="JOURNAL")
    p.add_argument("--cells", help="only the areas (10-x-y) of this file")
    p.add_argument("--target", choices=["test", "production"], default="production")
    p.add_argument("--env-file")
    p.add_argument("--write", action="store_true")
    p.add_argument(CONFIRM_FLAG, dest="confirmed", action="store_true")
    a = p.parse_args()
    if a.write and not a.confirmed and a.target == "production":
        p.error(f"--write needs {CONFIRM_FLAG}")
    if a.target == "test" and (a.confirmed or not (a.update_places or a.rollback)):
        p.error(f"--target test: only with --update-places or --rollback, and never with {CONFIRM_FLAG}")
    if bool(a.dir) == bool(a.rollback):
        p.error("DIR or --rollback JOURNAL")
    if a.update_places and a.write and not a.journal:
        p.error("--update-places --write needs --journal (the way back)")
    if a.cells and not (a.update_places or a.rollback):
        p.error("--cells: only with --update-places or --rollback")
    env = dict(os.environ)
    if a.env_file:
        load_env_file(a.env_file, env)
    try:
        bucket = target_bucket(a.target, env)
    except ValueError as e:
        p.error(str(e))
    print(f"target: {bucket}")
    dst = r2.R2Store(r2.endpoint_from_env(env), bucket, env["R2_ACCESS_KEY_ID"], env["R2_SECRET_ACCESS_KEY"])
    only = {ln.strip() for ln in open(a.cells) if ln.strip()} if a.cells else None
    if a.rollback:
        lines = {}
        for ln in open(a.rollback):
            e = json.loads(ln)
            lines[e["area"]] = e
        todo = [e for c, e in lines.items() if only is None or c in only]
        sys.exit(run_all(todo, lambda e: rollback_area(dst, e, a.write), a.write))
    if a.update_places:
        lock = threading.Lock()

        def note(e):
            with lock, open(a.journal, "a") as f:
                f.write(json.dumps(e) + "\n")
        todo = [x for x in areas(a.dir) if only is None or "-".join(x) in only]
        sys.exit(run_all(todo, lambda x: update_area(dst, a.dir, x, a.write, note), a.write))
    sys.exit(run(dst, a.dir, a.write))


if __name__ == "__main__":
    main()
