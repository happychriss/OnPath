# web.yml robust smoke flickers on CI (HP 05.12.)

- **web.yml robust smoke flickers on CI (HP 05.12.)** – run 47520353574 (f6a18800e) red in "smokes (short)": "long plan: the time left once it can be estimated", shown only "läuft seit 0:11 …"; green locally. Guess: timing under CI load, not proven. Open, nobody.

**Closed 2026-12-06 (laptop):** proven – the smoke, not the planner. The old check asked for „seconds/minutes left“ or
„longer“ anywhere; with a route ahead the planner's rule gives the route's step only „running for m:ss“ (WebWait.kt, the
app's RouteWaitUi), and the map's step a number only before the route is attached, counting down, or „taking a bit longer…“
when the bar overruns – both depend on how the held segment downloads fall. Red 47600812811 showed neither, green
47599290301 passed only on the map step's „taking a bit longer…“ at 5.2 s. The check now asks what the rule promises
(test/robust-smoke-says-what-the-planner-promises); „time left once estimable“ stays in areas-smoke („no area built: … minutes left“).
