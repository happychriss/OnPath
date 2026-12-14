# [donald] Picture tests depend on the order

- **[donald] Picture tests depend on the order** (donald 2026-12-14): when one Paparazzi test runs before the plain JVM tests,
  32 later ones are red (2,626 app tests, without any new test: ScreenshotTest and GermanScreenshotTest `navigate*`,
  ModeSwitchTest, SheetSmoothnessTest, CellStateReadsTest …): the second layout pass never comes (the cards overlap). In the
  normal order all are green, so CI does not see it.
- **When it bites:** Gradle runs the classes that failed last time first – after one red picture test the next full local run
  shows 32 more. Then run again before looking for a fault in the change.
- **Seen before:** `HoldFillTest` (its comment): Compose state written outside a composition leaves the global snapshot's apply
  notifications stuck. Probably one of the plain tests does that after Paparazzi has started; which one is not looked up.
- **To show it:** a JUnit `Suite` `com.onpath.app.AaTmpSuite` with `SearchChipsGermanScreenshotTest`, then the whole
  `:app:testDebugUnitTest :app:verifyPaparazziDebug --rerun`.
