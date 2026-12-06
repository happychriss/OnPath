# Flaky: MapAreaNetworkLostFlowTest – „told at once“ problem entry missing under load

- **Found:** donald 2026-12-06 in a forced full gate (`--rerun-tasks`) of feat/search-spinner-app; the same on plain main ee5142d14. Red 3 of 5 runs while other Gradle work ran, green 2 of 2 alone (`:state:test --tests '*MapAreaNetworkLostFlowTest*' --rerun-tasks`). Not caused by a branch.
- **Test:** `state/src/test/kotlin/com/onpath/app/ui/MapAreaNetworkLostFlowTest.kt` → `cutMidFileThenNoNetworkThenBack_theOldMapStaysAndTheAreaResumes`, line 133.
- **What diverges:** after `waitFor("told") { mc.state(area) is CellState.Offline }` the test reads the problem log at once and expects exactly one entry `area == "cells"`, message `Map cell <id> download stopped (UNREACHABLE)`. Under load the list is empty:
  `java.lang.AssertionError: [] expected:<1> but was:<0>` at MapAreaNetworkLostFlowTest.kt:133.
  So the state is already `Offline` while the `Problems` entry is not yet written – the comment says it is „written before anything can follow it“; under load that order does not hold (or the entry lands later / on another thread). Earlier timing fixes on this test: 77e44950e, 55c472735, 4fd73de69.
- **Why it matters:** a normal gate after a merge often runs it UP-TO-DATE and hides it; a CI run under load can go red at random.
- **Next:** find whether the cell store sets `Offline` before `Problems.warn` (fix the order in code, if the product rule „said at once, exactly once“ is meant), or whether the log write is async. No retry, no loosening of the assertion.
