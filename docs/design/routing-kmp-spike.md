# Routing core as pure Kotlin (experiment)

## Idea
An iPhone app needs the same offline routing as Android, but the routing engine is Java and does not run there. The
experiment ports the engine's routing core to pure Kotlin Multiplatform and checks that it gives the same routes, bit
for bit, as the Java engine the app uses – so iOS (and later the browser) could share one routing core without the
JVM. The experiment answered yes: identical routes, slower but usable without the JVM, much less memory. It lives as a
separate build in `experiments/` and is not wired into the app or the planner. Where it fits in the direction:
`multiplatform.md`.

## Requirements
1. The port starts from exactly the engine version the app uses, and gives the same routes as the Java engine on a
   set of reference routes: every track point, its height, cost and time, and every voice hint.
2. The reference routes cover every activity profile the app uses, short and long routes, via points, routes that
   fail on purpose and routes under memory pressure.
3. The ported code has no platform code except a small edge: reading a file at a position, reading a whole file and
   the clock.
4. Only what the app does not use is left out (output formats, car profiles, map building and the like); every cut
   and every doubt is marked in the code.
5. Android switches to the port only when it gives the same routes and is not slower.
