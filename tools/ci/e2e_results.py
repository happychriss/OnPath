"""What an E2E run really ran: python3 tools/ci/e2e_results.py <report dir> [requested Class[#method][,…]]
A skipped test (JUnit assumption, e.g. no map key) is named with its reason and never counts as passed. Exit 0 all ran green,
1 something failed, 3 a requested test was skipped or missing, or nothing ran at all (no proof)."""
import glob
import sys
import xml.etree.ElementTree as ET


def read(out):
    """[(class, method, state, reason)] of every report under [out]; state: ok, failed, skipped."""
    found = []
    for f in sorted(glob.glob(out + "/**/*.xml", recursive=True)):
        try:
            root = ET.parse(f).getroot()
        except ET.ParseError:
            continue  # expected: a half-written report of a cancelled run – it holds no result
        for tc in root.iter("testcase"):
            bad = next((e for e in (tc.find("failure"), tc.find("error")) if e is not None), None)
            skip = tc.find("skipped")
            e = bad if bad is not None else skip
            text = "" if e is None else (e.get("message") or e.text or "").strip()
            reason = text.splitlines()[0] if text else ""
            state = "ok" if e is None else "skipped" if bad is None or "AssumptionViolatedException" in reason else "failed"
            found.append((tc.get("classname") or "", tc.get("name") or "", state, reason))
    return found


def report(cases, requested=""):
    """(lines, exit code) for [cases]; [requested]: what --tests asked for, empty = the full run."""
    lines = []
    failed = [c for c in cases if c[2] == "failed"]
    skipped = [c for c in cases if c[2] == "skipped"]
    for c in failed:
        lines.append("  ✗ %s#%s: %s" % (c[0], c[1], c[3][:200]))
    for c in skipped:
        lines.append("  – skipped, NOT RUN: %s#%s: %s" % (c[0], c[1], c[3][:200] or "no reason given"))
    ran = len(cases) - len(skipped)
    lines.append("e2e_github: %d run, %d failed, %d skipped" % (ran, len(failed), len(skipped)))
    code = 1 if failed else 0
    for want in [w.strip() for w in requested.split(",") if w.strip()]:
        cls, _, method = want.partition("#")
        mine = [c for c in cases if c[0] == cls and (not method or c[1] == method)]
        if not mine or any(c[2] == "skipped" for c in mine):
            lines.append("e2e_github: RED – %s was asked for and %s" % (want, "is not in the report" if not mine else "was skipped"))
            code = code or 3
    if ran == 0:
        lines.append("e2e_github: RED – nothing ran, this proves nothing")
        code = code or 3
    return lines, code


if __name__ == "__main__":
    out_lines, exit_code = report(read(sys.argv[1]), sys.argv[2] if len(sys.argv) > 2 else "")
    print("\n".join(out_lines))
    sys.exit(exit_code)
