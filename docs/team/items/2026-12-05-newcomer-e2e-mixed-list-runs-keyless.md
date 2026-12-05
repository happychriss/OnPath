# NewcomerE2ETest: a mixed class list runs it in the keyless job

- **From:** PR 36 (ci/newcomer-first-map, head 1dd3c4fcc), second read 2026-12-05.
- **Limit 1:** e2e.yml's `emulator` job skips itself only for an exact list of the first-map classes. A manual dispatch with NewcomerE2ETest plus another class (e.g. `OtherClass,NewcomerE2ETest`) runs it in the keyless job, where it fails; `first-map` then runs only its two classes, not the other one.
- **Limit 2 (nit):** the „ran, not skipped“ check needs ≥ 1 test case per class, not both NewcomerE2ETest methods (it prints each one).
- **Fix later (captain: no rebuild tonight):** drop first-map classes from a mixed `class=` list in the emulator job (or reject such a list), and require the expected count of Newcomer test cases.
- **Observation (nit 4):** `newcomerStartOffline` checks Problems at the end; offline WARNs could make it flaky. If it is ever unsteady in the nightly run, the cause goes on the table – the test is not loosened (captain 2026-12-05 22:44).
