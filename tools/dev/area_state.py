"""Print "<id> <state> <version> [<pipeline>]" per cell id from the R2 bucket of the env (credentials from the process env – run
inside the job container with docker --env-file, never on the host): current (published, schema ok, osm_date within
<fresh days>, made with the router classes of <wayclass>), stale, old-schema, other-wayclass (a z10 cell whose manifest
names another format-2 profile hash – docs/team/go-live.md "Routing profiles frozen"), missing, cloud-building, unknown.
Usage: area_state.py <tools/cloud dir> <fresh days> <cell schema> <pkg schema> <wayclass> ids…"""
import calendar
import json
import os
import re
import sys
import time
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, sys.argv[1])
import r2  # noqa: E402

if os.environ.get("R2_BUCKET") != "onpath-maps-test":
    sys.exit("test bucket only")
store = r2.from_env(os.environ)
fresh_days, cs, ps, wayclass = float(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), sys.argv[5]
FORMAT_2 = re.compile(r"^2-[0-9a-f]{16}$")


def other_wayclass(manifest, want):
    """True when the manifest names a comparable profile hash other than [want] (RouterClassHash.isComparable rules:
    format 1 / missing = unknown, never "other")."""
    have = (manifest or {}).get("wayclass")
    return bool(have and FORMAT_2.match(str(have)) and FORMAT_2.match(want) and have != want)


def one(c):
    z, x, y = c.split("-")
    try:
        raw = store.get_bytes(f"status/f2/{c}.json")
        s = json.loads(raw) if raw else {}
        t = calendar.timegm(time.strptime(s["updated"], "%Y-%m-%dT%H:%M:%SZ")) if s.get("updated") else 0
        if (s.get("state") == "building" and time.time() - t < 70 * 60
                and not str(s.get("execution", "")).startswith("donald-")):
            return f"{c} cloud-building -"
        raw = store.get_bytes(f"cells/f2/{z}/{x}/{y}/current.json")
        if not raw:
            return f"{c} missing -"
        v = json.loads(raw)["version"]
        d, _, sch = v.rpartition("-s")
        if int(sch) < (ps if z == "7" else cs):
            return f"{c} old-schema {v}"
        age = (time.time() - calendar.timegm(time.strptime(d[:10], "%Y-%m-%d"))) / 86400
        if age > fresh_days:
            return f"{c} stale {v}"
        pipeline = "-"
        if z != "7":
            raw = store.get_bytes(f"cells/f2/{z}/{x}/{y}/{v}/manifest.json")
            m = json.loads(raw) if raw else {}
            if other_wayclass(m, wayclass):
                return f"{c} other-wayclass {v}"
            pipeline = str(m.get("pipeline", "-"))  # "git:<rev>" – map_builder.py --since asks whether it has a rule
        return f"{c} current {v} {pipeline}"
    except Exception as e:  # noqa: BLE001 – unknown = build it
        return f"{c} unknown {type(e).__name__}"


with ThreadPoolExecutor(8) as ex:
    for line in ex.map(one, sys.argv[6:]):
        print(line, flush=True)
