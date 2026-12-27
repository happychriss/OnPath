#!/usr/bin/env python3
"""Build map cells on this PC into the TEST bucket as fast as the machine allows – a self-pacing controller in place of
publish_area.sh's fixed PARALLEL (captain 2026-12-10, Chriss: "ein kluges Python-Programm, damit wir dabei keine Token
verbrennen"). Same container, same pipeline pin, same FROZEN router-class check and same bucket-state resume as
publish_area.sh (docs/design/map-hosting.md §7h); only the pacing is new:

  tools/dev/map_builder.py [options] AREA[@REV] [AREA[@REV] …]

  AREA      a folder with cells.txt (z10 ids) and optionally packages.txt (z7 region packages) – built in the given order
  @REV      also rebuild cells that are current but were made by a pipeline older than REV (git ancestry), e.g.
            hilden@67fb8495c = rebuild every cell made before the street-name rule (path / track names at z14)

Pacing (every --tick seconds, default 45):
  - measures MemAvailable, swap in use, 1-min load and free disk
  - starts one more container (BATCH cells one after the other) while MemAvailable minus what the running containers may
    still grow to their peak (--peak-gb, docker stats) is above --start-free-gb (12), swap did not grow since the last
    tick, the 1-min load is below --load-factor (1.0) × the cores, the disk has --min-disk-gb free, and at most --max-parallel run (cores)
  - below --hold-free-gb (6) it only waits; it never stops a running container for memory
  - a failed cell is queued once more at the end, then written to failed.txt
  - a 429 / limit in a build log pauses new starts until its retry_at (else 15 minutes); those cells are queued again
  - status: <state dir>/status.json + status.txt (built, running, failed, left, cells per hour, RAM, swap, load, parallel)
  - SIGUSR1 (systemctl --user kill -s USR1 <unit>): drain – no new starts, the running ones finish, then it exits
  - SIGTERM (systemctl --user stop <unit>): this run's containers are killed, status STOPPED; a new start resumes from
    the bucket (a rebuilt cell then has the new pipeline and is skipped)

Run it as a user unit:
  systemd-run --user --unit onpath-map-builder tools/dev/map_builder.py ~/onpath-cells-work/hilden@67fb8495c …

Env: R2_ENV_FILE (default ~/.config/onpath/r2-test.env, TEST bucket only), ONPATH_CELLS_WORK, ALLOW_WAYCLASS, FRESH_DAYS=30.
"""
import argparse
import json
import os
import re
import shutil
import signal
import subprocess
import sys
import time
from datetime import datetime, timezone

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, "..", ".."))
CELL_WORK = os.environ.get("ONPATH_CELLS_WORK", os.path.expanduser("~/onpath-cells-work"))
ENVF = os.environ.get("R2_ENV_FILE", os.path.expanduser("~/.config/onpath/r2-test.env"))
CELL_ID = re.compile(r"^(10-\d{1,4}-\d{1,4}|7-\d{1,3}-\d{1,3})$")


def now():
    return time.time()


def stamp():
    return datetime.now().strftime("%H:%M:%S")


class Log:
    def __init__(self, path):
        self.f = open(path, "a", buffering=1)

    def __call__(self, msg):
        self.f.write(f"[{stamp()}] {msg}\n")


def sh(cmd, **kw):
    return subprocess.run(cmd, check=True, text=True, capture_output=True, **kw).stdout


def bash_lib(script):
    """Runs [script] after sourcing cell_lib.sh (the image build and the TEST-only credentials check live there)."""
    return subprocess.run(["bash", "-c", f'set -euo pipefail; . "{HERE}/cell_lib.sh"; {script}'], text=True,
                          capture_output=True)


# ------------------------------------------------------------------------------------------------- machine readings
def meminfo():
    m = {}
    with open("/proc/meminfo") as f:
        for line in f:
            k, v = line.split(":", 1)
            m[k] = int(v.split()[0]) * 1024
    return m


def reading():
    m = meminfo()
    return {
        "avail_gb": m["MemAvailable"] / 2**30,
        "swap_gb": (m["SwapTotal"] - m["SwapFree"]) / 2**30,
        "load1": os.getloadavg()[0],
        "disk_gb": shutil.disk_usage(CELL_WORK).free / 2**30,
    }


def container_growth_gb(label, peak_gb):
    """What this run's containers may still grow to their peak (docker stats = usage without page cache)."""
    try:
        ids = sh(["docker", "ps", "-q", "--filter", f"label=onpath-builder={label}"]).split()
        if not ids:
            return 0.0, 0
        out = sh(["docker", "stats", "--no-stream", "--format", "{{.MemUsage}}", *ids])
    except subprocess.CalledProcessError:
        return 0.0, 0
    grow = 0.0
    for line in out.splitlines():
        v = line.split("/")[0].strip()
        n = float(re.sub(r"[^0-9.]", "", v) or 0)
        gb = n if v.endswith("GiB") else n / 1024 if v.endswith("MiB") else 0.0
        grow += max(0.0, peak_gb - gb)
    return grow, len(ids)


# ------------------------------------------------------------------------------------------------- the builder
class Builder:
    def __init__(self, a):
        self.a = a
        self.state_dir = a.state_dir
        os.makedirs(os.path.join(self.state_dir, "logs"), exist_ok=True)
        self.log = Log(os.path.join(self.state_dir, "run.log"))
        self.queue = []          # [(area, id)]
        self.attempts = {}
        self.running = {}        # slot -> dict(proc, cells, log, t0, area)
        self.done = []           # (id, seconds, bytes, epoch)
        self.failed = []
        self.sea = []            # open-sea cells: no map data, nothing to build
        self.pause_until = 0.0
        self.last_start = 0.0
        self.last_swap = None
        self.t_start = now()
        self.slot_seq = 0
        self.label = f"mb-{os.getpid()}"
        self.stopping = False
        self.draining = False    # SIGUSR1: no new starts, the running ones finish, then exit (restart without loss)
        self.note = ""
        self.max_seen = 0

    # ----------------------------------------------------------------------------------- prepare: code, images, state
    def prepare(self):
        a = self.a
        if a.local:  # nothing is uploaded: no credentials are read or passed on
            a.local = os.path.abspath(os.path.expanduser(a.local))
            os.makedirs(a.local, exist_ok=True)
            self.log(f"local store {a.local} – no upload")
        else:
            r = bash_lib(f'cell_check_test_env "{ENVF}"')
            if r.returncode:
                self.die("credentials: " + (r.stderr.strip().splitlines() or ["?"])[-1])
        subprocess.run(["git", "-C", REPO, "fetch", "-q", "origin", "main"], check=False)
        rev = sh(["git", "-C", REPO, "rev-parse", "--short", a.rev]).strip()
        src = os.path.join(CELL_WORK, f"main-{rev}")
        if not os.path.isdir(src):
            tmp = src + ".tmp"
            shutil.rmtree(tmp, ignore_errors=True)
            os.makedirs(tmp)
            subprocess.run(f'git -C "{REPO}" archive {rev} tools app/libs app/src/main/assets/brouter | tar -x -C "{tmp}"',
                           shell=True, check=True)
            os.rename(tmp, src)
        self.tag = f"main-{rev}"
        self.rev = rev
        self.log(f"images for pipeline {rev}")
        r = bash_lib(f'cell_build_images "{src}" "{rev}" "{self.tag}"')
        if r.returncode:
            self.die("image build failed: " + r.stderr.strip()[-300:])
        cells_py = open(os.path.join(src, "tools/cells/cells.py")).read()
        self.cs = re.search(r"^CELL_SCHEMA = (\d+)", cells_py, re.M).group(1)
        self.ps = re.search(r"^PACKAGE_SCHEMA = (\d+)", cells_py, re.M).group(1)
        self.wc = sh(["docker", "run", "--rm", "--entrypoint", "java", f"onpath-cell-job:{self.tag}", "-jar",
                      "/opt/wayclass/wayclass.jar", "--profiles", "/opt/wayclass/brouter", "--hash"]).strip()
        hashes = sh(["git", "-C", REPO, "show",
                     f"{rev}:core/src/main/kotlin/com/onpath/app/routing/RouterClassHash.kt"])
        frozen = re.search(r'const val FROZEN = "([^"]*)"', hashes).group(1)
        if self.wc != frozen and self.wc != os.environ.get("ALLOW_WAYCLASS", ""):
            self.die(f"the pipeline's profiles ({self.wc}) are not the frozen ones ({frozen}) – captain's go first")
        self.log(f"pipeline {rev}, cell schema {self.cs}, package schema {self.ps}, router classes {self.wc} (frozen)")
        for spec in a.areas:
            area, _, since = spec.partition("@")
            area = os.path.abspath(os.path.expanduser(area))
            self.queue += [(area, c) for c in self.todo(area, since)]
        if self.a.limit:
            self.queue = self.queue[: self.a.limit]  # a short trial run
        self.total = len(self.queue)
        self.log(f"{self.total} to build: " + ", ".join(
            f"{os.path.basename(x)} {sum(1 for q in self.queue if q[0] == x)}" for x in dict.fromkeys(q[0] for q in self.queue)))

    def todo(self, area, since):
        ids = []
        for name in ("cells.txt", "packages.txt"):
            p = os.path.join(area, name)
            if os.path.exists(p):
                ids += [ln.strip().replace("/", "-") for ln in open(p) if ln.strip()]
        bad = [c for c in ids if not CELL_ID.match(c)]
        if bad:
            self.die(f"{area}: bad ids {bad[:3]}")
        if self.a.local:
            build = [c for c in ids if not self.local_done(c)]
            self.log(f"{os.path.basename(area)}: {len(ids) - len(build)} in the local store, {len(build)} to build")
            return sorted(build, key=self.order)
        out = []
        for i in range(0, len(ids), 400):
            out += sh(["docker", "run", "--rm", "--network", "host", "--user", f"{os.getuid()}:{os.getgid()}",
                       "--env-file", ENVF, "-v", f"{HERE}:/dev-tools:ro", "--entrypoint", "python3",
                       f"onpath-cell-job:{self.tag}", "-I", "/dev-tools/area_state.py", "/onpath/tools/cloud",
                       os.environ.get("FRESH_DAYS", "30"), self.cs, self.ps, self.wc, *ids[i:i + 400]]).splitlines()
        if len(out) != len(ids):
            self.die(f"{area}: bucket state incomplete ({len(out)} of {len(ids)})")
        with open(os.path.join(area, "state.txt"), "w") as f:
            f.write("\n".join(out) + "\n")
        build, counts = [], {}
        for line in out:
            parts = line.split()
            c, st = parts[0], parts[1]
            if st == "current" and since and not c.startswith("7-"):
                pipe = parts[3].removeprefix("git:") if len(parts) > 3 else "-"
                if not self.has(pipe, since):
                    st = "before-" + since
            counts[st] = counts.get(st, 0) + 1
            if st not in ("current", "cloud-building"):
                build.append(c)
        self.log(f"{os.path.basename(area)}: {counts}")

        return sorted(build, key=self.order)

    @staticmethod
    def order(c):  # cells first, grouped by z7 block (shared extracts), then the packages
        z, x, y = (int(v) for v in c.split("-"))
        return (z == 7, x if z == 7 else x // 8, y if z == 7 else y // 8, x * 10000 + y)

    def local_current(self, c):
        return os.path.join(self.a.local, "cells", "f2", *c.split("-"), "current.json")

    def local_done(self, c):
        """Built into the local store. With --only-layers the published current.json + manifest.json lie there before the
        build (KEPT_FILES=stay): done = the current version's folder holds the built file."""
        cur = self.local_current(c)
        if not os.path.exists(cur) or not self.a.only_layers:
            return os.path.exists(cur)
        with open(cur) as f:
            version = json.load(f)["version"]
        return os.path.exists(os.path.join(os.path.dirname(cur), version, "pois.geojson"))

    def has(self, pipe, since):
        """True when pipeline [pipe] contains commit [since]."""
        if pipe in ("-", ""):
            return False
        return subprocess.run(["git", "-C", REPO, "merge-base", "--is-ancestor", since, pipe],
                              capture_output=True).returncode == 0

    def die(self, msg):
        self.log("ERROR: " + msg)
        self.write_status("ERROR " + msg)
        sys.exit(1)

    # ----------------------------------------------------------------------------------- one container
    def start(self):
        area = self.queue[0][0]
        kind = self.queue[0][1].split("-")[0]
        batch = [q for q in self.queue if q[0] == area and q[1].split("-")[0] == kind][: self.a.batch]
        for q in batch:
            self.queue.remove(q)
        cells = [c for _, c in batch]
        self.slot_seq += 1
        slot = f"{self.label}-{self.slot_seq}"
        work, store = os.path.join(CELL_WORK, f"work-{slot}"), os.path.join(CELL_WORK, f"store-{slot}")
        for d in (os.path.join(CELL_WORK, "src"), work, store):
            os.makedirs(d, exist_ok=True)
        blog = os.path.join(self.state_dir, "logs", f"{slot}.log")
        cmd = ["timeout", "--kill-after=60", str(len(cells) * 2700), "docker", "run", "--rm", "--name",
               f"onpath-cell-{slot}", "--label", f"onpath-builder={self.label}", "--cpus", "4", "--memory", "8g",
               "--cpu-shares", "64", "--blkio-weight", "10", "--user", f"{os.getuid()}:{os.getgid()}",
               "--network", "host", "-e", f"CELLS={' '.join(cells)}", "-e", "FORMAT=2", "-e", "SRC_DIR=/src",
               "-e", "WORK=/work", "-e", "DATA_ROOT=/store", "-e", "OMP_NUM_THREADS=1", "-e", "JAVA_XMX=2g",
               "-e", "HOME=/tmp", *(["-e", f"ONLY_LAYERS={self.a.only_layers}", *(["-e", "KEPT_FILES=stay"] if self.a.local else [])] if self.a.only_layers else []), "-e", f"CLOUD_RUN_EXECUTION=donald-{slot}-{datetime.now():%Y%m%d%H%M%S}",
               "-v", f"{CELL_WORK}/src:/src", "-v", f"{work}:/work", "-v", f"{store}:/store",
               *(["-e", "R2_LOCAL_DIR=/r2", "-v", f"{self.a.local}:/r2"] if self.a.local else ["--env-file", ENVF]),
               f"onpath-cell-job:{self.tag}"]
        proc = subprocess.Popen(cmd, stdout=open(blog, "w"), stderr=subprocess.STDOUT, start_new_session=True)
        self.running[slot] = {"proc": proc, "cells": cells, "log": blog, "t0": now(), "area": area,
                              "work": work, "store": store}
        self.last_start = now()
        self.log(f"start {slot}: {' '.join(cells)} – now {len(self.running)} running ({self.note})")

    def reap(self):
        for slot, r in list(self.running.items()):
            rc = r["proc"].poll()
            if rc is None:
                continue
            del self.running[slot]
            subprocess.run(["docker", "rm", "-f", f"onpath-cell-{slot}"], capture_output=True)
            text = open(r["log"], errors="replace").read()
            dt = now() - r["t0"]
            per = dt / len(r["cells"])
            # a server limit: "HTTP 429" / "status 429" / the doorman's code + retry_at – never "peak 429 MB"
            limited = re.search(r"(HTTP|status|code)\W{0,3}429\b|\bretry_at\b|Too Many Requests", text, re.I)
            for c in r["cells"]:
                m = re.search(rf"cell {re.escape(c)}: ready \(.*?(\d+) bytes\)", text)
                if m:
                    self.done.append((c, round(per), int(m.group(1)), now()))
                    with open(os.path.join(self.state_dir, "done.txt"), "a") as f:
                        f.write(f"{c} {round(per)} {m.group(1)} {datetime.now():%H:%M}\n")
                    continue
                if f"cell {c}: No map data exists for this area" in text:  # open sea: nothing to build, no retry
                    self.sea.append(c)
                    with open(os.path.join(self.state_dir, "sea.txt"), "a") as f:
                        f.write(c + "\n")
                    continue
                if limited:
                    self.queue.insert(0, (r["area"], c))
                    continue
                why = [ln for ln in text.splitlines() if f"cell {c}: " in ln and "sources" not in ln]
                why = (why[-1][:160] if why else f"container exit {rc}")
                self.attempts[c] = self.attempts.get(c, 0) + 1
                if self.attempts[c] < 2:
                    self.log(f"{c}: {why} – queued again")
                    self.queue.append((r["area"], c))
                else:
                    self.log(f"{c}: {why} – FAILED (twice)")
                    self.failed.append(c)
                    with open(os.path.join(self.state_dir, "failed.txt"), "a") as f:
                        f.write(f"{c} {why}\n")
            if limited:
                until = now() + 15 * 60
                m = re.search(r"retry_at\D{0,4}(\d{10}|\d{4}-\d\d-\d\dT[\d:]+Z?)", text)
                if m:
                    v = m.group(1)
                    try:
                        until = float(v) if v.isdigit() else datetime.fromisoformat(v.replace("Z", "+00:00")).timestamp()
                    except ValueError:
                        pass
                self.pause_until = max(self.pause_until, until)
                self.log(f"limit in {slot}: no new starts until {datetime.fromtimestamp(self.pause_until):%H:%M}")
            peak = re.findall(r"peak (\d+) MB", text)
            self.log(f"end {slot}: {len(r['cells'])} in {dt:.0f} s (exit {rc}), peak step "
                     f"{max(map(int, peak)) if peak else '?'} MB – {len(self.running)} running")
            shutil.rmtree(r["work"], ignore_errors=True)
            shutil.rmtree(r["store"], ignore_errors=True)

    # ----------------------------------------------------------------------------------- pacing
    def may_start(self, rd):
        a = self.a
        grow, _ = container_growth_gb(self.label, a.peak_gb)
        free = rd["avail_gb"] - grow
        swap_up = self.last_swap is not None and rd["swap_gb"] - self.last_swap > 0.05
        cores = os.cpu_count() or 4
        why = None
        if now() < self.pause_until:
            why = f"paused until {datetime.fromtimestamp(self.pause_until):%H:%M} (limit)"
        elif len(self.running) >= a.max_parallel:
            why = f"at most {a.max_parallel} at once"
        elif rd["avail_gb"] < a.hold_free_gb:
            why = f"only {rd['avail_gb']:.1f} GB free (< {a.hold_free_gb}) – waiting"
        elif free < a.start_free_gb:
            why = f"{rd['avail_gb']:.1f} GB free, {grow:.1f} GB kept for running peaks (< {a.start_free_gb} left)"
        elif swap_up:
            why = f"swap grew {rd['swap_gb'] - self.last_swap:+.2f} GB"
        elif rd["load1"] >= cores * a.load_factor:
            why = f"load {rd['load1']:.1f} ≥ {cores * a.load_factor:.0f} ({a.load_factor} × {cores} cores)"
        elif rd["disk_gb"] < a.min_disk_gb:
            why = f"disk {rd['disk_gb']:.0f} GB (< {a.min_disk_gb})"
        elif now() - self.last_start < a.stagger:
            why = "staggering starts"
        self.note = why or f"{rd['avail_gb']:.1f} GB free, {free:.1f} after peaks, load {rd['load1']:.1f}"
        return why is None

    def write_status(self, state=None):
        rd = reading()
        el = max(now() - self.t_start, 1)
        last_h = sum(1 for d in self.done if now() - d[3] < 3600)
        left = len(self.queue) + sum(len(r["cells"]) for r in self.running.values())
        rate = len(self.done) / el * 3600
        eta = datetime.fromtimestamp(now() + left / rate * 3600).strftime("%a %H:%M") if rate > 0 and left else "?"
        st = {
            "time": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "state": state or ("paused" if now() < self.pause_until else "running" if self.running or self.queue else "finished"),
            "pipeline": getattr(self, "rev", "?"), "built": len(self.done), "failed": len(self.failed), "sea": len(self.sea), "left": left,
            "running": len(self.running), "running_cells": [c for r in self.running.values() for c in r["cells"]],
            "max_parallel_seen": self.max_seen, "cells_per_hour": round(rate, 1), "cells_last_hour": last_h,
            "eta": eta, "ram_free_gb": round(rd["avail_gb"], 1), "swap_gb": round(rd["swap_gb"], 2),
            "load1": round(rd["load1"], 1), "disk_free_gb": round(rd["disk_gb"]), "pacing": self.note,
        }
        tmp = os.path.join(self.state_dir, "status.json.tmp")
        with open(tmp, "w") as f:
            json.dump(st, f, indent=1)
        os.replace(tmp, os.path.join(self.state_dir, "status.json"))
        line = (f"{datetime.now():%F %H:%M} {st['state']}: built {st['built']} / failed {st['failed']} / sea {st['sea']} / left {left} "
                f"(running {st['running']}, most {self.max_seen}) / {st['cells_per_hour']} cells/h, last hour "
                f"{last_h} / ETA {eta} – RAM {st['ram_free_gb']} GB free, swap {st['swap_gb']} GB, load "
                f"{st['load1']} – {self.note}\n")
        with open(os.path.join(self.state_dir, "status.txt.tmp"), "w") as f:
            f.write(line)
        os.replace(os.path.join(self.state_dir, "status.txt.tmp"), os.path.join(self.state_dir, "status.txt"))

    def stop(self, *_):
        self.log("stop requested – killing this run's containers")
        self.stopping = True
        ids = subprocess.run(["docker", "ps", "-q", "--filter", f"label=onpath-builder={self.label}"],
                             capture_output=True, text=True).stdout.split()
        if ids:
            subprocess.run(["docker", "kill", *ids], capture_output=True)
        for r in self.running.values():
            r["proc"].terminate()
        self.write_status("STOPPED")
        sys.exit(143)

    def drain(self, *_):
        self.log("drain requested – no new starts, the running containers finish")
        self.draining = True
        self.note = "draining"

    def run(self):
        signal.signal(signal.SIGTERM, self.stop)
        signal.signal(signal.SIGINT, self.stop)
        signal.signal(signal.SIGUSR1, self.drain)
        self.log(f"=== start (pid {os.getpid()}, label {self.label}, batch {self.a.batch}, start above "
                 f"{self.a.start_free_gb} GB, hold below {self.a.hold_free_gb} GB, at most {self.a.max_parallel})")
        self.prepare()
        prev_note = None
        while (self.queue and not self.draining) or self.running:
            self.reap()
            rd = reading()
            while self.queue and not self.draining and self.may_start(rd):
                self.start()
                self.max_seen = max(self.max_seen, len(self.running))
                rd = reading()
                break  # one start per tick: the new container's memory shows in the next reading
            # the reason for holding, logged when it changes kind (not every number) – the parallelism visible in run.log
            kind = (len(self.running), re.sub(r"[\d.+-]+", "#", self.note))
            if self.queue and kind != prev_note and not self.note.startswith("staggering"):
                self.log(f"pacing: {len(self.running)} running – {self.note}")
                prev_note = kind
            self.last_swap = rd["swap_gb"]
            self.write_status()
            time.sleep(self.a.tick)
        self.write_status("drained" if self.draining else "finished")
        self.log(f"=== finished: built {len(self.done)}, failed {len(self.failed)}")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("areas", nargs="+", help="AREA[@REV] folders, built in this order")
    p.add_argument("--state-dir", default=os.path.join(CELL_WORK, "builder"))
    p.add_argument("--local", metavar="DIR", help="no upload: write the bucket's keys into DIR (job_build.py R2_LOCAL_DIR); "
                   "cells already in DIR are skipped, the TEST bucket is neither read nor written")
    p.add_argument("--rev", default="origin/main", help="the pipeline commit (default origin/main, pinned at the start)")
    p.add_argument("--batch", type=int, default=4, help="cells per container (each start copies 1.4 GB of sources)")
    p.add_argument("--start-free-gb", type=float, default=12)
    p.add_argument("--hold-free-gb", type=float, default=6)
    p.add_argument("--peak-gb", type=float, default=4, help="one container's peak (the raw cut)")
    p.add_argument("--max-parallel", type=int, default=os.cpu_count() or 4)
    p.add_argument("--min-disk-gb", type=float, default=40)
    p.add_argument("--tick", type=float, default=45)
    p.add_argument("--load-factor", type=float, default=1.0, help="start only below this × cores of 1-min load (full power: 1.5)")
    p.add_argument("--limit", type=int, default=0, help="build only the first N of the queue (a trial)")
    p.add_argument("--only-layers", default="", help="\"pois\": build just this layer, the other files of the published version stay (job_build.py ONLY_LAYERS)")
    p.add_argument("--stagger", type=float, default=40, help="seconds between two starts")
    Builder(p.parse_args()).run()


if __name__ == "__main__":
    main()
