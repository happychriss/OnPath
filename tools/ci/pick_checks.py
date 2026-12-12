#!/usr/bin/env python3
"""What CI runs for a change (docs/team/testing.md „Only what the change can break“). Reads the changed files and
answers, for the train (tools/ci/train.sh):

    unit=none|gate|full        unit.yml: nothing, the gate's selection (tools/ci/gate.sh), or everything
    web=none|full|groups:a,b   web.yml: nothing, everything, or only these smoke groups (no jvm job)
    docs=0|1                   the doc checks without Gradle (backlog size, web parity) – always for a docs change
    release=0|1                the version line, the release notes or release.yml: a release – train.sh refuses it
    warn='…'                   what landing also does (the test map server rolls out) – said, not refused
    why='…'

Rules: core, state, strings, web/parity.json, Gradle, workflows and tools/ci itself → full on both
sides; app/ only → unit by the gate, web only for a file of app/web-shared-files.txt; one smoke of web.yml's matrix
changed → its group; other web/ → web full; docs/ → the doc checks. When in doubt: full, never less – a file no rule
knows is full on both sides.

Usage: tools/ci/pick_checks.py FILE…   or   tools/ci/pick_checks.py --diff BASE HEAD
"""
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RANK = {"none": 0, "gate": 1, "groups": 1, "full": 2}

FULL_BOTH = re.compile(
    r"^(core/|state/|strings/|web/parity\.json$|web/strings/|gradle/|gradlew(\.bat)?$|[^/]+\.gradle\.kts$|gradle\.properties$"
    r"|\.github/|tools/ci/|tools/routing/jvm-test/|app/libs/|app/src/main/assets/|app/src/main/AndroidManifest\.xml$|app/proguard)")
RELEASE = re.compile(r"^(app/build\.gradle\.kts$|docs/release-notes/|\.github/workflows/release\.yml$)")
# a push of these to main rolls the test map server out (maps-deploy.yml) – said, not refused
MAP_SERVER = re.compile(r"^(tools/cloud/|tools/cells/|tools/[^/]+\.py$)")
DOCS = re.compile(r"^(docs/|[^/]+\.md$|\.claude/)")
SMOKE = re.compile(r"^web/app/test/([A-Za-z0-9_-]+-smoke)\.mjs$")


def shared_app_files(root=ROOT):
    """app/web-shared-files.txt as repository paths: [files] below app/src/main/java/com/onpath/app/, [tests] below
    app/src/test/java/com/onpath/app/ (a [tests] line may also name a core test – those are full anyway)."""
    out, section = set(), None
    for line in (root / "app/web-shared-files.txt").read_text().splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("["):
            section = line
            continue
        if section == "[files]":
            out.add("app/src/main/java/com/onpath/app/" + line)
        elif section == "[tests]":
            out.add("app/src/test/java/com/onpath/app/" + line)
    return out


def smoke_groups(root=ROOT):
    """{smoke name: {groups}} from web.yml: a step `if: matrix.group == 'g'` whose run (one line or a block) is `node test/<name>.mjs …`."""
    groups, cond = {}, None
    for line in (root / ".github/workflows/web.yml").read_text().splitlines():
        if re.match(r"\s*- (name|uses):", line):
            cond = None  # a new step
        m = re.search(r"if:\s*(.*matrix\.group.*)$", line)
        if m:
            cond = re.findall(r"matrix\.group == '([a-z-]+)'", m.group(1))
        m = re.search(r"(?:run:\s*|^\s*)node test/([A-Za-z0-9_-]+-smoke)\.mjs", line)  # one-line run or a run: | block
        if m and cond:
            groups.setdefault(m.group(1), set()).update(cond)
    return groups


CLASS_1 = re.compile(r"(/|^)(recording|tracking|sync|plansync|data|backup|db|migration)/|Migration|Recording|Sync", re.I)


def wobblers(root=ROOT):
    """tools/ci/wobblers.txt: [(pattern, file)] – the known flaky tests train.sh may run once more."""
    out = []
    for line in (root / "tools/ci/wobblers.txt").read_text().splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        parts = [x.strip() for x in line.split("|")]
        if len(parts) < 3 or not parts[0] or not parts[1]:
            raise ValueError(f"wobblers.txt: PATTERN | FILE | since – {line!r}")
        out.append((parts[0], parts[1]))
    return out


def select(files, shared=None, smokes=None):
    shared = shared_app_files() if shared is None else shared
    smokes = smoke_groups() if smokes is None else smokes
    unit, web, groups, docs, release, why, warn = "none", "none", set(), 0, 0, [], []

    def up(u=None, w=None, reason=""):
        nonlocal unit, web
        if u and RANK[u] > RANK[unit]:
            unit = u
        if w and RANK[w] > RANK[web]:
            web = w
        if reason and reason not in why:
            why.append(reason)

    for f in files:
        if MAP_SERVER.match(f) and "landing rolls the test map server out (maps-deploy.yml)" not in warn:
            warn.append("landing rolls the test map server out (maps-deploy.yml)")
        if RELEASE.match(f):
            release = 1
            up("full", "full", f"release file {f}")
        elif FULL_BOTH.match(f):
            up("full", "full", f"shared/build {f.split('/')[0]}")
        elif DOCS.match(f):
            docs = 1
            up(reason="docs")
        elif f.startswith("app/"):
            up("gate", None, "app")
            if f in shared:
                up(None, "full", f"web-shared {f.rsplit('/', 1)[-1]}")
        elif SMOKE.match(f) and SMOKE.match(f).group(1) in smokes:
            name = SMOKE.match(f).group(1)
            groups |= smokes[name]
            up(None, "groups", f"smoke {name}")
        elif f.startswith("web/"):
            up(None, "full", "web")
        else:
            up("full", "full", f"unknown {f}")
    if docs == 0 and files and unit == "none" and web == "none":
        docs = 1
    web_out = "groups:" + ",".join(sorted(groups)) if web == "groups" else web
    return {"unit": unit, "web": web_out, "docs": docs, "release": release, "why": "; ".join(why) or "nothing changed",
            "warn": "; ".join(warn)}


def main(argv):
    if argv[:1] == ["--wobblers"]:  # PATTERN<TAB>FILE per line, for train.sh
        for pat, f in wobblers():
            print(f"{pat}\t{f}")
        return
    if argv[:1] == ["--diff"]:
        base, head = argv[1], argv[2]
        out = subprocess.run(["git", "diff", "-z", "--name-only", "--no-renames", f"{base}...{head}"], cwd=ROOT,
                             check=True, capture_output=True, text=True).stdout
        files = [f for f in out.split("\0") if f]
    else:
        files = argv
    r = select(files)
    for k in ("unit", "web", "docs", "release"):
        print(f"{k}={r[k]}")
    print("why='" + r["why"].replace("'", "") + "'")
    print("warn='" + r["warn"].replace("'", "") + "'")


if __name__ == "__main__":
    main(sys.argv[1:])
