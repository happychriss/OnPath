# NewcomerE2ETest: a mixed class list ran it in the keyless job

- **From:** PR 36 (ci/newcomer-first-map, head 1dd3c4fcc), second read 2026-12-05.
- **Fix (2026-12-08, `ci/newcomer-mixed-list`):** `tools/ci/e2e_run.sh` leaves FirstMapDownloadE2ETest / NewcomerE2ETest
  (also `#method`) out of a `tests` list and says they run in the first-map job; the emulator job's "every requested
  class ran" check skips them too (a list of only those runs nothing there). The first-map job now requires every test
  case: FirstMapDownloadE2ETest 1, NewcomerE2ETest 2 (`test_e2e_run.py`: mixed list, only first-map classes).
- **Observation (nit 4):** `newcomerStartOffline` checks Problems at the end; offline WARNs could make it flaky. If it is
  ever unsteady in the nightly run, the cause goes on the table – the test is not loosened (captain 2026-12-05 22:44).
