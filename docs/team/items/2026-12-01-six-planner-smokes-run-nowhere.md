# [laptop] Six planner smokes run nowhere

- **[laptop] Six planner smokes run nowhere** (cancel, recalc, legcache-tour, menufit, node, suggest – list 2026-12-01): after 0.18.16 run each once, then into `web.yml` or out with a reason.

**Ran once on HP 2026-12-04 night (main after 0.18.19, real rd5 E10_N45 + E5_N50):** cancel-smoke green (11 s), recalc-smoke
green (40 s), legcache-tour-smoke green (19 s), menufit-smoke green (16 s), node-smoke green (2 s) → into `web.yml`
group „short“ and `check-web.sh` (branch `ci/orphan-smokes`, a workflow change: PR, second model). suggest-smoke skips
without the Hilden suggest files (not on HP, not in CI) – stays out until round-trip data is in CI (its own backlog line).
