#!/usr/bin/env python3
"""The planner's Node checks and browser smokes as .github/workflows/web.yml runs them, one per line, for
web/parity/check-web.sh: web.yml is the one list (code audit WD12, 2026-12-15) – a smoke added there runs here too.

    web/parity/web_steps.py SEGMENTS CELLS [GROUP]

Prints `<dir>\t<command>`: dir `.` (repository root) or `web/app` (the step's working-directory), the command with the CI
paths replaced – $GITHUB_WORKSPACE/segments → SEGMENTS, $GITHUB_WORKSPACE/ci-cells/store → CELLS, any other
$GITHUB_WORKSPACE/<x> → a folder that is not there (as in CI) – and a `| tee …` cut off. With GROUP only the steps of
that smoke group (`if: matrix.group == 'GROUP'`). Fails when the list comes out empty (web.yml changed its form).
"""
import re
import shlex
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
NODE = re.compile(r"^(?:\s*run:)?\s*(node (?:web/app/)?test/[A-Za-z0-9_-]+\.mjs.*)$")


def steps(text, seg, cells, group=None):
    out, cond, wd = [], None, "."
    for line in text.splitlines():
        if re.match(r"\s*- (name|uses):", line):
            cond, wd = None, "."  # a new step
        m = re.search(r"if:\s*(.*matrix\.group.*)$", line)
        if m:
            cond = re.findall(r"matrix\.group == '([a-z-]+)'", m.group(1))
        m = re.match(r"\s*working-directory:\s*(\S+)", line)
        if m:
            wd = m.group(1)
        m = NODE.match(line)
        if not m:
            continue
        cmd = m.group(1).split(" | ")[0].strip()
        if group and (not cond or group not in cond):
            continue
        cmd = cmd.replace("$GITHUB_WORKSPACE/segments", shlex.quote(seg)).replace("$GITHUB_WORKSPACE/ci-cells/store", shlex.quote(cells))
        cmd = re.sub(r"\$GITHUB_WORKSPACE/(\S+)", lambda x: shlex.quote(str(ROOT / "web/engine/build/not-there" / x.group(1))), cmd)
        if "$" in cmd:
            raise SystemExit(f"web_steps: a CI variable left in {cmd!r}")
        out.append((wd, cmd))
    return out


def main(argv):
    if len(argv) not in (3, 4):
        raise SystemExit(__doc__)
    found = steps((ROOT / ".github/workflows/web.yml").read_text(), argv[1], argv[2], argv[3] if len(argv) == 4 else None)
    if not found:
        raise SystemExit("web_steps: no node step found in web.yml")
    for wd, cmd in found:
        print(f"{wd}\t{cmd}")


if __name__ == "__main__":
    main(sys.argv)
