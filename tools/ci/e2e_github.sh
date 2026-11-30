#!/usr/bin/env bash
# Run the E2E tests on GitHub's emulator from any session (cloud sessions have no KVM; donald runs them locally with
# tools/dev/device.sh). Dispatches .github/workflows/e2e.yml by REST (`gh issue`/GraphQL is blocked in cloud sessions).
#   tools/ci/e2e_github.sh [--tests Class[,Class#method]] [--ref main] [--wait] [--out DIR] [--force]
#     --tests  only this class or Class#method – ONE entry: of a comma list only the first runs and the run goes red
#              (empty = all but the Release-Rundgang, on four emulators; the Rundgang: com.onpath.app.e2e.ReleaseRundgang)
#     --wait   poll every 60 s until the run ends, then download the report(s) "e2e-report*" into --out
#              (default ${TMPDIR:-/tmp}/e2e-<run id>) and list the failed tests
#     --force  dispatch even when an E2E run already waits on the ref (that waiting run is then cancelled)
# Exit: 0 dispatched / green, 1 red or cancelled, 2 usage or GitHub error.
# Note: one E2E queue per ref (concurrency group): a new run waits for the running one and cancels a still pending one
# – a dispatched run would cancel a waiting push run (seen 2026-11-06), so the script refuses then without --force.
# Without gh: the GitHub MCP tool actions_run_trigger (workflow e2e.yml, ref main, inputs {"tests": "…"}) does the same.
set -uo pipefail
REPO=${ONPATH_REPO:-happychriss/OnPath}
TESTS="" REF=main WAIT=0 OUT="" FORCE=0
while [ $# -gt 0 ]; do
  case "$1" in
    --tests) TESTS=${2:?}; shift ;;
    --ref) REF=${2:?}; shift ;;
    --wait) WAIT=1 ;;
    --force) FORCE=1 ;;
    --out) OUT=${2:?}; shift ;;
    -h|--help) sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "e2e_github: unknown option $1" >&2; exit 2 ;;
  esac
  shift
done
command -v gh >/dev/null || { echo "e2e_github: no gh – use the GitHub MCP tool actions_run_trigger (see --help)" >&2; exit 2; }
api() { gh api "$@" 2>&1; }

waiting=$(gh api "repos/$REPO/actions/workflows/e2e.yml/runs?branch=$REF&per_page=20" \
  --jq '[.workflow_runs[] | select(.status == "queued" or .status == "pending" or .status == "waiting")] | map("\(.id) \(.event)") | join(", ")' 2>/dev/null)
if [ -n "$waiting" ] && [ "$FORCE" = 0 ]; then
  echo "e2e_github: an E2E run already waits on $REF ($waiting) – a new run would cancel it; try again later or --force" >&2
  exit 2
fi
since=$(date -u -d '-30 seconds' +%FT%TZ)
if ! err=$(api -X POST "repos/$REPO/actions/workflows/e2e.yml/dispatches" -f ref="$REF" -f "inputs[tests]=$TESTS"); then
  echo "e2e_github: dispatch refused: $err" >&2; exit 2
fi
# find the run (the API lists it after a few seconds)
id=""
for _ in $(seq 1 20); do
  sleep 5
  id=$(gh api "repos/$REPO/actions/workflows/e2e.yml/runs?event=workflow_dispatch&branch=$REF&per_page=5" \
    --jq "[.workflow_runs[] | select(.created_at >= \"$since\")] | sort_by(.created_at) | last | .id // empty" 2>/dev/null)
  [ -n "$id" ] && break
done
[ -n "$id" ] || { echo "e2e_github: dispatched, but no run found – look at Actions → E2E" >&2; exit 2; }
url="https://github.com/$REPO/actions/runs/$id"
echo "e2e_github: run $url (${TESTS:-all tests}, $REF)"
[ "$WAIT" = 1 ] || exit 0

t0=$(date +%s)
while :; do
  st=$(gh api "repos/$REPO/actions/runs/$id" --jq '.status + " " + (.conclusion // "")' 2>/dev/null) || st="unknown "
  case "$st" in completed*) break ;; esac
  sleep 60
done
concl=${st#completed }
echo "e2e_github: $concl after $(( ($(date +%s) - t0) / 60 )) min – $url"

OUT=${OUT:-${TMPDIR:-/tmp}/e2e-$id}
# one report per emulator: "e2e-report" (one emulator) or "e2e-report-<shard>" (the full run on four)
arts=$(gh api "repos/$REPO/actions/runs/$id/artifacts" --jq '.artifacts[] | select(.name | startswith("e2e-report")) | "\(.id) \(.name)"' 2>/dev/null)
if [ -n "$arts" ]; then
  while read -r art name; do
    mkdir -p "$OUT/$name" && gh api "repos/$REPO/actions/artifacts/$art/zip" > "$OUT/$name/report.zip" 2>/dev/null &&
      (cd "$OUT/$name" && unzip -qo report.zip && rm report.zip) && echo "e2e_github: report in $OUT/$name (screenshots: e2e-out/, logcat on failure)"
  done <<< "$arts"
  python3 - "$OUT" <<'PY'
import glob, sys, xml.etree.ElementTree as ET
n = bad = skipped = 0
for f in glob.glob(sys.argv[1] + "/**/*.xml", recursive=True):
    try: root = ET.parse(f).getroot()
    except ET.ParseError: continue
    for tc in root.iter("testcase"):
        n += 1
        fail = tc.find("failure") if tc.find("failure") is not None else tc.find("error")
        if fail is not None:
            msg = (fail.get("message") or fail.text or "").strip().splitlines()
            if msg and "AssumptionViolatedException" in msg[0]:  # skipped on purpose (a tool, a download test) – never counted as passed
                skipped += 1
                print("  – skipped, NOT RUN: %s#%s: %s" % (tc.get("classname"), tc.get("name"), msg[0][:160]))
                continue
            bad += 1
            print("  ✗ %s#%s: %s" % (tc.get("classname"), tc.get("name"), msg[0][:200] if msg else ""))
print("e2e_github: %d test case(s) run, %d failed, %d skipped" % (n - skipped, bad, skipped))
sys.exit(3 if n and n == skipped else 0)
PY
  [ $? = 3 ] && { echo "e2e_github: nothing ran – this is no proof (found 2026-11-30: FirstMapDownloadE2ETest has no map key on GitHub)"; exit 3; }
else
  echo "e2e_github: no e2e-report artifact (the run failed before the tests – see $url)"
fi
[ "$concl" = success ]
