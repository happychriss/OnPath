# Main thread blocked when a far plan's route arrives

Seen on GitHub's emulator, E2E run 51750615690 (d02786d25), test `CoreFieldE2ETest#locateOffTheMapShowsTheDistanceAndATapShowsMe`:
a plan near Santo Domingo, its routing data just loaded. To be measured on the Pixel 7 together with
`items/2026-12-25-smoother-map-moves.md`; nothing is built before that. The emulator draws in software, so the numbers
say where to look, not how long it takes on a phone. The log has no Choreographer „Skipped frames“ line; these are the app's own:

- 08:03:24.101 `[routing]` Route #3 for 2 points ready after 6958 ms: 5.7 km routed, 113 line points
- 08:03:25.194 `[perf]` Main thread blocked (at 250 ms in: `RouteSummary.difficulty:50` ← `RouteSummary.rating:114`; at the end in
  `HardwareRenderer.nSyncAndDrawFrame`)
- 08:03:25.197 `[perf]` Main thread blocked 762 ms – stack: `HardwareRenderer.nSyncAndDrawFrame` ← … ← `ViewRootImpl.performDraw`
- 08:03:25.883 `[sheet]` Sheet move: 1 frame, 868.5 ms

At the app start of the same run: 1898 ms at the first frame after the screen was created (08:03:07.085).

## The first picture after a fresh start

GitHub's emulator, E2E run 51832625350 (3854a36fe), `NewcomerE2ETest#newcomerPath`, a fresh install on the location page.
Its cost there: the speech engine's answer (given after about 0.4 s) waited behind it for more than 3 s and the voice
counted as silent (fixed on its own in `Speaker`; the block itself is not). To be measured on the Pixel 7 as well:

- 19:14:51.970 `Choreographer`: Skipped 143 frames!
- 19:14:54.004 `[perf]` Main thread blocked 2405 ms at the first frame after the screen was created – stack:
  `BinderProxy.transactNative` ← `IWindowSession.relayout` ← `ViewRootImpl.relayoutWindow` ← `ViewRootImpl.performTraversals`;
  at 250 ms in `PlanTopBar.kt:238`

A second run on nearly the same code (51832623309): 2225 ms, stack `OnPositionedDispatcher.dispatch` ←
`MeasureAndLayoutDelegate.dispatchOnPositionedCallbacks` ← `AndroidComposeView`.
