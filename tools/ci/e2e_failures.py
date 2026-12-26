"""Says a red E2E run in the job log: python3 tools/ci/e2e_failures.py <e2e-out dir> (called by e2e_run.sh)
Every red test method: the failure text and the first lines of its stack from the JUnit XML, then the app's own lines
(tag OnPath…) from <dir>/logcat.txt while that method ran, the last LINES of them. The report artifact holds everything,
but not every session can load it. With --texts <dir>…: only method and failure text of every report under these folders – for the
job with the map key (e2e.yml first-map): the job log is public, the app's lines stay in the report there."""
import glob
import re
import sys
import xml.etree.ElementTree as ET

LINES = 200
STACK = 12
WIDTH = 400
# the app's lines, a crash, a test's begin and end – not the shell's runtime starts nor the stack the report has already
APP = re.compile(r"\b(?:[VDIWEF] OnPath\w* *:|E AndroidRuntime *:|[IE] TestRunner *: (?:started|finished|failed): )")


def red(out):
    """[(class, method, failure text)] of every report under [out]; a failed assumption is a skip, not red."""
    found = []
    for f in sorted(glob.glob(out + "/**/*.xml", recursive=True)):
        try:
            root = ET.parse(f).getroot()
        except ET.ParseError:
            continue  # expected: a half-written report of a run that broke off
        for tc in root.iter("testcase"):
            bad = next((e for e in (tc.find("failure"), tc.find("error")) if e is not None), None)
            text = "" if bad is None else (bad.text or bad.get("message") or "").strip()
            if bad is not None and "AssumptionViolatedException" not in text:
                found.append((tc.get("classname") or "", tc.get("name") or "", text))
    return found


def stack(text):
    """The message and the first STACK frames, the test's own frames (com.onpath) always."""
    lines, frames = [], 0
    for line in text.splitlines():
        if line.lstrip().startswith("at "):
            frames += 1
            if frames > STACK and "com.onpath" not in line:
                continue
        lines.append(line)
    return lines


def app_lines(log, cls="", method=""):
    """The app's lines of [log] while [method] ran (TestRunner's started … finished); not found there: of the whole log."""
    name = "%s(%s)" % (method, cls)
    begin = max((i for i, l in enumerate(log) if method and "started: " + name in l), default=0)
    end = next((i for i in range(begin, len(log)) if method and "finished: " + name in log[i]), len(log) - 1)
    return [l for l in log[begin:end + 1] if APP.search(l)][-LINES:]


def report(out):
    try:
        log = open(out + "/logcat.txt", encoding="utf-8", errors="replace").read().splitlines()
    except OSError:
        log = []
    failed = red(out + "/results")
    lines = ["::group::E2E red: %d test method(s)" % len(failed)]
    for cls, method, text in failed:
        lines += ["✗ %s#%s" % (cls, method)] + ["  | " + l[:WIDTH * 5] for l in stack(text)]
        lines += ["  the app's log while it ran:"] + ["  | " + l[:WIDTH] for l in app_lines(log, cls, method)]
    if not failed:  # the build or the test process broke off
        lines += ["no red method in the reports – the end of the app's log:"] + ["  | " + l[:WIDTH] for l in app_lines(log)]
    if not log:
        lines.append("no logcat")
    return lines + ["::endgroup::"]


def texts(dirs):
    """Method and failure text only, no app log."""
    failed = [r for d in dirs for r in red(d)]
    lines = ["E2E red: %d test method(s)" % len(failed)]
    for cls, method, text in failed:
        lines += ["✗ %s#%s" % (cls, method)] + ["  | " + l[:WIDTH * 5] for l in stack(text)]
    return lines


if __name__ == "__main__":
    print("\n".join(texts(sys.argv[2:]) if sys.argv[1] == "--texts" else report(sys.argv[1])))
