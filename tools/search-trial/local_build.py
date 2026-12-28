#!/usr/bin/env python3
"""The index on a computer of our own that keeps the OpenStreetMap extracts and afterwards loads only the changes. Puts nothing online.

  local_build.py DATA load              # every extract of extracts.txt that is not there yet, two at a time, 20 MB/s together, md5 checked
  local_build.py DATA update [KEY …]    # the changes since then, extract by extract (pyosmium-up-to-date, from Geofabrik's own updates)
  local_build.py DATA read [KEY …]      # extract_osm.py and extract_cells.py for every country whose extract is newer than its names
  local_build.py DATA index OUT_DIR     # build_index.py; OUT_DIR must be new

DATA: osm/ the extracts, names/ what was read, log/. Needs osmium-tool and pip install osmium shapely scipy numpy pyarrow (versions in
search-trial.yml), all on the PATH of the python that runs this. RESERVE_GB (12) stays free for whatever else runs, JOBS (6) at most side by side.
"""
import glob
import os
import re
import shutil
import subprocess
import sys
import time
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
SERVER, RESERVE, JOBS = "https://download.geofabrik.de/", float(os.environ.get("RESERVE_GB", 12)), int(os.environ.get("JOBS", 6))
ENV = {**os.environ, "OSMIUM_POOL_THREADS": "4", "OMP_NUM_THREADS": "4", "JOBS": str(JOBS)}


def countries():
    """key, path on the server, box or None"""
    for line in open(os.path.join(HERE, "extracts.txt"), encoding="utf-8"):
        if not line.startswith("#"):
            for c in line.split()[1:]:
                key, path = c.split(":")
                path, _, box = path.partition("@")
                yield key, path, box or None


def say(*a):
    print(time.strftime("%T"), *a, flush=True)


def extract(data, path):
    return os.path.join(data, "osm", path.replace("/", "_") + ".osm.pbf")


def out_of(cmd):
    return subprocess.run(cmd, capture_output=True, text=True).stdout.strip()


def load_one(data, path, refused):
    to, url = extract(data, path), f"{SERVER}{path}-latest.osm.pbf"
    if os.path.exists(to):
        return True
    for turn in range(1, 6):
        if refused:
            return False
        md5 = out_of(["curl", "-fsSL", "-m", "60", url + ".md5"])[:32]
        code = out_of(["curl", "-sSL", "-C", "-", "--limit-rate", "10M", "--connect-timeout", "30", "--speed-limit", "1000", "--speed-time", "120", "-o", to + ".part", "-w", "%{http_code}", url])
        if code in ("403", "429", "503"):  # too much for the server: stop everything, never press on
            refused.append(path)
            say(path, "refused", code)
            return False
        # now and then the server has no md5 for a file: then every block of it has to be readable
        whole = out_of(["md5sum", to + ".part"])[:32] == md5 if md5 else code == "200" and subprocess.run(["osmium", "fileinfo", "-e", "-F", "pbf", to + ".part"], capture_output=True).returncode == 0
        if whole:
            os.rename(to + ".part", to)
            say(path, os.path.getsize(to))
            return True
        say(path, "turn", turn, "code", code)
        if code in ("200", "206", "416") and os.path.exists(to + ".part"):  # complete, but another day's file by now
            os.remove(to + ".part")
        time.sleep(60 * turn)
    return False


def load(data):
    refused, paths = [], list(dict.fromkeys(p for _, p, _ in countries()))
    with ThreadPoolExecutor(2) as pool:
        done = list(pool.map(lambda p: load_one(data, p, refused), paths))
    sys.exit(None if all(done) else f"{done.count(False)} extracts are missing: run it again later")


def update(data, only):
    """One after the other: every day is a small file of its own for every extract. An extract that is up to date stays untouched."""
    bad = 0
    for path in dict.fromkeys(p for key, p, _ in countries() if not only or key in only):
        f = extract(data, path)
        new = f + ".new.osm.pbf"
        done = subprocess.run(["pyosmium-up-to-date", "--size", "500", "-o", new, f], capture_output=True, text=True)
        # 0: up to date now, without a file when nothing is new; 1: more to load
        if done.returncode in (0, 1) and os.path.exists(new):
            os.replace(new, f)
        elif done.returncode:
            bad += 1
        say(path, "code", done.returncode, done.stderr.strip()[-200:])
        time.sleep(1)
    sys.exit(f"{bad} extracts failed" if bad else None)


def read_one(data, key, path, box):
    names, work = os.path.join(data, "names"), os.path.join(data, "work", key)
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(os.path.join(work, "cells"))
    pbf, run = extract(data, path), lambda *a: subprocess.run(a, check=True, env=ENV, stdout=log, stderr=log)
    with open(os.path.join(data, "log", key + ".log"), "w") as log:
        if box:
            run("osmium", "extract", "--no-progress", "-b", box, "-o", work + "/map.osm.pbf", pbf)
            pbf = work + "/map.osm.pbf"
        run(sys.executable, os.path.join(HERE, "extract_osm.py"), pbf, f"{work}/{key}.tsv")
        run("/usr/bin/time", "-f", f"{key}: %M kB memory, %E", sys.executable, os.path.join(HERE, "extract_cells.py"), pbf, work + "/cells", key)
    for f in glob.glob(f"{work}/cells/{key}.*.tsv"):
        os.replace(f, os.path.join(names, os.path.basename(f)))
    old = os.path.join(names, "cells", key)
    shutil.rmtree(old, ignore_errors=True)
    os.rename(f"{work}/cells/{key}", old)
    # the state of the map, for whoever builds the same index again (the licence asks for it)
    date = out_of(["osmium", "fileinfo", "-g", "header.option.osmosis_replication_timestamp", extract(data, path)])
    with open(os.path.join(names, key + ".date"), "w") as f:
        f.write(f"{path}\t{date}\n")
    os.replace(f"{work}/{key}.tsv", os.path.join(names, key + ".tsv"))  # the last one: now it counts as read
    shutil.rmtree(work)


def read(data, only):
    os.makedirs(os.path.join(data, "names", "cells"), exist_ok=True)
    os.makedirs(os.path.join(data, "log"), exist_ok=True)
    todo = []
    for key, path, box in countries():
        pbf, done = extract(data, path), os.path.join(data, "names", key + ".tsv")
        if only and key not in only or not os.path.exists(pbf):
            continue
        if only or not os.path.exists(done) or os.path.getmtime(done) < os.path.getmtime(pbf):
            todo.append((2.2 + 1.0 * os.path.getsize(pbf) / 1e9, key, path, box))  # GB of memory at most, measured with whole countries
    todo.sort(key=lambda t: t[:2], reverse=True)
    free = lambda: int(re.search(r"MemAvailable:\s+(\d+)", open("/proc/meminfo").read())[1]) / 1e6
    running, failed, started = {}, [], time.time()
    say(len(todo), "to read")
    with ThreadPoolExecutor(JOBS) as pool:
        while todo or running:
            for f in [f for f in running if f.done()]:
                need, key, t0 = running.pop(f)
                say(key, f"{time.time() - t0:.0f} s", f.exception() or "ok")
                failed += [key] if f.exception() else []
            # half of what the running ones need may still be to come
            room = free() - RESERVE - sum(need for need, _, t0 in running.values()) * 0.5
            job = next((t for t in todo if t[0] < room), None) if len(running) < JOBS else None
            if job:
                todo.remove(job)
                running[pool.submit(read_one, data, *job[1:])] = job[0], job[1], time.time()
            else:
                time.sleep(1)
    say(f"end after {(time.time() - started) / 60:.0f} minutes, failed: {' '.join(failed) or 'none'}")
    sys.exit(1 if failed else None)


def index(data, out):
    if os.path.exists(out):
        sys.exit(f"{out} is there already")
    names, keys = os.path.join(data, "names"), [k for k, _, _ in countries()]
    missing = [k for k in keys if not os.path.exists(f"{names}/{k}.tsv")]
    if missing:
        sys.exit("not read yet: " + " ".join(missing))
    some = lambda *endings: [f for k in sorted(keys) for e in endings if os.path.exists(f := f"{names}/{k}{e}")]
    for step in (["cells", names + "/cells", *some(".tsv")], ["towns", *some(".places.tsv")], ["peaks", *some(".tsv", ".stations.tsv", ".sights.tsv")], ["shards"]):
        say(step[0])
        subprocess.run([sys.executable, os.path.join(HERE, "build_index.py"), out, *step], check=True, env=ENV)
    overture = re.search(r'^OVERTURE = ".*release/([^/]*)/', open(os.path.join(HERE, "build_index.py")).read(), re.M)[1]
    with open(os.path.join(out, "sources.txt"), "w") as f:
        f.writelines(sorted({open(p).read() for p in some(".date")}))
        f.write(f"Overture Maps divisions\t{overture}\n")
    say("done")


if __name__ == "__main__":
    data, what, more = os.path.abspath(sys.argv[1]), sys.argv[2] if len(sys.argv) > 2 else "", sys.argv[3:]
    if what == "load":
        os.makedirs(os.path.join(data, "osm"), exist_ok=True)
        load(data)
    elif what == "update":
        update(data, more)
    elif what == "read":
        read(data, more)
    elif what == "index" and more:
        index(data, os.path.abspath(more[0]))
    else:
        sys.exit(__doc__)
